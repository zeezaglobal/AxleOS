package com.zeezaglobal.axleos.customer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zeezaglobal.axleos.api.AppointmentDto
import com.zeezaglobal.axleos.api.AppointmentStatus
import com.zeezaglobal.axleos.api.BookAppointmentRequest
import com.zeezaglobal.axleos.api.CustomerJobView
import com.zeezaglobal.axleos.api.CustomerNotificationDto
import com.zeezaglobal.axleos.api.CustomerProfile
import com.zeezaglobal.axleos.api.MyVehicleDto
import com.zeezaglobal.axleos.api.RegisterDeviceRequest
import com.zeezaglobal.axleos.data.ApiException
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
    data class SignIn(val email: String = "") : CustomerScreen
    data class SignUp(val email: String = "") : CustomerScreen

    /** The code we emailed to confirm a new account. [resendInSeconds] counts down until another can be asked for. */
    data class VerifyEmail(val email: String, val resendInSeconds: Int) : CustomerScreen
    data class ForgotPassword(val email: String) : CustomerScreen

    /** Enter the emailed reset code and a new password. */
    data class ResetPassword(val email: String, val resendInSeconds: Int) : CustomerScreen

    /** Signing in with a mobile number instead of email. */
    data object EnterPhone : CustomerScreen

    /** The code texted to [phone]. */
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
        /** Upcoming service appointments (including cancelled and declined ones), soonest first. */
        val appointments: List<AppointmentDto> = emptyList(),
        /** Booking the next service for this vehicle, over the vehicles. */
        val bookingVehicleId: String? = null,
        /** A short confirmation shown on the vehicles list, e.g. after booking. */
        val notice: String? = null,
    ) : CustomerScreen {
        val unread: Int get() = notifications.count { !it.read }
        val openJob: CustomerJobView? get() = openJobId?.let { id -> jobs.firstOrNull { it.id == id } }

        /** The vehicle's current (most recent) job. */
        fun jobFor(vehicleId: String): CustomerJobView? = jobs.firstOrNull { it.vehicleId == vehicleId }

        /** The vehicle's requested or confirmed appointment, if any. */
        fun appointmentFor(vehicleId: String): AppointmentDto? =
            appointments.firstOrNull { it.vehicleId == vehicleId && it.status.isActive }

        /** The workshop's latest decline for this vehicle, while there's nothing booked in its place. */
        fun declinedFor(vehicleId: String): AppointmentDto? =
            if (appointmentFor(vehicleId) != null) null
            else appointments.filter { it.vehicleId == vehicleId && it.status == AppointmentStatus.DECLINED }
                .maxByOrNull { it.updatedAt }

        val bookingVehicle: MyVehicleDto? get() = bookingVehicleId?.let { id -> vehicles.firstOrNull { it.id == id } }
    }
}

data class CustomerUiState(
    val screen: CustomerScreen = CustomerScreen.Starting,
    val busy: Boolean = false,
    val error: String? = null,
)

/**
 * The customer app: sign in with email and password, Google, or a mobile number, then see your
 * vehicles and their updates. For a mobile number, a [phoneVerifier] (Firebase Phone Auth on
 * Android) sends and checks the code; without one the AxleOS server texts it.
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
    private val _googleEnabled = MutableStateFlow(false)

    /** The server accepts Google sign-in. The button also needs Google on the phone. */
    val googleEnabled: StateFlow<Boolean> = _googleEnabled.asStateFlow()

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
            if (profile != null) goHome(profile) else _state.update { it.copy(screen = CustomerScreen.SignIn()) }
        }
        viewModelScope.launch { _googleEnabled.value = session.googleEnabled() }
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

    fun login(email: String, password: String) {
        if (!validEmail(email) || password.isEmpty()) {
            _state.update { it.copy(error = "Enter your email and password") }
            return
        }
        submit {
            try {
                goHome(session.login(email, password))
            } catch (e: ApiException) {
                if (e.code != EMAIL_NOT_VERIFIED) throw e
                // The server just emailed a code (unless it sent one a moment ago).
                showCodeScreen(CustomerScreen.VerifyEmail(email.trim(), RESEND_SECONDS), e.message)
            }
        }
    }

    fun signUp(name: String, email: String, password: String) {
        val error = when {
            name.isBlank() -> "Enter your name"
            !validEmail(email) -> "Enter a valid email"
            password.length < MIN_PASSWORD -> "Use at least $MIN_PASSWORD characters for the password"
            else -> null
        }
        if (error != null) {
            _state.update { it.copy(error = error) }
            return
        }
        submit {
            session.signUp(name, email, password)
            showCodeScreen(CustomerScreen.VerifyEmail(email.trim(), RESEND_SECONDS))
        }
    }

    fun verifyEmail(code: String) {
        val screen = _state.value.screen as? CustomerScreen.VerifyEmail ?: return
        if (code.length != CODE_LENGTH) {
            _state.update { it.copy(error = "Enter the $CODE_LENGTH-digit code") }
            return
        }
        submit {
            val profile = session.verifyEmail(screen.email, code)
            countdown?.cancel()
            goHome(profile)
        }
    }

    /** Another code, on the confirm or reset screen. */
    fun resendCode() {
        when (val screen = _state.value.screen) {
            is CustomerScreen.VerifyEmail -> if (screen.resendInSeconds == 0) submit {
                session.resendCode(screen.email)
                showCodeScreen(screen.copy(resendInSeconds = RESEND_SECONDS), "We sent a new code.")
            }
            is CustomerScreen.ResetPassword -> if (screen.resendInSeconds == 0) submit {
                session.forgotPassword(screen.email)
                showCodeScreen(screen.copy(resendInSeconds = RESEND_SECONDS), "We sent a new code.")
            }
            is CustomerScreen.EnterCode -> if (screen.resendInSeconds == 0) submit {
                if (requestPhoneCode(screen.phone, resend = true)) {
                    showCodeScreen(screen.copy(resendInSeconds = RESEND_SECONDS), "We sent a new code.")
                }
            }
            else -> Unit
        }
    }

    fun sendResetCode(email: String) {
        if (!validEmail(email)) {
            _state.update { it.copy(error = "Enter a valid email") }
            return
        }
        submit {
            session.forgotPassword(email)
            showCodeScreen(CustomerScreen.ResetPassword(email.trim(), RESEND_SECONDS))
        }
    }

    fun resetPassword(code: String, newPassword: String) {
        val screen = _state.value.screen as? CustomerScreen.ResetPassword ?: return
        val error = when {
            code.length != CODE_LENGTH -> "Enter the $CODE_LENGTH-digit code"
            newPassword.length < MIN_PASSWORD -> "Use at least $MIN_PASSWORD characters for the password"
            else -> null
        }
        if (error != null) {
            _state.update { it.copy(error = error) }
            return
        }
        submit {
            val profile = session.resetPassword(screen.email, code, newPassword)
            countdown?.cancel()
            goHome(profile)
        }
    }

    /** Texts a sign-in code to [phone]. */
    fun sendPhoneCode(phone: String) {
        if (phone.count(Char::isDigit) < 8) {
            _state.update { it.copy(error = "Enter your mobile number") }
            return
        }
        submit {
            val shown = if (phoneVerifier != null) internationalPhone(phone) else phone.trim()
            if (requestPhoneCode(shown, resend = false)) showCodeScreen(CustomerScreen.EnterCode(shown, RESEND_SECONDS))
        }
    }

    fun verifyPhone(code: String) {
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
    private suspend fun requestPhoneCode(phone: String, resend: Boolean): Boolean {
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

    /** [idToken] from Google's account picker. */
    fun signInWithGoogle(idToken: String) {
        submit { goHome(session.signInWithGoogle(idToken)) }
    }

    /** Google's picker failed on the phone (not a closed picker: that's no error). */
    fun googleFailed(message: String?) {
        _state.update { it.copy(busy = false, error = "Google sign-in didn't work" + (message?.let { ": $it" } ?: ".")) }
    }

    fun showSignIn(email: String = "") = show(CustomerScreen.SignIn(email))

    fun showSignUp(email: String = "") = show(CustomerScreen.SignUp(email))

    fun showForgotPassword(email: String = "") = show(CustomerScreen.ForgotPassword(email))

    fun showPhoneSignIn() = show(CustomerScreen.EnterPhone)

    /** From the code screen back to typing the number. */
    fun changeNumber() = show(CustomerScreen.EnterPhone)

    /** Back from a form: everything else goes back to signing in. */
    fun back() {
        val email = when (val screen = _state.value.screen) {
            is CustomerScreen.SignUp -> screen.email
            is CustomerScreen.VerifyEmail -> screen.email
            is CustomerScreen.ForgotPassword -> screen.email
            is CustomerScreen.ResetPassword -> screen.email
            else -> ""
        }
        showSignIn(email)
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
                // A server from before appointments has no such endpoint: show none rather than failing.
                val appointments = try {
                    session.appointments()
                } catch (e: ApiException) {
                    if (e.status != 404) throw e
                    emptyList()
                }
                _state.update { state ->
                    val current = state.screen as? CustomerScreen.Home ?: return@update state
                    state.copy(
                        screen = current.copy(
                            profile = profile, vehicles = vehicles, notifications = notifications, jobs = jobs,
                            appointments = appointments, loading = false,
                        ),
                    )
                }
                if (home.showingInbox) markRead()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                session.logout()
                _state.value = CustomerUiState(screen = CustomerScreen.SignIn(), error = e.message)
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

    /** Opens the form to book [vehicleId]'s next service. */
    fun startBooking(vehicleId: String) {
        val home = _state.value.screen as? CustomerScreen.Home ?: return
        _state.update { it.copy(screen = home.copy(bookingVehicleId = vehicleId, openJobId = null, showingInbox = false, notice = null), error = null) }
    }

    fun closeBooking() {
        val home = _state.value.screen as? CustomerScreen.Home ?: return
        _state.update { it.copy(screen = home.copy(bookingVehicleId = null), error = null) }
    }

    /** Asks the workshop for [date] ("yyyy-MM-dd") at [time] ("HH:mm"). */
    fun bookAppointment(date: String?, time: String?, note: String) {
        val home = _state.value.screen as? CustomerScreen.Home ?: return
        val vehicleId = home.bookingVehicleId ?: return
        val error = when {
            date == null -> "Pick a day"
            time == null -> "Pick a time"
            else -> null
        }
        if (error != null) {
            _state.update { it.copy(error = error) }
            return
        }
        submit {
            val booked = session.bookAppointment(BookAppointmentRequest(vehicleId, date!!, time!!, note.trim()))
            _state.update { state ->
                val current = state.screen as? CustomerScreen.Home ?: return@update state.copy(busy = false)
                state.copy(
                    busy = false,
                    screen = current.copy(
                        appointments = (current.appointments + booked).sortedWith(compareBy({ it.date }, { it.time })),
                        bookingVehicleId = null,
                        notice = "Requested. ${booked.workshopName.ifBlank { "Your workshop" }} will confirm the time.",
                    ),
                )
            }
        }
    }

    fun cancelAppointment(id: String) {
        submit {
            val cancelled = session.cancelAppointment(id)
            _state.update { state ->
                val current = state.screen as? CustomerScreen.Home ?: return@update state.copy(busy = false)
                state.copy(
                    busy = false,
                    screen = current.copy(
                        appointments = current.appointments.map { if (it.id == cancelled.id) cancelled else it },
                        notice = "Appointment cancelled.",
                    ),
                )
            }
        }
    }

    fun dismissNotice() {
        val home = _state.value.screen as? CustomerScreen.Home ?: return
        _state.update { it.copy(screen = home.copy(notice = null)) }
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
            _state.value = CustomerUiState(screen = CustomerScreen.SignIn())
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

    private fun show(screen: CustomerScreen) {
        countdown?.cancel()
        _state.value = CustomerUiState(screen = screen)
    }

    /** Shows a screen with a code to enter, and counts down until another code can be asked for. */
    private fun showCodeScreen(screen: CustomerScreen, notice: String? = null) {
        _state.value = CustomerUiState(screen = screen, error = notice)
        countdown?.cancel()
        countdown = viewModelScope.launch {
            while (true) {
                delay(1_000)
                val next = when (val current = _state.value.screen) {
                    is CustomerScreen.VerifyEmail -> current.takeIf { it.resendInSeconds > 0 }?.let { it.copy(resendInSeconds = it.resendInSeconds - 1) }
                    is CustomerScreen.ResetPassword -> current.takeIf { it.resendInSeconds > 0 }?.let { it.copy(resendInSeconds = it.resendInSeconds - 1) }
                    is CustomerScreen.EnterCode -> current.takeIf { it.resendInSeconds > 0 }?.let { it.copy(resendInSeconds = it.resendInSeconds - 1) }
                    else -> null
                } ?: break
                _state.update { it.copy(screen = next) }
            }
        }
    }

    private fun validEmail(email: String): Boolean {
        val trimmed = email.trim()
        val at = trimmed.indexOf('@')
        return at > 0 && trimmed.indexOf('.', at) > at + 1 && !trimmed.endsWith('.') && ' ' !in trimmed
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
        const val MIN_PASSWORD = 8

        /** The server waits a minute between codes (Firebase has its own limits). */
        private const val RESEND_SECONDS = 60
        private const val EMAIL_NOT_VERIFIED = "email_not_verified"
    }
}
