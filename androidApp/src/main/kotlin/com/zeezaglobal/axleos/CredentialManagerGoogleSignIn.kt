package com.zeezaglobal.axleos

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.zeezaglobal.axleos.data.GoogleSignIn

/**
 * "Continue with Google" through Android's Credential Manager.
 *
 * @param webClientId the OAuth *web* client id: Google issues the ID token for it, and the server
 *   checks it (GOOGLE_CLIENT_IDS). An Android OAuth client for this package and signing key must
 *   also exist in the same Google Cloud project.
 */
class CredentialManagerGoogleSignIn(
    private val activity: Activity,
    private val webClientId: String,
) : GoogleSignIn {

    override suspend fun idToken(): String? {
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(webClientId).build())
            .build()
        val credential = try {
            CredentialManager.create(activity).getCredential(activity, request).credential
        } catch (_: GetCredentialCancellationException) {
            return null
        }
        if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            return GoogleIdTokenCredential.createFrom(credential.data).idToken
        }
        error("Google didn't return an ID token")
    }
}
