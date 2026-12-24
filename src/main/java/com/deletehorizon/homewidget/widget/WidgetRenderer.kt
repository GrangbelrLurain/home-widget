package com.deletehorizon.homewidget.widget

import android.content.Context
import android.util.SizeF
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.RemoteViews
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.data.CacheStore
import com.deletehorizon.homewidget.data.SettingsStore
import com.deletehorizon.homewidget.pure.CalendarLoadStatus
import com.deletehorizon.homewidget.pure.Dashboard
import com.deletehorizon.homewidget.pure.DashboardParser
import com.deletehorizon.homewidget.pure.DeviceEventCodec
import com.deletehorizon.homewidget.pure.DeviceEventRaw
import com.deletehorizon.homewidget.pure.FetchStatus
import com.deletehorizon.homewidget.pure.Format
import com.deletehorizon.homewidget.pure.LayoutKind
import com.deletehorizon.homewidget.pure.LayoutModel
import com.deletehorizon.homewidget.pure.LayoutSpec
import com.deletehorizon.homewidget.pure.Placement
import com.deletehorizon.homewidget.pure.ScheduleLogic
import com.deletehorizon.homewidget.pure.ScheduleSource
import com.deletehorizon.homewidget.pure.StateText
import com.deletehorizon.homewidget.pure.TextAlignmentSetting
import com.deletehorizon.homewidget.pure.UrlPolicy
import com.deletehorizon.homewidget.pure.WidgetPrefs
import com.deletehorizon.homewidget.pure.todayInKst
import java.time.Instant

data class RenderModel(
    val prefs: WidgetPrefs,
    val status: FetchStatus,
    val fetchedAt: Instant?,
    val dashboard: Dashboard?,
    val deviceEvents: List<DeviceEventRaw>,
    val now: Instant = Instant.now(),
    /** True when the last device-calendar read failed (snapshot kept, but not trustworthy as empty). */
    val calendarFailed: Boolean = false,
    /** True when READ_CALENDAR is not granted. */
    val calendarNoPermission: Boolean = false,
) {
    val hasCache: Boolean get() = dashboard != null
}

object WidgetRenderer {

    fun buildModel(context: Context, now: Instant = Instant.now()): RenderModel {
        val prefs = SettingsStore(context).load()
        val cache = CacheStore(context)
        val dashboard = cache.dashboardJson?.let { DashboardParser.parse(it) }
        return RenderModel(
            prefs = prefs,
            status = cache.fetchStatus,
            fetchedAt = cache.dashboardFetchedAt,
            dashboard = dashboard,
            deviceEvents = DeviceEventCodec.decode(cache.deviceEventsJson),
            now = now,
            calendarFailed = cache.calendarLoadStatus == CalendarLoadStatus.FAILURE,
            calendarNoPermission = cache.calendarLoadStatus == CalendarLoadStatus.NO_PERMISSION,
        )
    }

    fun mergedAnnotated(model: RenderModel) = ScheduleLogic.annotate(
        ScheduleLogic.merge(
            // Unconfigured/unauthorized: phone calendar events still show,
            // cached server itinerary does not.
            if (model.status == FetchStatus.NOT_CONFIGURED ||
                model.status == FetchStatus.UNAUTHORIZED
            ) {
                emptyList()
            } else {
                model.dashboard?.itinerary.orEmpty()
            },
            model.deviceEvents,
            today = todayInKst(model.now),
        ),
        model.now,
    )

    fun layoutRes(kind: LayoutKind): Int = when (kind) {
        LayoutKind.COMPACT -> R.layout.widget_compact
        LayoutKind.COVER -> R.layout.widget_cover
        LayoutKind.TALL -> R.layout.widget_tall
        LayoutKind.UNFOLDED -> R.layout.widget_unfolded
    }

    /**
     * Responsive views. Keys are MINIMUM sizes: the launcher picks the largest
     * entry that fits inside the real widget, so entries are low thresholds
     * with row counts derived from each key's height.
     */
    fun responsiveRemoteViews(context: Context, model: RenderModel, widgetId: Int): RemoteViews {
        val map = HashMap<SizeF, RemoteViews>()
        for (entry in LayoutModel.entries) {
            val spec = LayoutModel.specForSize(entry.widthDp, entry.heightDp)
            map[SizeF(entry.widthDp.toFloat(), entry.heightDp.toFloat())] =
                buildRemoteViews(context, spec, model, widgetId)
        }
        return RemoteViews(map)
    }

    fun buildRemoteViews(
        context: Context,
        kind: LayoutKind,
        model: RenderModel,
        widgetId: Int,
    ): RemoteViews = buildRemoteViews(context, LayoutModel.specFor(kind), model, widgetId)

    fun buildRemoteViews(
        context: Context,
        baseSpec: LayoutSpec,
        model: RenderModel,
        widgetId: Int,
    ): RemoteViews {
        val kind = baseSpec.kind
        val fontScale = context.resources.displayMetrics.scaledDensity /
            context.resources.displayMetrics.density.coerceAtLeast(0.1f)
        val spec = LayoutModel.adjustForFontScale(baseSpec, fontScale)
        val prefs = model.prefs
        val unconfigured = model.status == FetchStatus.NOT_CONFIGURED
        val scale = LayoutModel.textScale(prefs.textSize)
        val today = todayInKst(model.now)
        val rv = RemoteViews(context.packageName, layoutRes(kind))
        // Stacked-duplicate text shadow: every real TextView has a dark
        // duplicate offset behind it (excluded from accessibility in layouts).
        fun shadowId(mainId: Int): Int {
            val name = runCatching { context.resources.getResourceEntryName(mainId) }
                .getOrNull() ?: return 0
            return context.resources.getIdentifier(name + "_shadow", "id", context.packageName)
        }
        fun applyGravity(id: Int, g: Int) {
            rv.setInt(id, "setGravity", g)
            val sh = shadowId(id)
            if (sh != 0) rv.setInt(sh, "setGravity", g)
        }
        fun setText(id: Int, text: String) {
            rv.setTextViewText(id, text)
            val sh = shadowId(id)
            if (sh != 0) rv.setTextViewText(sh, text)
        }
        fun setSize(id: Int, sp: Float) {
            rv.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, sp)
            val sh = shadowId(id)
            if (sh != 0) rv.setTextViewTextSize(sh, TypedValue.COMPLEX_UNIT_SP, sp)
        }
        fun setVis(id: Int, vis: Int) {
            rv.setViewVisibility(id, vis)
            val sh = shadowId(id)
            if (sh != 0) rv.setViewVisibility(sh, vis)
        }
        val density = context.resources.displayMetrics.density
        // The outer margin is about 20dp where the entry height allows it.
        val marginCap = when {
            spec.heightDp <= 0.0 -> prefs.marginDp
            spec.heightDp <= 150.0 -> 4
            spec.heightDp <= 200.0 -> 8
            spec.heightDp <= 300.0 -> 12
            spec.heightDp <= 450.0 -> 16
            else -> prefs.marginDp
        }
        val marginPx = (minOf(prefs.marginDp, marginCap) * density).toInt()
        rv.setViewPadding(R.id.widget_root, marginPx, marginPx, marginPx, marginPx)

        // Placement spacers (single-column layouts: exactly one is visible).
        // IDs that do not exist in a given layout are ignored by RemoteViews.
        rv.setViewVisibility(R.id.spacer_top, if (prefs.placement == Placement.BOTTOM) View.VISIBLE else View.GONE)
        rv.setViewVisibility(R.id.spacer_mid, if (prefs.placement == Placement.CENTER_EMPTY) View.VISIBLE else View.GONE)
        rv.setViewVisibility(R.id.spacer_bottom, if (prefs.placement == Placement.TOP) View.VISIBLE else View.GONE)

        // Unfolded two-column spacers: left column carries date/weather at the
        // top and agents at the bottom; right column carries the schedule.
        if (kind == LayoutKind.UNFOLDED) {
            val leftBlockAtBottom = prefs.placement == Placement.BOTTOM
            val agentsAtBottom = prefs.placement != Placement.TOP
            val scheduleAtBottom = prefs.placement == Placement.BOTTOM
            rv.setViewVisibility(R.id.spacer_left_top, if (leftBlockAtBottom) View.VISIBLE else View.GONE)
            rv.setViewVisibility(R.id.spacer_left_mid, if (agentsAtBottom) View.VISIBLE else View.GONE)
            rv.setViewVisibility(R.id.spacer_left_bottom, if (agentsAtBottom) View.GONE else View.VISIBLE)
            rv.setViewVisibility(R.id.spacer_right_top, if (scheduleAtBottom) View.VISIBLE else View.GONE)
            rv.setViewVisibility(R.id.spacer_right_bottom, if (scheduleAtBottom) View.GONE else View.VISIBLE)
        }

        val prefGravity = if (prefs.alignment == TextAlignmentSetting.RIGHT) Gravity.END else Gravity.START
        val unfoldedCenter = kind == LayoutKind.UNFOLDED && prefs.placement == Placement.CENTER_EMPTY
        val leftGravity = if (unfoldedCenter) Gravity.START else prefGravity
        // Schedule rows stay left-aligned (time column next to its title) even
        // in the right-hand unfolded column.
        val scheduleGravity = if (unfoldedCenter) Gravity.START else prefGravity
        val leftIds = listOf(
            R.id.text_clock, R.id.text_banner, R.id.text_weather_main,
            R.id.text_weather_detail, R.id.text_attribution,
        )
        for (id in leftIds) applyGravity(id, leftGravity)
        for (i in 1..15) {
            scheduleTimeId(i)?.let { applyGravity(it, scheduleGravity) }
            scheduleTitleId(i)?.let { applyGravity(it, scheduleGravity) }
        }
        if (!unfoldedCenter) {
            for (id in listOf(R.id.text_agent_1, R.id.text_agents_empty, R.id.text_usage_1)) {
                applyGravity(id, prefGravity)
            }
        } else {
            for (id in listOf(R.id.text_agent_1, R.id.text_agents_empty, R.id.text_usage_1)) {
                applyGravity(id, Gravity.START)
            }
        }

        val compactKind = kind == LayoutKind.COMPACT
        val bodySp = if (compactKind) 13.5f else 14f
        val dateSp = when {
            compactKind -> 14f
            kind == LayoutKind.UNFOLDED -> 22f
            else -> 28f
        }
        setSize(R.id.text_clock, dateSp * scale)
        setSize(R.id.text_weather_main, bodySp * scale)
        setSize(R.id.text_weather_detail, bodySp * scale)
        setSize(R.id.text_banner, 13.5f * scale)
        setSize(R.id.text_attribution, 13f * scale)

        val codeBase = 10_000 + widgetId * 100

        // ---- Date + status + weather (one line) ----
        rv.setViewVisibility(R.id.section_date_weather, if (prefs.showDateWeather) View.VISIBLE else View.GONE)
        // Default gone; only shown with the weather row below when it has content.
        setVis(R.id.text_weather_detail, View.GONE)
        if (prefs.showDateWeather) {
            // Date only (largest text); the midnight alarm re-renders it daily.
            setText(R.id.text_clock, Format.dateHeader(model.now))
            rv.setOnClickPendingIntent(
                R.id.text_clock,
                WidgetIntents.activityOrNull(context, WidgetIntents.calendarIntent(context, model.now), codeBase + 1),
            )
            val banner = StateText.banner(model.status, model.hasCache, model.fetchedAt, model.now)
            if (banner.isNullOrBlank()) {
                setVis(R.id.text_banner, View.GONE)
            } else {
                setVis(R.id.text_banner, View.VISIBLE)
                setText(R.id.text_banner, banner)
                if (model.status == FetchStatus.NOT_CONFIGURED || model.status == FetchStatus.UNAUTHORIZED) {
                    rv.setOnClickPendingIntent(
                        R.id.text_banner,
                        WidgetIntents.activityOrNull(context, WidgetIntents.settingsIntent(context), codeBase + 8),
                    )
                }
            }
            // Weather detail line (today's high/low + PM grades) follows the
            // weather row and is additionally hidden on entries too short to
            // hold it (see LayoutModel.spec.showWeatherDetail).
            setVis(R.id.text_weather_detail, View.GONE)
            // Weather line hidden entirely when unconfigured/unauthorized, on
            // the tiniest entries, and where the attribution cannot fit next
            // to it (below 200dp wide the licence link would be clipped, so
            // the whole weather line goes).
            val hideWeatherRow = unconfigured ||
                model.status == FetchStatus.UNAUTHORIZED ||
                spec.heightDp in 1.0..79.0 ||
                spec.widthDp in 1.0..199.0
            rv.setViewVisibility(R.id.row_weather, if (hideWeatherRow) View.GONE else View.VISIBLE)
            if (!hideWeatherRow) {
                val weather = model.dashboard?.weather
                if (weather != null) {
                    setText(R.id.text_weather_main, Format.weatherLine(weather, prefs.locationLabel))
                    val detailText = Format.weatherDetailLine(weather)
                    if (spec.showWeatherDetail && detailText != null) {
                        setVis(R.id.text_weather_detail, View.VISIBLE)
                        setText(R.id.text_weather_detail, detailText)
                    }
                    rv.setViewVisibility(R.id.image_weather, View.VISIBLE)
                    rv.setImageViewResource(R.id.image_weather, weatherIconRes(weather.code, weather.isDay))
                    // Attribution directly after the place, with its shadow
                    // duplicate synced (the row is hidden where it cannot fit).
                    setVis(R.id.text_attribution, View.VISIBLE)
                    setText(R.id.text_attribution, "Open-Meteo")
                    rv.setOnClickPendingIntent(
                        R.id.text_attribution,
                        WidgetIntents.activityOrNull(context, WidgetIntents.openMeteoIntent(), codeBase + 9),
                    )
                } else {
                    setText(
                        R.id.text_weather_main,
                        if (model.status == FetchStatus.UNAUTHORIZED) {
                            "토큰 확인 필요"
                        } else {
                            "날씨를 불러오지 못했어요"
                        },
                    )
                    rv.setViewVisibility(R.id.image_weather, View.GONE)
                    setVis(R.id.text_attribution, View.GONE)
                }
                val weatherPending =
                    WidgetIntents.activityOrNull(context, WidgetIntents.weatherIntent(context), codeBase + 2)
                rv.setOnClickPendingIntent(R.id.image_weather, weatherPending)
                rv.setOnClickPendingIntent(R.id.text_weather_main, weatherPending)
                rv.setOnClickPendingIntent(R.id.text_weather_detail, weatherPending)
            }
        }

        // ---- Schedule (grouped by day) ----
        val annotatedAll = mergedAnnotated(model)
        val showSchedule = prefs.showSchedule && spec.scheduleRows > 0
        rv.setViewVisibility(R.id.section_schedule, if (showSchedule) View.VISIBLE else View.GONE)
        if (showSchedule) {
            val rows = ScheduleLogic.displayRows(annotatedAll, today, spec.scheduleRows)
            for (i in 1..15) {
                val containerId = scheduleSlotId(i) ?: continue
                val timeId = scheduleTimeId(i) ?: continue
                val timeWrapId = scheduleTimeWrapId(i) ?: continue
                val titleId = scheduleTitleId(i) ?: continue
                val headerId = scheduleHeaderId(i) ?: continue
                val row = rows.getOrNull(i - 1)
                if (row == null) {
                    rv.setViewVisibility(containerId, View.GONE)
                    rv.setOnClickPendingIntent(containerId, null)
                    continue
                }
                rv.setViewVisibility(containerId, View.VISIBLE)
                when (row) {
                    is ScheduleLogic.DisplayRow.DayHeader -> {
                        // Header starts at the left edge (above the time column)
                        // in its own bold view; the whole time wrapper is gone.
                        rv.setViewVisibility(timeWrapId, View.GONE)
                        setVis(titleId, View.GONE)
                        setVis(headerId, View.VISIBLE)
                        setText(headerId, row.label)
                        setSize(headerId, 15f * scale)
                        rv.setOnClickPendingIntent(containerId, null)
                    }
                    is ScheduleLogic.DisplayRow.Item -> {
                        val a = row.annotated
                        rv.setViewVisibility(timeWrapId, View.VISIBLE)
                        setVis(headerId, View.GONE)
                        setVis(timeId, View.VISIBLE)
                        setText(timeId, Format.scheduleTimeLabel(a.item))
                        setSize(timeId, bodySp * scale)
                        setVis(titleId, View.VISIBLE)
                        setText(titleId, Format.scheduleTitleText(a))
                        setSize(titleId, bodySp * scale)
                        if (a.finished) {
                            rv.setTextColor(timeId, 0xB3FFFFFF.toInt())
                            rv.setTextColor(titleId, 0xB3FFFFFF.toInt())
                        }
                        val intent = when (a.item.source) {
                            ScheduleSource.ITINERARY -> {
                                val url = a.item.url
                                if (UrlPolicy.isAllowedServerUrl(url, prefs.baseUrl) && url != null) {
                                    WidgetIntents.serverUrlIntent(url)
                                } else null
                            }
                            ScheduleSource.DEVICE -> a.item.deviceEventId?.let {
                                WidgetIntents.calendarEventIntent(context, it)
                            }
                        }
                        rv.setOnClickPendingIntent(
                            containerId,
                            WidgetIntents.activityOrNull(context, intent, codeBase + 10 + i),
                        )
                    }
                    is ScheduleLogic.DisplayRow.Overflow -> {
                        rv.setViewVisibility(timeWrapId, View.GONE)
                        setVis(headerId, View.GONE)
                        setVis(titleId, View.VISIBLE)
                        setText(titleId, "외 ${row.count}개")
                        setSize(titleId, 13.5f * scale)
                        rv.setTextColor(titleId, 0xB3FFFFFF.toInt())
                        rv.setOnClickPendingIntent(containerId, null)
                    }
                }
            }
            if (rows.isEmpty()) {
                setVis(R.id.text_schedule_empty, View.VISIBLE)
                setText(
                    R.id.text_schedule_empty,
                    StateText.scheduleEmptyText(
                        model.status,
                        hasAnyData = annotatedAll.isNotEmpty(),
                        calendarFailed = model.calendarFailed,
                        calendarNoPermission = model.calendarNoPermission,
                    ),
                )
                rv.setOnClickPendingIntent(
                    R.id.text_schedule_empty,
                    WidgetIntents.activityOrNull(context, WidgetIntents.settingsIntent(context), codeBase + 11),
                )
            } else {
                setVis(R.id.text_schedule_empty, View.GONE)
            }
        }

        // ---- Agents: exactly two small lines ----
        val showAgents = prefs.showAgents && !unconfigured &&
            model.status != FetchStatus.UNAUTHORIZED &&
            (spec.showBotsLine || spec.showUsageLine)
        rv.setViewVisibility(R.id.section_agents, if (showAgents) View.VISIBLE else View.GONE)
        if (showAgents) {
            val summary = Format.agentsSummary(model.dashboard?.agents, model.now)
            val botsVisible = spec.showBotsLine && summary.botsLine != null
            setVis(R.id.text_agent_1, if (botsVisible) View.VISIBLE else View.GONE)
            if (botsVisible) {
                val prefix = if (summary.botsProblem) "⚠ " else ""
                setText(R.id.text_agent_1, prefix + summary.botsLine)
                setSize(R.id.text_agent_1, 13.5f * scale)
            }
            val usageVisible = spec.showUsageLine && summary.usageLine != null
            rv.setViewVisibility(R.id.row_usage_line, if (usageVisible) View.VISIBLE else View.GONE)
            if (usageVisible) {
                val prefix = if (summary.usageProblem) "⚠ " else ""
                setText(R.id.text_usage_1, prefix + summary.usageLine)
                setSize(R.id.text_usage_1, 13.5f * scale)
                rv.setOnClickPendingIntent(
                    R.id.button_refresh,
                    WidgetIntents.broadcastPending(
                        context,
                        WidgetIntents.refreshIntent(context, widgetId),
                        codeBase + 4,
                    ),
                )
            }
            val emptyVisible = !botsVisible && !usageVisible
            setVis(R.id.text_agents_empty, if (emptyVisible) View.VISIBLE else View.GONE)
            if (emptyVisible) {
                setText(
                    R.id.text_agents_empty,
                    if (model.status == FetchStatus.UNAUTHORIZED) "토큰 확인 필요" else "에이전트 정보 없음",
                )
            }
            rv.setOnClickPendingIntent(
                R.id.section_agents,
                WidgetIntents.activityOrNull(context, WidgetIntents.agentsIntent(context, prefs), codeBase + 3),
            )
        }
        return rv
    }

    fun weatherIconRes(code: Int, isDay: Boolean): Int = when {
        code == 0 && !isDay -> R.drawable.ic_weather_night
        code <= 1 -> R.drawable.ic_weather_clear
        code == 2 || code == 3 || code == 45 || code == 48 -> R.drawable.ic_weather_cloud
        code in 71..77 || code == 85 || code == 86 -> R.drawable.ic_weather_snow
        code in 51..67 || code in 80..82 || code >= 95 -> R.drawable.ic_weather_rain
        else -> R.drawable.ic_weather_cloud
    }

    private fun scheduleTimeWrapId(i: Int): Int? = when (i) {
        1 -> R.id.row_schedule_time_1
        2 -> R.id.row_schedule_time_2
        3 -> R.id.row_schedule_time_3
        4 -> R.id.row_schedule_time_4
        5 -> R.id.row_schedule_time_5
        6 -> R.id.row_schedule_time_6
        7 -> R.id.row_schedule_time_7
        8 -> R.id.row_schedule_time_8
        9 -> R.id.row_schedule_time_9
        10 -> R.id.row_schedule_time_10
        11 -> R.id.row_schedule_time_11
        12 -> R.id.row_schedule_time_12
        13 -> R.id.row_schedule_time_13
        14 -> R.id.row_schedule_time_14
        15 -> R.id.row_schedule_time_15
        else -> null
    }
    private fun scheduleHeaderId(i: Int): Int? = when (i) {
        1 -> R.id.text_schedule_1_header
        2 -> R.id.text_schedule_2_header
        3 -> R.id.text_schedule_3_header
        4 -> R.id.text_schedule_4_header
        5 -> R.id.text_schedule_5_header
        6 -> R.id.text_schedule_6_header
        7 -> R.id.text_schedule_7_header
        8 -> R.id.text_schedule_8_header
        9 -> R.id.text_schedule_9_header
        10 -> R.id.text_schedule_10_header
        11 -> R.id.text_schedule_11_header
        12 -> R.id.text_schedule_12_header
        13 -> R.id.text_schedule_13_header
        14 -> R.id.text_schedule_14_header
        15 -> R.id.text_schedule_15_header
        else -> null
    }
    private fun scheduleSlotId(i: Int): Int? = when (i) {
        1 -> R.id.row_schedule_1
        2 -> R.id.row_schedule_2
        3 -> R.id.row_schedule_3
        4 -> R.id.row_schedule_4
        5 -> R.id.row_schedule_5
        6 -> R.id.row_schedule_6
        7 -> R.id.row_schedule_7
        8 -> R.id.row_schedule_8
        9 -> R.id.row_schedule_9
        10 -> R.id.row_schedule_10
        11 -> R.id.row_schedule_11
        12 -> R.id.row_schedule_12
        13 -> R.id.row_schedule_13
        14 -> R.id.row_schedule_14
        15 -> R.id.row_schedule_15
        else -> null
    }

    private fun scheduleTimeId(i: Int): Int? = when (i) {
        1 -> R.id.text_schedule_time_1
        2 -> R.id.text_schedule_time_2
        3 -> R.id.text_schedule_time_3
        4 -> R.id.text_schedule_time_4
        5 -> R.id.text_schedule_time_5
        6 -> R.id.text_schedule_time_6
        7 -> R.id.text_schedule_time_7
        8 -> R.id.text_schedule_time_8
        9 -> R.id.text_schedule_time_9
        10 -> R.id.text_schedule_time_10
        11 -> R.id.text_schedule_time_11
        12 -> R.id.text_schedule_time_12
        13 -> R.id.text_schedule_time_13
        14 -> R.id.text_schedule_time_14
        15 -> R.id.text_schedule_time_15
        else -> null
    }

    private fun scheduleTitleId(i: Int): Int? = when (i) {
        1 -> R.id.text_schedule_1
        2 -> R.id.text_schedule_2
        3 -> R.id.text_schedule_3
        4 -> R.id.text_schedule_4
        5 -> R.id.text_schedule_5
        6 -> R.id.text_schedule_6
        7 -> R.id.text_schedule_7
        8 -> R.id.text_schedule_8
        9 -> R.id.text_schedule_9
        10 -> R.id.text_schedule_10
        11 -> R.id.text_schedule_11
        12 -> R.id.text_schedule_12
        13 -> R.id.text_schedule_13
        14 -> R.id.text_schedule_14
        15 -> R.id.text_schedule_15
        else -> null
    }
}
