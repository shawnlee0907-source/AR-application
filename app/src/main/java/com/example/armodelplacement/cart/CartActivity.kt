package com.example.armodelplacement.cart

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.armodelplacement.R
import java.util.concurrent.Executors

/** Cart screen: review items, sync to server, and check out. */
class CartActivity : AppCompatActivity() {

    private lateinit var cartList: RecyclerView
    private lateinit var emptyText: TextView
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private val adapter = CartAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_cart)
        CartManager.init(this)

        cartList = findViewById(R.id.cart_list)
        emptyText = findViewById(R.id.empty_text)
        cartList.layoutManager = LinearLayoutManager(this)
        cartList.adapter = adapter

        findViewById<Button>(R.id.btn_clear).setOnClickListener {
            CartManager.clear()
            refresh()
        }
        findViewById<Button>(R.id.btn_checkout).setOnClickListener { showCheckoutDialog() }

        refresh()
        syncCart()
    }

    private fun refresh() {
        val items = CartManager.all
        adapter.items = items
        adapter.notifyDataSetChanged()
        emptyText.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        cartList.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun syncCart() {
        executor.execute {
            CartManager.sync()
        }
    }

    private fun showCheckoutDialog() {
        if (CartManager.isEmpty) {
            Toast.makeText(this, R.string.empty_cart, Toast.LENGTH_SHORT).show()
            return
        }
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_checkout, null)
        val nameInput = view.findViewById<EditText>(R.id.input_name)
        val phoneInput = view.findViewById<EditText>(R.id.input_phone)
        val emailInput = view.findViewById<EditText>(R.id.input_email)
        val addressInput = view.findViewById<EditText>(R.id.input_address)

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.checkout)
            .setView(view)
            .create()

        view.findViewById<Button>(R.id.btn_cancel).setOnClickListener { dialog.dismiss() }
        view.findViewById<Button>(R.id.btn_place).setOnClickListener {
            val name = nameInput.text.toString().trim()
            val phone = phoneInput.text.toString().trim()
            if (name.isEmpty() || phone.isEmpty()) {
                Toast.makeText(this, "Name and phone are required", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            dialog.dismiss()
            placeOrder(name, phone,
                emailInput.text.toString().ifBlank { null },
                addressInput.text.toString().ifBlank { null })
        }
        dialog.show()
    }

    private fun placeOrder(name: String, phone: String, email: String?, address: String?) {
        Toast.makeText(this, "Placing order…", Toast.LENGTH_SHORT).show()
        executor.execute {
            try {
                val result = CartManager.checkout(name, phone, email, address)
                CartManager.clear()
                handler.post {
                    AlertDialog.Builder(this)
                        .setTitle(R.string.order_placed)
                        .setMessage("Order ${result.orderNumber}\nTotal charged on delivery.")
                        .setPositiveButton("OK") { _, _ -> finish() }
                        .show()
                    refresh()
                }
            } catch (e: Exception) {
                handler.post {
                    Toast.makeText(this, "Order failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }

    private inner class CartAdapter : RecyclerView.Adapter<CartAdapter.VH>() {
        var items: List<CartItem> = emptyList()

        inner class VH(view: View) : RecyclerView.ViewHolder(view) {
            val name: TextView = view.findViewById(R.id.name)
            val meta: TextView = view.findViewById(R.id.meta)
            val price: TextView = view.findViewById(R.id.price)
            val remove: Button = view.findViewById(R.id.btn_remove)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = VH(
            LayoutInflater.from(parent.context).inflate(R.layout.item_cart, parent, false)
        )

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.name.text = item.name
            holder.meta.text = "Qty: ${item.quantity}"
            holder.price.text = item.price?.let { "$%.2f".format(it * item.quantity) } ?: ""
            holder.remove.setOnClickListener {
                CartManager.remove(item.modelId)
                refresh()
            }
        }

        override fun getItemCount() = items.size
    }
}
