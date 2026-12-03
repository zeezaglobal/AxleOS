package com.zeezaglobal.axleos.platform

import androidx.compose.runtime.Composable

/** Handles the system Back gesture or button while [enabled]. */
@Composable
expect fun SystemBackHandler(enabled: Boolean = true, onBack: () -> Unit)
