package com.example.armodelplacement.cart

import android.content.Context
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/** One cart line: a catalog model the user wants to buy. */
data class CartItem(
    val modelId: String,
    val name: String,
    val price: Double?,
    var quantity: Int = 1,
)

/**
 * Client-side cart with server sync (POST /api/cart/sync) and checkout
 * (POST /api/orders). Persisted in SharedPreferences so it survives process
 * death; synced opportunistically when the cart screen opens.
 */
object CartManager {

    private const val PREFS = "ar_cart"
    private const val KEY_ITEMS = "items"
    private const val KEY_CLIENT_ID = "client_id"

    private lateinit var appContext: Context
    private val items = mutableListOf<CartItem>()

    private val client = okhttp3.OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun init(context: Context) {
        if (!::appContext.isInitialized) {
            appContext = context.applicationContext
            load()
        }
    }

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun clientId(): String {
        val p = prefs()
        var id = p.getString(KEY_CLIENT_ID, null)
        if (id == null) {
            id = UUID.randomUUID().toString()
            p.edit().putString(KEY_CLIENT_ID, id).apply()
        }
        return id
    }

    private fun baseUrl() = appContext.getString(com.example.armodelplacement.R.string.api_base_url)
        .trimEnd('/')

    val all: List<CartItem> get() = items.toList()
    val count: Int get() = items.sumOf { it.quantity }
    val isEmpty: Boolean get() = items.isEmpty()

    fun add(modelId: String, name: String, price: Double?) {
        val existing = items.firstOrNull { it.modelId == modelId }
        if (existing != null) {
            existing.quantity += 1
        } else {
            items.add(CartItem(modelId, name, price))
        }
        save()
    }

    fun remove(modelId: String) {
        items.removeAll { it.modelId == modelId }
        save()
    }

    fun clear() {
        items.clear()
        save()
    }

    private fun save() {
        val arr = JSONArray()
        for (item in items) {
            arr.put(JSONObject()
                .put("modelId", item.modelId)
                .put("name", item.name)
                .put("price", item.price ?: JSONObject.NULL)
                .put("quantity", item.quantity))
        }
        prefs().edit().putString(KEY_ITEMS, arr.toString()).apply()
    }

    private fun load() {
        val raw = prefs().getString(KEY_ITEMS, null) ?: return
        try {
            val arr = JSONArray(raw)
            items.clear()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                items.add(CartItem(
                    modelId = o.getString("modelId"),
                    name = o.getString("name"),
                    price = if (o.isNull("price")) null else o.optDouble("price"),
                    quantity = o.optInt("quantity", 1),
                ))
            }
        } catch (_: Exception) {
            items.clear()
        }
    }

    // ---------- server sync ----------

    /** POST /api/cart/sync — upsert this device's cart server-side. */
    fun sync(): Boolean {
        val arr = JSONArray()
        for (item in items) {
            arr.put(JSONObject()
                .put("modelId", item.modelId)
                .put("quantity", item.quantity))
        }
        val body = JSONObject()
            .put("clientId", clientId())
            .put("items", arr)
            .toString()
            .toRequestBody("application/json".toMediaTypeOrNull())

        val request = okhttp3.Request.Builder()
            .url("${baseUrl()}/api/cart/sync")
            .post(body)
            .build()
        return try {
            client.newCall(request).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    data class OrderResult(val orderNumber: String, val id: String)

    /** POST /api/orders — checkout the current cart. */
    fun checkout(name: String, phone: String, email: String?, address: String?): OrderResult {
        val itemsArr = JSONArray()
        for (item in items) {
            itemsArr.put(JSONObject()
                .put("modelId", item.modelId)
                .put("quantity", item.quantity))
        }
        val customer = JSONObject()
            .put("name", name)
            .put("phone", phone)
        if (!email.isNullOrBlank()) customer.put("email", email)
        if (!address.isNullOrBlank()) customer.put("address", address)

        val body = JSONObject()
            .put("customer", customer)
            .put("items", itemsArr)
            .put("paymentMethod", "cod")
            .toString()
            .toRequestBody("application/json".toMediaTypeOrNull())

        val request = okhttp3.Request.Builder()
            .url("${baseUrl()}/api/orders")
            .post(body)
            .build()
        client.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw Exception("checkout failed: HTTP ${resp.code} $text")
            val json = JSONObject(text)
            return OrderResult(json.getString("orderNumber"), json.getString("id"))
        }
    }
}
