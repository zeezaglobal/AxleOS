package com.zeezaglobal.axleos.customer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Badge
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeezaglobal.axleos.APP_VERSION
import com.zeezaglobal.axleos.api.CustomerJobView
import com.zeezaglobal.axleos.api.CustomerNotificationDto
import com.zeezaglobal.axleos.api.JobStage
import com.zeezaglobal.axleos.api.JobVideoDto
import com.zeezaglobal.axleos.api.QuoteDto
import com.zeezaglobal.axleos.api.QuoteStatus
import com.zeezaglobal.axleos.api.VideoKind
import com.zeezaglobal.axleos.api.formatRupees
import com.zeezaglobal.axleos.api.isVideoExpired
import com.zeezaglobal.axleos.api.CustomerProfile
import com.zeezaglobal.axleos.api.MyVehicleDto
import com.zeezaglobal.axleos.api.NotificationKind
import com.zeezaglobal.axleos.api.VehicleStatus
import kotlin.time.Clock
import kotlin.time.Instant
import com.zeezaglobal.axleos.data.GoogleSignIn
import com.zeezaglobal.axleos.platform.SystemBackHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.zeezaglobal.axleos.ui.ErrorText
import com.zeezaglobal.axleos.ui.FormPage
import com.zeezaglobal.axleos.ui.PrimaryButton
import com.zeezaglobal.axleos.ui.SecondaryButton
import com.zeezaglobal.axleos.ui.SmallPrimaryButton
import com.zeezaglobal.axleos.ui.SmallSecondaryButton
import com.zeezaglobal.axleos.ui.TeslaCard
import com.zeezaglobal.axleos.ui.axleExtra
import com.zeezaglobal.axleos.ui.teslaTextFieldColors

/** @param google Google sign-in on this phone, or null where it isn't available. */
@Composable
fun CustomerApp(viewModel: CustomerViewModel, google: GoogleSignIn? = null) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val googleOnServer by viewModel.googleEnabled.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // Null hides the button.
    val onGoogle: (() -> Unit)? = if (google != null && googleOnServer) {
        {
            scope.launch {
                try {
                    google.idToken()?.let(viewModel::signInWithGoogle)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    viewModel.googleFailed(e.message)
                }
            }
        }
    } else null
    when (val screen = state.screen) {
        CustomerScreen.Starting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        is CustomerScreen.SignIn -> SignInScreen(
            screen, state.busy, state.error, onGoogle, viewModel::login,
            onSignUp = viewModel::showSignUp, onForgot = viewModel::showForgotPassword,
            onPhone = viewModel::showPhoneSignIn,
        )
        CustomerScreen.EnterPhone -> {
            SystemBackHandler(onBack = viewModel::back)
            PhoneScreen(state.busy, state.error, onGoogle, viewModel::sendPhoneCode, viewModel::back)
        }
        is CustomerScreen.EnterCode -> {
            SystemBackHandler(onBack = viewModel::changeNumber)
            PhoneCodeScreen(screen, state.busy, state.error, viewModel::verifyPhone, viewModel::resendCode, viewModel::changeNumber)
        }
        is CustomerScreen.SignUp -> {
            SystemBackHandler(onBack = viewModel::back)
            SignUpScreen(screen, state.busy, state.error, onGoogle, viewModel::signUp, onSignIn = viewModel::showSignIn)
        }
        is CustomerScreen.VerifyEmail -> {
            SystemBackHandler(onBack = viewModel::back)
            VerifyEmailScreen(screen, state.busy, state.error, viewModel::verifyEmail, viewModel::resendCode, viewModel::back)
        }
        is CustomerScreen.ForgotPassword -> {
            SystemBackHandler(onBack = viewModel::back)
            ForgotPasswordScreen(screen, state.busy, state.error, viewModel::sendResetCode, viewModel::back)
        }
        is CustomerScreen.ResetPassword -> {
            SystemBackHandler(onBack = viewModel::back)
            ResetPasswordScreen(screen, state.busy, state.error, viewModel::resetPassword, viewModel::resendCode, viewModel::back)
        }
        is CustomerScreen.Home -> {
            val job = screen.openJob
            when {
                job != null -> {
                    SystemBackHandler(onBack = viewModel::closeJob)
                    JobScreen(job, viewModel.serverUrl, state.busy, state.error, screen.loading, viewModel::refresh, viewModel::closeJob, viewModel::respondToQuote)
                }
                screen.showingInbox -> {
                    SystemBackHandler(onBack = viewModel::closeInbox)
                    InboxScreen(screen, viewModel::refresh, viewModel::closeInbox) { vehicleId -> screen.jobFor(vehicleId)?.let { viewModel.openJob(it.id) } }
                }
                else -> HomeScreen(screen, viewModel::refresh, viewModel::openInbox, viewModel::logout, viewModel::openJob)
            }
        }
    }
}

@Composable
private fun SignInScreen(
    screen: CustomerScreen.SignIn,
    busy: Boolean,
    error: String?,
    onGoogle: (() -> Unit)?,
    onLogin: (String, String) -> Unit,
    onSignUp: (String) -> Unit,
    onForgot: (String) -> Unit,
    onPhone: () -> Unit,
) {
    var email by rememberSaveable(screen) { mutableStateOf(screen.email) }
    var password by rememberSaveable(screen) { mutableStateOf("") }
    FormPage(title = "AxleOS", subtitle = "See your vehicles and their service at your workshop.") {
        if (onGoogle != null) {
            GoogleButton(busy, onGoogle)
            OrDivider()
        }
        EmailField(email, { email = it }, supporting = "Use the email your workshop has.")
        PasswordField(password, { password = it }, label = "Password", onDone = { onLogin(email, password) })
        ErrorText(error)
        PrimaryButton("Sign in", busy) { onLogin(email, password) }
        TextButton(onClick = { onForgot(email) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("Forgot password?")
        }
        TextButton(onClick = { onSignUp(email) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("New here? Create an account")
        }
        SecondaryButton("Use mobile number instead", busy, onClick = onPhone)
        Text(
            text = "Version $APP_VERSION",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SignUpScreen(
    screen: CustomerScreen.SignUp,
    busy: Boolean,
    error: String?,
    onGoogle: (() -> Unit)?,
    onSignUp: (String, String, String) -> Unit,
    onSignIn: (String) -> Unit,
) {
    var name by rememberSaveable(screen) { mutableStateOf("") }
    var email by rememberSaveable(screen) { mutableStateOf(screen.email) }
    var password by rememberSaveable(screen) { mutableStateOf("") }
    FormPage(title = "Create your account", subtitle = "Use the email you gave your workshop, so your vehicles show up.") {
        if (onGoogle != null) {
            GoogleButton(busy, onGoogle)
            OrDivider()
        }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(120) },
            label = { Text("Your name") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = teslaTextFieldColors(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        EmailField(email, { email = it }, supporting = "We'll email you a code to confirm it.")
        PasswordField(
            password, { password = it },
            label = "Password",
            supporting = "At least ${CustomerViewModel.MIN_PASSWORD} characters",
            onDone = { onSignUp(name, email, password) },
        )
        ErrorText(error)
        PrimaryButton("Create account", busy) { onSignUp(name, email, password) }
        TextButton(onClick = { onSignIn(email) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("Already have an account? Sign in")
        }
    }
}

@Composable
private fun VerifyEmailScreen(
    screen: CustomerScreen.VerifyEmail,
    busy: Boolean,
    error: String?,
    onVerify: (String) -> Unit,
    onResend: () -> Unit,
    onBack: () -> Unit,
) {
    var code by rememberSaveable(screen.email) { mutableStateOf("") }
    FormPage(title = "Check your email", subtitle = "We sent a ${CustomerViewModel.CODE_LENGTH}-digit code to ${screen.email}. It can take a minute, and may land in spam.") {
        CodeField(code, { value ->
            code = value
            // Confirm as soon as the last digit is typed.
            if (code.length == CustomerViewModel.CODE_LENGTH && !busy) onVerify(code)
        }, onDone = { onVerify(code) })
        ErrorText(error)
        PrimaryButton("Confirm email", busy) { onVerify(code) }
        ResendButton(screen.resendInSeconds, busy, onResend)
        TextButton(onClick = onBack, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("Back to sign in")
        }
    }
}

@Composable
private fun ForgotPasswordScreen(
    screen: CustomerScreen.ForgotPassword,
    busy: Boolean,
    error: String?,
    onSend: (String) -> Unit,
    onBack: () -> Unit,
) {
    var email by rememberSaveable(screen) { mutableStateOf(screen.email) }
    FormPage(title = "Reset your password", subtitle = "We'll email you a code to set a new one.") {
        EmailField(email, { email = it }, onDone = { onSend(email) })
        ErrorText(error)
        PrimaryButton("Send code", busy) { onSend(email) }
        TextButton(onClick = onBack, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("Back to sign in")
        }
    }
}

@Composable
private fun ResetPasswordScreen(
    screen: CustomerScreen.ResetPassword,
    busy: Boolean,
    error: String?,
    onReset: (String, String) -> Unit,
    onResend: () -> Unit,
    onBack: () -> Unit,
) {
    var code by rememberSaveable(screen.email) { mutableStateOf("") }
    var password by rememberSaveable(screen.email) { mutableStateOf("") }
    FormPage(
        title = "Set a new password",
        subtitle = "If ${screen.email} has an account, we've emailed it a ${CustomerViewModel.CODE_LENGTH}-digit code.",
    ) {
        CodeField(code, { code = it }, onDone = {})
        PasswordField(
            password, { password = it },
            label = "New password",
            supporting = "At least ${CustomerViewModel.MIN_PASSWORD} characters",
            onDone = { onReset(code, password) },
        )
        ErrorText(error)
        PrimaryButton("Save and sign in", busy) { onReset(code, password) }
        ResendButton(screen.resendInSeconds, busy, onResend)
        TextButton(onClick = onBack, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("Back to sign in")
        }
    }
}

@Composable
private fun PhoneScreen(busy: Boolean, error: String?, onGoogle: (() -> Unit)?, onSend: (String) -> Unit, onBack: () -> Unit) {
    var phone by rememberSaveable { mutableStateOf("") }
    FormPage(title = "Sign in with your mobile", subtitle = "Use the number your workshop has. We'll send you a code.") {
        OutlinedTextField(
            value = phone,
            onValueChange = { value -> phone = value.filter { it.isDigit() || it in "+ -" }.take(18) },
            label = { Text("Mobile number") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = teslaTextFieldColors(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSend(phone) }),
            modifier = Modifier.fillMaxWidth(),
        )
        ErrorText(error)
        PrimaryButton("Send code", busy) { onSend(phone) }
        if (onGoogle != null) {
            OrDivider()
            GoogleButton(busy, onGoogle)
        }
        TextButton(onClick = onBack, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("Use email instead")
        }
    }
}

@Composable
private fun PhoneCodeScreen(
    screen: CustomerScreen.EnterCode,
    busy: Boolean,
    error: String?,
    onVerify: (String) -> Unit,
    onResend: () -> Unit,
    onChangeNumber: () -> Unit,
) {
    var code by rememberSaveable(screen.phone) { mutableStateOf("") }
    FormPage(title = "Enter the code", subtitle = "We sent a ${CustomerViewModel.CODE_LENGTH}-digit code to ${screen.phone} by SMS or WhatsApp.") {
        CodeField(code, { value ->
            code = value
            // Sign in as soon as the last digit is typed.
            if (code.length == CustomerViewModel.CODE_LENGTH && !busy) onVerify(code)
        }, onDone = { onVerify(code) })
        ErrorText(error)
        PrimaryButton("Sign in", busy) { onVerify(code) }
        ResendButton(screen.resendInSeconds, busy, onResend)
        TextButton(onClick = onChangeNumber, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("Use a different number")
        }
    }
}

@Composable
private fun EmailField(value: String, onChange: (String) -> Unit, supporting: String? = null, onDone: (() -> Unit)? = null) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filterNot(Char::isWhitespace).take(254)) },
        label = { Text("Email") },
        supportingText = supporting?.let { { Text(it) } },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        colors = teslaTextFieldColors(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, supporting: String? = null, onDone: () -> Unit) {
    var visible by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(72)) },
        label = { Text(label) },
        supportingText = supporting?.let { { Text(it) } },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        colors = teslaTextFieldColors(),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            TextButton(onClick = { visible = !visible }) { Text(if (visible) "Hide" else "Show") }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun CodeField(value: String, onChange: (String) -> Unit, onDone: () -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit).take(CustomerViewModel.CODE_LENGTH)) },
        label = { Text("Code") },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        colors = teslaTextFieldColors(),
        textStyle = TextStyle(fontSize = 24.sp, letterSpacing = 8.sp, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ResendButton(resendInSeconds: Int, busy: Boolean, onResend: () -> Unit) {
    TextButton(onClick = onResend, enabled = !busy && resendInSeconds == 0, modifier = Modifier.fillMaxWidth()) {
        Text(if (resendInSeconds > 0) "Send a new code in ${resendInSeconds}s" else "Send a new code")
    }
}

/** "Continue with Google", styled like the secondary button. */
@Composable
private fun GoogleButton(busy: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, axleExtra().hairline),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Text("G", color = Color(0xFF4285F4), fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Spacer(Modifier.width(12.dp))
        Text("Continue with Google", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun OrDivider() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalDivider(Modifier.weight(1f), color = axleExtra().hairline)
        Text("or", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.weight(1f), color = axleExtra().hairline)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(
    screen: CustomerScreen.Home,
    onRefresh: () -> Unit,
    onInbox: () -> Unit,
    onLogout: () -> Unit,
    onOpenJob: (String) -> Unit,
) {
    val profile = screen.profile
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                title = {
                    Column {
                        Text(
                            if (profile.name.isNotBlank()) "Hi, ${profile.name.substringBefore(' ')}" else "Welcome",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(profile.email.ifBlank { profile.phone }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                actions = {
                    Bell(screen.unread, onInbox)
                    Menu(onRefresh, onLogout)
                },
            )
        },
    ) { padding ->
        // Pull down to reload; the indicator also shows while the first load runs.
        PullToRefreshBox(isRefreshing = screen.loading, onRefresh = onRefresh, modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                screen.loadError?.let { message -> item { ErrorCard(message, onRefresh) } }
                item {
                    Text("My vehicles", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
                if (screen.vehicles.isEmpty() && !screen.loading && screen.loadError == null) {
                    item { NoVehicles(profile) }
                }
                items(screen.vehicles, key = { it.id }) { VehicleCard(it, screen.jobFor(it.id), onOpenJob) }
                if (profile.workshops.isNotEmpty()) {
                    item {
                        Text(
                            "Your workshops: " + profile.workshops.joinToString(", "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Bell(unread: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        BadgedBox(
            badge = {
                if (unread > 0) {
                    Badge(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ) { Text(if (unread > 9) "9+" else unread.toString()) }
                }
            },
        ) {
            Text("🔔", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InboxScreen(screen: CustomerScreen.Home, onRefresh: () -> Unit, onBack: () -> Unit, onOpenVehicleJob: (String) -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                title = { Text("Notifications", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("←", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                },
            )
        },
    ) { padding ->
      PullToRefreshBox(isRefreshing = screen.loading, onRefresh = onRefresh, modifier = Modifier.padding(padding).fillMaxSize()) {
        if (screen.notifications.isEmpty()) {
            // Scrollable so the pull gesture works on an empty list too.
            LazyColumn(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                item {
                    Text(
                        "No notifications yet. When your workshop updates your vehicle, you'll see it here.",
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(screen.notifications, key = { it.id }) { notification ->
                    val vehicleId = notification.vehicleId
                    val opensJob = notification.kind == NotificationKind.SERVICE_JOB && vehicleId != null && screen.jobFor(vehicleId) != null
                    Box(if (opensJob) Modifier.clickable { onOpenVehicleJob(vehicleId!!) } else Modifier) {
                        NotificationRow(notification)
                    }
                    HorizontalDivider(color = axleExtra().hairline)
                }
            }
        }
      }
    }
}

@Composable
private fun NotificationRow(notification: CustomerNotificationDto) {
    val highlight = if (notification.read) Color.Transparent else axleExtra().fieldBackground
    Column(
        Modifier.fillMaxWidth().background(highlight).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (notification.kind) {
                    NotificationKind.VEHICLE_STATUS -> "Vehicle update"
                    NotificationKind.SERVICE_JOB -> "From your mechanic"
                    NotificationKind.ANNOUNCEMENT -> "From your workshop"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            Text(timeAgo(notification.createdAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(notification.title, style = MaterialTheme.typography.titleMedium, fontWeight = if (notification.read) FontWeight.Normal else FontWeight.SemiBold)
        Text(notification.body, style = MaterialTheme.typography.bodyMedium)
    }
}

/** "Just now", "5 min ago", "3 h ago", "2 d ago". */
private fun timeAgo(epochMillis: Long): String {
    val now = Clock.System.now()
    val then = Instant.fromEpochMilliseconds(epochMillis)
    val minutes = (now - then).inWholeMinutes
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 24 * 60 -> "${minutes / 60} h ago"
        else -> "${minutes / (24 * 60)} d ago"
    }
}

@Composable
private fun StatusChip(status: VehicleStatus) {
    val extra = axleExtra()
    val (container, content) = when (status) {
        VehicleStatus.READY -> extra.successContainer to extra.success
        VehicleStatus.DELIVERED -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        VehicleStatus.WAITING_FOR_PARTS -> extra.warningContainer to extra.warning
        else -> extra.accentContainer to extra.onAccentContainer
    }
    Text(
        status.displayName,
        color = content,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.background(container, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun Menu(onRefresh: () -> Unit, onLogout: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text("⋮", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Refresh") }, onClick = { open = false; onRefresh() })
            DropdownMenuItem(text = { Text("Sign out") }, onClick = { open = false; onLogout() })
        }
    }
}

@Composable
private fun VehicleCard(vehicle: MyVehicleDto, job: CustomerJobView?, onOpenJob: (String) -> Unit) {
    TeslaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    vehicle.registrationNumber,
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(vehicle.status)
            }
            Text(
                listOfNotNull("${vehicle.make} ${vehicle.model}", vehicle.year?.toString(), vehicle.color.ifEmpty { null })
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(vehicle.status.customerMessage, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (vehicle.statusNote.isNotEmpty()) {
                Text("Note: ${vehicle.statusNote}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (vehicle.workshopName.isNotEmpty()) {
                Text(
                    "Serviced at ${vehicle.workshopName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (job != null) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = axleExtra().hairline)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Your mechanic: ${job.mechanicName}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(customerStep(job), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (job.stage == JobStage.QUOTE_SENT) {
                        SmallPrimaryButton("Review quote") { onOpenJob(job.id) }
                    } else {
                        SmallSecondaryButton("View") { onOpenJob(job.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoVehicles(profile: CustomerProfile) {
    TeslaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("No vehicles yet", style = MaterialTheme.typography.titleMedium)
            Text(
                "When your workshop adds your vehicle under ${profile.email.ifBlank { profile.phone }}, it shows up here. Ask them to use this " +
                    (if (profile.email.isNotBlank()) "email." else "number."),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, axleExtra().hairline),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp)) {
            Text(message, color = MaterialTheme.colorScheme.onErrorContainer)
            TextButton(onClick = onRetry, modifier = Modifier.align(Alignment.End)) { Text("Retry") }
        }
    }
}

/** Where the job is, from the customer's side. */
private fun customerStep(job: CustomerJobView): String = when (job.stage) {
    JobStage.ASSIGNED -> "Assigned to your vehicle"
    JobStage.INTRODUCED -> "Introduced themself. Inspection next."
    JobStage.QUOTE_SENT -> "Sent a quote for your approval"
    JobStage.CHANGES_REQUESTED -> "Preparing a new quote"
    JobStage.QUOTE_ACCEPTED -> "Working on your vehicle"
    JobStage.COMPLETED -> "Work done"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JobScreen(
    job: CustomerJobView,
    serverUrl: String,
    busy: Boolean,
    error: String?,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    onRespond: (jobId: String, accept: Boolean, comment: String) -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                title = {
                    Column {
                        Text(job.registrationNumber, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                        Text("${job.vehicleName} · ${job.workshopName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("←", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                },
            )
        },
    ) { padding ->
      PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.padding(padding).fillMaxSize()) {
        val liveVideos = job.videos.filter { !isVideoExpired(it.createdAt) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Your mechanic: ${job.mechanicName}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(customerStep(job), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (liveVideos.isEmpty()) {
                item { Text("${job.mechanicName} will send you a short video introducing themself.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(liveVideos, key = { it.id }) { video -> VideoRow(video, job.mechanicName) { uriHandler.openUri(serverUrl + video.url) } }
            job.quote?.let { quote -> item { QuoteCard(job, quote, busy, error, onRespond) } }
        }
      }
    }
}

@Composable
private fun VideoRow(video: JobVideoDto, mechanic: String, onWatch: () -> Unit) {
    TeslaCard(Modifier.fillMaxWidth().clickable(onClick = onWatch)) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("▶", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when (video.kind) {
                        VideoKind.INTRO -> "Meet $mechanic"
                        VideoKind.INSPECTION -> "What $mechanic found"
                        VideoKind.FINAL -> "The finished work"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(timeAgo(video.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Watch", color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun QuoteCard(job: CustomerJobView, quote: QuoteDto, busy: Boolean, error: String?, onRespond: (String, Boolean, String) -> Unit) {
    var asking by rememberSaveable(quote.id) { mutableStateOf(false) }
    var comment by rememberSaveable(quote.id) { mutableStateOf("") }
    TeslaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (quote.version > 1) "Updated quote" else "Quote", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            quote.items.forEach { item ->
                Row {
                    Text(item.description, modifier = Modifier.weight(1f))
                    Text(formatRupees(item.amount))
                }
            }
            HorizontalDivider(color = axleExtra().hairline)
            Row {
                Text("Total", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(formatRupees(quote.total), fontWeight = FontWeight.Bold)
            }
            if (quote.note.isNotEmpty()) Text(quote.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            when (quote.status) {
                QuoteStatus.PENDING -> if (job.stage == JobStage.QUOTE_SENT) {
                    ErrorText(error)
                    if (asking) {
                        OutlinedTextField(
                            comment, { comment = it.take(500) },
                            label = { Text("What should change?") },
                            shape = RoundedCornerShape(12.dp),
                            colors = teslaTextFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SecondaryButton("Cancel", busy, Modifier.weight(1f)) { asking = false }
                            PrimaryButton("Send to mechanic", busy, Modifier.weight(1f)) { onRespond(job.id, false, comment) }
                        }
                    } else {
                        PrimaryButton(if (busy) "Please wait…" else "Accept ${formatRupees(quote.total)}", busy) {
                            onRespond(job.id, true, "")
                        }
                        SecondaryButton("Request changes", busy) { asking = true }
                    }
                }
                QuoteStatus.ACCEPTED -> Text("You accepted this quote.", color = axleExtra().success, fontWeight = FontWeight.SemiBold)
                QuoteStatus.CHANGES_REQUESTED -> Text(
                    "You asked: \"${quote.customerComment}\". ${job.mechanicName} will send an updated quote.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                QuoteStatus.SUPERSEDED -> Unit
            }
        }
    }
}
