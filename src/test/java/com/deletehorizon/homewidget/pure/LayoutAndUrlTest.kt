package com.deletehorizon.homewidget.pure

import com.deletehorizon.homewidget.data.DashboardClient
import com.deletehorizon.homewidget.data.FetchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutAndUrlTest {

    @Test
    fun sizeKindsForSpecSizes() {
        assertEquals(LayoutKind.COMPACT, LayoutModel.kindForSize(180.0, 110.0))
        assertEquals(LayoutKind.COVER, LayoutModel.kindForSize(380.0, 420.0))
        assertEquals(LayoutKind.TALL, LayoutModel.kindForSize(400.0, 820.0))
        assertEquals(LayoutKind.UNFOLDED, LayoutModel.kindForSize(740.0, 800.0))
        assertEquals(LayoutKind.UNFOLDED, LayoutModel.kindForSize(600.0, 300.0))
        assertEquals(LayoutKind.COMPACT, LayoutModel.kindForSize(250.0, 200.0))
    }

    @Test
    fun responsiveEntriesAreMinimumSizesAcrossWidthsAndHeights() {
        val widths = LayoutModel.entries.map { it.widthDp }.distinct().sorted()
        assertEquals(listOf(110.0, 300.0, 600.0), widths)
        val heights = LayoutModel.entries.map { it.heightDp }.distinct().sorted()
        assertTrue(heights.first() <= 55.0)
        assertTrue(heights.last() >= 800.0)
        assertTrue(heights.size >= 4)
    }

    /** Simulates the launcher rule: take the largest entry that fits inside the real widget. */
    private fun pickedKind(w: Double, h: Double): LayoutKind {
        val e = LayoutModel.entryForSize(w, h)
        return LayoutModel.kindForSize(e.widthDp, e.heightDp)
    }

    @Test
    fun largestFittingEntryMatchesRealisticSizes() {
        assertEquals(LayoutKind.COVER, pickedKind(340.0, 400.0))
        assertEquals(LayoutKind.TALL, pickedKind(360.0, 700.0))
        assertEquals(LayoutKind.TALL, pickedKind(411.0, 880.0))
        assertEquals(LayoutKind.UNFOLDED, pickedKind(620.0, 500.0))
        assertEquals(LayoutKind.UNFOLDED, pickedKind(750.0, 700.0))
        assertEquals(LayoutKind.UNFOLDED, pickedKind(840.0, 760.0))
        // The picked entry itself must fit inside the real widget.
        for ((w, h) in listOf(340.0 to 400.0, 360.0 to 700.0, 620.0 to 500.0, 750.0 to 700.0)) {
            val e = LayoutModel.entryForSize(w, h)
            assertTrue(e.widthDp <= w && e.heightDp <= h)
        }
    }

    @Test
    fun specsDeriveSectionFlagsFromHeight() {
        // Schedule rows are no longer a fixed cap in the spec; they are derived
        // from the remaining height by scheduleAvailableHeightDp (tested below).
        assertFalse(LayoutModel.specForSize(110.0, 55.0).showWeatherDetail)
        assertFalse(LayoutModel.specForSize(110.0, 110.0).showWeatherDetail)
    }

    private fun spaceInput(
        widthDp: Double,
        heightDp: Double,
        fontScale: Float = 1f,
        textSize: TextSizeSetting = TextSizeSetting.NORMAL,
        marginDp: Int = 20,
        showDateWeather: Boolean = true,
        showSchedule: Boolean = true,
        appRowVisible: Boolean = false,
        weatherDetailVisible: Boolean = heightDp >= 350.0,
    ) = LayoutModel.ScheduleSpaceInput(
        kind = LayoutModel.kindForSize(widthDp, heightDp),
        widthDp = widthDp,
        heightDp = heightDp,
        fontScale = fontScale,
        textSize = textSize,
        marginDp = marginDp,
        showSchedule = showSchedule,
        showDateWeather = showDateWeather,
        weatherRowVisible = showDateWeather && widthDp >= 200.0 && heightDp > 79.0,
        weatherDetailVisible = weatherDetailVisible,
        appRowVisible = appRowVisible,
    )

    @Test
    fun scheduleAvailableHeightGrowsWithHeight() {
        val at300 = LayoutModel.scheduleAvailableHeightDp(spaceInput(360.0, 300.0))
        val at500 = LayoutModel.scheduleAvailableHeightDp(spaceInput(360.0, 500.0))
        val at700 = LayoutModel.scheduleAvailableHeightDp(spaceInput(360.0, 700.0))
        val at840 = LayoutModel.scheduleAvailableHeightDp(spaceInput(360.0, 840.0))
        assertTrue("300dp available=$at300", at300 in 50.0..250.0)
        assertTrue("500dp available=$at500 should exceed 300dp", at500 > at300)
        assertTrue("700dp available=$at700 should exceed 500dp", at700 > at500)
        // A long cover screen leaves room for a full multi-day list.
        assertTrue("840dp available=$at840", at840 >= 600.0)
        // The tiniest entry leaves only 14dp after the fixed lines: less than
        // one header (24.5dp), so no schedule row can fit there.
        assertEquals(14.0, LayoutModel.scheduleAvailableHeightDp(spaceInput(110.0, 55.0)), 0.001)
        assertEquals(
            0.0,
            LayoutModel.scheduleAvailableHeightDp(
                spaceInput(360.0, 700.0, showSchedule = false),
            ),
            0.001,
        )
    }

    @Test
    fun scheduleAvailableHeightChargesBottomAppRowOnSingleColumnOnly() {
        val withoutRow = LayoutModel.scheduleAvailableHeightDp(spaceInput(360.0, 500.0))
        val withRow = LayoutModel.scheduleAvailableHeightDp(
            spaceInput(360.0, 500.0, appRowVisible = true),
        )
        assertEquals(
            LayoutModel.APP_ROW_TOTAL_DP,
            withoutRow - withRow,
            0.001,
        )
        // Unfolded: the row lives in the left column, schedule untouched.
        val unfoldedWithout = LayoutModel.scheduleAvailableHeightDp(spaceInput(750.0, 700.0))
        val unfoldedWith = LayoutModel.scheduleAvailableHeightDp(
            spaceInput(750.0, 700.0, appRowVisible = true),
        )
        assertEquals(unfoldedWithout, unfoldedWith, 0.001)
    }

    @Test
    fun scheduleAvailableHeightShrinksWithLargerText() {
        // Larger text makes the fixed date section taller (less available
        // height) and every schedule row taller (see scheduleRowHeights), so
        // both effects shrink what fits. The row-height side is asserted
        // directly here too.
        val h = 700.0
        val small = LayoutModel.scheduleAvailableHeightDp(
            spaceInput(360.0, h, textSize = TextSizeSetting.SMALL),
        )
        val normal = LayoutModel.scheduleAvailableHeightDp(
            spaceInput(360.0, h, textSize = TextSizeSetting.NORMAL),
        )
        val large = LayoutModel.scheduleAvailableHeightDp(
            spaceInput(360.0, h, textSize = TextSizeSetting.LARGE),
        )
        val font13 = LayoutModel.scheduleAvailableHeightDp(spaceInput(360.0, h, fontScale = 1.3f))
        val largeFont13 = LayoutModel.scheduleAvailableHeightDp(
            spaceInput(360.0, h, fontScale = 1.3f, textSize = TextSizeSetting.LARGE),
        )
        assertTrue("SMALL=$small NORMAL=$normal", small > normal)
        assertTrue("NORMAL=$normal LARGE=$large", normal > large)
        assertTrue("fontScale1.3=$font13 NORMAL=$normal", font13 < normal)
        assertTrue("large+1.3=$largeFont13 font1.3=$font13", largeFont13 < font13)
        fun itemDp(input: LayoutModel.ScheduleSpaceInput) =
            LayoutModel.scheduleRowHeights(input).itemDp
        assertTrue(itemDp(spaceInput(360.0, h, textSize = TextSizeSetting.SMALL)) < itemDp(spaceInput(360.0, h)))
        assertTrue(itemDp(spaceInput(360.0, h, fontScale = 1.3f)) > itemDp(spaceInput(360.0, h)))
        // The enlarged next row is charged above a normal item row.
        val heights = LayoutModel.scheduleRowHeights(spaceInput(360.0, h))
        assertTrue("next=${heights.nextItemDp} item=${heights.itemDp}", heights.nextItemDp > heights.itemDp)
        assertEquals(8.0, heights.headerGapDp, 0.001)
    }

    @Test
    fun scheduleAvailableHeightUsesHeightFreedByHiddenSections() {
        val h = 700.0
        val withDetail = LayoutModel.scheduleAvailableHeightDp(
            spaceInput(360.0, h, weatherDetailVisible = true),
        )
        val withoutDetail = LayoutModel.scheduleAvailableHeightDp(
            spaceInput(360.0, h, weatherDetailVisible = false),
        )
        assertTrue("no-detail=$withoutDetail with-detail=$withDetail", withoutDetail >= withDetail)
        val withoutDate = LayoutModel.scheduleAvailableHeightDp(
            spaceInput(360.0, h, showDateWeather = false, weatherDetailVisible = false),
        )
        assertTrue("no-date=$withoutDate with-date=$withDetail", withoutDate > withDetail)
        // Wider margin leaves less room.
        val wideMargin = LayoutModel.scheduleAvailableHeightDp(spaceInput(360.0, h, marginDp = 32))
        assertTrue("margin32=$wideMargin margin20=$withDetail", wideMargin < withDetail)
    }

    @Test
    fun scheduleAvailableHeightUnfoldedUsesOnlyScheduleColumn() {
        val withLeft = LayoutModel.scheduleAvailableHeightDp(
            spaceInput(750.0, 700.0),
        )
        val withoutLeft = LayoutModel.scheduleAvailableHeightDp(
            spaceInput(750.0, 700.0, weatherDetailVisible = false),
        )
        assertEquals(withLeft, withoutLeft, 0.001)
        // Only margins (2x20dp) and the schedule section margin (10dp) charged.
        assertEquals(650.0, withLeft, 0.001)
    }

    private fun appInput(
        widthDp: Double,
        heightDp: Double,
        enabled: Boolean = true,
        selectedCount: Int = 6,
        showSchedule: Boolean = true,
        fontScale: Float = 1f,
        textSize: TextSizeSetting = TextSizeSetting.NORMAL,
    ) = LayoutModel.AppRowInput(
        kind = LayoutModel.kindForSize(widthDp, heightDp),
        widthDp = widthDp,
        heightDp = heightDp,
        fontScale = fontScale,
        textSize = textSize,
        enabled = enabled,
        showSchedule = showSchedule,
        weatherRowVisible = heightDp > 79.0,
        weatherDetailVisible = heightDp >= 350.0,
        selectedCount = selectedCount,
    )

    @Test
    fun appShortcutsPlanWidthToggleAndHeight() {
        // Width gate (299 hides, 300 shows with cells >= 44dp) and the toggle.
        assertEquals(
            LayoutModel.AppRowPlan(false, 0),
            LayoutModel.appShortcutsPlan(appInput(299.0, 840.0)),
        )
        assertEquals(
            LayoutModel.AppRowPlan(false, 0),
            LayoutModel.appShortcutsPlan(appInput(360.0, 840.0, enabled = false)),
        )
        // 300dp wide: row width 300-40=260dp fits 5 cells (>=44dp each), so
        // at most 4 app icons plus the always-present all-apps cell.
        assertEquals(
            LayoutModel.AppRowPlan(true, 4),
            LayoutModel.appShortcutsPlan(appInput(300.0, 840.0)),
        )
        // 360dp wide: 320dp row fits 7 cells, all six icons show.
        assertEquals(
            LayoutModel.AppRowPlan(true, 6),
            LayoutModel.appShortcutsPlan(appInput(360.0, 840.0)),
        )
        val at500 = LayoutModel.appShortcutsPlan(appInput(360.0, 500.0))
        assertEquals(LayoutModel.AppRowPlan(true, 6), at500)
        assertEquals(
            LayoutModel.AppRowPlan(true, 6),
            LayoutModel.appShortcutsPlan(appInput(360.0, 300.0)),
        )
        // Short heights: the row hides when fixed lines + row + 3 schedule
        // rows do not fit (360x230 needs ~230.5dp; 360x260 fits).
        assertEquals(
            LayoutModel.AppRowPlan(false, 0),
            LayoutModel.appShortcutsPlan(appInput(360.0, 230.0)),
        )
        assertEquals(
            LayoutModel.AppRowPlan(false, 0),
            LayoutModel.appShortcutsPlan(appInput(360.0, 200.0)),
        )
        assertTrue(LayoutModel.appShortcutsPlan(appInput(360.0, 260.0)).visible)
        // With the schedule off, only fixed lines + the row must fit.
        assertEquals(
            LayoutModel.AppRowPlan(true, 6),
            LayoutModel.appShortcutsPlan(appInput(360.0, 200.0, showSchedule = false)),
        )
        // Nothing selected: the all-apps cell alone shows.
        assertEquals(
            LayoutModel.AppRowPlan(true, 0),
            LayoutModel.appShortcutsPlan(appInput(360.0, 840.0, selectedCount = 0)),
        )
        // Fewer selected than the width allows.
        assertEquals(
            3,
            LayoutModel.appShortcutsPlan(appInput(360.0, 840.0, selectedCount = 3)).iconCount,
        )
        assertEquals(
            0,
            LayoutModel.appShortcutsPlan(appInput(360.0, 840.0, selectedCount = 0)).iconCount,
        )
        // Unfolded widths are measured on the left column (44% of the inner
        // width): 600dp fits 4 icons, 750dp fits all 6.
        assertEquals(
            LayoutModel.AppRowPlan(true, 4),
            LayoutModel.appShortcutsPlan(appInput(600.0, 700.0)),
        )
        assertEquals(
            LayoutModel.AppRowPlan(true, 6),
            LayoutModel.appShortcutsPlan(appInput(750.0, 700.0)),
        )
        // Larger text no longer shrinks the icon count (that is width-driven
        // now); it can only hide the row at short heights.
        val largeText = LayoutModel.appShortcutsPlan(
            appInput(360.0, 500.0, fontScale = 1.3f, textSize = TextSizeSetting.LARGE),
        )
        assertEquals(at500, largeText)
        assertTrue(LayoutModel.appShortcutsPlan(appInput(360.0, 260.0)).visible)
        assertFalse(
            LayoutModel.appShortcutsPlan(appInput(360.0, 260.0, fontScale = 1.3f)).visible,
        )
    }

    @Test
    fun sizesForResponsiveFallsBackDedupesAndCaps() {
        assertEquals(LayoutModel.entries, LayoutModel.sizesForResponsive(null))
        assertEquals(LayoutModel.entries, LayoutModel.sizesForResponsive(emptyList()))
        assertEquals(
            LayoutModel.entries,
            LayoutModel.sizesForResponsive(listOf(SizeEntry(0.0, 100.0))),
        )
        val deduped = LayoutModel.sizesForResponsive(
            listOf(
                SizeEntry(360.0, 840.0),
                SizeEntry(360.0, 840.0),
                SizeEntry(750.0, 700.0),
            ),
        )
        assertEquals(
            listOf(SizeEntry(360.0, 840.0), SizeEntry(750.0, 700.0)),
            deduped,
        )
        // More than the RemoteViews map limit: capped, extremes kept.
        val many = (1..20).map { SizeEntry(100.0 + it, 100.0 + it * 10) }
        val capped = LayoutModel.sizesForResponsive(many)
        assertEquals(LayoutModel.MAX_RESPONSIVE_ENTRIES, capped.size)
        assertEquals(many.first(), capped.first())
        assertEquals(many.last(), capped.last())
    }

    @Test
    fun weatherDetailShownOnlyOnEntriesTallEnoughAtNormalFontScale() {
        assertFalse(LayoutModel.specForSize(110.0, 55.0).showWeatherDetail)
        assertFalse(LayoutModel.specForSize(110.0, 110.0).showWeatherDetail)
        assertFalse(LayoutModel.specForSize(110.0, 200.0).showWeatherDetail)
        assertFalse(LayoutModel.specForSize(300.0, 200.0).showWeatherDetail)
        assertFalse(LayoutModel.specForSize(600.0, 250.0).showWeatherDetail)
        // The 300dp-high cover entry is too short for the extra line at its key size.
        assertFalse(LayoutModel.specForSize(300.0, 300.0).showWeatherDetail)
        assertTrue(LayoutModel.specForSize(380.0, 420.0).showWeatherDetail)
        assertTrue(LayoutModel.specForSize(600.0, 400.0).showWeatherDetail)
        assertTrue(LayoutModel.specForSize(300.0, 450.0).showWeatherDetail)
        assertTrue(LayoutModel.specForSize(600.0, 700.0).showWeatherDetail)
    }

    @Test
    fun weatherDetailDroppedAtLargeFontScaleOnShorterEntries() {
        assertFalse(LayoutModel.specForSize(300.0, 300.0, fontScale = 1.3f).showWeatherDetail)
        assertFalse(LayoutModel.specForSize(600.0, 400.0, fontScale = 1.3f).showWeatherDetail)
        assertTrue(LayoutModel.specForSize(300.0, 450.0, fontScale = 1.3f).showWeatherDetail)
        assertTrue(LayoutModel.specForSize(600.0, 700.0, fontScale = 1.3f).showWeatherDetail)
    }

    @Test
    fun onlyHttpsUrlsOnConfiguredHostAreAllowed() {
        val base = "https://home-lab.example.com"
        assertTrue(UrlPolicy.isAllowedServerUrl("https://home-lab.example.com/trips/1", base))
        assertFalse(UrlPolicy.isAllowedServerUrl("http://home-lab.example.com/trips/1", base))
        assertFalse(UrlPolicy.isAllowedServerUrl("https://evil.example.com/trips/1", base))
        assertFalse(UrlPolicy.isAllowedServerUrl("https://user@home-lab.example.com/trips/1", base))
        assertFalse(UrlPolicy.isAllowedServerUrl("", base))
        assertFalse(UrlPolicy.isAllowedServerUrl(null, base))
        assertFalse(UrlPolicy.isAllowedServerUrl("https://home-lab.example.com/trips/1", "http://home-lab.example.com"))
    }

    @Test
    fun normalizeBaseUrlRequiresHttps() {
        assertEquals("https://home-lab.example.com", UrlPolicy.normalizeBaseUrl("https://home-lab.example.com/"))
        assertEquals(null, UrlPolicy.normalizeBaseUrl("http://home-lab.example.com"))
        assertEquals(null, UrlPolicy.normalizeBaseUrl("home-lab.example.com"))
        assertEquals(null, UrlPolicy.normalizeBaseUrl(""))
        assertEquals(null, UrlPolicy.normalizeBaseUrl(null))
    }

    @Test
    fun freshInstallDefaultsToEmptyBaseUrl() {
        assertEquals("", WidgetPrefs.DEFAULT_BASE_URL)
        assertEquals("", WidgetPrefs().baseUrl)
    }

    @Test
    fun tokenOnlyIsNotConfiguredAndMakesNoRequest() {
        // No usable address (or no token) must come back as not-configured
        // before any network attempt, never as offline/token-error.
        assertFalse(UrlPolicy.isConfigured("", "hwr_example"))
        assertFalse(UrlPolicy.isConfigured("https://home-lab.example.com", ""))
        assertFalse(UrlPolicy.isConfigured("https://home-lab.example.com", null))
        assertTrue(UrlPolicy.isConfigured("https://home-lab.example.com", "hwr_example"))
        assertEquals(
            FetchResult.NotConfigured,
            DashboardClient.fetch("", "hwr_example", 37.5665, 126.9780),
        )
        assertEquals(
            FetchResult.NotConfigured,
            DashboardClient.fetch("   ", "hwr_example", 37.5665, 126.9780),
        )
        assertEquals(
            FetchResult.NotConfigured,
            DashboardClient.fetch("https://home-lab.example.com", null, 37.5665, 126.9780),
        )
        assertEquals(
            FetchResult.NotConfigured,
            DashboardClient.fetch("https://home-lab.example.com", "", 37.5665, 126.9780),
        )
        assertEquals(FetchStatus.NOT_CONFIGURED, FetchResult.NotConfigured.status())
        assertEquals(
            "설정에서 서버와 토큰을 입력해 주세요",
            StateText.banner(
                FetchStatus.NOT_CONFIGURED, hasCache = false, fetchedAt = null,
                now = java.time.Instant.EPOCH,
            ),
        )
    }

    @Test
    fun emptyOrNonHttpsAddressHasSaveAndTestGuidance() {
        // Connection test: empty and non-https both get a Korean explanation.
        assertEquals(UrlPolicy.EMPTY_BASE_URL_MESSAGE, UrlPolicy.baseUrlMessageForTest(""))
        assertEquals(UrlPolicy.EMPTY_BASE_URL_MESSAGE, UrlPolicy.baseUrlMessageForTest(null))
        assertEquals(UrlPolicy.EMPTY_BASE_URL_MESSAGE, UrlPolicy.baseUrlMessageForTest("   "))
        assertEquals(
            UrlPolicy.INVALID_BASE_URL_MESSAGE,
            UrlPolicy.baseUrlMessageForTest("http://home-lab.example.com"),
        )
        assertEquals(
            UrlPolicy.INVALID_BASE_URL_MESSAGE,
            UrlPolicy.baseUrlMessageForTest("home-lab.example.com"),
        )
        assertEquals(null, UrlPolicy.baseUrlMessageForTest("https://home-lab.example.com"))
        // Save: empty address with a token is blocked with guidance, while
        // empty address and empty token (calendar-only use) may save.
        assertEquals(
            UrlPolicy.EMPTY_BASE_URL_WITH_TOKEN_MESSAGE,
            UrlPolicy.baseUrlMessageForSave("", hasToken = true),
        )
        assertEquals(null, UrlPolicy.baseUrlMessageForSave("", hasToken = false))
        assertEquals(null, UrlPolicy.baseUrlMessageForSave("   ", hasToken = false))
        assertEquals(
            UrlPolicy.INVALID_BASE_URL_MESSAGE,
            UrlPolicy.baseUrlMessageForSave("http://home-lab.example.com", hasToken = false),
        )
        assertEquals(null, UrlPolicy.baseUrlMessageForSave("https://home-lab.example.com/", hasToken = true))
    }

    @Test
    fun codecRoundTrip() {
        val events = listOf(
            DeviceEventRaw(1, "회의", java.time.Instant.parse("2026-12-24T00:00:00Z"), java.time.Instant.parse("2026-12-24T01:00:00Z"), false, 7, "sync-1", 1, 1, "서울", "itinerary-x@home-lab"),
            DeviceEventRaw(2, "휴가", java.time.Instant.parse("2026-12-25T00:00:00Z"), java.time.Instant.parse("2026-12-26T00:00:00Z"), true, 7),
        )
        val decoded = DeviceEventCodec.decode(DeviceEventCodec.encode(events))
        assertEquals(events, decoded)
        assertTrue(DeviceEventCodec.decode("not json").isEmpty())
        assertTrue(DeviceEventCodec.decode(null).isEmpty())
    }
}
