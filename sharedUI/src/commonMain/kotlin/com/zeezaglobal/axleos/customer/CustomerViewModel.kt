package com.zeezaglobal.axleos.customer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zeezaglobal.axleos.api.CustomerJobView
import com.zeezaglobal.axleos.api.CustomerNotificationDto
import com.zeezaglobal.axleos.api.CustomerProfile
import com.zeezaglobal.axleos.api.MyVehicleDto
import com.zeezaglobal.axleos.api.RegisterDeviceRequest
import com.zeezaglobal.axleos.data.CustomerApi
import com.zeezaglobal.axleos.data.CustomerSession
import com.zeezaglobal.axleos.data.PhoneCodeResult
import com.zeezaglobal.axleos.data.PhoneVerifier
import com.zeezaglobal.axleos.data.PushClient
import com.zeezaglobal.axleos.data.SessionExpiredException
import com.zeezaglobal.axleos.data.TokenStore
import com.zeezaglobal.axleos.data.internationalPhone
import com.zeezaglobal.axleos.data.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface CustomerScreen {
    /** Checking for a saved session on launch. */
    data object Starting : CustomerScreen
    data object EnterPhone : CustomerScreen

    /** [resendInSeconds] counts down until another code can be asked for. */
    data class EnterCode(val phone: String, val resendInSeconds: Int) : CustomerScreen

    data class Home(
        val profile: CustomerProfile,
        val vehicles: List<MyVehicleDto> = emptyList(),
        /** Status updates and workshop announcements, newest first. */
        val notifications: List<CustomerNotificationDto> = emptyList(),
        /** Service jobs on the customer's vehicles: the mechanic's videos and quotes. Newest first. */
        val jobs: List<CustomerJobView> = emptyList(),
        val loading: Boolean = true,
        val loadError: String? = null,
        /** The notifications list is open over the vehicles. */
        val showingInbox: Boolean = false,
        /** A job is open over the vehicles. */
        val openJobId: String? = null,
    ) : CustomerScreen {
        val unread: Int get() = notifications.count { !it.read }
        val openJob: CustomerJobView? get() = openJobId?.let { id -> jobs.firstOrNull { it.id == id } }

        /** The vehicle's current (most recent) job. */
        fun jobFor(vehicleId: String): CustomerJobView? = jobs.firstOrNull { it.vehicleId == vehicleId }
    }
}

data class CustomerUiState(
    val screen: CustomerScreen = CustomerScreen.Starting,
    val busy: Boolean = false,
    val error: String? = null,
)

/**
 * The customer app: sign in with phone + SMS code, then see your vehicles and their updates.
 * With a [phoneVerifier] (Firebase Phone Auth on Android) Google sends and checks the code;
 * without one the AxleOS server texts it.
 */
class CustomerViewModel(
    api: CustomerApi,
    tokenStore: TokenStore,
    /** Where the server is; videos are served from here. */
    val serverUrl: String,
    private val push: PushClient,
    private val phoneVerifier: PhoneVerifier? = null,
) : ViewModel() {

    private val session = CustomerSession(api, tokenStore)
    private val _state = MutableStateFlow(CustomerUiState())
    val state: StateFlow<CustomerUiState> = _state.asStateFlow()
    private var countdown: Job? = null

    init {
        viewModelScope.launch {
            val profile = try {
                session.restore()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = userMessage(e, serverUrl)) }
                null
            }
            if (profile != null) goHome(profile) else _state.update { it.copy(screen = CustomerScreen.EnterPhone) }
        }
        // Android read the code from the SMS itself: sign in without typing it.
        phoneVerifier?.let { verifier ->
            viewModelScope.launch {
                verifier.autoVerified.collect { idToken ->
                    if (_state.value.screen is CustomerScreen.EnterCode) submit { signInWithFirebase(idToken) }
                }
            }
        }
        // A status update arriving while the app is open: show it straight away.
        viewModelScope.launch {
            push.received.collect { if (_state.value.screen is CustomerScreen.Home) refresh() }
        }
    }

    fun sendCode(phone: String) {
        if (phone.count(Char::isDigit) < 8) {
            _state.update { it.copy(error = "Enter your mobile number") }
            return
        }
        submit {
            val shown = if (phoneVerifier != null) internationalPhone(phone) else phone.trim()
            if (requestCode(shown, resend = false)) {
                _state.update { it.copy(busy = false, screen = CustomerScreen.EnterCode(shown, RESEND_SECONDS)) }
                startCountdown()
            }
        }
    }

    fun resendCode() {
        val screen = _state.value.screen as? CustomerScreen.EnterCode ?: return
        if (screen.resendInSeconds > 0) return
        submit {
            if (requestCode(screen.phone, resend = true)) {
                _state.update { it.copy(busy = false, screen = screen.copy(resendInSeconds = RESEND_SECONDS)) }
                startCountdown()
            }
        }
    }

    fun verify(code: String) {
        val screen = _state.value.screen as? CustomerScreen.EnterCode ?: return
        if (code.length != CODE_LENGTH) {
            _state.update { it.copy(error = "Enter the $CODE_LENGTH-digit code") }
            return
        }
        submit {
            if (phoneVerifier != null) {
                signInWithFirebase(phoneVerifier.verify(code))
            } else {
                val profile = session.verify(screen.phone, code)
                countdown?.cancel()
                goHome(profile)
            }
        }
    }

    /** Asks for a code. Returns false when the phone was verified straight away (and is now signed in). */
    private suspend fun requestCode(phone: String, resend: Boolean): Boolean {
        val verifier = phoneVerifier ?: run {
            session.requestCode(phone)
            return true
        }
        return when (val result = verifier.sendCode(phone, resend)) {
            PhoneCodeResult.CodeSent -> true
            is PhoneCodeResult.Verified -> {
                signInWithFirebase(result.idToken)
                false
            }
        }
    }

    private suspend fun signInWithFirebase(idToken: String) {
        val profile = session.signInWithFirebase(idToken)
        countdown?.cancel()
        goHome(profile)
    }

    fun changeNumber() {
        countdown?.cancel()
        _state.value = CustomerUiState(screen = CustomerScreen.EnterPhone)
    }

    /** Reloads the profile, vehicles and notifications. */
    fun refresh() {
        val home = _state.value.screen as? CustomerScreen.Home ?: return
        _state.update { it.copy(screen = home.copy(loading = true, loadError = null)) }
        viewModelScope.launch {
            try {
                val profile = session.profile()
                val vehicles = session.vehicles()
                val notifications = session.notifications()
                val jobs = session.jobs()
                _state.update { state ->
                    val current = state.screen as? CustomerScreen.Home ?: return@update state
                    state.copy(
                        screen = current.copy(profile = profile, vehicles = vehicles, notifications = notifications, jobs = jobs, loading = false),
                    )
                }
                if (home.showingInbox) markRead()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                session.logout()
                _state.value = CustomerUiState(screen = CustomerScreen.EnterPhone, error = e.message)
            } catch (e: Exception) {
                _state.update { state ->
                    val current = state.screen as? CustomerScreen.Home ?: return@update state
                    state.copy(screen = current.copy(loading = false, loadError = userMessage(e, serverUrl)))
                }
            }
        }
    }

    fun openJob(jobId: String) {
        val home = _state.value.screen as? CustomerScreen.Home ?: return
        _state.update { it.copy(screen = home.copy(openJobId = jobId, showingInbox = false), error = null) }
    }

    fun closeJob() {
        val home = _state.value.screen as? CustomerScreen.Home ?: return
        _state.update { it.copy(screen = home.copy(openJobId = null), error = null) }
    }

    /** Accepts the mechanic's quote, or asks for changes ([comment] says what). */
    fun respondToQuote(jobId: String, accept: Boolean, comment: String) {
        if (!accept && comment.isBlank()) {
            _state.update { it.copy(error = "Tell the mechanic what you'd like changed") }
            return
        }
        submit {
            val updated = session.respondToQuote(jobId, accept, comment.trim())
            // The answer also changes the vehicle's status note. The answer is already in,
            // so a failed reload is left for the next refresh.
            val vehicles = try {
                session.vehicles()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            _state.update { state ->
                val home = state.screen as? CustomerScreen.Home ?: return@update state.copy(busy = false)
                state.copy(
                    busy = false,
                    screen = home.copy(
                        jobs = home.jobs.map { if (it.id == updated.id) updated else it },
                        vehicles = vehicles ?: home.vehicles,
                    ),
                )
            }
        }
    }

    /** Opens the notifications list; everything in it counts as read from then on. */
    fun openInbox() {
        val home = _state.value.screen as? CustomerScreen.Home ?: return
        _state.update { it.copy(screen = home.copy(showingInbox = true)) }
        if (home.unread > 0) markRead()
    }

    fun closeInbox() {
        val home = _state.value.screen as? CustomerScreen.Home ?: return
        // Drop the unread highlight now that they've been seen.
        val seen = home.notifications.map { it.copy(read = true) }
        _state.update { it.copy(screen = home.copy(showingInbox = false, notifications = seen)) }
    }

    fun logout() {
        viewModelScope.launch {
            val pushToken = runCatching { push.token() }.getOrNull()
            session.logout(pushToken)
            _state.value = CustomerUiState(screen = CustomerScreen.EnterPhone)
        }
    }

    private fun goHome(profile: CustomerProfile) {
        _state.value = CustomerUiState(screen = CustomerScreen.Home(profile))
        refresh()
        registerForPush()
    }

    /** Best effort: the app works without push; the inbox still shows every update. */
    private fun registerForPush() {
        push.requestPermission()
        viewModelScope.launch {
            try {
                val token = push.token() ?: return@launch
                session.registerPush(RegisterDeviceRequest(token, push.platform))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Tried again on the next launch.
            }
        }
    }

    private fun markRead() {
        viewModelScope.launch {
            runCatching { session.markNotificationsRead() }
        }
    }

    private fun startCountdown() {
        countdown?.cancel()
        countdown = viewModelScope.launch {
            while (true) {
                delay(1_000)
                val screen = _state.value.screen as? CustomerScreen.EnterCode ?: break
                if (screen.resendInSeconds <= 0) break
                _state.update { it.copy(screen = screen.copy(resendInSeconds = screen.resendInSeconds - 1)) }
            }
        }
    }

    /** Runs a call, showing progress and errors. */
    private fun submit(action: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = userMessage(e, serverUrl)) }
            }
        }
    }

    override fun onCleared() {
        session.close()
    }

    companion object {
        const val CODE_LENGTH = 6
        private const val RESEND_SECONDS = 30
    }
}
