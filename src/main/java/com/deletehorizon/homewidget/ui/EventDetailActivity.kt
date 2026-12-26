package com.deletehorizon.homewidget.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import android.view.GestureDetector
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.data.DeviceCalendarReader
import com.deletehorizon.homewidget.pure.Format
import com.deletehorizon.homewidget.pure.MapAction
import com.deletehorizon.homewidget.pure.MapLinks
import com.deletehorizon.homewidget.pure.MapSearchEntry
import com.deletehorizon.homewidget.pure.ScheduleLogic
import com.deletehorizon.homewidget.pure.ScheduleSource
import com.deletehorizon.homewidget.pure.UnifiedScheduleItem
import com.deletehorizon.homewidget.pure.UrlPolicy
import com.deletehorizon.homewidget.pure.todayInKst
import com.deletehorizon.homewidget.widget.WidgetRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import kotlin.math.roundToInt

/**
 * Schedule detail bottom sheet (and, in list mode, the full schedule list).
 *
 * The intent carries only a stable key (itinerary id, or device eventId +
 * start instant) plus the mode; the sheet reads the same cache/filter/
 * sorting the widget used, off the main thread, and never waits for the
 * network. Opened from the widget with an item key, from the overflow line
 * in list mode, and reused via onNewIntent when another row is tapped
 * while it is already open.
 */
class EventDetailActivity : AppCompatActivity() {

    private lateinit var root: View
    private lateinit var sheet: View
    private lateinit var handle: View
    private lateinit var headerRow: View
    private lateinit var positionText: TextView
    private lateinit var detailScroll: ScrollView
    private lateinit var detailContent: LinearLayout
    private lateinit var dateText: TextView
    private lateinit var timeText: TextView
    private lateinit var titleText: TextView
    private lateinit var tripRow: View
    private lateinit var tripText: TextView
    private lateinit var placeRow: View
    private lateinit var placeText: TextView
    private lateinit var addressRow: View
    private lateinit var addressText: TextView
    private lateinit var mapRow: View
    private lateinit var naverMapButton: Button
    private lateinit var googleMapButton: Button
    private lateinit var routeRow: View
    private lateinit var naverRouteButton: Button
    private lateinit var googleRouteButton: Button
    private lateinit var mapSearchRow: View
    private lateinit var mapSearchContainer: LinearLayout
    private lateinit var openExternalButton: Button
    private lateinit var listView: ListView
    private lateinit var listEmptyText: TextView
    private lateinit var notFoundView: View
    private lateinit var navRow: View
    private lateinit var prevButton: Button
    private lateinit var nextButton: Button

    private var items: List<ScheduleLogic.Annotated> = emptyList()
    private var currentIndex: Int = -1
    private var mode: String = MODE_DETAIL
    private var pendingKey: String? = null
    private var loaded: Boolean = false
    private var injected: Boolean = false
    private var baseUrl: String = ""
    private var now: Instant = Instant.now()

    private var naverMapAction: MapAction? = null
    private var googleMapAction: MapAction? = null
    private var naverRouteAction: MapAction? = null
    private var googleRouteAction: MapAction? = null
    private var externalServerUrl: String? = null
    private var externalDeviceEventId: Long? = null

    private var listRows: List<ScheduleListRow> = emptyList()
    private var listAdapter: ScheduleListAdapter? = null

    private var loadJob: Job? = null
    private var loadGeneration: Int = 0

    /** True when the current detail was reached from list mode (back returns to the list). */
    private var detailOpenedFromList: Boolean = false
    private var listScrollIndex: Int = 0
    private var listScrollTop: Int = 0

    /** Key of the item last bound in detail mode; null before the first bind. */
    private var lastBoundKey: String? = null

    /** Detail scroll offset restored after recreation; consumed on first bind. */
    private var detailScrollYToRestore: Int = 0

    private var gestureStartedAtTop: Boolean = false
    private var swipeConsumed: Boolean = false

    private var insetTopPx: Int = 0
    private var insetBottomPx: Int = 0

    private data class ScheduleListRow(val headerLabel: String?, val itemIndex: Int)

    private val gestureDetector by lazy {
        GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onFling(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    velocityX: Float,
                    velocityY: Float,
                ): Boolean {
                    if (e1 == null) return false
                    val dx = e2.x - e1.x
                    val dy = e2.y - e1.y
                    val adx = kotlin.math.abs(dx)
                    val ady = kotlin.math.abs(dy)
                    val minDistance = 40 * resources.displayMetrics.density
                    if (mode == MODE_DETAIL && items.isNotEmpty() && adx > ady && adx >= minDistance) {
                        // Swipe left: next item; swipe right: previous item.
                        // Mark consumed so dispatchTouchEvent sends the
                        // children ACTION_CANCEL instead of the final UP:
                        // a swipe starting on a button must not also click it.
                        swipeConsumed = true
                        if (dx < 0) showIndex(ScheduleLogic.nextIndex(currentIndex, items.size))
                        else showIndex(ScheduleLogic.previousIndex(currentIndex, items.size))
                        return true
                    }
                    if (dy > adx && dy >= minDistance && gestureStartedAtTop) {
                        // Down-swipe dismisses only when the finger went
                        // down already at the top of the content (detail
                        // scroll, list, or the non-scrolling not-found
                        // view), so scrolling back to the top mid-gesture
                        // never closes the sheet.
                        swipeConsumed = true
                        finish()
                        return true
                    }
                    return false
                }
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_event_detail)
        bindViews()
        applyDetailInsets()

        root.setOnClickListener { finish() }
        sheet.setOnClickListener { /* taps inside the sheet belong to the sheet */ }

        findViewById<Button>(R.id.button_close_detail).setOnClickListener { finish() }
        prevButton.setOnClickListener {
            showIndex(ScheduleLogic.previousIndex(currentIndex, items.size))
        }
        nextButton.setOnClickListener {
            showIndex(ScheduleLogic.nextIndex(currentIndex, items.size))
        }
        naverMapButton.setOnClickListener { openMapAction(naverMapAction) }
        googleMapButton.setOnClickListener { openMapAction(googleMapAction) }
        naverRouteButton.setOnClickListener { openMapAction(naverRouteAction) }
        googleRouteButton.setOnClickListener { openMapAction(googleRouteAction) }
        openExternalButton.setOnClickListener { openExternal() }

        listAdapter = ScheduleListAdapter()
        listView.adapter = listAdapter
        listView.divider = null
        listView.setOnItemClickListener { _, _, position, _ ->
            val row = listRows.getOrNull(position) ?: return@setOnItemClickListener
            if (row.headerLabel == null && row.itemIndex >= 0) {
                captureListScroll()
                detailOpenedFromList = true
                mode = MODE_DETAIL
                showIndex(row.itemIndex)
            }
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (mode == MODE_DETAIL && detailOpenedFromList) {
                        mode = MODE_LIST
                        showListMode()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            },
        )

        root.viewTreeObserver.addOnGlobalLayoutListener {
            if (::detailScroll.isInitialized && loaded) updateSheetHeight()
        }

        val restoredMode = savedInstanceState?.getString(KEY_STATE_MODE)
        val restoredKey = savedInstanceState?.getString(KEY_STATE_KEY)
        mode = restoredMode ?: modeFromIntent(intent)
        pendingKey = restoredKey ?: keyFromIntent(intent)
        detailOpenedFromList = savedInstanceState?.getBoolean(KEY_STATE_FROM_LIST, false) ?: false
        listScrollIndex = savedInstanceState?.getInt(KEY_STATE_LIST_INDEX, 0) ?: 0
        listScrollTop = savedInstanceState?.getInt(KEY_STATE_LIST_TOP, 0) ?: 0
        detailScrollYToRestore = savedInstanceState?.getInt(KEY_STATE_DETAIL_SCROLL_Y, 0) ?: 0
        showLoadingState()
        startLoad()
    }

    /**
     * (Re)reads the widget cache off the main thread. Each call supersedes
     * the previous one: the older job is cancelled and its generation is
     * stale, so a slow earlier load can never overwrite a newer intent's
     * result when loads finish out of order.
     */
    private fun startLoad() = startLoadInternal { loadScheduleFromCache() }

    private suspend fun loadScheduleFromCache(): Triple<List<ScheduleLogic.Annotated>, String, Instant> {
        val model = withContext(Dispatchers.IO) {
            WidgetRenderer.buildModel(this@EventDetailActivity)
        }
        val annotated = withContext(Dispatchers.IO) {
            WidgetRenderer.mergedAnnotated(model)
        }
        return Triple(annotated, model.prefs.baseUrl, model.now)
    }

    /**
     * Internal seam so tests can complete loads out of order: each call
     * cancels the previous job and bumps the generation, and completions
     * whose generation is stale are discarded.
     */
    internal fun startLoadInternal(
        loader: suspend () -> Triple<List<ScheduleLogic.Annotated>, String, Instant>,
    ) {
        val generation = ++loadGeneration
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val (annotated, baseUrl, now) = withContext(Dispatchers.IO) { loader() }
            if (generation != loadGeneration) return@launch
            if (!injected && !isFinishing && !isDestroyed) {
                applyLoadedData(annotated, baseUrl, now)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        mode = modeFromIntent(intent)
        pendingKey = keyFromIntent(intent)
        detailOpenedFromList = false
        // A fresh intent starts the list at the top again.
        listScrollIndex = 0
        listScrollTop = 0
        if (loaded) {
            val missingFromOldList = mode == MODE_DETAIL && pendingKey != null &&
                ScheduleLogic.indexOfStableKey(items.map { it.item }, pendingKey) < 0
            if (missingFromOldList) {
                // Not in the loaded list: stay in the loading state and let
                // the reload below judge, instead of flashing not-found
                // for an item the new cache may well contain.
                showLoadingState()
            } else {
                bindFromState()
            }
        }
        // Always re-read the cache for the new intent; out-of-order
        // completions are discarded by generation in startLoad().
        startLoad()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (mode == MODE_LIST) {
            captureListScroll()
        } else if (::detailScroll.isInitialized) {
            detailScrollYToRestore = detailScroll.scrollY
        }
        super.onSaveInstanceState(outState)
        outState.putString(KEY_STATE_MODE, mode)
        outState.putString(KEY_STATE_KEY, pendingKey ?: currentKey())
        outState.putBoolean(KEY_STATE_FROM_LIST, detailOpenedFromList)
        outState.putInt(KEY_STATE_LIST_INDEX, listScrollIndex)
        outState.putInt(KEY_STATE_LIST_TOP, listScrollTop)
        outState.putInt(KEY_STATE_DETAIL_SCROLL_Y, detailScrollYToRestore)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (loaded) bindFromState() else updateSheetHeight()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!::detailScroll.isInitialized) return super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            swipeConsumed = false
            gestureStartedAtTop = isAtTopNow()
        }
        gestureDetector.onTouchEvent(ev)
        if (swipeConsumed && ev.actionMasked == MotionEvent.ACTION_UP) {
            // The fling was claimed as a sheet swipe: deliver ACTION_CANCEL
            // to the children instead of the UP, so no button under the
            // finger also receives its click.
            swipeConsumed = false
            val cancel = MotionEvent.obtain(ev.downTime, ev.eventTime, MotionEvent.ACTION_CANCEL, ev.x, ev.y, 0)
            try {
                super.dispatchTouchEvent(cancel)
            } finally {
                cancel.recycle()
            }
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun isAtTopNow(): Boolean = when {
        mode == MODE_LIST -> !listView.canScrollVertically(-1)
        notFoundView.visibility == View.VISIBLE -> true
        else -> !detailScroll.canScrollVertically(-1)
    }

    private fun captureListScroll() {
        listScrollIndex = listView.firstVisiblePosition.coerceAtLeast(0)
        listScrollTop = listView.getChildAt(0)?.top ?: 0
    }

    /**
     * Edge-to-edge insets for this sheet: system bars and the display
     * cutout pad every side of the root (left/right matter in landscape),
     * and the vertical insets are remembered so the scroll-area budget in
     * [availableScrollHeightPx] subtracts them.
     */
    private fun applyDetailInsets() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val baseLeft = root.paddingLeft
        val baseTop = root.paddingTop
        val baseRight = root.paddingRight
        val baseBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            insetTopPx = maxOf(bars.top, cutout.top)
            insetBottomPx = maxOf(bars.bottom, cutout.bottom)
            view.updatePadding(
                left = baseLeft + maxOf(bars.left, cutout.left),
                top = baseTop + insetTopPx,
                right = baseRight + maxOf(bars.right, cutout.right),
                bottom = baseBottom + insetBottomPx,
            )
            insets
        }
    }

    private fun bindViews() {
        root = findViewById(R.id.event_detail_root)
        sheet = findViewById(R.id.event_sheet)
        handle = findViewById(R.id.event_sheet_handle)
        headerRow = findViewById(R.id.row_detail_header)
        positionText = findViewById<TextView>(R.id.detail_position)
        detailScroll = findViewById(R.id.detail_scroll)
        detailContent = findViewById(R.id.detail_content)
        dateText = findViewById<TextView>(R.id.detail_date)
        timeText = findViewById<TextView>(R.id.detail_time)
        titleText = findViewById<TextView>(R.id.detail_title)
        tripRow = findViewById(R.id.row_detail_trip)
        tripText = findViewById<TextView>(R.id.detail_trip)
        placeRow = findViewById(R.id.row_detail_place)
        placeText = findViewById<TextView>(R.id.detail_place)
        addressRow = findViewById(R.id.row_detail_address)
        addressText = findViewById<TextView>(R.id.detail_address)
        mapRow = findViewById(R.id.row_map_buttons)
        naverMapButton = findViewById(R.id.button_naver_map)
        googleMapButton = findViewById(R.id.button_google_map)
        routeRow = findViewById(R.id.row_route_buttons)
        naverRouteButton = findViewById(R.id.button_naver_route)
        googleRouteButton = findViewById(R.id.button_google_route)
        mapSearchRow = findViewById(R.id.row_map_searches)
        mapSearchContainer = findViewById(R.id.container_map_searches)
        openExternalButton = findViewById(R.id.button_open_external)
        listView = findViewById(R.id.list_schedule)
        listEmptyText = findViewById<TextView>(R.id.text_schedule_list_empty)
        notFoundView = findViewById(R.id.detail_not_found)
        navRow = findViewById(R.id.row_detail_nav)
        prevButton = findViewById(R.id.button_prev_detail)
        nextButton = findViewById(R.id.button_next_detail)
    }

    private fun showLoadingState() {
        detailScroll.visibility = View.GONE
        navRow.visibility = View.GONE
        listView.visibility = View.GONE
        listEmptyText.visibility = View.GONE
        notFoundView.visibility = View.GONE
        positionText.text = ""
    }

    /**
     * Binds already-loaded schedule data (production path after the IO
     * load, and the synchronous injection point used by tests).
     */
    internal fun showLoaded(
        annotated: List<ScheduleLogic.Annotated>,
        baseUrl: String,
        now: Instant = Instant.now(),
    ) {
        injected = true
        applyLoadedData(annotated, baseUrl, now)
    }

    private fun applyLoadedData(
        annotated: List<ScheduleLogic.Annotated>,
        baseUrl: String,
        now: Instant,
    ) {
        loaded = true
        items = annotated
        this.baseUrl = baseUrl
        this.now = now
        bindFromState()
    }

    private fun bindFromState() {
        if (mode == MODE_LIST) {
            showListMode()
            return
        }
        val idx = ScheduleLogic.indexOfStableKey(items.map { it.item }, pendingKey)
        when {
            idx >= 0 -> bindDetailAt(idx)
            pendingKey != null -> showNotFound()
            items.isNotEmpty() -> bindDetailAt(0)
            else -> showNotFound()
        }
    }

    private fun currentKey(): String? =
        items.getOrNull(currentIndex)?.let { ScheduleLogic.stableKey(it.item) }

    private fun showIndex(index: Int) {
        if (index !in items.indices) return
        bindDetailAt(index)
    }

    private fun bindDetailAt(index: Int) {
        val annotated = items[index]
        currentIndex = index
        val itemKey = ScheduleLogic.stableKey(annotated.item)
        // Scroll resets to the top only when the item changes; rebinding
        // the same item (reload, recreation) keeps its scroll position.
        val itemChanged = itemKey != lastBoundKey
        val restoreScrollY = when {
            !itemChanged -> detailScroll.scrollY
            detailScrollYToRestore > 0 -> detailScrollYToRestore
            else -> 0
        }
        detailScrollYToRestore = 0
        lastBoundKey = itemKey
        pendingKey = itemKey
        val item = annotated.item
        val today = todayInKst(now)

        detailScroll.visibility = View.VISIBLE
        navRow.visibility = View.VISIBLE
        listView.visibility = View.GONE
        listEmptyText.visibility = View.GONE
        notFoundView.visibility = View.GONE
        positionText.text = "${index + 1} / ${items.size}"

        dateText.text = Format.dayLabel(ScheduleLogic.effectiveDay(annotated, today), today)
        timeText.text = timeLabelFor(annotated)
        titleText.text = item.title

        val trip = item.tripTitle?.trim().orEmpty()
        tripRow.visibility = if (trip.isNotEmpty()) View.VISIBLE else View.GONE
        if (trip.isNotEmpty()) tripText.text = trip

        // The place text is shown as-is even when it contains a link
        // (e.g. "회의실 https://..."); MapLinks simply offers no map
        // buttons for such places.
        val place = item.place?.trim().orEmpty()
        val showPlace = place.isNotEmpty()
        placeRow.visibility = if (showPlace) View.VISIBLE else View.GONE
        if (showPlace) placeText.text = place

        val address = item.address?.trim().orEmpty()
        val showAddress = address.isNotEmpty() && address != place
        addressRow.visibility = if (showAddress) View.VISIBLE else View.GONE
        if (showAddress) addressText.text = address

        val plan = MapLinks.plan(item)
        // With coordinates or a stored link the plan buttons stay exactly
        // as they are. Without them the plan buttons are the name-search
        // buttons: a present mapSearches list (entries or an explicit
        // []) replaces them, while an absent field (null) keeps them.
        val showPlanMapButtons = MapLinks.shouldShowPlanMapButtons(item)
        val shownNaverMap = if (showPlanMapButtons) plan.naverMap else null
        val shownGoogleMap = if (showPlanMapButtons) plan.googleMap else null
        naverMapAction = shownNaverMap
        googleMapAction = shownGoogleMap
        naverRouteAction = plan.naverRoute
        googleRouteAction = plan.googleRoute
        bindMapButton(naverMapButton, shownNaverMap)
        bindMapButton(googleMapButton, shownGoogleMap)
        bindMapButton(naverRouteButton, plan.naverRoute)
        bindMapButton(googleRouteButton, plan.googleRoute)
        mapRow.visibility =
            if (shownNaverMap != null || shownGoogleMap != null) View.VISIBLE else View.GONE
        routeRow.visibility =
            if (plan.naverRoute != null || plan.googleRoute != null) View.VISIBLE else View.GONE
        bindMapSearches(item)

        externalServerUrl = null
        externalDeviceEventId = null
        when (item.source) {
            ScheduleSource.ITINERARY -> {
                val url = item.url
                if (!url.isNullOrBlank() && UrlPolicy.isAllowedServerUrl(url, baseUrl)) {
                    externalServerUrl = url
                    openExternalButton.text = "여행 일정 열기"
                    openExternalButton.contentDescription = "여행 일정 열기"
                    openExternalButton.visibility = View.VISIBLE
                } else {
                    openExternalButton.visibility = View.GONE
                }
            }
            ScheduleSource.DEVICE -> {
                val eventId = item.deviceEventId
                if (eventId != null) {
                    externalDeviceEventId = eventId
                    openExternalButton.text = "캘린더에서 열기"
                    openExternalButton.contentDescription = "캘린더에서 열기"
                    openExternalButton.visibility = View.VISIBLE
                } else {
                    openExternalButton.visibility = View.GONE
                }
            }
        }

        prevButton.isEnabled = index > 0
        nextButton.isEnabled = index < items.lastIndex
        // Keep the restore offset pending: updateSheetHeight() applies it
        // once the laid-out scroll range allows it (scrollTo before the
        // first layout would clamp against the child's initial height).
        if (restoreScrollY > 0) detailScrollYToRestore = restoreScrollY
        if (itemChanged && restoreScrollY == 0) detailScroll.scrollTo(0, 0)
        updateSheetHeight()
    }

    private fun timeLabelFor(annotated: ScheduleLogic.Annotated): String {
        val item = annotated.item
        val base = Format.scheduleTimeLabel(item)
        val endDate = item.endDateInclusive
        if (item.allDay && endDate != null && endDate.isAfter(item.date)) {
            val today = todayInKst(now)
            return "$base · ${item.date}부터 ${Format.dayLabel(endDate, today)}까지"
        }
        val end = item.endInstant
        val start = item.startInstant
        if (!item.allDay && start != null && end != null &&
            end.atZone(com.deletehorizon.homewidget.pure.KST).toLocalDate() ==
            start.atZone(com.deletehorizon.homewidget.pure.KST).toLocalDate()
        ) {
            return "$base - ${Format.clockLabel(end)}"
        }
        return base
    }

    private fun bindMapButton(button: Button, action: MapAction?) {
        if (action == null) {
            button.visibility = View.GONE
            button.text = ""
            button.contentDescription = null
        } else {
            button.visibility = View.VISIBLE
            button.text = action.label
            button.contentDescription = action.label
        }
    }

    /**
     * Rebuilds the «지도 검색어» section for [item] from scratch, so
     * paging to another item never leaves the previous item's rows
     * behind. Entries sharing a keyword share one row (see
     * [MapSearchRowLayout]): at normal widths the keyword text (at most
     * two lines, ellipsized) takes the remaining width and the per-kind
     * buttons sit beside it at the right edge, but when they do not fit
     * (narrow sheet, large font, three or more buttons, long labels)
     * the buttons wrap below the keyword instead of being squeezed out
     * or clipped. The section lives inside the detail scroll view, so
     * ten entries simply scroll with the rest of the sheet.
     */
    private fun bindMapSearches(item: UnifiedScheduleItem) {
        mapSearchContainer.removeAllViews()
        val searches = item.mapSearches
        if (searches.isNullOrEmpty()) {
            mapSearchRow.visibility = View.GONE
            return
        }
        fun dp(value: Float): Int = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            resources.displayMetrics,
        ).roundToInt()
        val primary = ContextCompat.getColor(this, R.color.event_text_primary)
        val groups = MapLinks.groupMapSearchesByKeyword(searches)
        for ((groupIndex, group) in groups.withIndex()) {
            val (keyword, entries) = group
            val row = MapSearchRowLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    if (groupIndex > 0) topMargin = dp(8f)
                }
            }
            val keywordView = TextView(this).apply {
                text = keyword
                textSize = 16f
                setTextColor(primary)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48f)
                layoutParams = ViewGroup.MarginLayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }
            row.addView(keywordView)
            for (entry in entries) {
                val button = AppCompatButton(this).apply {
                    text = MapLinks.mapSearchButtonLabel(entry.label)
                    contentDescription = MapLinks.mapSearchContentDescription(entry)
                    background = ContextCompat.getDrawable(
                        this@EventDetailActivity,
                        R.drawable.event_button_soft,
                    )
                    setTextColor(
                        ContextCompat.getColor(
                            this@EventDetailActivity,
                            R.color.event_button_soft_text_color,
                        ),
                    )
                    textSize = 15f
                    isAllCaps = false
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    minHeight = dp(48f)
                    minimumHeight = dp(48f)
                    minWidth = dp(48f)
                    setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
                    layoutParams = ViewGroup.MarginLayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                }
                button.setOnClickListener { openMapSearch(entry) }
                row.addView(button)
            }
            mapSearchContainer.addView(row)
        }
        mapSearchRow.visibility = View.VISIBLE
    }

    private fun mapSearchViewIntent(url: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /**
     * Opens a server search entry without building any URL, mirroring
     * [openMapAction]: each allowed candidate (appHref, then href — see
     * [MapLinks.mapSearchOpenTargets]) is started in order and a start
     * that fails (no app can handle it) falls through to the next
     * candidate. No resolveActivity pre-check: match results depend on
     * package visibility, while starting an implicit VIEW intent does
     * not. When nothing can be opened, the usual unavailable notice
     * shows. [starter] is a test seam for simulating a failed start.
     */
    internal fun openMapSearch(
        entry: MapSearchEntry,
        starter: (Intent) -> Unit = { startActivity(it) },
    ) {
        for (url in MapLinks.mapSearchOpenTargets(entry)) {
            try {
                starter(mapSearchViewIntent(url))
                return
            } catch (_: Exception) {
                // This candidate could not be started: try the next.
            }
        }
        Toast.makeText(this, "지도 앱을 열 수 없습니다", Toast.LENGTH_SHORT).show()
    }

    private fun showNotFound() {
        currentIndex = -1
        positionText.text = ""
        detailScroll.visibility = View.GONE
        navRow.visibility = View.GONE
        listView.visibility = View.GONE
        listEmptyText.visibility = View.GONE
        notFoundView.visibility = View.VISIBLE
    }

    private fun showListMode() {
        mode = MODE_LIST
        positionText.text = "전체 일정"
        detailScroll.visibility = View.GONE
        navRow.visibility = View.GONE
        notFoundView.visibility = View.GONE

        val today = todayInKst(now)
        val rows = mutableListOf<ScheduleListRow>()
        var lastDay: java.time.LocalDate? = null
        for ((itemIndex, annotated) in items.withIndex()) {
            val day = ScheduleLogic.effectiveDay(annotated, today)
            if (day != lastDay) {
                rows += ScheduleListRow(Format.dayLabel(day, today), -1)
                lastDay = day
            }
            rows += ScheduleListRow(null, itemIndex)
        }
        listRows = rows
        listAdapter?.replaceRows(rows)
        if (items.isEmpty()) {
            listView.visibility = View.GONE
            listEmptyText.visibility = View.VISIBLE
        } else {
            listView.visibility = View.VISIBLE
            listEmptyText.visibility = View.GONE
        }
        updateSheetHeight()
        if (items.isNotEmpty() && (listScrollIndex > 0 || listScrollTop != 0)) {
            listView.setSelectionFromTop(listScrollIndex, listScrollTop)
        }
    }

    /** Caps the scroll/list area so the fixed header and nav stay on screen at any size/font scale. */
    internal fun updateSheetHeight() {
        if (!::detailScroll.isInitialized) return
        val available = availableScrollHeightPx()
        if (mode == MODE_LIST) {
            // The list sheet covers about 85% of the usable window height,
            // leaving a visible scrim strip above it like the detail sheet.
            val basis = effectiveWindowHeightPx()
            val target = (available - (basis * 0.15f).toInt())
                .coerceAtLeast((120 * resources.displayMetrics.density).toInt())
                .coerceAtMost(available)
            if (listView.layoutParams?.height != target) {
                listView.layoutParams = listView.layoutParams?.apply { height = target }
                    ?: ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, target)
            }
            return
        }
        if (detailScroll.visibility != View.VISIBLE) return
        val widthPx = if (detailScroll.width > 0) {
            detailScroll.width
        } else {
            resources.displayMetrics.widthPixels
        }.coerceAtLeast(1)
        detailContent.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val target = detailContent.measuredHeight.coerceAtMost(available)
        val lp = detailScroll.layoutParams
            ?: ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        if (lp.height != target) {
            lp.height = target
            detailScroll.layoutParams = lp
        }
        // Apply a pending scroll restoration once the laid-out range
        // allows it; the global-layout listener re-calls this until then.
        if (detailScrollYToRestore > 0) {
            val y = detailScrollYToRestore
            detailScroll.scrollTo(0, y)
            if (detailScroll.scrollY == y) detailScrollYToRestore = 0
        }
    }

    /** Window height minus the vertical system-bar/cutout insets. */
    private fun effectiveWindowHeightPx(): Int {
        val raw = if (root.height > 0) root.height else resources.displayMetrics.heightPixels
        return (raw - insetTopPx - insetBottomPx).coerceAtLeast(0)
    }

    private fun availableScrollHeightPx(): Int {
        val density = resources.displayMetrics.density.coerceAtLeast(0.1f)
        fun dp(value: Float): Int = (value * density).toInt()
        val basis = effectiveWindowHeightPx()
        val handlePart = handle.measuredHeight.takeIf { it > 0 } ?: dp(16f)
        val headerPart = headerRow.measuredHeight.takeIf { it > 0 } ?: dp(48f)
        val navPart = if (mode == MODE_LIST) 0 else {
            (navRow.measuredHeight.takeIf { it > 0 } ?: dp(48f)) + dp(12f)
        }
        val chrome = sheet.paddingTop + sheet.paddingBottom + handlePart + headerPart + navPart + dp(8f)
        return (basis - chrome).coerceAtLeast(dp(120f))
    }

    private fun openMapAction(action: MapAction?) {
        if (action == null) return
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(action.url)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            val fallback = action.fallbackUrl
            if (!fallback.isNullOrBlank()) {
                try {
                    startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(fallback)).apply {
                            addCategory(Intent.CATEGORY_BROWSABLE)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        },
                    )
                    return
                } catch (_: Exception) {
                    // Fall through to the toast below.
                }
            }
            Toast.makeText(this, "지도 앱을 열 수 없습니다", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, "지도 앱을 열 수 없습니다", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openExternal() {
        val serverUrl = externalServerUrl
        val deviceId = externalDeviceEventId
        val intent = when {
            serverUrl != null -> Intent(Intent.ACTION_VIEW, Uri.parse(serverUrl)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            deviceId != null -> Intent(Intent.ACTION_VIEW, DeviceCalendarReader.eventUri(deviceId)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            else -> return
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            val message = if (serverUrl != null) "여행 일정을 열 수 없습니다" else "캘린더 앱을 열 수 없습니다"
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    private inner class ScheduleListAdapter : BaseAdapter() {
        private var rows: List<ScheduleListRow> = emptyList()

        fun replaceRows(newRows: List<ScheduleListRow>) {
            rows = newRows
            notifyDataSetChanged()
        }

        override fun getCount(): Int = rows.size

        override fun getItem(position: Int): ScheduleListRow? = rows.getOrNull(position)

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getItemViewType(position: Int): Int =
            if (rows.getOrNull(position)?.headerLabel != null) VIEW_TYPE_HEADER else VIEW_TYPE_ITEM

        override fun getViewTypeCount(): Int = 2

        override fun isEnabled(position: Int): Boolean =
            rows.getOrNull(position)?.headerLabel == null

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = rows[position]
            // Rows carry no horizontal padding of their own: the sheet's
            // 20dp padding is the single inset, aligned with the title.
            val density = parent.resources.displayMetrics.density
            val padV = (12 * density).toInt()
            val primary = resources.getColor(R.color.event_text_primary, theme)
            val secondary = resources.getColor(R.color.event_text_secondary, theme)
            return if (row.headerLabel != null) {
                val header = (convertView as? TextView) ?: TextView(parent.context).apply {
                    textSize = 15f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                }
                header.apply {
                    text = row.headerLabel
                    setTextColor(secondary)
                    setPadding(0, padV, 0, padV)
                    isEnabled = false
                    isClickable = false
                    isFocusable = false
                }
            } else {
                val annotated = items.getOrNull(row.itemIndex)
                val itemRow = (convertView as? LinearLayout) ?: LinearLayout(parent.context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                    val timeView = TextView(context).apply {
                        textSize = 14f
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        layoutParams = LinearLayout.LayoutParams(
                            (64 * density).toInt(),
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                    }
                    val titleView = TextView(context).apply {
                        textSize = 16f
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(
                            0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1f,
                        ).apply { marginStart = (8 * density).toInt() }
                    }
                    addView(timeView)
                    addView(titleView)
                }
                itemRow.apply {
                    setPadding(0, padV, 0, padV)
                    minimumHeight = (48 * density).toInt()
                    isEnabled = true
                    val timeView = getChildAt(0) as TextView
                    val titleView = getChildAt(1) as TextView
                    timeView.text = annotated?.let { Format.scheduleTimeLabel(it.item) }.orEmpty()
                    timeView.setTextColor(if (annotated?.finished == true) secondary else primary)
                    titleView.text = annotated?.let { Format.scheduleTitleText(it, now) }.orEmpty()
                    titleView.setTextColor(if (annotated?.finished == true) secondary else primary)
                    titleView.setTypeface(
                        titleView.typeface,
                        if (annotated?.next == true) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL,
                    )
                }
            }
        }

    }

    /**
     * One map-search keyword row: child 0 is the keyword text, the rest
     * are its per-kind buttons. When keyword and buttons fit on one
     * line they share it exactly as a weighted horizontal layout would
     * (keyword stretched to the remaining width, buttons at the right
     * edge). When they do not fit, the keyword takes the full width on
     * top (still at most two ellipsized lines) and the buttons flow
     * onto lines below it, so neither the keyword nor any button is
     * ever squeezed to nothing or clipped outside the row. Decisions
     * are made here at measure time, so font scale and sheet resizing
     * re-flow the row on the next layout pass.
     */
    private class MapSearchRowLayout(context: Context) : ViewGroup(context) {

        private var stacked: Boolean = false
        private var buttonLines: List<List<View>> = emptyList()
        private var gapPx: Int = 0

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val widthMode = MeasureSpec.getMode(widthSpec)
            val specWidth = MeasureSpec.getSize(widthSpec)
            gapPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                8f,
                resources.displayMetrics,
            ).roundToInt()
            val padH = paddingLeft + paddingRight
            val available = if (widthMode == MeasureSpec.UNSPECIFIED) {
                Int.MAX_VALUE / 4
            } else {
                (specWidth - padH).coerceAtLeast(0)
            }
            val keyword = getChildAt(0)
            if (keyword == null) {
                setMeasuredDimension(specWidth, paddingTop + paddingBottom)
                return
            }
            val buttons = (1 until childCount)
                .map { getChildAt(it) }
                .filter { it.visibility != View.GONE }
            val heightSpecUnspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            fun atMostOf(value: Int): Int =
                MeasureSpec.makeMeasureSpec(value.coerceAtLeast(0), MeasureSpec.AT_MOST)

            measureChild(keyword, atMostOf(available), heightSpecUnspecified)
            val keywordNatural = keyword.measuredWidth
            for (button in buttons) {
                measureChild(button, atMostOf(available), heightSpecUnspecified)
            }
            val buttonsWidth = buttons.sumOf { it.measuredWidth } +
                gapPx * (buttons.size - 1).coerceAtLeast(0)
            val keywordButtonGap = if (buttons.isEmpty()) 0 else gapPx
            stacked = buttons.isNotEmpty() &&
                keywordNatural + keywordButtonGap + buttonsWidth > available

            val contentHeight: Int
            if (!stacked) {
                val keywordWidth = if (widthMode == MeasureSpec.UNSPECIFIED) {
                    keywordNatural
                } else {
                    (available - keywordButtonGap - buttonsWidth).coerceAtLeast(0)
                }
                keyword.measure(
                    MeasureSpec.makeMeasureSpec(keywordWidth, MeasureSpec.EXACTLY),
                    heightSpecUnspecified,
                )
                buttonLines = listOf(buttons)
                val lineHeight = maxOf(
                    keyword.measuredHeight,
                    buttons.maxOfOrNull { it.measuredHeight } ?: 0,
                )
                contentHeight = lineHeight
            } else {
                keyword.measure(
                    MeasureSpec.makeMeasureSpec(available, MeasureSpec.EXACTLY),
                    heightSpecUnspecified,
                )
                val lines = mutableListOf<MutableList<View>>()
                var current = mutableListOf<View>()
                var used = 0
                for (button in buttons) {
                    val needed = button.measuredWidth + if (current.isEmpty()) 0 else gapPx
                    if (current.isNotEmpty() && used + needed > available) {
                        lines += current
                        current = mutableListOf()
                        used = 0
                    }
                    current += button
                    used += button.measuredWidth + if (current.size > 1) gapPx else 0
                }
                if (current.isNotEmpty()) lines += current
                buttonLines = lines
                contentHeight = keyword.measuredHeight + gapPx + lines.sumOf { line ->
                    line.maxOfOrNull { it.measuredHeight } ?: 0
                } + gapPx * (lines.size - 1).coerceAtLeast(0)
            }
            val desiredWidth = if (widthMode == MeasureSpec.UNSPECIFIED) {
                padH + keyword.measuredWidth + keywordButtonGap + buttonsWidth
            } else {
                specWidth
            }
            setMeasuredDimension(
                resolveSize(desiredWidth, widthSpec),
                resolveSize(paddingTop + paddingBottom + contentHeight, heightSpec),
            )
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val keyword = getChildAt(0) ?: return
            if (!stacked) {
                val buttons = buttonLines.firstOrNull().orEmpty()
                val lineHeight = maxOf(
                    keyword.measuredHeight,
                    buttons.maxOfOrNull { it.measuredHeight } ?: 0,
                )
                var x = paddingLeft
                val keywordTop = paddingTop + (lineHeight - keyword.measuredHeight) / 2
                keyword.layout(x, keywordTop, x + keyword.measuredWidth, keywordTop + keyword.measuredHeight)
                x += keyword.measuredWidth + gapPx
                for (button in buttons) {
                    val top = paddingTop + (lineHeight - button.measuredHeight) / 2
                    button.layout(x, top, x + button.measuredWidth, top + button.measuredHeight)
                    x += button.measuredWidth + gapPx
                }
            } else {
                keyword.layout(
                    paddingLeft,
                    paddingTop,
                    paddingLeft + keyword.measuredWidth,
                    paddingTop + keyword.measuredHeight,
                )
                var y = paddingTop + keyword.measuredHeight + gapPx
                for (line in buttonLines) {
                    val lineHeight = line.maxOfOrNull { it.measuredHeight } ?: 0
                    var x = paddingLeft
                    for (button in line) {
                        val top = y + (lineHeight - button.measuredHeight) / 2
                        button.layout(x, top, x + button.measuredWidth, top + button.measuredHeight)
                        x += button.measuredWidth + gapPx
                    }
                    y += lineHeight + gapPx
                }
            }
        }

        override fun generateDefaultLayoutParams(): LayoutParams =
            MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

        override fun generateLayoutParams(attrs: android.util.AttributeSet): LayoutParams =
            MarginLayoutParams(context, attrs)

        override fun generateLayoutParams(p: LayoutParams): LayoutParams =
            MarginLayoutParams(p)

        override fun checkLayoutParams(p: LayoutParams): Boolean =
            p is MarginLayoutParams
    }

    companion object {
        const val MODE_DETAIL = "detail"
        const val MODE_LIST = "list"

        const val EXTRA_MODE = "mode"
        const val EXTRA_SOURCE = "source"
        const val EXTRA_ITINERARY_ID = "itinerary_id"
        const val EXTRA_DEVICE_EVENT_ID = "device_event_id"
        const val EXTRA_START_EPOCH_MILLI = "start_epoch_milli"

        private const val KEY_STATE_MODE = "state_mode"
        private const val KEY_STATE_KEY = "state_key"
        private const val KEY_STATE_FROM_LIST = "state_from_list"
        private const val KEY_STATE_LIST_INDEX = "state_list_index"
        private const val KEY_STATE_LIST_TOP = "state_list_top"
        private const val KEY_STATE_DETAIL_SCROLL_Y = "state_detail_scroll_y"

        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_ITEM = 1

        private fun modeFromIntent(intent: Intent?): String =
            if (intent?.getStringExtra(EXTRA_MODE) == MODE_LIST) MODE_LIST else MODE_DETAIL

        private fun keyFromIntent(intent: Intent?): String? {
            if (intent == null) return null
            val source = intent.getStringExtra(EXTRA_SOURCE)
            if (source == ScheduleSource.ITINERARY.name) {
                val id = intent.getStringExtra(EXTRA_ITINERARY_ID).orEmpty()
                if (id.isNotBlank()) return "itinerary:$id"
            }
            if (source == ScheduleSource.DEVICE.name) {
                val eventId = intent.getLongExtra(EXTRA_DEVICE_EVENT_ID, -1L)
                val start = intent.getLongExtra(EXTRA_START_EPOCH_MILLI, -1L)
                if (eventId >= 0 && start >= 0) return "device:$eventId@$start"
            }
            return intent.data?.lastPathSegment?.takeIf { it.isNotBlank() }
        }
    }
}
