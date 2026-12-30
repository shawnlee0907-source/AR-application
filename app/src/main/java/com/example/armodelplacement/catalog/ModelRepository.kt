package com.example.armodelplacement.catalog

import android.content.Context
import android.net.Uri
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/** HTTP client for the Express backend (catalog + 3D asset endpoints). */
class ModelRepository(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS) // model downloads can be large
        .build()

    private fun baseUrl() = context.getString(com.example.armodelplacement.R.string.api_base_url)
        .trimEnd('/')

    data class Page(
        val models: List<ArModel>,
        val total: Int,
        val page: Int,
        val pages: Int,
    )

    /** GET /api/models?q=&page=&limit= */
    fun listModels(query: String = "", page: Int = 1, limit: Int = 20): Page {
        val url = buildString {
            append(baseUrl()).append("/api/models?page=").append(page).append("&limit=").append(limit)
            if (query.isNotBlank()) append("&q=").append(java.net.URLEncoder.encode(query, "UTF-8"))
        }
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("listModels failed: HTTP ${resp.code}")
            val json = JSONObject(resp.body!!.string())
            val arr = json.getJSONArray("models")
            val models = (0 until arr.length()).map { ArModel.fromJson(arr.getJSONObject(it)) }
            return Page(
                models = models,
                total = json.optInt("total"),
                page = json.optInt("page", page),
                pages = json.optInt("pages", 1),
            )
        }
    }

    /**
     * POST /api/models (multipart). fileUri is required; thumbUri optional.
     * Extra fields: name, description, price, sizeMm.
     */
    fun uploadModel(
        fileUri: Uri,
        thumbUri: Uri?,
        name: String,
        description: String,
        price: String?,
        sizeMm: String?,
    ): ArModel {
        val resolver = context.contentResolver

        fun uriSize(uri: Uri): Long {
            return context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.SIZE)
                if (idx >= 0 && c.moveToFirst()) c.getLong(idx) else -1L
            } ?: -1L
        }

        fun streamBody(uri: Uri, mime: String, size: Long) = object : RequestBody() {
            override fun contentType() = mime.toMediaTypeOrNull()
            override fun contentLength() = size
            override fun writeTo(sink: okio.BufferedSink) {
                resolver.openInputStream(uri)?.use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        sink.write(buf, 0, n)
                    }
                } ?: throw java.io.IOException("cannot open $uri")
            }
        }

        val builder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addPart(MultipartBody.Part.createFormData(
                "file",
                displayName(fileUri) ?: "model.glb",
                streamBody(fileUri, resolver.getType(fileUri) ?: "application/octet-stream", uriSize(fileUri)),
            ))
        if (thumbUri != null) {
            builder.addPart(MultipartBody.Part.createFormData(
                "thumbnail",
                displayName(thumbUri) ?: "thumb.jpg",
                streamBody(thumbUri, resolver.getType(thumbUri) ?: "image/jpeg", uriSize(thumbUri)),
            ))
        }
        builder
            .addFormDataPart("name", name)
            .addFormDataPart("description", description)
        if (!price.isNullOrBlank()) builder.addFormDataPart("price", price)
        if (!sizeMm.isNullOrBlank()) builder.addFormDataPart("sizeMm", sizeMm)
        builder.addFormDataPart("format", fileUri.lastPathSegment?.substringAfterLast('.', "glb") ?: "glb")

        val request = Request.Builder()
            .url("${baseUrl()}/api/models")
            .post(builder.build())
            .build()
        client.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw Exception("upload failed: HTTP ${resp.code} $text")
            return ArModel.fromJson(JSONObject(text))
        }
    }

    /** Download the GLB for a model into the app cache; returns the local file. */
    fun downloadModel(model: ArModel): File {
        val dir = File(context.cacheDir, "models").apply { mkdirs() }
        val out = File(dir, "${model.id}.${model.format.ifBlank { "glb" }}")
        if (out.exists() && out.length() > 0) return out

        val request = Request.Builder().url(model.fileUrl).get().build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("download failed: HTTP ${resp.code}")
            resp.body!!.byteStream().use { input ->
                FileOutputStream(out).use { output -> input.copyTo(output) }
            }
        }
        return out
    }

    private fun displayName(uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        } ?: uri.lastPathSegment
    }
}
