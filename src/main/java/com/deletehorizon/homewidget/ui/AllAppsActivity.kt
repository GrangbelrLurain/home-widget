package com.deletehorizon.homewidget.ui

import android.content.ComponentName
import android.graphics.Bitmap
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.data.AppIcons
import com.deletehorizon.homewidget.pure.AppShortcutLogic
import com.deletehorizon.homewidget.widget.WidgetIntents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One row of the all-apps list: label, component and its downscaled icon. */
data class AppListItem(
    val label: String,
    val component: ComponentName,
    val icon: Bitmap? = null,
)

/**
 * Full app list opened from the widget's "전체 앱" button: search box on top,
 * apps sorted by name below. Tapping an app launches it and closes this
 * screen. The activity is excluded from recents (see the manifest), and the
 * app list and icons are loaded off the main thread.
 */
class AllAppsActivity : AppCompatActivity() {

    private var allApps: List<AppListItem> = emptyList()
    private var adapter: AppAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_all_apps)
        applyEdgeToEdgeInsets(findViewById(R.id.all_apps_root))

        val listView = findViewById<ListView>(R.id.list_all_apps)
        adapter = AppAdapter(emptyList()) { item ->
            startActivity(WidgetIntents.appIntent(item.component))
            finish()
        }
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, position, _ ->
            adapter?.itemAt(position)?.let { item ->
                startActivity(WidgetIntents.appIntent(item.component))
                finish()
            }
        }

        val search = findViewById<EditText>(R.id.input_app_search)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyFilter(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        val density = resources.displayMetrics.density
        val iconPx = (40 * density).toInt().coerceAtLeast(1)
        lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) {
                AppIcons.resolveLaunchableApps(this@AllAppsActivity).map { choice ->
                    val component = ComponentName.unflattenFromString(choice.component)
                    AppListItem(
                        label = choice.label,
                        component = component ?: ComponentName("", ""),
                        icon = component?.let { AppIcons.bitmap(this@AllAppsActivity, it, iconPx) },
                    )
                }.filter { it.component.className.isNotEmpty() }
            }
            if (!isFinishing && !isDestroyed) showApps(items)
        }
    }

    /** Shows a loaded (or injected, in tests) app list, respecting the search text. */
    internal fun showApps(items: List<AppListItem>) {
        allApps = items
        val query = findViewById<EditText>(R.id.input_app_search).text?.toString().orEmpty()
        applyFilter(query)
    }

    private fun applyFilter(query: String) {
        val choices = allApps.map {
            com.deletehorizon.homewidget.pure.AppChoice(it.component.flattenToString(), it.label)
        }
        val kept = AppShortcutLogic.filterByQuery(choices, query)
            .map { choice -> allApps.first { it.component.flattenToString() == choice.component } }
        adapter?.replaceItems(kept)
    }

    private class AppAdapter(
        initial: List<AppListItem>,
        private val onTap: (AppListItem) -> Unit,
    ) : BaseAdapter() {

        private var items: List<AppListItem> = initial

        fun replaceItems(newItems: List<AppListItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        fun itemAt(position: Int): AppListItem? = items.getOrNull(position)

        override fun getCount(): Int = items.size

        override fun getItem(position: Int): AppListItem? = itemAt(position)

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val item = items[position]
            val row = (convertView as? LinearLayout) ?: LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                val pad = (12 * parent.resources.displayMetrics.density).toInt()
                setPadding(pad, pad, pad, pad)
                addView(ImageView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        (40 * parent.resources.displayMetrics.density).toInt(),
                        (40 * parent.resources.displayMetrics.density).toInt(),
                    )
                }, 0)
                addView(TextView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { marginStart = (12 * parent.resources.displayMetrics.density).toInt() }
                    textSize = 16f
                }, 1)
                setOnClickListener { itemAt(position)?.let(onTap) }
            }
            // Rebind the tap target to the current row (recycled views move between positions).
            row.setOnClickListener { itemAt(position)?.let(onTap) }
            (row.getChildAt(0) as? ImageView)?.apply {
                contentDescription = item.label
                val icon = item.icon
                if (icon != null) setImageBitmap(icon) else setImageBitmap(null)
            }
            (row.getChildAt(1) as? TextView)?.text = item.label
            return row
        }
    }
}
