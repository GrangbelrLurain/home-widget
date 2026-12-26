package com.deletehorizon.homewidget.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Typeface
import android.os.Parcel
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.SizeF
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.RemoteViews
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.data.AppColumnStateStore
import com.deletehorizon.homewidget.data.AppIcons
import com.deletehorizon.homewidget.data.CacheStore
import com.deletehorizon.homewidget.data.SettingsStore
import com.deletehorizon.homewidget.pure.AppColumnRolling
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
import com.deletehorizon.homewidget.pure.RefreshProgress
import com.deletehorizon.homewidget.pure.ScheduleLogic
import com.deletehorizon.homewidget.pure.LayoutModel.ScheduleSpaceInput
import com.deletehorizon.homewidget.pure.SizeEntry
import com.deletehorizon.homewidget.pure.StateText
import com.deletehorizon.homewidget.pure.TextAlignmentSetting
import com.deletehorizon.homewidget.pure.WidgetPrefs
import com.deletehorizon.homewidget.pure.WidgetRequestCodes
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
    /** Start of an in-progress manual refresh; renders >=30s later ignore it. */
    val refreshStartedAt: Instant? = null,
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
            refreshStartedAt = cache.refreshStartedAt,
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

    private data class ColumnConfig(
        val budget: AppColumnRolling.Budget,
        val entries: List<SizeEntry>,
    )

    private data class ColumnEntryPlan(
        val entry: SizeEntry,
        val spec: LayoutSpec,
        val plan: LayoutModel.AppColumnPlan,
        val scrollKey: String,
        val signature: String,
        val scrollTarget: Int?,
    )

    /**
     * Signatures of the most recently built columns, pending persistence.
     * Rendering never writes the store: [commitColumnSignatures] runs only
     * after a successful updateAppWidget (see WidgetUpdater).
     */
    private val pendingSignatures = mutableMapOf<String, String>()

    /** Keys whose stored signatures must be deleted after a successful update. */
    private val pendingRemovals = mutableSetOf<String>()

    internal fun commitColumnSignatures(context: Context, widgetId: Int) {
        val prefix = "$widgetId@"
        val drained = synchronized(pendingSignatures) {
            val mine = pendingSignatures.keys.filter { it.startsWith(prefix) }
                .associateWith { pendingSignatures.getValue(it) }
            mine.keys.forEach { pendingSignatures.remove(it) }
            val removals = pendingRemovals.filter { it.startsWith(prefix) }.toSet()
            pendingRemovals.removeAll(removals)
            mine to removals
        }
        if (drained.first.isEmpty() && drained.second.isEmpty()) return
        val store = AppColumnStateStore(context)
        drained.first.forEach { (key, signature) -> store.saveSignature(key, signature) }
        drained.second.forEach { store.remove(it) }
    }

    private fun replacePendingSignatures(
        widgetId: Int,
        signatures: Map<String, String>,
        removals: Set<String>,
    ) {
        val prefix = "$widgetId@"
        synchronized(pendingSignatures) {
            pendingSignatures.keys.filter { it.startsWith(prefix) }
                .forEach { pendingSignatures.remove(it) }
            pendingRemovals.removeAll { it.startsWith(prefix) }
            pendingSignatures.putAll(signatures)
            pendingRemovals.addAll(removals)
        }
    }

    /**
     * Saved shortcuts resolved for this render, in saved order. One
     * package query and one 40dp icon draw per app (see
     * [AppIcons.resolveIcon]); deleted or disabled apps are skipped.
     */
    private fun resolvedShortcuts(
        context: Context,
        model: RenderModel,
        iconPx40: Int,
    ): List<AppIcons.ResolvedIcon> =
        model.prefs.appShortcutComponents.mapNotNull { flat ->
            val component = ComponentName.unflattenFromString(flat) ?: return@mapNotNull null
            AppIcons.resolveIcon(context, component, iconPx40)
        }

    /**
     * Parcel size via dataSize() only (never marshalling, which throws for
     * parcels holding binders/FDs on device). A measurement failure is
     * reported as 0, i.e. never treated as oversize.
     */
    private fun parcelDataSize(rv: RemoteViews): Int {
        val parcel = Parcel.obtain()
        return try {
            rv.writeToParcel(parcel, 0)
            parcel.dataSize()
        } catch (_: Exception) {
            0
        } finally {
            parcel.recycle()
        }
    }

    /** Icons for this build: the shared 40dp bitmaps, scaled in memory when smaller. */
    private fun scaledIcons(
        resolved: List<AppIcons.ResolvedIcon>,
        iconSizeDp: Int,
        density: Float,
    ): Map<ComponentName, android.graphics.Bitmap> {
        val px = (iconSizeDp * density).toInt().coerceAtLeast(1)
        return resolved.associate { icon ->
            val bitmap = if (px >= icon.bitmap.width) {
                icon.bitmap
            } else {
                android.graphics.Bitmap.createScaledBitmap(icon.bitmap, px, px, true)
            }
            icon.component to bitmap
        }
    }

    private val probeBudget = AppColumnRolling.Budget(minRepeats = 0, targetCells = 0, iconSizeDp = 40)

    private fun buildMap(
        context: Context,
        model: RenderModel,
        widgetId: Int,
        config: ColumnConfig,
        resolved: List<AppIcons.ResolvedIcon>,
        density: Float,
        store: AppColumnStateStore,
    ): Triple<HashMap<SizeF, RemoteViews>, List<ColumnEntryPlan>, Int> {
        val icons = scaledIcons(resolved, config.budget.iconSizeDp, density)
        val components = resolved.map { it.component.flattenToString() }
        val plans = config.entries.map { entry ->
            val spec = LayoutModel.specForSize(entry.widthDp, entry.heightDp)
            val plan = LayoutModel.appColumnPlan(
                LayoutModel.AppColumnInput(
                    widthDp = spec.widthDp,
                    heightDp = spec.heightDp,
                    marginDp = model.prefs.marginDp,
                    enabled = model.prefs.showAppShortcuts,
                ),
            )
            // Laps are decided per entry: fitting lists stay single-lap
            // here even when another entry rolls.
            val repeats = AppColumnRolling.repeatCount(
                resolved.size, plan.visibleCells, config.budget,
            )
            val totalCells = repeats * resolved.size
            val key = AppColumnStateStore.key(widgetId, spec.widthDp, spec.heightDp)
            val signature = AppColumnRolling.signature(
                widgetId, spec.widthDp, spec.heightDp,
                model.prefs.marginDp, model.prefs.showAppShortcuts, repeats, components,
            )
            val reset = AppColumnRolling.shouldResetScroll(store.lastSignature(key), signature)
            val start = AppColumnRolling.startPosition(resolved.size, totalCells)
            val target = if (reset && plan.visible && start > 0) {
                AppColumnRolling.scrollTarget(start, plan.visibleCells, totalCells)
            } else {
                null
            }
            ColumnEntryPlan(entry, spec, plan, key, signature, target)
        }
        val map = HashMap<SizeF, RemoteViews>()
        for (plan in plans) {
            map[SizeF(plan.entry.widthDp.toFloat(), plan.entry.heightDp.toFloat())] =
                buildRemoteViewsInternal(
                    context, plan.spec, model, widgetId, config.budget,
                    plan.scrollTarget, resolved, icons,
                )
        }
        // Unique bitmaps actually inserted (shared across laps and size
        // entries): their total byteCount is the bitmap-memory figure.
        val bitmapBytes = icons.values.sumOf { it.byteCount }
        return Triple(map, plans, bitmapBytes)
    }

    /**
     * Builds the responsive map for [entrySets] (richest first): measures
     * one empty widget and one probe item once, picks the step
     * arithmetically, builds it, then verifies parcel dataSize and
     * bitmap memory, stepping down one config at a time only when the
     * built result exceeds a budget. The leanest config is accepted as
     * built, so the list is never dropped while apps are registered.
     */
    private fun buildResponsiveMap(
        context: Context,
        model: RenderModel,
        widgetId: Int,
        entrySets: List<List<SizeEntry>>,
        resolved: List<AppIcons.ResolvedIcon>,
        density: Float,
    ): HashMap<SizeF, RemoteViews> {
        val store = AppColumnStateStore(context)
        val candidates = entrySets.flatMap { entries ->
            AppColumnRolling.BUDGET_STEPS.map { ColumnConfig(it, entries) }
        }
        // One empty-widget measurement (fullest entry set) for the base size.
        val (emptyRv, _, _) = buildMap(
            context, model, widgetId,
            ColumnConfig(probeBudget, entrySets.first()), resolved, density, store,
        )
        val emptyBytes = parcelDataSize(RemoteViews(emptyRv))
        val emptyEntryCount = entrySets.first().size.coerceAtLeast(1)
        // Probe collections at 40dp separate the costs on any platform
        // encoding (inline pixels or shared-memory references): the
        // marginal item overhead is (2 items - 1 item) without bitmaps,
        // and the per-app bitmap parcel share is (1 with - 1 without).
        var itemOverhead = 0
        var bitmapParcelAt40 = 0
        if (resolved.isNotEmpty()) {
            val first = resolved.first()
            fun probeCollection(bitmaps: List<android.graphics.Bitmap?>): Int {
                val items = RemoteViews.RemoteCollectionItems.Builder()
                    .setHasStableIds(true)
                    .setViewTypeCount(1)
                bitmaps.forEachIndexed { index, bitmap ->
                    val itemRv = RemoteViews(
                        context.packageName, R.layout.widget_app_shortcut_item,
                    )
                    if (bitmap != null) {
                        itemRv.setImageViewBitmap(R.id.app_shortcut_item_icon, bitmap)
                    }
                    itemRv.setContentDescription(R.id.app_shortcut_item_icon, first.label)
                    itemRv.setOnClickFillInIntent(
                        R.id.app_shortcut_item_icon,
                        WidgetIntents.appShortcutFillInIntent(first.component),
                    )
                    items.addItem(index.toLong(), itemRv)
                }
                val wrapper = RemoteViews(context.packageName, R.layout.widget_cover)
                wrapper.setRemoteAdapter(R.id.app_shortcut_list, items.build())
                return parcelDataSize(wrapper)
            }
            val oneWithout = probeCollection(listOf(null))
            val twoWithout = probeCollection(listOf(null, null))
            val oneWith = probeCollection(listOf(first.bitmap))
            itemOverhead = maxOf(50, twoWithout - oneWithout)
            bitmapParcelAt40 = maxOf(64, oneWith - oneWithout)
        }
        val entryCandidates = entrySets.map { entries ->
            entries.map { entry ->
                val entryPlan = LayoutModel.appColumnPlan(
                    LayoutModel.AppColumnInput(
                        widthDp = entry.widthDp,
                        heightDp = entry.heightDp,
                        marginDp = model.prefs.marginDp,
                        enabled = model.prefs.showAppShortcuts,
                    ),
                )
                AppColumnRolling.EntryCandidate(
                    widthDp = entry.widthDp,
                    heightDp = entry.heightDp,
                    visibleCells = entryPlan.visibleCells,
                    columnVisible = entryPlan.visible,
                )
            }
        }
        val choice = AppColumnRolling.chooseColumn(
            entrySets = entryCandidates,
            appCount = resolved.size,
            emptyBytes = emptyBytes,
            emptyEntryCount = emptyEntryCount,
            itemOverheadBytes = itemOverhead,
            bitmapParcelPerApp40 = bitmapParcelAt40,
            density = density,
        )
        val arithStart = choice.entrySetIndex * AppColumnRolling.BUDGET_STEPS.size +
            choice.budgetIndex
        var accepted: HashMap<SizeF, RemoteViews>? = null
        var acceptedPlans: List<ColumnEntryPlan> = emptyList()
        for (index in arithStart..candidates.lastIndex) {
            val (rv, plans, bitmapBytes) = buildMap(
                context, model, widgetId, candidates[index], resolved, density, store,
            )
            accepted = rv
            acceptedPlans = plans
            val dataSize = parcelDataSize(RemoteViews(rv))
            if ((dataSize == 0 || dataSize <= AppColumnRolling.MAX_RESPONSIVE_PARCEL_BYTES) &&
                bitmapBytes <= AppColumnRolling.MAX_BITMAP_MEMORY_BYTES
            ) {
                break
            }
        }
        // Pending persistence for displayed lists only; hidden or empty
        // columns pending-delete their stored signature. WidgetUpdater
        // commits after a successful updateAppWidget.
        val displayed = acceptedPlans.filter { it.plan.visible && resolved.isNotEmpty() }
        replacePendingSignatures(
            widgetId,
            displayed.associate { it.scrollKey to it.signature },
            (acceptedPlans - displayed.toSet()).map { it.scrollKey }.toSet(),
        )
        return accepted!!
    }

    /**
     * Responsive views for the widget's actual sizes. Launcher-reported
     * sizes (OPTION_APPWIDGET_SIZES, API 31) are used when present so each
     * entry is built for a real widget size; otherwise the fallback
     * minimum-size [LayoutModel.fallbackEntrySubsets] are used (keys are
     * minimum sizes there, and the launcher picks the largest entry that
     * fits). Duplicate sizes are reused, capped at the RemoteViews limit.
     */
    /** Launcher-reported widget sizes for [widgetId], or null when unavailable/empty. */
    @Suppress("DEPRECATION")
    private fun widgetSizes(context: Context, widgetId: Int): List<SizeEntry>? {
        val manager = context.getSystemService(AppWidgetManager::class.java) ?: return null
        val options = runCatching { manager.getAppWidgetOptions(widgetId) }.getOrNull() ?: return null
        val sizes = runCatching {
            options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
        }.getOrNull() ?: return null
        return sizes.map { SizeEntry(it.width.toDouble(), it.height.toDouble()) }
    }

    fun responsiveRemoteViews(context: Context, model: RenderModel, widgetId: Int): RemoteViews {
        val density = context.resources.displayMetrics.density
        val iconPx40 = (AppColumnRolling.ICON_SIZE_MAX_DP * density).toInt().coerceAtLeast(1)
        val resolved = resolvedShortcuts(context, model, iconPx40)
        val reported = widgetSizes(context, widgetId)
        val entrySets = if (!reported.isNullOrEmpty()) {
            listOf(LayoutModel.sizesForResponsive(reported))
        } else {
            LayoutModel.fallbackEntrySubsets
        }
        return RemoteViews(buildResponsiveMap(context, model, widgetId, entrySets, resolved, density))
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
        val density = context.resources.displayMetrics.density
        val iconPx40 = (AppColumnRolling.ICON_SIZE_MAX_DP * density).toInt().coerceAtLeast(1)
        val resolved = resolvedShortcuts(context, model, iconPx40)
        val entry = SizeEntry(baseSpec.widthDp, baseSpec.heightDp)
        val map = buildResponsiveMap(
            context, model, widgetId, listOf(listOf(entry)), resolved, density,
        )
        return map.values.single()
    
    }


    private fun buildRemoteViewsInternal(
        context: Context,
        baseSpec: LayoutSpec,
        model: RenderModel,
        widgetId: Int,
        budget: AppColumnRolling.Budget,
        scrollTarget: Int?,
        resolved: List<AppIcons.ResolvedIcon>,
        icons: Map<ComponentName, android.graphics.Bitmap>,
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
        // Title text with spans: the next item's title is bold, and the
        // " · place" part is dimmer on the main view only. The shadow
        // duplicate gets the same text and bold spans but no colour span.
        // A fresh CharSequence is set on every render, so spans (and their
        // absence on normal rows) are fully determined each time.
        fun spannedTitle(
            parts: Format.ScheduleTitleParts,
            bold: Boolean,
            dimPlace: Boolean,
        ): CharSequence {
            val text = SpannableString(parts.text)
            if (bold) {
                text.setSpan(
                    StyleSpan(Typeface.BOLD), 0, text.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
            if (dimPlace && parts.placeStart in 0 until text.length) {
                // Brighter than the old 70% white so the place stays readable
                // on bright backgrounds (shadow retained); the title/place
                // distinction is carried by the bold next-item weight.
                text.setSpan(
                    ForegroundColorSpan(0xE6FFFFFF.toInt()), parts.placeStart, text.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
            return text
        }
        val density = context.resources.displayMetrics.density
        // The outer margin is about 20dp where the entry height allows it.
        val marginPx = (LayoutModel.effectiveMarginDp(spec.heightDp, prefs.marginDp) * density).toInt()
        rv.setViewPadding(R.id.widget_root, marginPx, marginPx, marginPx, marginPx)

        // Placement spacers (single-column layouts: exactly one is visible).
        // IDs that do not exist in a given layout are ignored by RemoteViews.
        rv.setViewVisibility(R.id.spacer_top, if (prefs.placement == Placement.BOTTOM) View.VISIBLE else View.GONE)
        rv.setViewVisibility(R.id.spacer_mid, if (prefs.placement == Placement.CENTER_EMPTY) View.VISIBLE else View.GONE)
        rv.setViewVisibility(R.id.spacer_bottom, if (prefs.placement == Placement.TOP) View.VISIBLE else View.GONE)

        // Unfolded spacers: left column carries date/weather, right column
        // carries only the schedule; the app column is a separate sibling
        // at the right edge in every placement.
        if (kind == LayoutKind.UNFOLDED) {
            val leftBlockAtBottom = prefs.placement == Placement.BOTTOM
            val scheduleAtBottom = prefs.placement == Placement.BOTTOM
            rv.setViewVisibility(R.id.spacer_left_top, if (leftBlockAtBottom) View.VISIBLE else View.GONE)
            rv.setViewVisibility(R.id.spacer_left_mid, if (leftBlockAtBottom) View.GONE else View.VISIBLE)
            rv.setViewVisibility(R.id.spacer_left_bottom, View.GONE)
            rv.setViewVisibility(R.id.spacer_right_top, if (scheduleAtBottom) View.VISIBLE else View.GONE)
            rv.setViewVisibility(R.id.spacer_right_bottom, if (scheduleAtBottom) View.GONE else View.VISIBLE)
        }

        // The app column stands beside the content at the right edge in
        // every layout, so it charges no schedule height (the freed bottom
        // row height now belongs to the schedule). The weather row's width
        // rule uses the actual content width left after margins and the
        // column (the left 44% column on unfolded).
        val appPlan = LayoutModel.appColumnPlan(
            LayoutModel.AppColumnInput(
                widthDp = spec.widthDp,
                heightDp = spec.heightDp,
                marginDp = prefs.marginDp,
                enabled = prefs.showAppShortcuts,
            ),
        )
        val contentWidthDp = run {
            val inner = spec.widthDp -
                2.0 * LayoutModel.effectiveMarginDp(spec.heightDp, prefs.marginDp)
            when {
                kind == LayoutKind.UNFOLDED -> inner * 0.44
                appPlan.visible -> inner - LayoutModel.APP_COLUMN_WIDTH_DP -
                    LayoutModel.APP_COLUMN_GAP_DP
                else -> inner
            }
        }

        // Fixed-line visibility and the schedule row budget are computed up
        // front (pure inputs from the model/spec) so the schedule fills the
        // height actually left by the date/weather lines.
        val bannerText = StateText.banner(model.status, model.hasCache, model.fetchedAt, model.now)
        val hideWeatherRow = unconfigured ||
            model.status == FetchStatus.UNAUTHORIZED ||
            spec.heightDp in 1.0..79.0 ||
            contentWidthDp > 0.0 && contentWidthDp < 200.0
        val weather = model.dashboard?.weather
        val weatherDetailText = weather?.let { Format.weatherDetailLine(it) }
        val weatherDetailVisible = prefs.showDateWeather && !hideWeatherRow &&
            weather != null && spec.showWeatherDetail && weatherDetailText != null
        val weatherRowVisible = prefs.showDateWeather && !hideWeatherRow
        val annotatedAll = mergedAnnotated(model)
        val scheduleSpace = ScheduleSpaceInput(
            kind = kind,
            widthDp = spec.widthDp,
            heightDp = spec.heightDp,
            fontScale = fontScale,
            textSize = prefs.textSize,
            marginDp = prefs.marginDp,
            showSchedule = prefs.showSchedule,
            showDateWeather = prefs.showDateWeather,
            bannerVisible = !bannerText.isNullOrBlank(),
            weatherRowVisible = weatherRowVisible,
            weatherDetailVisible = weatherDetailVisible,
        )
        val scheduleAvailableDp = LayoutModel.scheduleAvailableHeightDp(scheduleSpace)
        val scheduleHeights = LayoutModel.scheduleRowHeights(scheduleSpace)
        val scheduleRows = ScheduleLogic.displayRowsWithinHeight(
            annotatedAll, today, scheduleAvailableDp, scheduleHeights,
        )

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
        for (i in 1..scheduleRows.size) {
            scheduleTimeId(i)?.let { applyGravity(it, scheduleGravity) }
            scheduleTitleId(i)?.let { applyGravity(it, scheduleGravity) }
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
        // Licence attribution: small and dim, but still visible and tappable.
        // setSize here also updates its shadow duplicate. The colour is set
        // unconditionally so a reapplied view never keeps a stale colour
        // when the weather row (and attribution) is hidden.
        setSize(R.id.text_attribution, 10f * scale)
        rv.setTextColor(R.id.text_attribution, 0x99FFFFFF.toInt())

        val codeBase = WidgetRequestCodes.base(widgetId)

        // ---- Date + status + weather (one line) ----
        rv.setViewVisibility(R.id.section_date_weather, if (prefs.showDateWeather) View.VISIBLE else View.GONE)
        // Default gone; only shown with the weather row below when it has content.
        setVis(R.id.text_weather_detail, View.GONE)
        if (prefs.showDateWeather) {
            // Date only (largest text); the midnight alarm re-renders it daily.
            setText(R.id.text_clock, Format.dateHeader(model.now))
            rv.setOnClickPendingIntent(
                R.id.text_clock,
                WidgetIntents.activityOrNull(context, WidgetIntents.calendarIntent(context, model.now), codeBase + WidgetRequestCodes.OFFSET_CLOCK),
            )
            if (bannerText.isNullOrBlank()) {
                setVis(R.id.text_banner, View.GONE)
                rv.setOnClickPendingIntent(R.id.text_banner, null)
            } else {
                setVis(R.id.text_banner, View.VISIBLE)
                setText(R.id.text_banner, bannerText)
                if (model.status == FetchStatus.NOT_CONFIGURED || model.status == FetchStatus.UNAUTHORIZED) {
                    rv.setOnClickPendingIntent(
                        R.id.text_banner,
                        WidgetIntents.activityOrNull(context, WidgetIntents.settingsIntent(context), codeBase + WidgetRequestCodes.OFFSET_BANNER),
                    )
                } else {
                    // A previous reapplied render may have set the settings tap.
                    rv.setOnClickPendingIntent(R.id.text_banner, null)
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
            rv.setViewVisibility(R.id.row_weather, if (hideWeatherRow) View.GONE else View.VISIBLE)
            // The refresh button lives at the end of the weather row and
            // follows the row's visibility (explicit for reapply clarity).
            // While a manual refresh runs, the same button (same spot, still
            // tappable) shows the progress arc instead of the refresh icon;
            // the provider dedupes taps while the marker is fresh, and a
            // marker >=30s old is treated as finished. The image and its
            // description are set explicitly every render for reapply.
            val refreshing = RefreshProgress.isActive(model.refreshStartedAt, model.now)
            rv.setViewVisibility(
                R.id.button_refresh,
                if (hideWeatherRow) View.GONE else View.VISIBLE,
            )
            rv.setOnClickPendingIntent(R.id.button_refresh, null)
            if (!hideWeatherRow) {
                rv.setImageViewResource(
                    R.id.button_refresh,
                    if (refreshing) R.drawable.ic_refresh_progress else R.drawable.ic_refresh,
                )
                rv.setContentDescription(
                    R.id.button_refresh,
                    context.getString(if (refreshing) R.string.refreshing_desc else R.string.refresh_desc),
                )
                rv.setOnClickPendingIntent(
                    R.id.button_refresh,
                    WidgetIntents.broadcastPending(
                        context,
                        WidgetIntents.refreshIntent(context, widgetId),
                        codeBase + WidgetRequestCodes.OFFSET_REFRESH,
                    ),
                )
                if (weather != null) {
                    setText(R.id.text_weather_main, Format.weatherLine(weather, prefs.locationLabel))
                    if (weatherDetailVisible) {
                        setVis(R.id.text_weather_detail, View.VISIBLE)
                        weatherDetailText?.let { setText(R.id.text_weather_detail, it) }
                    }
                    rv.setViewVisibility(R.id.image_weather, View.VISIBLE)
                    rv.setImageViewResource(R.id.image_weather, weatherIconRes(weather.code, weather.isDay))
                    // Attribution directly after the place, with its shadow
                    // duplicate synced (the row is hidden where it cannot fit).
                    setVis(R.id.text_attribution, View.VISIBLE)
                    setText(R.id.text_attribution, "Open-Meteo")
                    rv.setOnClickPendingIntent(
                        R.id.text_attribution,
                        WidgetIntents.activityOrNull(context, WidgetIntents.openMeteoIntent(), codeBase + WidgetRequestCodes.OFFSET_ATTRIBUTION),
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
                    rv.setOnClickPendingIntent(R.id.text_attribution, null)
                }
                val weatherPending =
                    WidgetIntents.activityOrNull(context, WidgetIntents.weatherIntent(context), codeBase + WidgetRequestCodes.OFFSET_WEATHER)
                rv.setOnClickPendingIntent(R.id.image_weather, weatherPending)
                rv.setOnClickPendingIntent(R.id.text_weather_main, weatherPending)
                rv.setOnClickPendingIntent(R.id.text_weather_detail, weatherPending)
            }
        }

        // ---- Schedule (grouped by day, filling the height left) ----
        // Unused slots stay at their XML default (gone); only shown rows get actions.
        // The section shows when rows fit; with no items at all it shows the
        // empty line, provided that one line fits the available height.
        val showSchedule = prefs.showSchedule &&
            (scheduleRows.isNotEmpty() ||
                (annotatedAll.isEmpty() && scheduleAvailableDp >= scheduleHeights.itemDp))
        rv.setViewVisibility(R.id.section_schedule, if (showSchedule) View.VISIBLE else View.GONE)
        if (showSchedule) {
            val rows = scheduleRows
            for (i in 1..rows.size) {
                val containerId = scheduleSlotId(i) ?: continue
                val timeId = scheduleTimeId(i) ?: continue
                val timeWrapId = scheduleTimeWrapId(i) ?: continue
                val titleId = scheduleTitleId(i) ?: continue
                val headerId = scheduleHeaderId(i) ?: continue
                val row = rows.getOrNull(i - 1) ?: continue
                // Day separation: every header except the first row gets an
                // 8dp gap above it; every other used slot resets padding to
                // 0 explicitly (reapply onto a slot that showed a header).
                val gapPx = if (row is ScheduleLogic.DisplayRow.DayHeader && i > 1) {
                    (LayoutModel.HEADER_GAP_DP * density).toInt()
                } else {
                    0
                }
                rv.setViewPadding(containerId, 0, gapPx, 0, 0)
                rv.setViewVisibility(containerId, View.VISIBLE)
                when (row) {
                    is ScheduleLogic.DisplayRow.DayHeader -> {
                        // Header starts at the left edge (above the time column)
                        // in its own bold view; the whole time wrapper is gone.
                        rv.setViewVisibility(timeWrapId, View.GONE)
                        setVis(timeId, View.GONE)
                        setVis(titleId, View.GONE)
                        setVis(headerId, View.VISIBLE)
                        setText(headerId, row.label)
                        setSize(headerId, 15f * scale)
                        // Day-header tap inserts an event on this header's
                        // date (distinct data URI per date; no tap at all
                        // when no app handles inserts).
                        rv.setOnClickPendingIntent(
                            containerId,
                            WidgetIntents.activityOrNull(
                                context,
                                WidgetIntents.addEventIntentOrNull(context, row.date, model.now),
                                WidgetRequestCodes.slot(widgetId, i),
                            ),
                        )
                    }
                    is ScheduleLogic.DisplayRow.Item -> {
                        val a = row.annotated
                        // The next item is 2sp larger (time and title) with a
                        // bold title; normal rows reset to the body size and
                        // plain (unspanned-bold) text explicitly.
                        val rowSp = (bodySp + if (a.next) 2f else 0f) * scale
                        rv.setViewVisibility(timeWrapId, View.VISIBLE)
                        setVis(headerId, View.GONE)
                        setVis(timeId, View.VISIBLE)
                        setText(timeId, Format.scheduleTimeLabel(a.item))
                        setSize(timeId, rowSp)
                        setVis(titleId, View.VISIBLE)
                        val parts = Format.scheduleTitleParts(a, model.now)
                        rv.setTextViewText(titleId, spannedTitle(parts, bold = a.next, dimPlace = true))
                        shadowId(titleId).takeIf { it != 0 }?.let { sh ->
                            rv.setTextViewText(sh, spannedTitle(parts, bold = a.next, dimPlace = false))
                        }
                        setSize(titleId, rowSp)
                        if (a.finished) {
                            rv.setTextColor(timeId, 0xB3FFFFFF.toInt())
                            rv.setTextColor(titleId, 0xB3FFFFFF.toInt())
                        } else {
                            // Restore the default white: this slot may have
                            // shown a finished/overflow row on a previous
                            // RemoteViews reapplied onto the same view.
                            rv.setTextColor(timeId, 0xFFFFFFFF.toInt())
                            rv.setTextColor(titleId, 0xFFFFFFFF.toInt())
                        }
                        // Row tap opens the detail sheet (stable key only);
                        // its data URI is per item so slots/widgets never
                        // overwrite each other's PendingIntent.
                        rv.setOnClickPendingIntent(
                            containerId,
                            WidgetIntents.activityOrNull(
                                context,
                                WidgetIntents.eventDetailIntent(context, a.item),
                                WidgetRequestCodes.slot(widgetId, i),
                            ),
                        )
                    }
                    is ScheduleLogic.DisplayRow.Overflow -> {
                        rv.setViewVisibility(timeWrapId, View.GONE)
                        setVis(timeId, View.GONE)
                        setVis(headerId, View.GONE)
                        setVis(titleId, View.VISIBLE)
                        setText(titleId, "외 ${row.count}개")
                        setSize(titleId, 13.5f * scale)
                        rv.setTextColor(titleId, 0xB3FFFFFF.toInt())
                        // Overflow tap opens the full schedule list.
                        rv.setOnClickPendingIntent(
                            containerId,
                            WidgetIntents.activityOrNull(
                                context,
                                WidgetIntents.scheduleListIntent(context),
                                WidgetRequestCodes.slot(widgetId, i),
                            ),
                        )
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
                    WidgetIntents.activityOrNull(context, WidgetIntents.settingsIntent(context), codeBase + WidgetRequestCodes.OFFSET_SCHEDULE_EMPTY),
                )
            } else {
                setVis(R.id.text_schedule_empty, View.GONE)
                rv.setOnClickPendingIntent(R.id.text_schedule_empty, null)
            }
        }

        // Slots this render does not use must be hidden explicitly, with their
        // clicks cleared: the launcher reapplies RemoteViews onto the existing
        // view hierarchy when the layout is unchanged, so rows and click
        // actions from a previous render would otherwise survive. Only the
        // container GONE + click clear are sent for unused slots.
        for (i in (scheduleRows.size + 1)..LayoutModel.MAX_SCHEDULE_SLOTS) {
            val containerId = scheduleSlotId(i) ?: continue
            rv.setViewPadding(containerId, 0, 0, 0, 0)
            rv.setViewVisibility(containerId, View.GONE)
            rv.setOnClickPendingIntent(containerId, null)
        }

        // ---- Right-side vertical app column ----
        // A ListView of repeated laps (finite RemoteCollectionItems) plus
        // the fixed "전체 앱" button pinned below it, outside the rolling
        // list. Every render sets the adapter, template and button
        // explicitly: the launcher reapplies onto the same views, so
        // leftovers from a previous selection/order must not survive.
        // Taps go through the mutable template to the invisible
        // trampoline activity, which re-validates registration.
        rv.setViewVisibility(
            R.id.section_app_shortcuts,
            if (appPlan.visible) View.VISIBLE else View.GONE,
        )
        if (appPlan.visible) {
            rv.setViewVisibility(R.id.button_all_apps, View.VISIBLE)
            rv.setImageViewResource(R.id.button_all_apps, R.drawable.ic_all_apps)
            rv.setContentDescription(
                R.id.button_all_apps,
                context.getString(R.string.all_apps_label),
            )
            rv.setOnClickPendingIntent(
                R.id.button_all_apps,
                WidgetIntents.activityOrNull(
                    context,
                    WidgetIntents.allAppsIntent(context),
                    WidgetRequestCodes.allApps(widgetId),
                ),
            )
            // One shared Bitmap instance per app across all repeated laps
            // and size entries (preloaded once by the caller).
            val loaded = resolved.mapNotNull { shortcut ->
                icons[shortcut.component]?.let { shortcut to it }
            }
            val items = RemoteViews.RemoteCollectionItems.Builder()
                .setHasStableIds(true)
                .setViewTypeCount(1)
            if (loaded.isNotEmpty()) {
                val repeats = AppColumnRolling.repeatCount(
                    loaded.size, appPlan.visibleCells, budget,
                )
                for (lap in 0 until repeats) {
                    loaded.forEachIndexed { index, (shortcut, bitmap) ->
                        val itemRv = RemoteViews(
                            context.packageName, R.layout.widget_app_shortcut_item,
                        )
                        itemRv.setImageViewBitmap(R.id.app_shortcut_item_icon, bitmap)
                        itemRv.setContentDescription(
                            R.id.app_shortcut_item_icon, shortcut.label,
                        )
                        itemRv.setOnClickFillInIntent(
                            R.id.app_shortcut_item_icon,
                            WidgetIntents.appShortcutFillInIntent(shortcut.component),
                        )
                        // Stable row id including the lap, unique per cell.
                        val itemId = ((lap + 1).toLong() shl 32) or index.toLong()
                        items.addItem(itemId, itemRv)
                    }
                }
            }
            rv.setRemoteAdapter(R.id.app_shortcut_list, items.build())
            rv.setPendingIntentTemplate(
                R.id.app_shortcut_list,
                WidgetIntents.appColumnTemplatePending(
                    context, WidgetRequestCodes.appColumnTemplate(widgetId),
                ),
            )
            // Scroll reset only when the caller flagged a changed column
            // signature; the target already accounts for setScrollPosition
            // bottom-aligning its item. See AppColumnRolling.scrollTarget.
            if (scrollTarget != null && loaded.isNotEmpty()) {
                rv.setScrollPosition(R.id.app_shortcut_list, scrollTarget)
            }
        } else {
            rv.setViewVisibility(R.id.button_all_apps, View.GONE)
            rv.setOnClickPendingIntent(R.id.button_all_apps, null)
            val emptyItems = RemoteViews.RemoteCollectionItems.Builder()
                .setHasStableIds(true)
                .setViewTypeCount(1)
                .build()
            rv.setRemoteAdapter(R.id.app_shortcut_list, emptyItems)
            rv.setPendingIntentTemplate(R.id.app_shortcut_list, null)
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
        16 -> R.id.row_schedule_time_16
        17 -> R.id.row_schedule_time_17
        18 -> R.id.row_schedule_time_18
        19 -> R.id.row_schedule_time_19
        20 -> R.id.row_schedule_time_20
        21 -> R.id.row_schedule_time_21
        22 -> R.id.row_schedule_time_22
        23 -> R.id.row_schedule_time_23
        24 -> R.id.row_schedule_time_24
        25 -> R.id.row_schedule_time_25
        26 -> R.id.row_schedule_time_26
        27 -> R.id.row_schedule_time_27
        28 -> R.id.row_schedule_time_28
        29 -> R.id.row_schedule_time_29
        30 -> R.id.row_schedule_time_30
        31 -> R.id.row_schedule_time_31
        32 -> R.id.row_schedule_time_32
        33 -> R.id.row_schedule_time_33
        34 -> R.id.row_schedule_time_34
        35 -> R.id.row_schedule_time_35
        36 -> R.id.row_schedule_time_36
        37 -> R.id.row_schedule_time_37
        38 -> R.id.row_schedule_time_38
        39 -> R.id.row_schedule_time_39
        40 -> R.id.row_schedule_time_40
        41 -> R.id.row_schedule_time_41
        42 -> R.id.row_schedule_time_42
        43 -> R.id.row_schedule_time_43
        44 -> R.id.row_schedule_time_44
        45 -> R.id.row_schedule_time_45
        46 -> R.id.row_schedule_time_46
        47 -> R.id.row_schedule_time_47
        48 -> R.id.row_schedule_time_48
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
        16 -> R.id.text_schedule_16_header
        17 -> R.id.text_schedule_17_header
        18 -> R.id.text_schedule_18_header
        19 -> R.id.text_schedule_19_header
        20 -> R.id.text_schedule_20_header
        21 -> R.id.text_schedule_21_header
        22 -> R.id.text_schedule_22_header
        23 -> R.id.text_schedule_23_header
        24 -> R.id.text_schedule_24_header
        25 -> R.id.text_schedule_25_header
        26 -> R.id.text_schedule_26_header
        27 -> R.id.text_schedule_27_header
        28 -> R.id.text_schedule_28_header
        29 -> R.id.text_schedule_29_header
        30 -> R.id.text_schedule_30_header
        31 -> R.id.text_schedule_31_header
        32 -> R.id.text_schedule_32_header
        33 -> R.id.text_schedule_33_header
        34 -> R.id.text_schedule_34_header
        35 -> R.id.text_schedule_35_header
        36 -> R.id.text_schedule_36_header
        37 -> R.id.text_schedule_37_header
        38 -> R.id.text_schedule_38_header
        39 -> R.id.text_schedule_39_header
        40 -> R.id.text_schedule_40_header
        41 -> R.id.text_schedule_41_header
        42 -> R.id.text_schedule_42_header
        43 -> R.id.text_schedule_43_header
        44 -> R.id.text_schedule_44_header
        45 -> R.id.text_schedule_45_header
        46 -> R.id.text_schedule_46_header
        47 -> R.id.text_schedule_47_header
        48 -> R.id.text_schedule_48_header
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
        16 -> R.id.row_schedule_16
        17 -> R.id.row_schedule_17
        18 -> R.id.row_schedule_18
        19 -> R.id.row_schedule_19
        20 -> R.id.row_schedule_20
        21 -> R.id.row_schedule_21
        22 -> R.id.row_schedule_22
        23 -> R.id.row_schedule_23
        24 -> R.id.row_schedule_24
        25 -> R.id.row_schedule_25
        26 -> R.id.row_schedule_26
        27 -> R.id.row_schedule_27
        28 -> R.id.row_schedule_28
        29 -> R.id.row_schedule_29
        30 -> R.id.row_schedule_30
        31 -> R.id.row_schedule_31
        32 -> R.id.row_schedule_32
        33 -> R.id.row_schedule_33
        34 -> R.id.row_schedule_34
        35 -> R.id.row_schedule_35
        36 -> R.id.row_schedule_36
        37 -> R.id.row_schedule_37
        38 -> R.id.row_schedule_38
        39 -> R.id.row_schedule_39
        40 -> R.id.row_schedule_40
        41 -> R.id.row_schedule_41
        42 -> R.id.row_schedule_42
        43 -> R.id.row_schedule_43
        44 -> R.id.row_schedule_44
        45 -> R.id.row_schedule_45
        46 -> R.id.row_schedule_46
        47 -> R.id.row_schedule_47
        48 -> R.id.row_schedule_48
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
        16 -> R.id.text_schedule_time_16
        17 -> R.id.text_schedule_time_17
        18 -> R.id.text_schedule_time_18
        19 -> R.id.text_schedule_time_19
        20 -> R.id.text_schedule_time_20
        21 -> R.id.text_schedule_time_21
        22 -> R.id.text_schedule_time_22
        23 -> R.id.text_schedule_time_23
        24 -> R.id.text_schedule_time_24
        25 -> R.id.text_schedule_time_25
        26 -> R.id.text_schedule_time_26
        27 -> R.id.text_schedule_time_27
        28 -> R.id.text_schedule_time_28
        29 -> R.id.text_schedule_time_29
        30 -> R.id.text_schedule_time_30
        31 -> R.id.text_schedule_time_31
        32 -> R.id.text_schedule_time_32
        33 -> R.id.text_schedule_time_33
        34 -> R.id.text_schedule_time_34
        35 -> R.id.text_schedule_time_35
        36 -> R.id.text_schedule_time_36
        37 -> R.id.text_schedule_time_37
        38 -> R.id.text_schedule_time_38
        39 -> R.id.text_schedule_time_39
        40 -> R.id.text_schedule_time_40
        41 -> R.id.text_schedule_time_41
        42 -> R.id.text_schedule_time_42
        43 -> R.id.text_schedule_time_43
        44 -> R.id.text_schedule_time_44
        45 -> R.id.text_schedule_time_45
        46 -> R.id.text_schedule_time_46
        47 -> R.id.text_schedule_time_47
        48 -> R.id.text_schedule_time_48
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
        16 -> R.id.text_schedule_16
        17 -> R.id.text_schedule_17
        18 -> R.id.text_schedule_18
        19 -> R.id.text_schedule_19
        20 -> R.id.text_schedule_20
        21 -> R.id.text_schedule_21
        22 -> R.id.text_schedule_22
        23 -> R.id.text_schedule_23
        24 -> R.id.text_schedule_24
        25 -> R.id.text_schedule_25
        26 -> R.id.text_schedule_26
        27 -> R.id.text_schedule_27
        28 -> R.id.text_schedule_28
        29 -> R.id.text_schedule_29
        30 -> R.id.text_schedule_30
        31 -> R.id.text_schedule_31
        32 -> R.id.text_schedule_32
        33 -> R.id.text_schedule_33
        34 -> R.id.text_schedule_34
        35 -> R.id.text_schedule_35
        36 -> R.id.text_schedule_36
        37 -> R.id.text_schedule_37
        38 -> R.id.text_schedule_38
        39 -> R.id.text_schedule_39
        40 -> R.id.text_schedule_40
        41 -> R.id.text_schedule_41
        42 -> R.id.text_schedule_42
        43 -> R.id.text_schedule_43
        44 -> R.id.text_schedule_44
        45 -> R.id.text_schedule_45
        46 -> R.id.text_schedule_46
        47 -> R.id.text_schedule_47
        48 -> R.id.text_schedule_48
        else -> null
    }
}
