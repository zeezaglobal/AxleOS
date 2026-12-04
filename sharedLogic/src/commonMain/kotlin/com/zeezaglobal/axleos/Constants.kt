package com.zeezaglobal.axleos

import kotlin.js.JsExport

const val SERVER_PORT = 8080

/**
 * The version every AxleOS app shows — Android, iOS and web all read this one value.
 * It matches Android versionName and iOS MARKETING_VERSION (both "1.0"); change it here
 * and the displayed version changes everywhere. The store-facing fields themselves can't
 * read this constant without build-time hacks, so bump those by hand when this changes.
 * @JsExport makes it visible to the web app, which imports it from the sharedLogic JS library.
 */
@JsExport
val APP_VERSION = "1.0"
