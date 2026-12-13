package com.abdullah.android.tv.documentary

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.TextView
import java.io.File

internal class RootsAdapter(
    private val context: Context
) : BaseAdapter() {

    private val inflater = LayoutInflater.from(context)
    private var roots: List<RootItem> = emptyList()
    private var selectedRootId: String? = null

    fun submit(newRoots: List<RootItem>, activeRootId: String?) {
        roots = newRoots
        selectedRootId = activeRootId
        notifyDataSetChanged()
    }

    override fun getCount(): Int = roots.size

    override fun getItem(position: Int): RootItem = roots[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = convertView ?: inflater.inflate(R.layout.item_leanback_root, parent, false)
        val item = roots[position]
        val isActive = item.id == selectedRootId
        val icon = row.findViewById<ImageView>(android.R.id.icon)
        val label = row.findViewById<TextView>(android.R.id.text1)

        icon.setImageResource(item.iconRes)
        icon.contentDescription = item.label
        label.text = item.label
        label.setTextColor(
            context.getColor(if (isActive) R.color.tv_accent else R.color.tv_text_primary)
        )
        label.setTypeface(null, if (isActive) Typeface.BOLD else Typeface.NORMAL)
        row.setBackgroundResource(
            if (isActive) R.drawable.bg_leanback_selector else 0
        )
        row.isSelected = isActive
        return row
    }
}

internal sealed class BrowserRow {
    data object ParentUp : BrowserRow()
    data class Entry(val item: DocumentEntry) : BrowserRow()
}

internal class EntriesAdapter(
    private val context: Context,
    private val isGrid: Boolean
) : BaseAdapter() {

    private val inflater = LayoutInflater.from(context)
    private var rows: List<BrowserRow> = emptyList()
    private var selectedPaths: Set<String> = emptySet()

    fun submit(newRows: List<BrowserRow>, selected: Set<File>) {
        rows = newRows
        selectedPaths = selected.mapTo(HashSet()) { it.path }
        notifyDataSetChanged()
    }

    override fun getCount(): Int = rows.size

    override fun getItem(position: Int): BrowserRow = rows[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun isEnabled(position: Int): Boolean {
        return when (val row = rows[position]) {
            is BrowserRow.ParentUp -> true
            is BrowserRow.Entry -> row.item.isDirectory || row.item.selectable
        }
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        return if (isGrid) {
            bindGridView(position, convertView, parent)
        } else {
            bindListView(position, convertView, parent)
        }
    }

    private fun bindListView(position: Int, convertView: View?, parent: ViewGroup): View {
        val rowView = convertView
            ?: inflater.inflate(R.layout.item_leanback_entry_list, parent, false)

        val icon = rowView.findViewById<ImageView>(android.R.id.icon)
        val title = rowView.findViewById<TextView>(android.R.id.text1)
        val subtitle = rowView.findViewById<TextView>(android.R.id.text2)
        val check = rowView.findViewById<ImageView>(android.R.id.selectedIcon)

        when (val row = rows[position]) {
            is BrowserRow.ParentUp -> {
                icon.setImageResource(R.drawable.ic_folder_up)
                icon.contentDescription = context.getString(R.string.cd_up_icon)
                title.text = context.getString(R.string.parent_folder)
                title.setTextColor(context.getColor(R.color.tv_text_secondary))
                subtitle.visibility = View.GONE
                check.visibility = View.GONE
                rowView.alpha = 1.0f
                rowView.setBackgroundColor(0x00000000)
            }
            is BrowserRow.Entry -> {
                val entry = row.item
                val enabled = entry.isDirectory || entry.selectable
                val isSelected = !entry.isDirectory && entry.file.path in selectedPaths
                icon.setImageResource(StorageHelper.iconForEntry(entry))
                icon.contentDescription = if (entry.isDirectory) {
                    context.getString(R.string.cd_folder_icon)
                } else {
                    context.getString(R.string.cd_file_icon)
                }
                title.text = entry.name
                title.setTextColor(context.getColor(R.color.tv_text_primary))
                subtitle.visibility = View.VISIBLE
                subtitle.text = buildSubtitle(entry)
                check.visibility = if (isSelected) View.VISIBLE else View.GONE
                rowView.alpha = if (enabled) 1.0f else 0.38f
                rowView.setBackgroundColor(
                    if (isSelected) context.getColor(R.color.tv_surface_focused) else 0x00000000
                )
            }
        }
        return rowView
    }

    private fun bindGridView(position: Int, convertView: View?, parent: ViewGroup): View {
        val card = convertView
            ?: inflater.inflate(R.layout.item_leanback_entry_grid, parent, false)

        val icon = card.findViewById<ImageView>(android.R.id.icon)
        val title = card.findViewById<TextView>(android.R.id.text1)
        val subtitle = card.findViewById<TextView>(android.R.id.text2)

        when (val row = rows[position]) {
            is BrowserRow.ParentUp -> {
                icon.setImageResource(R.drawable.ic_folder_up)
                icon.contentDescription = context.getString(R.string.cd_up_icon)
                title.text = context.getString(R.string.btn_up)
                title.setTextColor(context.getColor(R.color.tv_text_secondary))
                subtitle.text = ""
                card.alpha = 1.0f
                card.isSelected = false
            }
            is BrowserRow.Entry -> {
                val entry = row.item
                val enabled = entry.isDirectory || entry.selectable
                val isSelected = !entry.isDirectory && entry.file.path in selectedPaths
                icon.setImageResource(StorageHelper.iconForEntry(entry))
                icon.contentDescription = entry.name
                title.text = entry.name
                title.setTextColor(context.getColor(R.color.tv_text_primary))
                subtitle.text = if (entry.isDirectory) {
                    context.getString(R.string.folder_label)
                } else {
                    StorageHelper.formatFileSize(entry.size)
                }
                card.alpha = if (enabled) 1.0f else 0.38f
                card.isSelected = isSelected
            }
        }
        return card
    }

    private fun buildSubtitle(entry: DocumentEntry): String {
        val dateStr = StorageHelper.formatDate(entry.lastModified)
        return if (entry.isDirectory) {
            if (dateStr.isNotEmpty()) "${context.getString(R.string.folder_label)} • $dateStr"
            else context.getString(R.string.folder_label)
        } else {
            val sizeStr = StorageHelper.formatFileSize(entry.size)
            if (dateStr.isNotEmpty()) "$dateStr • $sizeStr" else sizeStr
        }
    }
}

internal fun attachLeanbackFocusZoom(view: View, scale: Float = 1.06f) {
    view.setOnFocusChangeListener { v, hasFocus ->
        val target = if (hasFocus) scale else 1.0f
        v.animate().scaleX(target).scaleY(target).setDuration(110).start()
    }
}

internal fun dp(context: Context, value: Int): Int {
    return TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        context.resources.displayMetrics
    ).toInt()
}
