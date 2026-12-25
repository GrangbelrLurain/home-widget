package com.deletehorizon.homewidget.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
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
import android.widget.Toast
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
 * Full app list: search box on top, apps sorted by name below.
 *
 * Two modes: launched from the widget's "전체 앱" button it launches the
 * tapped app; launched from settings in picker mode it instead returns the
 * tapped app as its activity result without launching anything. The
 * activity is excluded from recents, is not exported (only the widget
 * PendingIntent and in-app callers reach it), and its icon bitmaps are
 * loaded off the main thread through the uncached loader and recycled when
 * the screen closes.
 */
class AllAppsActivity : AppCompatActivity() {

    private var allApps: List<AppListItem> = emptyList()
    private var adapter: AppAdapter? = null
    private var pickerMode: Boolean = false
    private var selectedComponents: Set<String> = emptySet()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_all_apps)
        applyEdgeToEdgeInsets(findViewById(R.id.all_apps_root))

        pickerMode = intent?.getBooleanExtra(EXTRA_PICKER_MODE, false) == true
        selectedComponents =
            intent?.getStringArrayListExtra(EXTRA_SELECTED_COMPONENTS)?.toSet() ?: emptySet()

        val listView = findViewById<ListView>(R.id.list_all_apps)
        adapter = AppAdapter(emptyList()) { item -> onItemTap(item) }
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, position, _ ->
            adapter?.itemAt(position)?.let { onItemTap(it) }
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
                AppIcons.resolveLaunchableApps(this@AllAppsActivity).mapNotNull { choice ->
                    val component = ComponentName.unflattenFromString(choice.component)
                        ?: return@mapNotNull null
                    AppListItem(
                        label = choice.label,
                        component = component,
                        icon = AppIcons.loadUncached(this@AllAppsActivity, component, iconPx),
                    )
                }
            }
            if (!isFinishing && !isDestroyed) showApps(items)
        }
    }

    private fun onItemTap(item: AppListItem) {
        if (pickerMode) {
            setResult(
                RESULT_OK,
                Intent()
                    .putExtra(EXTRA_RESULT_COMPONENT, item.component.flattenToString())
                    .putExtra(EXTRA_RESULT_LABEL, item.label),
            )
            finish()
            return
        }
        val usable = try {
            packageManager.getActivityInfo(item.component, 0).enabled
        } catch (_: Exception) {
            false
        }
        if (!usable) {
            Toast.makeText(this, "앱을 열 수 없습니다", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(WidgetIntents.appIntent(item.component))
            finish()
        } catch (_: Exception) {
            // The app disappeared or refused the launch in the meantime:
            // tell the user and stay on this screen.
            Toast.makeText(this, "앱을 열 수 없습니다", Toast.LENGTH_SHORT).show()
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

    override fun onDestroy() {
        // Release this screen's uncached icon bitmaps.
        allApps.mapNotNull { it.icon }.distinct().forEach { bitmap ->
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        super.onDestroy()
    }

    private inner class AppAdapter(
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
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, 1)
            }
            // Rebind the tap target to the current row (recycled views move between positions).
            row.setOnClickListener { itemAt(position)?.let(onTap) }
            (row.getChildAt(0) as? ImageView)?.apply {
                contentDescription = item.label
                setImageBitmap(item.icon)
            }
            (row.getChildAt(1) as? TextView)?.apply {
                val suffix = if (
                    pickerMode && item.component.flattenToString() in selectedComponents
                ) {
                    " · 선택됨"
                } else {
                    ""
                }
                text = item.label + suffix
            }
            return row
        }
    }

    companion object {
        const val EXTRA_PICKER_MODE = "picker_mode"
        const val EXTRA_SELECTED_COMPONENTS = "selected_components"
        const val EXTRA_RESULT_COMPONENT = "result_component"
        const val EXTRA_RESULT_LABEL = "result_label"

        /** Intent for settings to launch this screen in picker (choose-one) mode. */
        fun pickerIntent(context: Context, selectedComponents: List<String>): Intent =
            Intent(context, AllAppsActivity::class.java).apply {
                putExtra(EXTRA_PICKER_MODE, true)
                putStringArrayListExtra(
                    EXTRA_SELECTED_COMPONENTS,
                    ArrayList(selectedComponents),
                )
            }
    }
}
