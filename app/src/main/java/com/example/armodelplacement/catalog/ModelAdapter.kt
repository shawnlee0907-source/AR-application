package com.example.armodelplacement.catalog

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.example.armodelplacement.R

class ModelAdapter(private val onClick: (ArModel) -> Unit) : RecyclerView.Adapter<ModelAdapter.ViewHolder>() {

    private val items = mutableListOf<ArModel>()

    fun submitList(models: List<ArModel>) {
        items.clear()
        items.addAll(models)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_model, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(items[position])

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val thumbnail: ImageView = view.findViewById(R.id.model_thumbnail)
        private val name: TextView = view.findViewById(R.id.model_name)
        private val description: TextView = view.findViewById(R.id.model_description)

        fun bind(model: ArModel) {
            name.text = model.name
            description.text = model.description.ifBlank { model.fileName }
            if (model.thumbnailUrl != null) {
                thumbnail.load(model.thumbnailUrl) {
                    error(android.R.drawable.ic_menu_gallery)
                }
            } else {
                thumbnail.setImageResource(android.R.drawable.ic_menu_gallery)
            }
            itemView.setOnClickListener { onClick(model) }
        }
    }
}
