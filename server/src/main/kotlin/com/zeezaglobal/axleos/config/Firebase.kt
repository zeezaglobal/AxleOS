package com.zeezaglobal.axleos.config

import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import java.io.FileInputStream

private const val APP_NAME = "axleos"

/**
 * The server's Firebase app, from the service-account key at [credentialsPath] (FIREBASE_CREDENTIALS).
 * Push (Cloud Messaging) and customer sign-in (Firebase Auth) share it.
 */
@Synchronized
fun firebaseApp(credentialsPath: String): FirebaseApp =
    FirebaseApp.getApps().firstOrNull { it.name == APP_NAME } ?: run {
        val credentials = FileInputStream(credentialsPath).use { GoogleCredentials.fromStream(it) }
        FirebaseApp.initializeApp(FirebaseOptions.builder().setCredentials(credentials).build(), APP_NAME)
    }
