package com.example.armodelplacement.catalog

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.armodelplacement.R
import java.io.File
import java.util.concurrent.Executors

/**
 * Catalog browser: search + paged list from GET /api/models, tap a model to
 * download it and return to the AR view, or upload a new model (Option B of
 * the merchant onboarding flow).
 */
class ModelCatalogActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MODEL_ID = "extra_model_id"
        const val EXTRA_MODEL_NAME = "extra_model_name"
        const val EXTRA_MODEL_URL = "extra_model_url"
        const val EXTRA_MODEL_PATH = "extra_model_path"
        const val EXTRA_MODEL_PRICE = "extra_model_price"
    }

    private lateinit var repository: ModelRepository
    private lateinit var adapter: ModelAdapter
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private var page = 1
    private var totalPages = 1
    private var loading = false
    private var query = ""

    private lateinit var searchInput: EditText
    private lateinit var loadingBar: ProgressBar

    private val models = mutableListOf<ArModel>()

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { pendingFileUri = it; showUploadDialog() }
    }
    private val pickThumb = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingThumbUri = uri
    }

    private var pendingFileUri: Uri? = null
    private var pendingThumbUri: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_model_catalog)
        repository = ModelRepository(this)

        searchInput = findViewById(R.id.search_input)
        loadingBar = findViewById(R.id.loading)
        val grid: RecyclerView = findViewById(R.id.model_grid)

        adapter = ModelAdapter(models) { model -> onModelSelected(model) }
        grid.layoutManager = LinearLayoutManager(this)
        grid.adapter = adapter

        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val lm = recyclerView.layoutManager as LinearLayoutManager
                if (!loading && lm.findLastVisibleItemPosition() >= models.size - 3 && page < totalPages) {
                    loadModels(page + 1, append = true)
                }
            }
        })

        // debounce search
        searchInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                handler.removeCallbacks(searchRunnable)
                handler.postDelayed(searchRunnable, 350)
            }
        })

        findViewById<Button>(R.id.btn_upload).setOnClickListener {
            pendingFileUri = null
            pendingThumbUri = null
            pickFile.launch(arrayOf("*/*"))
        }

        loadModels(1, append = false)
    }

    private val searchRunnable = Runnable {
        query = searchInput.text.toString().trim()
        loadModels(1, append = false)
    }

    private fun loadModels(pageNum: Int, append: Boolean) {
        if (loading) return
        loading = true
        loadingBar.visibility = View.VISIBLE
        executor.execute {
            try {
                val result = repository.listModels(query, pageNum)
                handler.post {
                    page = result.page
                    totalPages = result.pages.coerceAtLeast(1)
                    if (!append) models.clear()
                    models.addAll(result.models)
                    adapter.setItems(models)
                    loading = false
                    loadingBar.visibility = View.GONE
                }
            } catch (e: Exception) {
                handler.post {
                    loading = false
                    loadingBar.visibility = View.GONE
                    Toast.makeText(this, "Failed to load catalog: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun onModelSelected(model: ArModel) {
        Toast.makeText(this, "Downloading ${model.name}…", Toast.LENGTH_SHORT).show()
        executor.execute {
            try {
                val file = repository.downloadModel(model)
                handler.post {
                    val intent = Intent().apply {
                        putExtra(EXTRA_MODEL_ID, model.id)
                        putExtra(EXTRA_MODEL_NAME, model.name)
                        putExtra(EXTRA_MODEL_URL, model.fileUrl)
                        putExtra(EXTRA_MODEL_PATH, file.absolutePath)
                        putExtra(EXTRA_MODEL_PRICE, model.price ?: -1.0)
                    }
                    setResult(Activity.RESULT_OK, intent)
                    finish()
                }
            } catch (e: Exception) {
                handler.post {
                    Toast.makeText(this, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // ---------- upload flow (merchant Option B) ----------

    private fun showUploadDialog() {
        val fileUri = pendingFileUri ?: return
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_upload_model, null)
        val nameInput = view.findViewById<EditText>(R.id.input_name)
        val descInput = view.findViewById<EditText>(R.id.input_desc)
        val priceInput = view.findViewById<EditText>(R.id.input_price)
        val sizeInput = view.findViewById<EditText>(R.id.input_size)
        val fileLabel = view.findViewById<TextView>(R.id.file_label)
        val thumbLabel = view.findViewById<TextView>(R.id.thumb_label)

        fileLabel.text = fileUri.lastPathSegment ?: "model file"

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.upload_model)
            .setView(view)
            .create()

        view.findViewById<Button>(R.id.btn_pick_file).setOnClickListener {
            pickFile.launch(arrayOf("*/*"))
        }
        view.findViewById<Button>(R.id.btn_pick_thumb).setOnClickListener {
            pickThumb.launch(arrayOf("image/*"))
        }
        view.findViewById<Button>(R.id.btn_cancel).setOnClickListener { dialog.dismiss() }
        view.findViewById<Button>(R.id.btn_upload).setOnClickListener {
            val name = nameInput.text.toString().trim()
            if (name.isEmpty()) {
                Toast.makeText(this, "Name is required", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val picked = pendingFileUri ?: fileUri
            dialog.dismiss()
            upload(picked, pendingThumbUri, name,
                descInput.text.toString(), priceInput.text.toString(), sizeInput.text.toString())
        }
        dialog.show()
    }

    private fun upload(
        fileUri: Uri,
        thumbUri: Uri?,
        name: String,
        description: String,
        price: String,
        sizeMm: String,
    ) {
        Toast.makeText(this, "Uploading…", Toast.LENGTH_SHORT).show()
        executor.execute {
            try {
                repository.uploadModel(fileUri, thumbUri, name, description,
                    price.ifBlank { null }, sizeMm.ifBlank { null })
                handler.post {
                    Toast.makeText(this, "Uploaded: $name", Toast.LENGTH_SHORT).show()
                    loadModels(1, append = false)
                }
            } catch (e: Exception) {
                handler.post {
                    Toast.makeText(this, "Upload failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }
}
