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
    fun specsDeriveRowsFromHeightAndShrinkAtLargeFontScale() {
        assertEquals(1, LayoutModel.specForSize(110.0, 110.0).scheduleRows)
        assertEquals(0, LayoutModel.specForSize(110.0, 55.0).scheduleRows)
        assertFalse(LayoutModel.specForSize(110.0, 55.0).showBotsLine)
        assertFalse(LayoutModel.specForSize(110.0, 55.0).showUsageLine)
        assertFalse(LayoutModel.specForSize(110.0, 110.0).showBotsLine)
        assertFalse(LayoutModel.specForSize(110.0, 110.0).showUsageLine)
        // Cover screen (cover and tall kinds) shows at most 3 schedule items in total.
        assertEquals(3, LayoutModel.specForSize(300.0, 450.0).scheduleRows)
        assertEquals(3, LayoutModel.specForSize(300.0, 650.0).scheduleRows)
        assertEquals(3, LayoutModel.specForSize(360.0, 700.0).scheduleRows)
        assertTrue(LayoutModel.specForSize(600.0, 700.0).scheduleRows >= 5)
        assertTrue(LayoutModel.specForSize(300.0, 450.0).showUsageLine)
        val normal = LayoutModel.specForSize(300.0, 450.0)
        val largeFont = LayoutModel.specForSize(300.0, 450.0, fontScale = 1.3f)
        assertTrue(largeFont.scheduleRows < normal.scheduleRows)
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
    fun scheduleRowsAtNormalFontScaleUnchangedOnEntries300dpAndUp() {
        // The detail line must not cost schedule rows at normal font scale.
        val expected = mapOf(
            (300.0 to 300.0) to 3,
            (300.0 to 450.0) to 3,
            (300.0 to 650.0) to 3,
            (600.0 to 400.0) to 5,
            (600.0 to 550.0) to 6,
            (600.0 to 700.0) to 7,
            (600.0 to 800.0) to 7,
        )
        for (entry in expected) {
            val size = entry.key
            assertEquals(
                "spec ${size.first}x${size.second}",
                entry.value,
                LayoutModel.specForSize(size.first, size.second).scheduleRows,
            )
        }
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
