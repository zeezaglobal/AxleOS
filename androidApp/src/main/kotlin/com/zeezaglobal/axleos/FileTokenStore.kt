package com.zeezaglobal.axleos

import android.content.Context
import com.zeezaglobal.axleos.data.TokenStore
import java.io.File

/**
 * Saves the refresh token in the app's private no-backup folder: other apps can't read it,
 * and it isn't copied to cloud backups or to a new phone.
 */
class FileTokenStore(context: Context) : TokenStore {
    private val file = File(context.noBackupFilesDir, "refresh_token")

    override fun loadRefreshToken(): String? =
        file.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }

    override fun saveRefreshToken(token: String?) {
        if (token == null) file.delete() else file.writeText(token)
    }
}
