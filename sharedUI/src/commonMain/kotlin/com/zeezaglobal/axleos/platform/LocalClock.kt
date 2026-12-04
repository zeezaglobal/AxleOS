package com.zeezaglobal.axleos.platform

import kotlin.time.Clock

/** How far the phone's local time is ahead of UTC right now, in milliseconds. */
expect fun localUtcOffsetMillis(): Long

/** The phone's local wall-clock time, as milliseconds since 1970-01-01 00:00 local. */
fun localNowMillis(): Long = Clock.System.now().toEpochMilliseconds() + localUtcOffsetMillis()

/** Today on the phone, as days since 1970-01-01. */
fun localTodayEpochDay(): Long = localNowMillis().floorDiv(DAY_MILLIS)

/** Minutes since local midnight. */
fun localMinuteOfDay(): Int = (localNowMillis().mod(DAY_MILLIS) / 60_000).toInt()

const val DAY_MILLIS = 24 * 60 * 60 * 1000L
