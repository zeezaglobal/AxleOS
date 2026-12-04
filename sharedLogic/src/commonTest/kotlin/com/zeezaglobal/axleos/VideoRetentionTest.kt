package com.zeezaglobal.axleos

import com.zeezaglobal.axleos.api.VIDEO_RETENTION
import com.zeezaglobal.axleos.api.isVideoExpired
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

class VideoRetentionTest {

    private val now = 1_800_000_000_000L

    @Test
    fun retentionIsSevenDays() {
        assertTrue(VIDEO_RETENTION == 7.days)
    }

    @Test
    fun freshVideoIsNotExpired() {
        assertFalse(isVideoExpired(now, now))
        assertFalse(isVideoExpired(now - 6.days.inWholeMilliseconds, now))
    }

    @Test
    fun videoExpiresExactlyAtSevenDays() {
        assertTrue(isVideoExpired(now - VIDEO_RETENTION.inWholeMilliseconds, now))
        assertTrue(isVideoExpired(now - 8.days.inWholeMilliseconds, now))
    }
}
