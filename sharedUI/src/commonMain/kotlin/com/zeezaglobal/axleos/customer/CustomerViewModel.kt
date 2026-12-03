package com.zeezaglobal.axleos.customer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zeezaglobal.axleos.api.CustomerProfile
import com.zeezaglobal.axleos.api.MyVehicleDto
import com.zeezaglobal.axleos.data.CustomerApi
import com.zeezaglobal.axleos.data.CustomerSession
import com.zeezaglobal.axleos.data.SessionExpiredException
import com.zeezaglobal.axleos.data.TokenStore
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
        val loading: Boolean = true,
        val loadError: String? = null,
    ) : CustomerScreen
}

data class CustomerUiState(
    val screen: CustomerScreen = CustomerScreen.Starting,
    val busy: Boolean = false,
    val error: String? = null,
)

/** The customer app: sign in with phone + SMS code, then see your vehicles. */
class CustomerViewModel(
    api: CustomerApi,
    tokenStore: TokenStore,
    private val serverUrl: String,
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
    }

    fun sendCode(phone: String) {
        if (phone.count(Char::isDigit) < 8) {
            _state.update { it.copy(error = "Enter your mobile number") }
            return
        }
        submit {
            session.requestCode(phone)
            _state.update { it.copy(busy = false, screen = CustomerScreen.EnterCode(phone.trim(), RESEND_SECONDS)) }
            startCountdown()
        }
    }

    fun resendCode() {
        val screen = _state.value.screen as? CustomerScreen.EnterCode ?: return
        if (screen.resendInSeconds > 0) return
        submit {
            session.requestCode(screen.phone)
            _state.update { it.copy(busy = false, screen = screen.copy(resendInSeconds = RESEND_SECONDS)) }
            startCountdown()
        }
    }

    fun verify(code: String) {
        val screen = _state.value.screen as? CustomerScreen.EnterCode ?: return
        if (code.length != CODE_LENGTH) {
            _state.update { it.copy(error = "Enter the $CODE_LENGTH-digit code") }
            return
        }
        submit {
            val profile = session.verify(screen.phone, code)
            countdown?.cancel()
            goHome(profile)
        }
    }

    fun changeNumber() {
        countdown?.cancel()
        _state.value = CustomerUiState(screen = CustomerScreen.EnterPhone)
    }

    /** Reloads the profile and vehicles. */
    fun refresh() {
        val home = _state.value.screen as? CustomerScreen.Home ?: return
        _state.update { it.copy(screen = home.copy(loading = true, loadError = null)) }
        viewModelScope.launch {
            try {
                val profile = session.profile()
                val vehicles = session.vehicles()
                _state.update { it.copy(screen = CustomerScreen.Home(profile, vehicles, loading = false)) }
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

    fun logout() {
        viewModelScope.launch {
            session.logout()
            _state.value = CustomerUiState(screen = CustomerScreen.EnterPhone)
        }
    }

    private fun goHome(profile: CustomerProfile) {
        _state.value = CustomerUiState(screen = CustomerScreen.Home(profile))
        refresh()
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
