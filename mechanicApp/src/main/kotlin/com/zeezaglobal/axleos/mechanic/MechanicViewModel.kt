package com.zeezaglobal.axleos.mechanic

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zeezaglobal.axleos.api.JobDto
import com.zeezaglobal.axleos.api.QuoteItem
import com.zeezaglobal.axleos.api.SendQuoteRequest
import com.zeezaglobal.axleos.api.UserDto
import com.zeezaglobal.axleos.api.VideoKind
import com.zeezaglobal.axleos.auth.Permission
import com.zeezaglobal.axleos.mechanic.data.MechanicApi
import com.zeezaglobal.axleos.mechanic.data.MechanicSession
import com.zeezaglobal.axleos.mechanic.data.SessionExpiredException
import com.zeezaglobal.axleos.mechanic.data.VideoSource
import com.zeezaglobal.axleos.mechanic.data.userMessage
import com.zeezaglobal.axleos.mechanic.push.MechanicPush
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Starting : Screen
    data object SignIn : Screen
    data object Jobs : Screen
    data class Job(val id: String) : Screen
}

/** A video on its way to the server: first shrunk on the phone ([compressing]), then sent. */
data class Upload(val jobId: String, val kind: VideoKind, val progress: Float, val compressing: Boolean = false)

data class MechanicState(
    val screen: Screen = Screen.Starting,
    val user: UserDto? = null,
    val jobs: List<JobDto> = emptyList(),
    val loading: Boolean = false,
    /** A step (sign-in, send) is running. */
    val busy: Boolean = false,
    val upload: Upload? = null,
    val error: String? = null,
    /** A short confirmation, e.g. "Sent to Anu". */
    val notice: String? = null,
) {
    fun job(id: String): JobDto? = jobs.firstOrNull { it.id == id }
}

class MechanicViewModel(
    private val api: MechanicApi,
    private val session: MechanicSession,
    private val push: MechanicPush,
) : ViewModel() {

    private val _state = MutableStateFlow(MechanicState())
    val state: StateFlow<MechanicState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val user = try {
                session.restore()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = userMessage(e, api.baseUrl)) }
                null
            }
            if (user != null) signedIn(user) else _state.update { it.copy(screen = Screen.SignIn) }
        }
        // A customer answered or a job was assigned while the app is open.
        viewModelScope.launch { push.received.collect { if (_state.value.user != null) refresh() } }
    }

    fun signIn(email: String, password: String) {
        if (email.isBlank() || password.isEmpty()) {
            _state.update { it.copy(error = "Enter your email and password") }
            return
        }
        run {
            val user = session.login(email, password)
            if (Permission.JOB_WORK !in user.permissions) {
                session.logout()
                throw IllegalStateException("This app is for mechanics. ${user.role.displayName}s use the AxleOS web portal.")
            }
            signedIn(user)
        }
    }

    fun refresh() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val jobs = session.authorized { api.jobs(it) }
                _state.update { it.copy(jobs = jobs, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
                _state.update { it.copy(loading = false) }
            }
        }
    }

    fun open(jobId: String) = _state.update { it.copy(screen = Screen.Job(jobId), error = null, notice = null) }

    fun back() = _state.update { it.copy(screen = Screen.Jobs, error = null, notice = null) }

    fun dismissMessages() = _state.update { it.copy(error = null, notice = null) }

    /**
     * Uploads a recording. It reaches the customer with the next step the mechanic sends.
     * [prepare] makes the file to send (shrinking it to 720p), reporting 0..1 as it goes.
     */
    fun upload(jobId: String, kind: VideoKind, prepare: suspend (progress: (Float) -> Unit) -> VideoSource, cleanUp: () -> Unit) {
        if (_state.value.upload != null) return
        _state.update { it.copy(upload = Upload(jobId, kind, 0f, compressing = true), error = null, notice = null) }
        viewModelScope.launch {
            try {
                val video = prepare { p -> _state.update { it.copy(upload = it.upload?.copy(progress = p)) } }
                _state.update { it.copy(upload = it.upload?.copy(progress = 0f, compressing = false)) }
                session.authorized { token ->
                    api.upload(token, jobId, kind, video) { p -> _state.update { it.copy(upload = it.upload?.copy(progress = p)) } }
                }
                replace(session.authorized { api.job(it, jobId) })
                _state.update { it.copy(notice = "${kind.displayName} video uploaded") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            } finally {
                _state.update { it.copy(upload = null) }
                cleanUp()
            }
        }
    }

    fun introduce(jobId: String) = run {
        val job = session.authorized { api.introduce(it, jobId) }
        replace(job)
        _state.update { it.copy(notice = "Introduction sent to ${job.customerName}") }
    }

    fun sendQuote(jobId: String, items: List<QuoteItem>, note: String) = run {
        val job = session.authorized { api.sendQuote(it, jobId, SendQuoteRequest(items, note)) }
        replace(job)
        _state.update { it.copy(notice = "Quote sent to ${job.customerName}") }
    }

    fun complete(jobId: String) = run {
        val job = session.authorized { api.complete(it, jobId) }
        replace(job)
        _state.update { it.copy(notice = "Done. ${job.customerName} has the video of the finished work.") }
    }

    fun logout() {
        viewModelScope.launch {
            push.token()?.let { fcm -> runCatching { session.authorized { api.unregisterDevice(it, fcm) } } }
            session.logout()
            _state.value = MechanicState(screen = Screen.SignIn)
        }
    }

    private fun signedIn(user: UserDto) {
        _state.update { it.copy(screen = Screen.Jobs, user = user, busy = false, error = null) }
        refresh()
        push.requestPermission()
        viewModelScope.launch {
            // Best effort: without push, the list still updates when the app is opened.
            push.token()?.let { fcm -> runCatching { session.authorized { api.registerDevice(it, fcm) } } }
        }
    }

    private fun replace(job: JobDto) = _state.update { state ->
        state.copy(jobs = state.jobs.map { if (it.id == job.id) job else it })
    }

    /** Runs a step, showing progress and errors. */
    private fun run(action: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, notice = null) }
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    private fun fail(e: Exception) {
        if (e is SessionExpiredException) {
            _state.value = MechanicState(screen = Screen.SignIn, error = e.message)
            return
        }
        val message = if (e is IllegalStateException) e.message!! else userMessage(e, api.baseUrl)
        _state.update { it.copy(error = message) }
    }

    override fun onCleared() = api.close()
}
