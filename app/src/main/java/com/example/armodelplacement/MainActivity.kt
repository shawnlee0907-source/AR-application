package com.example.armodelplacement

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.example.armodelplacement.catalog.ModelCatalogActivity

class MainActivity : AppCompatActivity() {
    private lateinit var surfaceView: ArSurfaceView
    private lateinit var statusText: TextView
    private lateinit var arSessionHelper: ArSessionHelper

    private val catalogLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val url = result.data?.getStringExtra(ModelCatalogActivity.EXTRA_MODEL_URL)
        val name = result.data?.getStringExtra(ModelCatalogActivity.EXTRA_MODEL_NAME)
        if (url.isNullOrBlank()) return@registerForActivityResult

        surfaceView.arRenderer.setModelUrl(url)
        Toast.makeText(this, getString(R.string.selected_model, name ?: url), Toast.LENGTH_SHORT).show()
        surfaceView.arRenderer.clearPlacements()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        surfaceView = findViewById(R.id.surface_view)
        statusText = findViewById(R.id.status_text)
        findViewById<Button>(R.id.clear_button).setOnClickListener {
            surfaceView.arRenderer.clearPlacements()
        }
        findViewById<Button>(R.id.select_model_button).setOnClickListener {
            catalogLauncher.launch(Intent(this, ModelCatalogActivity::class.java))
        }

        arSessionHelper = ArSessionHelper(
            this,
            onSessionReady = { session -> surfaceView.arRenderer.session = session },
            onError = { message -> statusText.text = message }
        )
        surfaceView.arRenderer.onStatus = { message -> runOnUiThread { statusText.text = message } }
    }

    override fun onResume() {
        super.onResume()
        surfaceView.onResume()
        arSessionHelper.onResume()
    }

    override fun onPause() {
        arSessionHelper.onPause()
        surfaceView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        arSessionHelper.onDestroy()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                )
        }
    }
}
