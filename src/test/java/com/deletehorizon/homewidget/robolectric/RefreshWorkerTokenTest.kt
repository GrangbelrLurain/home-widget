package com.deletehorizon.homewidget.robolectric

import android.content.Context
import com.deletehorizon.homewidget.data.CacheStore
import com.deletehorizon.homewidget.data.SettingsStore
import com.deletehorizon.homewidget.data.TokenLoadResult
import com.deletehorizon.homewidget.pure.FetchStatus
import com.deletehorizon.homewidget.pure.WidgetPrefs
import com.deletehorizon.homewidget.work.MAX_TOKEN_UNREADABLE_RETRIES
import com.deletehorizon.homewidget.work.WorkScheduler
import com.deletehorizon.homewidget.work.runRefresh
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [35])
class RefreshWorkerTokenTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("secure_token", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("widget_cache", Context.MODE_PRIVATE).edit().clear().commit()
        SettingsStore(context).save(WidgetPrefs(baseUrl = "https://example.com"))
    }

    @Test
    fun unreadableTokenKeepsPreviousStatusAndCacheAndRetries() {
        val cache = CacheStore(context)
        val fetchedAt = Instant.parse("2026-12-23T01:00:00Z")
        cache.saveGoodDashboard("""{"weather":null}""", fetchedAt)
        assertEquals(FetchStatus.OK, cache.fetchStatus)

        val retry = runBlocking {
            runRefresh(
                context = context,
                mode = WorkScheduler.MODE_FULL,
                runAttemptCount = 0,
                loadToken = { TokenLoadResult.Unreadable },
            )
        }

        assertTrue("unreadable token should ask WorkManager to retry", retry)
        assertEquals(FetchStatus.OK, cache.fetchStatus)
        assertEquals("""{"weather":null}""", cache.dashboardJson)
        assertEquals(fetchedAt, cache.dashboardFetchedAt)
    }

    @Test
    fun unreadableTokenRetriesAreBounded() {
        val cache = CacheStore(context)
        cache.saveGoodDashboard("""{"weather":null}""", Instant.parse("2026-12-23T01:00:00Z"))

        val retryBeforeLimit = runBlocking {
            runRefresh(
                context = context,
                mode = WorkScheduler.MODE_FULL,
                runAttemptCount = MAX_TOKEN_UNREADABLE_RETRIES - 1,
                loadToken = { TokenLoadResult.Unreadable },
            )
        }
        assertTrue(retryBeforeLimit)

        val retryAtLimit = runBlocking {
            runRefresh(
                context = context,
                mode = WorkScheduler.MODE_FULL,
                runAttemptCount = MAX_TOKEN_UNREADABLE_RETRIES,
                loadToken = { TokenLoadResult.Unreadable },
            )
        }
        assertFalse("retries must be bounded; the periodic pass takes over", retryAtLimit)
        assertEquals(FetchStatus.OK, cache.fetchStatus)
        assertEquals("""{"weather":null}""", cache.dashboardJson)
    }

    @Test
    fun noTokenIsNotConfiguredWithoutRetry() {
        val cache = CacheStore(context)
        cache.saveGoodDashboard("""{"weather":null}""", Instant.parse("2026-12-23T01:00:00Z"))

        val retry = runBlocking {
            runRefresh(
                context = context,
                mode = WorkScheduler.MODE_FULL,
                runAttemptCount = 0,
                loadToken = { TokenLoadResult.NoToken },
            )
        }

        assertFalse(retry)
        assertEquals(FetchStatus.NOT_CONFIGURED, cache.fetchStatus)
        // The cached dashboard body itself is still never overwritten by a failed pass.
        assertEquals("""{"weather":null}""", cache.dashboardJson)
    }

    private fun setMarker(cache: CacheStore, runId: String): Instant {
        val started = Instant.parse("2026-12-23T01:00:00Z")
        cache.refreshStartedAt = started
        cache.refreshRunId = runId
        return started
    }

    @Test
    fun nonManualPassDoesNotClearManualRefreshMarker() {
        val cache = CacheStore(context)
        val started = setMarker(cache, "manual-1")
        val retry = runBlocking {
            runRefresh(
                context = context,
                mode = WorkScheduler.MODE_CALENDAR,
                runAttemptCount = 0,
                runId = null,
            )
        }
        assertFalse(retry)
        assertEquals(started, cache.refreshStartedAt)
        assertEquals("manual-1", cache.refreshRunId)
    }

    @Test
    fun manualOwnerPassClearsItsOwnMarker() {
        val cache = CacheStore(context)
        setMarker(cache, "manual-1")
        runBlocking {
            runRefresh(
                context = context,
                mode = WorkScheduler.MODE_CALENDAR,
                runAttemptCount = 0,
                runId = "manual-1",
            )
        }
        assertEquals(null, cache.refreshStartedAt)
        assertEquals(null, cache.refreshRunId)
    }

    @Test
    fun supersededManualPassDoesNotClearNewerMarker() {
        val cache = CacheStore(context)
        val started = setMarker(cache, "manual-2")
        runBlocking {
            runRefresh(
                context = context,
                mode = WorkScheduler.MODE_CALENDAR,
                runAttemptCount = 0,
                runId = "manual-1",
            )
        }
        assertEquals(started, cache.refreshStartedAt)
        assertEquals("manual-2", cache.refreshRunId)
    }

    @Test
    fun saveRefreshMarkerStoresStartAndRunIdTogether() {
        val cache = CacheStore(context)
        val started = Instant.parse("2026-12-23T01:00:00Z")
        cache.saveRefreshMarker(started, "manual-atomic")
        assertEquals(started, cache.refreshStartedAt)
        assertEquals("manual-atomic", cache.refreshRunId)
    }
}
