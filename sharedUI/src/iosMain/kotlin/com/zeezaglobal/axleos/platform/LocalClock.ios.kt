package com.zeezaglobal.axleos.platform

import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.localTimeZone

actual fun localUtcOffsetMillis(): Long = NSTimeZone.localTimeZone.secondsFromGMTForDate(NSDate()) * 1000L
