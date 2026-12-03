package com.zeezaglobal.axleos.platform

import androidx.compose.runtime.Composable

/** iOS has no system Back button; screens show their own back links instead. */
@Composable
actual fun SystemBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit
