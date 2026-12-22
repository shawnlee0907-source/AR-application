package com.example.armodelplacement.catalog

import org.json.JSONObject

/** One model record as returned by the catalog API. */
data class ArModel(
    val id: String,
    val name: String,
    val description: String,
    val fileName: String,
    val size: Long,
    val fileUrl: String,
    val thumbnailUrl: String?,
    val createdAt: String
) {
    companion object {
        fun fromJson(json: JSONObject): ArModel = ArModel(
            id = json.optString("id"),
            name = json.optString("name"),
            description = json.optString("description"),
            fileName = json.optString("fileName"),
            size = json.optLong("size"),
            fileUrl = json.optString("fileUrl"),
            thumbnailUrl = json.optString("thumbnailUrl").takeIf { it.isNotBlank() },
            createdAt = json.optString("createdAt")
        )
    }
}
