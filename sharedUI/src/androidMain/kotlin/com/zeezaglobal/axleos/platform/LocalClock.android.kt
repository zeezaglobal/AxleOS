package com.zeezaglobal.axleos.platform

import java.util.TimeZone

actual fun localUtcOffsetMillis(): Long = TimeZone.getDefault().getOffset(System.currentTimeMillis()).toLong()
