package com.example.armodelplacement.catalog

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.armodelplacement.R

/** Grid of models stored in MongoDB. Tapping one returns its URL to the AR screen. */
class ModelCatalogActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MODEL_URL = "extra_model_url"
        const val EXTRA_MODEL_NAME = "extra_model_name"
        const val EXTRA_MODEL_ID = "extra_model_id"
    }

    private lateinit var repository: ModelRepository
    private lateinit var adapter: ModelAdapter
    private lateinit var statusText: TextView
    private lateinit var loadingBar: ProgressBar

    private var pendingModelUri: Uri? = null
    private var pendingThumbnailUri: Uri? = null

    private val modelPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pendingModelUri = uri
            thumbnailPicker.launch(arrayOf("image/*"))
        }
    }

    private val thumbnailPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingThumbnailUri = uri
        showUploadDialog()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_model_catalog)

        repository = ModelRepository(getString(R.string.api_base_url))
        statusText = findViewById(R.id.catalog_status)
        loadingBar = findViewById(R.id.loading_bar)

        adapter = ModelAdapter { model ->
            val result = Intent().apply {
                putExtra(EXTRA_MODEL_URL, model.fileUrl)
                putExtra(EXTRA_MODEL_NAME, model.name)
                putExtra(EXTRA_MODEL_ID, model.id)
            }
            setResult(Activity.RESULT_OK, result)
            finish()
        }

        findViewById<RecyclerView>(R.id.model_grid).apply {
            layoutManager = GridLayoutManager(this@ModelCatalogActivity, 2)
            adapter = this@ModelCatalogActivity.adapter
        }

        findViewById<Button>(R.id.refresh_button).setOnClickListener { loadModels() }
        findViewById<Button>(R.id.upload_button).setOnClickListener {
            modelPicker.launch(arrayOf("*/*"))
        }

        loadModels()
    }

    private fun loadModels() {
        loadingBar.visibility = View.VISIBLE
        statusText.text = getString(R.string.loading_models)
        repository.listModels { result ->
            loadingBar.visibility = View.GONE
            result.onSuccess { models ->
                adapter.submitList(models)
                statusText.text = if (models.isEmpty()) {
                    getString(R.string.no_models)
                } else {
                    getString(R.string.models_count, models.size)
                }
            }.onFailure { error ->
                statusText.text = getString(R.string.load_models_failed, error.message ?: "unknown error")
            }
        }
    }

    private fun showUploadDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_upload_model, null)
        val nameField = view.findViewById<EditText>(R.id.upload_name)
        val descriptionField = view.findViewById<EditText>(R.id.upload_description)
        pendingModelUri?.lastPathSegment?.substringBeforeLast('.')?.let { nameField.setText(it) }

        AlertDialog.Builder(this)
            .setTitle(R.string.upload_model)
            .setView(view)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = nameField.text.toString().trim()
                if (name.isEmpty()) {
                    Toast.makeText(this, R.string.name_required, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                upload(name, descriptionField.text.toString().trim())
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun upload(name: String, description: String) {
        val modelUri = pendingModelUri ?: return
        loadingBar.visibility = View.VISIBLE
        statusText.text = getString(R.string.uploading)
        repository.uploadModel(contentResolver, modelUri, name, description, pendingThumbnailUri) { result ->
            loadingBar.visibility = View.GONE
            result.onSuccess {
                Toast.makeText(this, R.string.upload_success, Toast.LENGTH_SHORT).show()
                pendingModelUri = null
                pendingThumbnailUri = null
                loadModels()
            }.onFailure { error ->
                statusText.text = getString(R.string.upload_failed, error.message ?: "unknown error")
            }
        }
    }
}
