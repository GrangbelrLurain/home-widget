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
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.lifecycle.lifecycleScope
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.data.AppIcons
import com.deletehorizon.homewidget.data.SettingsStore
import com.deletehorizon.homewidget.pure.AppChoice
import com.deletehorizon.homewidget.pure.AppShortcutLogic
import com.deletehorizon.homewidget.widget.WidgetIntents
import com.deletehorizon.homewidget.widget.WidgetUpdater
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
 * opened, and toggling a favorite -- saved immediately -- on long-press);
 * launched from settings in picker mode it instead multi-selects apps
 * with a checkbox per row (the whole row is the tap target) and returns
 * the whole selection, in order, from the fixed "완료" button. In picker
 * mode the section grouping is frozen at the moment the screen opened:
 * toggling a check never moves a row or changes the scroll position,
 * the pending (not yet saved) selection passed in the intent is the
 * starting point and survives rotation/process recreation untouched by
 * [onResume], and favorites that are no longer in the loaded list keep
 * their slot in the selection (and in the count) until unchecked.
 * The activity is excluded from recents, is not exported (only the
 * widget PendingIntent and in-app callers reach it), and its icon
 * bitmaps are loaded off the main thread through the uncached loader
 * and recycled when the screen closes.
 */
class AllAppsActivity : AppCompatActivity() {

    private var allApps: List<AppListItem> = emptyList()
    private var adapter: AppAdapter? = null
    private var pickerMode: Boolean = false

    /**
     * Section order for the favorites heading. In normal mode this is the
     * saved shortcuts, re-read on resume and after a long-press toggle;
     * in picker mode it is frozen at open (or restore) time so checking
     * or unchecking never moves a row between sections.
     */
    private var favoriteComponents: List<String> = emptyList()

    /**
     * The picker's ordered selection (picker mode only): existing picks
     * keep their original order, newly checked apps append in tap order,
     * and an app toggled off and back on moves to the end. Entries whose
     * app is not in the loaded list stay here until toggled off.
     */
    private var pickerSelection: MutableList<AppChoice> = mutableListOf()

    private lateinit var doneButton: Button

    /** Guards the row checkbox listener while its state is set from code. */
    private var syncingCheckBox: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_all_apps)
        applyEdgeToEdgeInsets(findViewById(R.id.all_apps_root))
        // Resize for the keyboard so the fixed 완료 button (and the list
        // above it) stays visible above the IME instead of behind it.
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        pickerMode = intent?.getBooleanExtra(EXTRA_PICKER_MODE, false) == true

        // Restored state (rotation/process recreation) wins over the
        // intent in picker mode; otherwise start from the intent's
        // pending selection, or the saved shortcuts in normal mode.
        val restoredComponents = savedInstanceState?.getStringArrayList(KEY_PICKER_SELECTION_COMPONENTS)
        val restoredLabels = savedInstanceState?.getStringArrayList(KEY_PICKER_SELECTION_LABELS)
        val restoredFavorites = savedInstanceState?.getStringArrayList(KEY_SECTION_FAVORITES)
        if (pickerMode) {
            val components = restoredComponents
                ?: intent?.getStringArrayListExtra(EXTRA_SELECTED_COMPONENTS) ?: emptyList()
            val labels = restoredLabels
                ?: intent?.getStringArrayListExtra(EXTRA_SELECTED_LABELS) ?: emptyList()
            pickerSelection = buildSelection(components, labels)
            favoriteComponents = (restoredFavorites ?: components).distinct()
        } else {
            favoriteComponents = loadFavoriteComponents()
            pickerSelection = mutableListOf()
        }

        doneButton = findViewById(R.id.button_picker_done)
        doneButton.setOnClickListener { finishPicker() }
        updateDoneButton()

        val listView = findViewById<ListView>(R.id.list_all_apps)
        adapter = AppAdapter(emptyList()) { item, rowView -> onItemTap(item, rowView) }
        listView.adapter = adapter
        listView.setOnItemClickListener { _, view, position, _ ->
            adapter?.itemAt(position)?.let { onItemTap(it, view) }
        }
        // Normal-mode long-press also arrives here when the list itself
        // dispatches it; a consumed row long-press never reaches this.
        listView.setOnItemLongClickListener { _, _, position, _ ->
            if (pickerMode) {
                false
            } else {
                adapter?.itemAt(position)?.let { toggleFavorite(it); true } ?: false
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
        // In picker mode the pending selection (and the frozen sections)
        // must survive untouched, so the re-read below only applies to
        // normal mode, where it refreshes the saved favorites every
        // time this screen comes to the front.
        if (pickerMode) return
        val refreshed = loadFavoriteComponents()
        if (refreshed != favoriteComponents) {
            favoriteComponents = refreshed
            val query = findViewById<EditText>(R.id.input_app_search)
                ?.text?.toString().orEmpty()
            applyFilter(query)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (pickerMode) {
            outState.putStringArrayList(
                KEY_PICKER_SELECTION_COMPONENTS,
                ArrayList(pickerSelection.map { it.component }),
            )
            outState.putStringArrayList(
                KEY_PICKER_SELECTION_LABELS,
                ArrayList(pickerSelection.map { it.label }),
            )
            outState.putStringArrayList(
                KEY_SECTION_FAVORITES,
                ArrayList(favoriteComponents),
            )
        }
    }

    /** Zips components with their (possibly missing) labels, de-duplicated in order. */
    private fun buildSelection(
        components: List<String>,
        labels: List<String>,
    ): MutableList<AppChoice> {
        val seen = mutableSetOf<String>()
        return components.mapNotNull { flat ->
            if (seen.add(flat)) AppChoice(flat, labels.getOrNull(seen.size - 1) ?: "") else null
        }.toMutableList()
    }

    /** Fixed 완료 button: visible in picker mode only, with the live checked count. */
    private fun updateDoneButton() {
        if (!::doneButton.isInitialized) return
        if (pickerMode) {
            doneButton.visibility = View.VISIBLE
            doneButton.text = "완료 (${pickerSelection.size}개)"
        } else {
            doneButton.visibility = View.GONE
        }
    }

    /** Returns the whole ordered selection (including not-loaded favorites) and closes. */
    private fun finishPicker() {
        if (!pickerMode) return
        val labelByComponent = LinkedHashMap<String, String>()
        for (item in allApps) {
            val flat = item.component.flattenToString()
            if (flat !in labelByComponent) labelByComponent[flat] = item.label
        }
        val components = pickerSelection.map { it.component }
        val labels = pickerSelection.map { choice ->
            choice.label.ifBlank { labelByComponent[choice.component] ?: "" }
        }
        val result = Intent()
            .putStringArrayListExtra(EXTRA_RESULT_COMPONENTS, ArrayList(components))
            .putStringArrayListExtra(EXTRA_RESULT_LABELS, ArrayList(labels))
            .putStringArrayListExtra(EXTRA_SELECTED_COMPONENTS, ArrayList(components))
            .putStringArrayListExtra(EXTRA_SELECTED_LABELS, ArrayList(labels))
        if (components.isNotEmpty()) {
            // Kept for callers that still read the old single-pick result.
            result.putExtra(EXTRA_RESULT_COMPONENT, components.first())
            result.putExtra(EXTRA_RESULT_LABEL, labels.first())
        }
        setResult(RESULT_OK, result)
        finish()
    }

    /**
     * The favorite components to float to the top, in order: in normal
     * mode the shortcuts saved in settings, read fresh on every call;
     * in picker mode the frozen section order captured at open time.
     */
    private fun loadFavoriteComponents(): List<String> =
        if (pickerMode) {
            favoriteComponents
        } else {
            SettingsStore(this).load().appShortcutComponents
        }

    private fun onItemTap(item: AppListItem, rowView: View? = null) {
        if (pickerMode) {
            // Toggle the check in place: the screen stays open, the
            // frozen sections/order do not change and the visible row
            // is refreshed directly so the scroll position cannot jump.
            val flat = item.component.flattenToString()
            pickerSelection = AppShortcutLogic.toggle(
                pickerSelection,
                AppChoice(flat, item.label),
            ).toMutableList()
            updateDoneButton()
            if (rowView != null) {
                refreshRowCheck(rowView, item)
            } else {
                adapter?.notifyDataSetChanged()
            }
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

    /**
     * Normal-mode long-press: add/remove the favorite and save it right
     * away (only the shortcut key is written), redraw the sections,
     * toast, and re-render the widget through the existing cache-only
     * update path (no network request).
     */
    private fun toggleFavorite(item: AppListItem) {
        val flat = item.component.flattenToString()
        val store = SettingsStore(this)
        val current = store.load().appShortcutComponents
        val wasFavorite = flat in current
        val updated = AppShortcutLogic.toggle(current, flat)
        store.saveAppShortcutComponents(updated)
        favoriteComponents = updated
        val query = findViewById<EditText>(R.id.input_app_search)
            ?.text?.toString().orEmpty()
        applyFilter(query)
        Toast.makeText(
            this,
            if (wasFavorite) "즐겨찾기에서 뺐어요" else "즐겨찾기에 추가했어요",
            Toast.LENGTH_SHORT,
        ).show()
        try {
            WidgetUpdater.updateAll(this)
        } catch (_: Exception) {
            // No widget to update (or it refused): the save above stands.
        }
    }

    /** Rebinds one visible picker row's checkbox and single accessibility label. */
    private fun refreshRowCheck(rowView: View, item: AppListItem) {
        val flat = item.component.flattenToString()
        val selected = pickerSelection.any { it.component == flat }
        findCheckBox(rowView)?.apply {
            syncingCheckBox = true
            isChecked = selected
            syncingCheckBox = false
        }
        rowView.contentDescription = buildList {
            if (rowView.tag == VIEW_TYPE_FAVORITE) add(SECTION_FAVORITES)
            add(item.label)
            if (selected) add("선택됨")
        }.joinToString(" · ")
    }

    private fun findCheckBox(view: View): CheckBox? {
        if (view is CheckBox) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findCheckBox(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    /** Shows a loaded (or injected, in tests) app list, respecting the search text. */
    internal fun showApps(items: List<AppListItem>) {
        allApps = items
        if (pickerMode && pickerSelection.isNotEmpty()) {
            // Fill in labels for picks whose label was not carried in.
            val labelByComponent = LinkedHashMap<String, String>()
            for (item in items) {
                val flat = item.component.flattenToString()
                if (flat !in labelByComponent) labelByComponent[flat] = item.label
            }
            pickerSelection = pickerSelection.map { choice ->
                labelByComponent[choice.component]?.let { choice.copy(label = it) } ?: choice
            }.toMutableList()
        }
        val query = findViewById<EditText>(R.id.input_app_search).text?.toString().orEmpty()
        applyFilter(query)
    }

    private fun applyFilter(query: String) {
        val choices = allApps.map {
            AppChoice(it.component.flattenToString(), it.label)
        }
        // Favorites (saved/frozen order) first, the rest by label; search
        // keeps that grouping, and a section heading only shows when the
        // full list has favorites and the section itself has matches.
        // In picker mode favoriteComponents is frozen, so toggling a
        // check or changing the query only filters -- rows never move.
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
        private val onTap: (AppListItem, View?) -> Unit,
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
                setOnLongClickListener(null)
                isClickable = false
                isLongClickable = false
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
            val flat = item.component.flattenToString()
            val viewType = if (row.favorite) VIEW_TYPE_FAVORITE else VIEW_TYPE_APP
            val density = parent.resources.displayMetrics.density
            val pad = (12 * density).toInt()
            // Only reuse a convertView built for this very row kind; a
            // mismatched (or untagged) recycled view is discarded whole,
            // so a star-less row can never inherit a star and a heading
            // can never be rebound as an app. Picker rows also carry a
            // checkbox, created here once per row kind.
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
                    if (pickerMode) {
                        addView(CheckBox(context).apply {
                            // The checkbox only shows the state; the row
                            // carries the single accessibility label, so
                            // TalkBack reads the selection exactly once.
                            // It is not itself clickable (the whole row is
                            // the tap target, checkbox included).
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                            isFocusable = false
                            isClickable = false
                            contentDescription = null
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                            ).apply { marginStart = (8 * density).toInt() }
                        })
                    }
                }
            // Locate the children by type so the extra picker checkbox
            // never shifts the icon/star/label lookups.
            var iconView: ImageView? = null
            var starView: ImageView? = null
            var labelView: TextView? = null
            var checkBox: CheckBox? = null
            for (i in 0 until layout.childCount) {
                when (val child = layout.getChildAt(i)) {
                    is CheckBox -> checkBox = child
                    is TextView -> labelView = child
                    is ImageView -> if (iconView == null) iconView = child else starView = child
                }
            }
            // Rebind the tap target to the current row (recycled views move
            // between positions), and reset every field the previous row
            // may have left behind.
            layout.setOnClickListener { onTap(item, layout) }
            layout.isClickable = true
            layout.isFocusable = false
            layout.isAccessibilityHeading = false
            val selected = pickerMode && pickerSelection.any { it.component == flat }
            if (pickerMode) {
                layout.setOnLongClickListener(null)
                layout.isLongClickable = false
                ViewCompat.setAccessibilityDelegate(layout, null)
                checkBox?.apply {
                    visibility = View.VISIBLE
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    isFocusable = false
                    isClickable = false
                    contentDescription = null
                    setOnCheckedChangeListener(null)
                    syncingCheckBox = true
                    isChecked = selected
                    syncingCheckBox = false
                    // A direct toggle of the checkbox itself (e.g. an
                    // accessibility-dispatched click) goes through the
                    // same row toggle; programmatic changes above are
                    // guarded so they cannot toggle twice.
                    setOnCheckedChangeListener(CompoundButton.OnCheckedChangeListener { _, _ ->
                        if (!syncingCheckBox) onTap(item, layout)
                    })
                }
            } else {
                // Long-press toggles the favorite (and returns true, so
                // the app never also opens); TalkBack announces the
                // long-press action by the name of what it will do.
                layout.setOnLongClickListener {
                    toggleFavorite(item)
                    true
                }
                layout.isLongClickable = true
                val longPressLabel = if (row.favorite) "즐겨찾기 해제" else "즐겨찾기 추가"
                ViewCompat.setAccessibilityDelegate(
                    layout,
                    object : AccessibilityDelegateCompat() {
                        override fun onInitializeAccessibilityNodeInfo(
                            host: View,
                            info: AccessibilityNodeInfoCompat,
                        ) {
                            super.onInitializeAccessibilityNodeInfo(host, info)
                            info.removeAction(AccessibilityActionCompat.ACTION_LONG_CLICK)
                            info.addAction(
                                AccessibilityActionCompat(
                                    AccessibilityActionCompat.ACTION_LONG_CLICK.id,
                                    longPressLabel,
                                ),
                            )
                        }
                    },
                )
            }
            // The whole row carries the one and only accessibility label
            // ("즐겨찾기 · <label> · 선택됨", each part only when it applies),
            // so a screen reader reads each app exactly once. The icon,
            // star, text and checkbox stay excluded from accessibility.
            layout.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            layout.contentDescription = buildList {
                if (row.favorite) add(SECTION_FAVORITES)
                add(item.label)
                if (selected) add("선택됨")
            }.joinToString(" · ")
            iconView?.apply {
                contentDescription = null
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setImageBitmap(item.icon)
            }
            if (row.favorite) {
                starView?.apply {
                    // The star drawable itself is set once at creation;
                    // recycled favorite rows only need visibility reset.
                    visibility = View.VISIBLE
                    contentDescription = null
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
            }
            labelView?.apply {
                text = item.label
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
        const val EXTRA_SELECTED_LABELS = "selected_labels"
        const val EXTRA_RESULT_COMPONENT = "result_component"
        const val EXTRA_RESULT_LABEL = "result_label"
        const val EXTRA_RESULT_COMPONENTS = "result_components"
        const val EXTRA_RESULT_LABELS = "result_labels"
        const val EXTRA_RESULT_SELECTED_COMPONENTS = EXTRA_RESULT_COMPONENTS
        const val EXTRA_RESULT_SELECTED_LABELS = EXTRA_RESULT_LABELS

        internal const val SECTION_FAVORITES = "즐겨찾기"
        internal const val SECTION_ALL_APPS = "전체 앱"

        private const val KEY_PICKER_SELECTION_COMPONENTS = "picker_selection_components"
        private const val KEY_PICKER_SELECTION_LABELS = "picker_selection_labels"
        private const val KEY_SECTION_FAVORITES = "section_favorites"

        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_FAVORITE = 1
        private const val VIEW_TYPE_APP = 2
        private const val VIEW_TYPE_COUNT = 3

        /** Intent for settings to launch this screen in picker (multi-select) mode. */
        fun pickerIntent(context: Context, selectedComponents: List<String>): Intent =
            pickerIntent(context, selectedComponents, emptyList())

        /** [pickerIntent] carrying the labels alongside the components. */
        fun pickerIntent(
            context: Context,
            selectedComponents: List<String>,
            selectedLabels: List<String>,
        ): Intent =
            Intent(context, AllAppsActivity::class.java).apply {
                putExtra(EXTRA_PICKER_MODE, true)
                putStringArrayListExtra(
                    EXTRA_SELECTED_COMPONENTS,
                    ArrayList(selectedComponents),
                )
                putStringArrayListExtra(
                    EXTRA_SELECTED_LABELS,
                    ArrayList(selectedLabels),
                )
            }
    }
}
