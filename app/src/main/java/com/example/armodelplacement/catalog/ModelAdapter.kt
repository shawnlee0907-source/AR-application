package com.example.armodelplacement.catalog

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.load

class ModelAdapter(
    private val items: MutableList<ArModel>,
    private val onClick: (ArModel) -> Unit,
) : RecyclerView.Adapter<ModelAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val thumbnail: ImageView = view.findViewById(com.example.armodelplacement.R.id.thumbnail)
        val name: TextView = view.findViewById(com.example.armodelplacement.R.id.name)
        val description: TextView = view.findViewById(com.example.armodelplacement.R.id.description)
        val meta: TextView = view.findViewById(com.example.armodelplacement.R.id.meta)
        val price: TextView = view.findViewById(com.example.armodelplacement.R.id.price)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(com.example.armodelplacement.R.layout.item_model, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val model = items[position]
        holder.name.text = model.name
        holder.description.text = model.description
        holder.meta.text = buildString {
            append(model.format.uppercase())
            append(" · ")
            append("%.1f KB".format(model.sizeBytes / 1024.0))
            model.sizeMm?.let { append(" · $it mm") }
        }
        holder.price.text = model.price?.let { "$%.2f".format(it) } ?: ""
        if (model.thumbnailUrl != null) {
            holder.thumbnail.load(model.thumbnailUrl)
        } else {
            holder.thumbnail.setImageResource(android.R.color.darker_gray)
        }
        holder.itemView.setOnClickListener { onClick(model) }
    }

    override fun getItemCount() = items.size

    fun setItems(newItems: List<ArModel>) {
        val copy = newItems.toList()
        items.clear()
        items.addAll(copy)
        notifyDataSetChanged()
    }
}
