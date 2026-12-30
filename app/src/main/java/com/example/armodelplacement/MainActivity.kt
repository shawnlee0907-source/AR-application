package com.example.armodelplacement

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.opengl.GLSurfaceView
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.armodelplacement.cart.CartActivity
import com.example.armodelplacement.cart.CartManager
import com.example.armodelplacement.catalog.ModelCatalogActivity
import com.example.armodelplacement.catalog.ModelMeta
import java.io.File
import kotlin.concurrent.thread

/**
 * AR view: camera background + plane detection + tap-to-place 3D models.
 * Launches the catalog to pick a model, the cart to check out.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var helper: ArSessionHelper
    private lateinit var arView: ArSurfaceView
    private lateinit var renderer: ArRenderer

    private lateinit var hintText: TextView
    private lateinit var btnCatalog: Button
    private lateinit var btnCart: Button
    private lateinit var btnAddCart: Button
    private lateinit var btnDone: Button

    private val cameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                Toast.makeText(this, "Camera permission is required for AR", Toast.LENGTH_LONG).show()
                finish()
            }
        }

    private val catalogLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            val path = data.getStringExtra(ModelCatalogActivity.EXTRA_MODEL_PATH)
                ?: return@registerForActivityResult
            val meta = ModelMeta(
                id = data.getStringExtra(ModelCatalogActivity.EXTRA_MODEL_ID).orEmpty(),
                name = data.getStringExtra(ModelCatalogActivity.EXTRA_MODEL_NAME).orEmpty(),
                price = data.getDoubleExtra(ModelCatalogActivity.EXTRA_MODEL_PRICE, -1.0)
                    .let { if (it >= 0) it else null },
            )
            loadModelFile(path, meta)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        CartManager.init(this)
        helper = ArSessionHelper(this)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }

        arView = findViewById(R.id.ar_surface)
        hintText = findViewById(R.id.hint_text)
        btnCatalog = findViewById(R.id.btn_catalog)
        btnCart = findViewById(R.id.btn_cart)
        btnAddCart = findViewById(R.id.btn_add_cart)
        btnDone = findViewById(R.id.btn_done)

        renderer = ArRenderer(this, helper, arView)
        renderer.onPlacementModeChanged = { placing ->
            runOnUiThread {
                btnDone.visibility = if (placing) android.view.View.VISIBLE else android.view.View.GONE
                hintText.setText(if (placing) R.string.hint_placing else R.string.hint_scan_plane)
            }
        }

        arView.setRenderer(renderer)
        arView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        arView.touchListener = renderer::queueTouch

        btnCatalog.setOnClickListener {
            catalogLauncher.launch(Intent(this, ModelCatalogActivity::class.java))
        }
        btnCart.setOnClickListener {
            startActivity(Intent(this, CartActivity::class.java))
        }
        btnAddCart.setOnClickListener {
            val meta = renderer.selectedModelMeta
            if (meta == null) {
                Toast.makeText(this, "Select a model from the catalog first", Toast.LENGTH_SHORT).show()
            } else {
                CartManager.add(meta.id, meta.name, meta.price)
                updateCartButton()
                Toast.makeText(this, "${meta.name} added to cart", Toast.LENGTH_SHORT).show()
            }
        }
        btnDone.setOnClickListener { renderer.exitPlacementMode() }

        updateCartButton()
    }

    private fun updateCartButton() {
        btnCart.text = getString(R.string.cart) +
            if (CartManager.count > 0) " (${CartManager.count})" else ""
    }

    private fun loadModelFile(path: String, meta: ModelMeta) {
        Toast.makeText(this, "Loading ${meta.name}…", Toast.LENGTH_SHORT).show()
        thread {
            try {
                val bytes = File(path).readBytes()
                runOnUiThread { renderer.loadModelForPlacement(bytes, meta) }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Failed to load model: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::helper.isInitialized && helper.isInstalled()) {
            helper.resume()
        } else if (::helper.isInitialized) {
            helper.requestInstallIfNeeded()
        }
        arView.onResume()
        updateCartButton()
    }

    override fun onPause() {
        if (::helper.isInitialized) helper.pause()
        arView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        if (::helper.isInitialized) helper.close()
        super.onDestroy()
    }
}
