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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Badge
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeezaglobal.axleos.api.CustomerJobView
import com.zeezaglobal.axleos.api.CustomerNotificationDto
import com.zeezaglobal.axleos.api.JobStage
import com.zeezaglobal.axleos.api.JobVideoDto
import com.zeezaglobal.axleos.api.QuoteDto
import com.zeezaglobal.axleos.api.QuoteStatus
import com.zeezaglobal.axleos.api.VideoKind
import com.zeezaglobal.axleos.api.formatRupees
import com.zeezaglobal.axleos.api.CustomerProfile
import com.zeezaglobal.axleos.api.MyVehicleDto
import com.zeezaglobal.axleos.api.NotificationKind
import com.zeezaglobal.axleos.api.VehicleStatus
import kotlin.time.Clock
import kotlin.time.Instant
import com.zeezaglobal.axleos.platform.SystemBackHandler
import com.zeezaglobal.axleos.ui.ErrorText
import com.zeezaglobal.axleos.ui.FormPage
import com.zeezaglobal.axleos.ui.PrimaryButton
import com.zeezaglobal.axleos.ui.SecondaryButton
import com.zeezaglobal.axleos.ui.SmallPrimaryButton
import com.zeezaglobal.axleos.ui.SmallSecondaryButton
import com.zeezaglobal.axleos.ui.TeslaCard
import com.zeezaglobal.axleos.ui.axleExtra
import com.zeezaglobal.axleos.ui.teslaTextFieldColors

@Composable
fun CustomerApp(viewModel: CustomerViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (val screen = state.screen) {
        CustomerScreen.Starting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        CustomerScreen.EnterPhone -> PhoneScreen(state.busy, state.error, viewModel::sendCode)
        is CustomerScreen.EnterCode -> {
            SystemBackHandler(onBack = viewModel::changeNumber)
            CodeScreen(screen, state.busy, state.error, viewModel::verify, viewModel::resendCode, viewModel::changeNumber)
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
private fun PhoneScreen(busy: Boolean, error: String?, onSend: (String) -> Unit) {
    var phone by rememberSaveable { mutableStateOf("") }
    FormPage(title = "AxleOS", subtitle = "See your vehicles and their service at your workshop.") {
        OutlinedTextField(
            value = phone,
            onValueChange = { value -> phone = value.filter { it.isDigit() || it in "+ -" }.take(18) },
            label = { Text("Mobile number") },
            supportingText = { Text("Use the number your workshop has. We'll send you a code.") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = teslaTextFieldColors(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSend(phone) }),
            modifier = Modifier.fillMaxWidth(),
        )
        ErrorText(error)
        PrimaryButton("Send code", busy) { onSend(phone) }
    }
}

@Composable
private fun CodeScreen(
    screen: CustomerScreen.EnterCode,
    busy: Boolean,
    error: String?,
    onVerify: (String) -> Unit,
    onResend: () -> Unit,
    onChangeNumber: () -> Unit,
) {
    var code by rememberSaveable(screen.phone) { mutableStateOf("") }
    FormPage(title = "Enter the code", subtitle = "We sent a ${CustomerViewModel.CODE_LENGTH}-digit code to ${screen.phone} by SMS or WhatsApp.") {
        OutlinedTextField(
            value = code,
            onValueChange = { value ->
                code = value.filter(Char::isDigit).take(CustomerViewModel.CODE_LENGTH)
                // Sign in as soon as the last digit is typed.
                if (code.length == CustomerViewModel.CODE_LENGTH && !busy) onVerify(code)
            },
            label = { Text("Code") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = teslaTextFieldColors(),
            textStyle = TextStyle(fontSize = 24.sp, letterSpacing = 8.sp, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onVerify(code) }),
            modifier = Modifier.fillMaxWidth(),
        )
        ErrorText(error)
        PrimaryButton("Sign in", busy) { onVerify(code) }
        TextButton(onClick = onResend, enabled = !busy && screen.resendInSeconds == 0, modifier = Modifier.fillMaxWidth()) {
            Text(if (screen.resendInSeconds > 0) "Resend code in ${screen.resendInSeconds}s" else "Resend code")
        }
        TextButton(onClick = onChangeNumber, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("Use a different number")
        }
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
                        Text(profile.phone, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                "When your workshop adds your vehicle under ${profile.phone}, it shows up here.",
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
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Your mechanic: ${job.mechanicName}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(customerStep(job), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (job.videos.isEmpty()) {
                item { Text("${job.mechanicName} will send you a short video introducing themself.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(job.videos, key = { it.id }) { video -> VideoRow(video, job.mechanicName) { uriHandler.openUri(serverUrl + video.url) } }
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
