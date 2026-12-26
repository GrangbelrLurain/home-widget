package com.deletehorizon.homewidget.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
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
import androidx.appcompat.app.AppCompatActivity
import android.view.GestureDetector
import androidx.lifecycle.lifecycleScope
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.data.DeviceCalendarReader
import com.deletehorizon.homewidget.pure.Format
import com.deletehorizon.homewidget.pure.MapAction
import com.deletehorizon.homewidget.pure.MapLinks
import com.deletehorizon.homewidget.pure.ScheduleLogic
import com.deletehorizon.homewidget.pure.ScheduleSource
import com.deletehorizon.homewidget.pure.UrlPolicy
import com.deletehorizon.homewidget.pure.todayInKst
import com.deletehorizon.homewidget.widget.WidgetRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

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
                    if (mode != MODE_DETAIL || items.isEmpty() || e1 == null) {
                        return false
                    }
                    val dx = e2.x - e1.x
                    val dy = e2.y - e1.y
                    val adx = kotlin.math.abs(dx)
                    val ady = kotlin.math.abs(dy)
                    val minDistance = 40 * resources.displayMetrics.density
                    if (adx > ady && adx >= minDistance) {
                        // Swipe left: next item; swipe right: previous item.
                        if (dx < 0) showIndex(ScheduleLogic.nextIndex(currentIndex, items.size))
                        else showIndex(ScheduleLogic.previousIndex(currentIndex, items.size))
                        return true
                    }
                    if (dy > adx && dy >= minDistance) {
                        // Down-swipe dismisses only from the top of the
                        // content, so vertical scrolling never conflicts.
                        if (!detailScroll.canScrollVertically(-1)) finish()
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
        applyEdgeToEdgeInsets(findViewById(R.id.event_detail_root))
        bindViews()

        root.setOnClickListener { finish() }
        sheet.setOnClickListener { /* taps inside the sheet belong to the sheet */ }

        findViewById<Button>(R.id.button_close_detail).setOnClickListener { finish() }
        findViewById<Button>(R.id.button_close_detail_bottom).setOnClickListener { finish() }
        findViewById<Button>(R.id.button_close_not_found).setOnClickListener { finish() }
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
        listView.setOnItemClickListener { _, _, position, _ ->
            val row = listRows.getOrNull(position) ?: return@setOnItemClickListener
            if (row.headerLabel == null && row.itemIndex >= 0) {
                mode = MODE_DETAIL
                showIndex(row.itemIndex)
            }
        }

        root.viewTreeObserver.addOnGlobalLayoutListener {
            if (::detailScroll.isInitialized && loaded) updateSheetHeight()
        }

        val restoredMode = savedInstanceState?.getString(KEY_STATE_MODE)
        val restoredKey = savedInstanceState?.getString(KEY_STATE_KEY)
        mode = restoredMode ?: modeFromIntent(intent)
        pendingKey = restoredKey ?: keyFromIntent(intent)
        showLoadingState()

        lifecycleScope.launch {
            val model = withContext(Dispatchers.IO) {
                WidgetRenderer.buildModel(this@EventDetailActivity)
            }
            val annotated = withContext(Dispatchers.IO) {
                WidgetRenderer.mergedAnnotated(model)
            }
            if (!injected && !isFinishing && !isDestroyed) {
                showLoaded(annotated, model.prefs.baseUrl, model.now)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        mode = modeFromIntent(intent)
        pendingKey = keyFromIntent(intent)
        if (loaded) bindFromState()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_STATE_MODE, mode)
        outState.putString(KEY_STATE_KEY, pendingKey ?: currentKey())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (loaded) bindFromState() else updateSheetHeight()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (::detailScroll.isInitialized) gestureDetector.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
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
        pendingKey = ScheduleLogic.stableKey(annotated.item)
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

        val place = item.place?.trim().orEmpty()
        val showPlace = place.isNotEmpty() && !MapLinks.isUrlLike(place)
        placeRow.visibility = if (showPlace) View.VISIBLE else View.GONE
        if (showPlace) placeText.text = place

        val address = item.address?.trim().orEmpty()
        val showAddress = address.isNotEmpty() && address != place
        addressRow.visibility = if (showAddress) View.VISIBLE else View.GONE
        if (showAddress) addressText.text = address

        val plan = MapLinks.plan(item)
        naverMapAction = plan.naverMap
        googleMapAction = plan.googleMap
        naverRouteAction = plan.naverRoute
        googleRouteAction = plan.googleRoute
        bindMapButton(naverMapButton, plan.naverMap)
        bindMapButton(googleMapButton, plan.googleMap)
        bindMapButton(naverRouteButton, plan.naverRoute)
        bindMapButton(googleRouteButton, plan.googleRoute)
        mapRow.visibility =
            if (plan.naverMap != null || plan.googleMap != null) View.VISIBLE else View.GONE
        routeRow.visibility =
            if (plan.naverRoute != null || plan.googleRoute != null) View.VISIBLE else View.GONE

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
        detailScroll.scrollTo(0, 0)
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
        for (annotated in items) {
            val day = ScheduleLogic.effectiveDay(annotated, today)
            if (day != lastDay) {
                rows += ScheduleListRow(Format.dayLabel(day, today), -1)
                lastDay = day
            }
            val itemIndex = items.indexOfFirst { it === annotated }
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
    }

    /** Caps the scroll/list area so the fixed header and nav stay on screen at any size/font scale. */
    internal fun updateSheetHeight() {
        if (!::detailScroll.isInitialized) return
        val available = availableScrollHeightPx()
        if (mode == MODE_LIST) {
            // The list sheet covers about 85% of the window height, leaving
            // a visible scrim strip above it like the detail sheet.
            val basis = if (root.height > 0) root.height else resources.displayMetrics.heightPixels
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
    }

    private fun availableScrollHeightPx(): Int {
        val density = resources.displayMetrics.density.coerceAtLeast(0.1f)
        fun dp(value: Float): Int = (value * density).toInt()
        val basis = if (root.height > 0) root.height else resources.displayMetrics.heightPixels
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

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = rows[position]
            val density = parent.resources.displayMetrics.density
            val padH = (20 * density).toInt()
            val padV = (12 * density).toInt()
            val primary = resources.getColor(R.color.event_text_primary, theme)
            val secondary = resources.getColor(R.color.event_text_secondary, theme)
            return if (row.headerLabel != null) {
                TextView(parent.context).apply {
                    text = row.headerLabel
                    textSize = 15f
                    setTextColor(secondary)
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setPadding(padH, padV, padH, padV)
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                    isClickable = false
                }
            } else {
                val annotated = items.getOrNull(row.itemIndex)
                LinearLayout(parent.context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(padH, padV, padH, padV)
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                    minimumHeight = (48 * density).toInt()
                    val timeView = TextView(context).apply {
                        text = annotated?.let { Format.scheduleTimeLabel(it.item) }.orEmpty()
                        textSize = 14f
                        setTextColor(if (annotated?.finished == true) secondary else primary)
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        layoutParams = LinearLayout.LayoutParams(
                            (64 * density).toInt(),
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                    }
                    val titleView = TextView(context).apply {
                        text = annotated?.let { Format.scheduleTitleText(it, now) }.orEmpty()
                        textSize = 16f
                        setTextColor(if (annotated?.finished == true) secondary else primary)
                        if (annotated?.next == true) {
                            setTypeface(typeface, android.graphics.Typeface.BOLD)
                        }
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
            }
        }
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
