package com.deletehorizon.homewidget.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.data.AppIcons
import com.deletehorizon.homewidget.data.SettingsStore
import com.deletehorizon.homewidget.pure.AppChoice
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

/** One adapter row: a non-tappable section title or an app. */
internal sealed interface AppListRow {
    data class Header(val title: String) : AppListRow
    data class App(val item: AppListItem, val favorite: Boolean) : AppListRow
}

/**
 * Full app list: search box on top, apps below.
 *
 * Apps registered as widget shortcuts (settings order) come first under a
 * "즐겨찾기" heading with a star mark, the remaining apps follow in label
 * order under "전체 앱". With no registered apps there are no headings and
 * the list is plain label order, as before. Search results keep the same
 * grouping, hiding the heading of any section with no matches.
 *
 * Two modes: launched from the widget's "전체 앱" button it launches the
 * tapped app (reading the saved shortcuts fresh each time the screen is
 * opened); launched from settings in picker mode it instead returns the
 * tapped app as its activity result without launching anything, ordering
 * by the not-yet-saved selection passed in the intent. The activity is
 * excluded from recents, is not exported (only the widget PendingIntent
 * and in-app callers reach it), and its icon bitmaps are loaded off the
 * main thread through the uncached loader and recycled when the screen
 * closes.
 */
class AllAppsActivity : AppCompatActivity() {

    private var allApps: List<AppListItem> = emptyList()
    private var adapter: AppAdapter? = null
    private var pickerMode: Boolean = false

    /** Saved shortcut components in settings order (or the picker's pending selection). */
    private var favoriteComponents: List<String> = emptyList()

    /** [favoriteComponents] as a set, for the picker's " · 선택됨" suffix. */
    private var selectedComponents: Set<String> = emptySet()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_all_apps)
        applyEdgeToEdgeInsets(findViewById(R.id.all_apps_root))

        pickerMode = intent?.getBooleanExtra(EXTRA_PICKER_MODE, false) == true
        favoriteComponents = loadFavoriteComponents()
        selectedComponents = favoriteComponents.toSet()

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

    override fun onResume() {
        super.onResume()
        // Re-read the favorites every time this screen comes to the front:
        // in normal mode that is the saved settings (never cached across
        // openings), in picker mode the pending selection from the intent,
        // whose order must survive untouched.
        val refreshed = loadFavoriteComponents()
        if (refreshed != favoriteComponents) {
            favoriteComponents = refreshed
            selectedComponents = refreshed.toSet()
            val query = findViewById<EditText>(R.id.input_app_search)
                ?.text?.toString().orEmpty()
            applyFilter(query)
        }
    }

    /**
     * The favorite components to float to the top, in order: the picker's
     * pending (not yet saved) selection in picker mode, otherwise the
     * shortcuts saved in settings, read fresh on every call.
     */
    private fun loadFavoriteComponents(): List<String> =
        if (pickerMode) {
            intent?.getStringArrayListExtra(EXTRA_SELECTED_COMPONENTS) ?: emptyList()
        } else {
            SettingsStore(this).load().appShortcutComponents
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
            AppChoice(it.component.flattenToString(), it.label)
        }
        // Favorites (saved order) first, the rest by label; search keeps
        // that grouping, and a section heading only shows when the full
        // list has favorites and the section itself has matches.
        val filtered = AppShortcutLogic.filterByQuery(choices, query)
        val sections = AppShortcutLogic.sectionedByFavorites(filtered, favoriteComponents)
        val showHeadings =
            AppShortcutLogic.sectionedByFavorites(choices, favoriteComponents).hasFavorites
        val itemByComponent = LinkedHashMap<String, AppListItem>()
        for (item in allApps) {
            val flat = item.component.flattenToString()
            if (flat !in itemByComponent) itemByComponent[flat] = item
        }
        val favorites = sections.favorites.mapNotNull { itemByComponent[it.component] }
        val others = sections.others.mapNotNull { itemByComponent[it.component] }
        adapter?.replaceSections(favorites, others, showHeadings)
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

        private var rows: List<AppListRow> = initial.map { AppListRow.App(it, favorite = false) }

        fun replaceSections(
            favorites: List<AppListItem>,
            others: List<AppListItem>,
            showHeadings: Boolean,
        ) {
            rows = buildList {
                if (showHeadings && favorites.isNotEmpty()) {
                    add(AppListRow.Header(SECTION_FAVORITES))
                }
                favorites.forEach { add(AppListRow.App(it, favorite = true)) }
                if (showHeadings && others.isNotEmpty()) {
                    add(AppListRow.Header(SECTION_ALL_APPS))
                }
                others.forEach { add(AppListRow.App(it, favorite = false)) }
            }
            notifyDataSetChanged()
        }

        fun itemAt(position: Int): AppListItem? =
            (rows.getOrNull(position) as? AppListRow.App)?.item

        override fun getCount(): Int = rows.size

        override fun getItem(position: Int): AppListRow? = rows.getOrNull(position)

        override fun getItemId(position: Int): Long = position.toLong()

        // Three view types keep recycled rows apart: a header is never
        // rebound as an app (or vice versa), and a favorite's star layout
        // is never reused for a plain app row.
        override fun getViewTypeCount(): Int = VIEW_TYPE_COUNT

        override fun getItemViewType(position: Int): Int = when (val row = rows.getOrNull(position)) {
            is AppListRow.Header -> VIEW_TYPE_HEADER
            is AppListRow.App -> if (row.favorite) VIEW_TYPE_FAVORITE else VIEW_TYPE_APP
            null -> VIEW_TYPE_APP
        }

        /** Section headings are labels, not targets: ListView must not select or tap them. */
        override fun isEnabled(position: Int): Boolean = rows.getOrNull(position) is AppListRow.App

        override fun areAllItemsEnabled(): Boolean = rows.none { it is AppListRow.Header }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            when (val row = rows[position]) {
                is AppListRow.Header -> headerView(row.title, convertView, parent)
                is AppListRow.App -> appView(row, convertView, parent)
            }

        private fun headerView(title: String, convertView: View?, parent: ViewGroup): View {
            val density = parent.resources.displayMetrics.density
            val padH = (12 * density).toInt()
            val padTop = (16 * density).toInt()
            val padBottom = (6 * density).toInt()
            val heading = (convertView as? TextView)
                ?.takeIf { convertView.tag == VIEW_TYPE_HEADER }
                ?: TextView(parent.context).apply {
                    tag = VIEW_TYPE_HEADER
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                }
            // Rebind everything on every pass so a recycled heading can
            // never keep a previous row's text, action or focus state.
            heading.apply {
                text = title
                contentDescription = title
                setPadding(padH, padTop, padH, padBottom)
                // setOnClickListener(null) re-enables clickable on Android,
                // so clear the listener first and force it off afterwards.
                setOnClickListener(null)
                isClickable = false
                isFocusable = false
                isAccessibilityHeading = true
            }
            return heading
        }

        private fun appView(
            row: AppListRow.App,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            val item = row.item
            val viewType = if (row.favorite) VIEW_TYPE_FAVORITE else VIEW_TYPE_APP
            val density = parent.resources.displayMetrics.density
            val pad = (12 * density).toInt()
            // Only reuse a convertView built for this very row kind; a
            // mismatched (or untagged) recycled view is discarded whole,
            // so a star-less row can never inherit a star and a heading
            // can never be rebound as an app.
            val layout = (convertView as? LinearLayout)
                ?.takeIf { convertView.tag == viewType }
                ?: LinearLayout(parent.context).apply {
                    tag = viewType
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(pad, pad, pad, pad)
                    addView(ImageView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            (40 * density).toInt(),
                            (40 * density).toInt(),
                        )
                    }, 0)
                    if (row.favorite) {
                        addView(ImageView(context).apply {
                            // Decorative only: the row itself carries the
                            // "즐겨찾기" announcement (see the rebind below),
                            // and the star drawable is loaded once here --
                            // recycled rows keep it without reloading.
                            contentDescription = null
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                            setImageDrawable(
                                ContextCompat.getDrawable(context, R.drawable.ic_star_favorite),
                            )
                            layoutParams = LinearLayout.LayoutParams(
                                (20 * density).toInt(),
                                (20 * density).toInt(),
                            ).apply { marginStart = (8 * density).toInt() }
                        }, 1)
                    }
                    addView(TextView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply {
                            marginStart = ((if (row.favorite) 8 else 12) * density).toInt()
                        }
                        textSize = 16f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }, if (row.favorite) 2 else 1)
                }
            // Rebind the tap target to the current row (recycled views move
            // between positions), and reset every field the previous row
            // may have left behind.
            layout.setOnClickListener { onTap(item) }
            layout.isClickable = true
            layout.isFocusable = false
            layout.isAccessibilityHeading = false
            val selected = pickerMode &&
                item.component.flattenToString() in selectedComponents
            // The whole row carries the one and only accessibility label
            // ("즐겨찾기 · <label> · 선택됨", each part only when it applies),
            // so a screen reader reads each app exactly once. The icon,
            // star and text stay excluded from accessibility on every bind.
            layout.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            layout.contentDescription = buildList {
                if (row.favorite) add(SECTION_FAVORITES)
                add(item.label)
                if (selected) add("선택됨")
            }.joinToString(" · ")
            (layout.getChildAt(0) as? ImageView)?.apply {
                contentDescription = null
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setImageBitmap(item.icon)
            }
            if (row.favorite) {
                (layout.getChildAt(1) as? ImageView)?.apply {
                    // The star drawable itself is set once at creation;
                    // recycled favorite rows only need visibility reset.
                    visibility = View.VISIBLE
                    contentDescription = null
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
            }
            val suffix = if (selected) " · 선택됨" else ""
            (layout.getChildAt(if (row.favorite) 2 else 1) as? TextView)?.apply {
                text = item.label + suffix
                contentDescription = null
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                isAccessibilityHeading = false
            }
            return layout
        }
    }

    companion object {
        const val EXTRA_PICKER_MODE = "picker_mode"
        const val EXTRA_SELECTED_COMPONENTS = "selected_components"
        const val EXTRA_RESULT_COMPONENT = "result_component"
        const val EXTRA_RESULT_LABEL = "result_label"

        internal const val SECTION_FAVORITES = "즐겨찾기"
        internal const val SECTION_ALL_APPS = "전체 앱"

        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_FAVORITE = 1
        private const val VIEW_TYPE_APP = 2
        private const val VIEW_TYPE_COUNT = 3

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
