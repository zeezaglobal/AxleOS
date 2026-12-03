package com.zeezaglobal.axleos

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform
