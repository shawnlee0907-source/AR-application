package com.example.armodelplacement.catalog

import android.content.ContentResolver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors

/** Talks to the catalog REST API. All callbacks are delivered on the main thread. */
class ModelRepository(private val baseUrl: String) {
    private val client = OkHttpClient()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newCachedThreadPool()

    fun listModels(onResult: (Result<List<ArModel>>) -> Unit) {
        val request = Request.Builder().url("$baseUrl/api/models").get().build()
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = deliver(onResult, Result.failure(e))

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    if (!it.isSuccessful) {
                        deliver(onResult, Result.failure(IOException("HTTP ${it.code}")))
                        return
                    }
                    val body = it.body?.string().orEmpty()
                    val array = JSONArray(body)
                    val models = (0 until array.length()).map { i -> ArModel.fromJson(array.getJSONObject(i)) }
                    deliver(onResult, Result.success(models))
                }
            }
        })
    }

    fun uploadModel(
        resolver: ContentResolver,
        modelUri: Uri,
        name: String,
        description: String,
        thumbnailUri: Uri?,
        onResult: (Result<ArModel>) -> Unit
    ) {
        executor.execute {
            try {
                val modelBytes = resolver.openInputStream(modelUri)?.use { it.readBytes() }
                    ?: throw IOException("Cannot read the selected model file")
                val modelName = displayName(resolver, modelUri) ?: "model.glb"
                val mediaType = resolver.getType(modelUri)?.toMediaTypeOrNull()
                    ?: "application/octet-stream".toMediaTypeOrNull()

                val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("name", name)
                    .addFormDataPart("description", description)
                    .addFormDataPart("model", modelName, modelBytes.toRequestBody(mediaType))

                if (thumbnailUri != null) {
                    val thumbBytes = resolver.openInputStream(thumbnailUri)?.use { it.readBytes() }
                    val thumbName = displayName(resolver, thumbnailUri) ?: "thumbnail.jpg"
                    val thumbType = resolver.getType(thumbnailUri)?.toMediaTypeOrNull()
                        ?: "image/jpeg".toMediaTypeOrNull()
                    if (thumbBytes != null && thumbType != null) {
                        builder.addFormDataPart("thumbnail", thumbName, thumbBytes.toRequestBody(thumbType))
                    }
                }

                val request = Request.Builder()
                    .url("$baseUrl/api/models")
                    .post(builder.build())
                    .build()

                client.newCall(request).enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) = deliver(onResult, Result.failure(e))

                    override fun onResponse(call: Call, response: Response) {
                        response.use {
                            val body = it.body?.string().orEmpty()
                            if (!it.isSuccessful) {
                                val message = runCatching {
                                    JSONObject(body).optString("error")
                                }.getOrDefault("HTTP ${it.code}")
                                deliver(onResult, Result.failure(IOException(message.ifBlank { "HTTP ${it.code}" })))
                                return
                            }
                            deliver(onResult, Result.success(ArModel.fromJson(JSONObject(body))))
                        }
                    }
                })
            } catch (e: Exception) {
                deliver(onResult, Result.failure(e))
            }
        }
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String? {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index)
            }
        }
        return uri.lastPathSegment
    }

    private fun <T> deliver(onResult: (Result<T>) -> Unit, result: Result<T>) {
        mainHandler.post { onResult(result) }
    }
}
