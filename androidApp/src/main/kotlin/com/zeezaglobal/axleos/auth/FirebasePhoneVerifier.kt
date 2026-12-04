package com.zeezaglobal.axleos.auth

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.zeezaglobal.axleos.data.PhoneCodeResult
import com.zeezaglobal.axleos.data.PhoneVerificationException
import com.zeezaglobal.axleos.data.PhoneVerifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Firebase Phone Auth: Google sends the sign-in code by SMS and checks it. The app then hands the
 * Firebase ID token to the AxleOS server, which reads the verified number from it. The Firebase
 * session itself isn't kept: the app signs out of Firebase right after and uses AxleOS tokens.
 *
 * It outlives activities (the view model keeps it), so it reaches the showing activity through
 * [attach], which Firebase needs for its reCAPTCHA fallback.
 */
class FirebasePhoneVerifier private constructor() : PhoneVerifier {
    private val auth = FirebaseAuth.getInstance()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var verificationId: String? = null
    private var resendToken: PhoneAuthProvider.ForceResendingToken? = null
    private val autoTokens = MutableSharedFlow<String>(extraBufferCapacity = 1)

    override val autoVerified: Flow<String> = autoTokens

    override suspend fun sendCode(phone: String, resend: Boolean): PhoneCodeResult {
        val activity = currentActivity?.get() ?: throw PhoneVerificationException("Open the app and try again.")
        return suspendCancellableCoroutine { continuation ->
            val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onCodeSent(id: String, token: PhoneAuthProvider.ForceResendingToken) {
                    verificationId = id
                    resendToken = token
                    if (continuation.isActive) continuation.resume(PhoneCodeResult.CodeSent)
                }

                // Android read the SMS itself (or the number was verified instantly).
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    scope.launch {
                        val idToken = try {
                            idTokenFor(credential)
                        } catch (e: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(e) else Log.w(TAG, "Auto sign-in failed", e)
                            return@launch
                        }
                        if (continuation.isActive) continuation.resume(PhoneCodeResult.Verified(idToken)) else autoTokens.tryEmit(idToken)
                    }
                }

                override fun onVerificationFailed(e: FirebaseException) {
                    Log.w(TAG, "Phone verification failed", e)
                    if (continuation.isActive) continuation.resumeWithException(friendly(e))
                }
            }
            val options = PhoneAuthOptions.newBuilder(auth)
                .setPhoneNumber(phone)
                .setTimeout(60L, TimeUnit.SECONDS)
                .setActivity(activity)
                .setCallbacks(callbacks)
            if (resend) resendToken?.let(options::setForceResendingToken)
            PhoneAuthProvider.verifyPhoneNumber(options.build())
        }
    }

    override suspend fun verify(code: String): String {
        val id = verificationId ?: throw PhoneVerificationException("Ask for a new code.")
        return idTokenFor(PhoneAuthProvider.getCredential(id, code))
    }

    private suspend fun idTokenFor(credential: PhoneAuthCredential): String {
        try {
            val user = auth.signInWithCredential(credential).await().user
                ?: throw PhoneVerificationException("Sign-in didn't go through. Try again.")
            val token = user.getIdToken(true).await().token
                ?: throw PhoneVerificationException("Sign-in didn't go through. Try again.")
            verificationId = null
            return token
        } catch (e: FirebaseException) {
            throw friendly(e)
        } finally {
            // AxleOS keeps its own session; the Firebase one isn't needed after this.
            auth.signOut()
        }
    }

    private fun friendly(e: Exception): PhoneVerificationException = PhoneVerificationException(
        when (e) {
            is FirebaseAuthInvalidCredentialsException ->
                if (e.errorCode == "ERROR_INVALID_PHONE_NUMBER") "Check your mobile number" else "That code is wrong or has expired"
            is FirebaseTooManyRequestsException -> "Too many tries from this phone. Try again later."
            is FirebaseNetworkException -> "No internet connection. Check it and try again."
            else -> "We couldn't send the code. Please try again in a minute."
        },
        e,
    )

    companion object {
        private const val TAG = "AxlePhoneAuth"
        private var currentActivity: WeakReference<Activity>? = null
        private var instance: FirebasePhoneVerifier? = null

        /**
         * The app's verifier, or null when this build has no google-services.json: the app then
         * asks the AxleOS server to text the code instead.
         */
        fun create(context: Context): FirebasePhoneVerifier? {
            if (FirebaseApp.getApps(context).isEmpty()) return null
            return instance ?: FirebasePhoneVerifier().also { instance = it }
        }

        /** Call in the activity's onCreate. */
        fun attach(activity: ComponentActivity) {
            val ref = WeakReference<Activity>(activity)
            currentActivity = ref
            activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) {
                    if (currentActivity === ref) currentActivity = null
                }
            })
        }
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        val error = task.exception
        when {
            error != null -> continuation.resumeWithException(error)
            task.isCanceled -> continuation.cancel()
            else -> continuation.resume(task.result)
        }
    }
}
