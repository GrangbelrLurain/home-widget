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
        // from the remaining height by scheduleRowBudget (tested below).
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
        weatherDetailVisible: Boolean = heightDp >= 350.0,
    ) = LayoutModel.ScheduleSpaceInput(
        kind = LayoutModel.kindForSize(widthDp, heightDp),
        widthDp = widthDp,
        heightDp = heightDp,
        fontScale = fontScale,
        textSize = textSize,
        marginDp = marginDp,
        showDateWeather = showDateWeather,
        weatherRowVisible = showDateWeather && widthDp >= 200.0 && heightDp > 79.0,
        weatherDetailVisible = weatherDetailVisible,
    )

    @Test
    fun scheduleRowBudgetGrowsWithHeightAndCapsAtSlots() {
        val at300 = LayoutModel.scheduleRowBudget(spaceInput(360.0, 300.0))
        val at500 = LayoutModel.scheduleRowBudget(spaceInput(360.0, 500.0))
        val at700 = LayoutModel.scheduleRowBudget(spaceInput(360.0, 700.0))
        val at840 = LayoutModel.scheduleRowBudget(spaceInput(360.0, 840.0))
        assertTrue("300dp budget=$at300", at300 in 1..10)
        assertTrue("500dp budget=$at500 should exceed 300dp", at500 > at300)
        assertTrue("700dp budget=$at700 should exceed 500dp", at700 > at500)
        // A long cover screen holds a full multi-day list (21 items + headers).
        assertTrue("840dp budget=$at840", at840 >= 25)
        assertEquals(
            LayoutModel.MAX_SCHEDULE_SLOTS,
            LayoutModel.scheduleRowBudget(spaceInput(360.0, 2000.0)),
        )
        assertEquals(0, LayoutModel.scheduleRowBudget(spaceInput(110.0, 55.0)))
        assertEquals(
            0,
            LayoutModel.scheduleRowBudget(
                spaceInput(360.0, 700.0).copy(showSchedule = false),
            ),
        )
    }

    @Test
    fun scheduleRowBudgetShrinksWithLargerText() {
        val h = 700.0
        val small = LayoutModel.scheduleRowBudget(
            spaceInput(360.0, h, textSize = TextSizeSetting.SMALL),
        )
        val normal = LayoutModel.scheduleRowBudget(
            spaceInput(360.0, h, textSize = TextSizeSetting.NORMAL),
        )
        val large = LayoutModel.scheduleRowBudget(
            spaceInput(360.0, h, textSize = TextSizeSetting.LARGE),
        )
        val font13 = LayoutModel.scheduleRowBudget(spaceInput(360.0, h, fontScale = 1.3f))
        val largeFont13 = LayoutModel.scheduleRowBudget(
            spaceInput(360.0, h, fontScale = 1.3f, textSize = TextSizeSetting.LARGE),
        )
        assertTrue("SMALL=$small NORMAL=$normal", small > normal)
        assertTrue("NORMAL=$normal LARGE=$large", normal > large)
        assertTrue("fontScale1.3=$font13 NORMAL=$normal", font13 < normal)
        assertTrue("large+1.3=$largeFont13 font1.3=$font13", largeFont13 < font13)
    }

    @Test
    fun scheduleRowBudgetUsesHeightFreedByHiddenSections() {
        val h = 700.0
        val withDetail = LayoutModel.scheduleRowBudget(
            spaceInput(360.0, h, weatherDetailVisible = true),
        )
        val withoutDetail = LayoutModel.scheduleRowBudget(
            spaceInput(360.0, h, weatherDetailVisible = false),
        )
        assertTrue("no-detail=$withoutDetail with-detail=$withDetail", withoutDetail >= withDetail)
        val withoutDate = LayoutModel.scheduleRowBudget(
            spaceInput(360.0, h, showDateWeather = false, weatherDetailVisible = false),
        )
        assertTrue("no-date=$withoutDate with-date=$withDetail", withoutDate > withDetail)
        // Wider margin leaves less room.
        val wideMargin = LayoutModel.scheduleRowBudget(spaceInput(360.0, h, marginDp = 32))
        assertTrue("margin32=$wideMargin margin20=$withDetail", wideMargin < withDetail)
    }

    @Test
    fun scheduleRowBudgetUnfoldedUsesOnlyScheduleColumn() {
        val withLeft = LayoutModel.scheduleRowBudget(
            spaceInput(750.0, 700.0),
        )
        val withoutLeft = LayoutModel.scheduleRowBudget(
            spaceInput(750.0, 700.0, weatherDetailVisible = false),
        )
        assertEquals(withLeft, withoutLeft)
        assertTrue("unfolded 750x700 budget=$withLeft", withLeft >= 20)
    }

    private fun appInput(
        widthDp: Double,
        heightDp: Double,
        enabled: Boolean = true,
        selectedCount: Int = 6,
        fontScale: Float = 1f,
        textSize: TextSizeSetting = TextSizeSetting.NORMAL,
    ) = LayoutModel.AppColumnInput(
        kind = LayoutModel.kindForSize(widthDp, heightDp),
        widthDp = widthDp,
        heightDp = heightDp,
        fontScale = fontScale,
        textSize = textSize,
        enabled = enabled,
        weatherRowVisible = heightDp > 79.0,
        weatherDetailVisible = heightDp >= 350.0,
        selectedCount = selectedCount,
    )

    @Test
    fun appShortcutsPlanWidthToggleAndHeight() {
        // Width gate and the user toggle.
        assertEquals(
            LayoutModel.AppColumnPlan(false, 0),
            LayoutModel.appShortcutsPlan(appInput(299.0, 700.0)),
        )
        assertEquals(
            LayoutModel.AppColumnPlan(false, 0),
            LayoutModel.appShortcutsPlan(appInput(360.0, 700.0, enabled = false)),
        )
        // Tall widgets fit all six icons; short ones shrink the count but the
        // plan stays visible (the 전체 앱 button remains).
        assertEquals(
            LayoutModel.AppColumnPlan(true, 6),
            LayoutModel.appShortcutsPlan(appInput(360.0, 840.0)),
        )
        val at500 = LayoutModel.appShortcutsPlan(appInput(360.0, 500.0))
        assertEquals(LayoutModel.AppColumnPlan(true, 6), at500)
        val at300 = LayoutModel.appShortcutsPlan(appInput(360.0, 300.0))
        assertTrue("300dp plan=$at300", at300.visible && at300.iconCount < at500.iconCount)
        // Nothing selected: button only.
        assertEquals(
            LayoutModel.AppColumnPlan(true, 0),
            LayoutModel.appShortcutsPlan(appInput(360.0, 840.0, selectedCount = 0)),
        )
        // Fewer selected than slots.
        assertEquals(
            2,
            LayoutModel.appShortcutsPlan(appInput(360.0, 840.0, selectedCount = 2)).iconCount,
        )
        // Larger text prices the date section taller, so fewer icons fit.
        val largeText = LayoutModel.appShortcutsPlan(
            appInput(360.0, 500.0, fontScale = 1.3f, textSize = TextSizeSetting.LARGE),
        )
        assertTrue("large=$largeText normal=$at500", largeText.iconCount <= at500.iconCount)
        // Unfolded: the left date/weather column does not compete.
        val unfolded = LayoutModel.appShortcutsPlan(appInput(750.0, 700.0))
        assertEquals(LayoutModel.AppColumnPlan(true, 6), unfolded)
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
