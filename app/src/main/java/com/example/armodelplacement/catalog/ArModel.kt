package com.example.armodelplacement.catalog

import org.json.JSONObject

/** Metadata for a catalog model as returned by GET /api/models. */
data class ArModel(
    val id: String,
    val name: String,
    val description: String,
    val format: String,
    val sizeBytes: Long,
    val sizeMm: Double?,
    val price: Double?,
    val fileUrl: String,
    val thumbnailUrl: String?,
    val createdAt: String?,
) {
    companion object {
        fun fromJson(obj: JSONObject) = ArModel(
            id = obj.getString("id"),
            name = obj.optString("name"),
            description = obj.optString("description"),
            format = obj.optString("format"),
            sizeBytes = obj.optLong("sizeBytes"),
            sizeMm = if (obj.isNull("sizeMm")) null else obj.optDouble("sizeMm"),
            price = if (obj.isNull("price")) null else obj.optDouble("price"),
            fileUrl = obj.optString("fileUrl"),
            thumbnailUrl = if (obj.isNull("thumbnailUrl")) null else obj.optString("thumbnailUrl"),
            createdAt = if (obj.isNull("createdAt")) null else obj.optString("createdAt"),
        )
    }
}

/** Minimal info needed to place a model / add it to the cart. */
data class ModelMeta(
    val id: String,
    val name: String,
    val price: Double?,
)
