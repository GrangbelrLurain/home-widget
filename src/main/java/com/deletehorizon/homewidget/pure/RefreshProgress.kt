package com.deletehorizon.homewidget.pure

import java.time.Duration
import java.time.Instant

/**
 * How long the widget shows the refresh progress indicator. The timestamp
 * is persisted when a manual refresh starts, so even if the worker dies
 * before finishing, renders at least 30 seconds later show the refresh
 * icon again instead of a stuck spinner.
 */
object RefreshProgress {

    const val TIMEOUT_SECONDS = 30L

    fun isActive(startedAt: Instant?, now: Instant): Boolean {
        val started = startedAt ?: return false
        if (now.isBefore(started)) return false
        return Duration.between(started, now).compareTo(
            Duration.ofSeconds(TIMEOUT_SECONDS),
        ) < 0
    }
}
