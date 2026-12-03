package com.zeezaglobal.axleos.mechanic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.zeezaglobal.axleos.api.JobDto
import com.zeezaglobal.axleos.api.JobStage
import com.zeezaglobal.axleos.api.JobVideoDto
import com.zeezaglobal.axleos.api.QuoteDto
import com.zeezaglobal.axleos.api.QuoteItem
import com.zeezaglobal.axleos.api.QuoteStatus
import com.zeezaglobal.axleos.api.VideoKind
import com.zeezaglobal.axleos.api.formatRupees
import com.zeezaglobal.axleos.mechanic.MechanicState
import com.zeezaglobal.axleos.mechanic.Upload
import java.math.BigDecimal

// ---- Sign in ----

@Composable
fun SignInScreen(busy: Boolean, error: String?, onSignIn: (String, String) -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    Box(Modifier.fillMaxSize().imePadding().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("AxleOS Mechanic", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text("Sign in with the account your workshop made for you.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                email, { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                password, { password = it }, label = { Text("Password") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            )
            Message(error = error)
            Button(onClick = { onSignIn(email, password) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "Signing in…" else "Sign in")
            }
        }
    }
}

// ---- Job list ----

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobsScreen(state: MechanicState, onOpen: (String) -> Unit, onRefresh: () -> Unit, onLogout: () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = {
                Column {
                    Text("My jobs")
                    state.user?.let { Text(it.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            },
            actions = {
                TextButton(onClick = onRefresh) { Text("Refresh") }
                TextButton(onClick = onLogout) { Text("Sign out") }
            },
        )
    }) { padding ->
        // Pull down to reload; the indicator also shows while the first load runs.
        PullToRefreshBox(isRefreshing = state.loading, onRefresh = onRefresh, modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Message(error = state.error) }
                if (state.jobs.isEmpty() && !state.loading) {
                    item {
                        Text(
                            "No jobs yet. When the front desk assigns you a vehicle, it shows up here.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(state.jobs, key = { it.id }) { job ->
                    Card(Modifier.fillMaxWidth().clickable { onOpen(job.id) }) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Plate(job.registrationNumber, Modifier.weight(1f))
                                StageChip(job.stage)
                            }
                            Text(job.vehicleName, style = MaterialTheme.typography.bodyLarge)
                            Text("${job.customerName} · ${nextStep(job)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** What the mechanic should do next, in a few words. */
private fun nextStep(job: JobDto): String = when (job.stage) {
    JobStage.ASSIGNED -> "Introduce yourself"
    JobStage.INTRODUCED -> "Inspect and send a quote"
    JobStage.QUOTE_SENT -> "Waiting for the customer"
    JobStage.CHANGES_REQUESTED -> "Customer wants changes"
    JobStage.QUOTE_ACCEPTED -> "Do the work, send the final video"
    JobStage.COMPLETED -> "Done"
}

// ---- One job ----

class JobActions(
    val onBack: () -> Unit,
    val onRefresh: () -> Unit,
    val onRecord: (VideoKind) -> Unit,
    val onWatch: (JobVideoDto) -> Unit,
    val onCall: () -> Unit,
    val onIntroduce: () -> Unit,
    val onSendQuote: (List<QuoteItem>, String) -> Unit,
    val onComplete: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobScreen(job: JobDto, state: MechanicState, actions: JobActions) {
    val upload = state.upload?.takeIf { it.jobId == job.id }
    val idle = !state.busy && state.upload == null
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(job.registrationNumber, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) },
            navigationIcon = { TextButton(onClick = actions.onBack) { Text("←", style = MaterialTheme.typography.titleLarge) } },
        )
    }) { padding ->
      PullToRefreshBox(isRefreshing = state.loading, onRefresh = actions.onRefresh, modifier = Modifier.padding(padding).fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().imePadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(job.vehicleName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            StageChip(job.stage)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${job.customerName} · ${job.customerPhone}", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = actions.onCall) { Text("Call") }
                        }
                    }
                }
            }
            item { Message(error = state.error, notice = state.notice) }
            if (upload != null) item { UploadProgress(upload) }

            item {
                Step(1, "Introduce yourself", done = job.stage != JobStage.ASSIGNED, active = job.stage in INTRO_STAGES) {
                    Text("Record a short video: your name, and that you'll look after their ${job.vehicleName}.", style = MaterialTheme.typography.bodyMedium)
                    Videos(job.videos.filter { it.kind == VideoKind.INTRO }, actions.onWatch)
                    if (job.stage in INTRO_STAGES) {
                        val intros = job.videos.filter { it.kind == VideoKind.INTRO }
                        val canSend = intros.isNotEmpty() && (job.stage == JobStage.ASSIGNED || intros.any { !it.sent })
                        Buttons(
                            record = if (intros.isEmpty()) "Record introduction" else "Record again",
                            onRecord = { actions.onRecord(VideoKind.INTRO) },
                            send = if (canSend) "Send to customer" else null,
                            onSend = actions.onIntroduce,
                            enabled = idle,
                        )
                    }
                }
            }
            item {
                val latest = job.quotes.firstOrNull()
                Step(2, "Inspect and send a quote", done = job.stage in AFTER_QUOTE, active = job.stage in QUOTE_STAGES) {
                    if (job.stage == JobStage.CHANGES_REQUESTED && latest != null) {
                        Banner("${job.customerName} asked: \"${latest.customerComment}\"", MaterialTheme.colorScheme.tertiaryContainer)
                    }
                    Videos(job.videos.filter { it.kind == VideoKind.INSPECTION }, actions.onWatch)
                    if (job.stage in QUOTE_STAGES) {
                        Text("Show the problem on video, then list the work and prices.", style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(onClick = { actions.onRecord(VideoKind.INSPECTION) }, enabled = idle, modifier = Modifier.fillMaxWidth()) {
                            Text("Record inspection video")
                        }
                        QuoteEditor(
                            key = "${job.id}:${latest?.id}",
                            start = latest?.items.orEmpty(),
                            startNote = latest?.note.orEmpty(),
                            sendLabel = if (latest == null) "Send quote" else "Send new quote",
                            enabled = idle && job.videos.any { it.kind == VideoKind.INSPECTION },
                            onSend = actions.onSendQuote,
                        )
                    }
                }
            }
            item {
                Step(3, "Customer approval", done = job.stage in setOf(JobStage.QUOTE_ACCEPTED, JobStage.COMPLETED), active = job.stage == JobStage.QUOTE_SENT) {
                    val latest = job.quotes.firstOrNull()
                    if (latest == null) Text("After you send a quote, the customer approves it here.", style = MaterialTheme.typography.bodyMedium)
                    else QuoteSummary(latest)
                }
            }
            item {
                Step(4, "Send the finished work", done = job.stage == JobStage.COMPLETED, active = job.stage == JobStage.QUOTE_ACCEPTED) {
                    Videos(job.videos.filter { it.kind == VideoKind.FINAL }, actions.onWatch)
                    if (job.stage == JobStage.QUOTE_ACCEPTED) {
                        Text("Record the fixed car, then send it. The customer is told it's ready for pickup.", style = MaterialTheme.typography.bodyMedium)
                        val finals = job.videos.filter { it.kind == VideoKind.FINAL }
                        Buttons(
                            record = if (finals.isEmpty()) "Record final video" else "Record again",
                            onRecord = { actions.onRecord(VideoKind.FINAL) },
                            send = if (finals.isNotEmpty()) "Send and finish" else null,
                            onSend = actions.onComplete,
                            enabled = idle,
                        )
                    } else if (job.stage == JobStage.COMPLETED) {
                        Text("Job done. The customer has been told their vehicle is ready.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
      }
    }
}

private val INTRO_STAGES = setOf(JobStage.ASSIGNED, JobStage.INTRODUCED)
private val QUOTE_STAGES = setOf(JobStage.INTRODUCED, JobStage.QUOTE_SENT, JobStage.CHANGES_REQUESTED)
private val AFTER_QUOTE = setOf(JobStage.QUOTE_SENT, JobStage.QUOTE_ACCEPTED, JobStage.COMPLETED)

@Composable
private fun Step(number: Int, title: String, done: Boolean, active: Boolean, content: @Composable () -> Unit) {
    val colors = if (active) CardDefaults.cardColors() else CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    Card(Modifier.fillMaxWidth(), colors = colors, border = if (active) null else CardDefaults.outlinedCardBorder()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (done) "✓" else number.toString(),
                    color = if (done) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .background(if (done) Color(0xFF1B873F) else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                )
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp))
            }
            if (active || done) content()
        }
    }
}

@Composable
private fun Buttons(record: String, onRecord: () -> Unit, send: String?, onSend: () -> Unit, enabled: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onRecord, enabled = enabled, modifier = Modifier.weight(1f)) { Text(record) }
        if (send != null) Button(onClick = onSend, enabled = enabled, modifier = Modifier.weight(1f)) { Text(send) }
    }
}

@Composable
private fun Videos(videos: List<JobVideoDto>, onWatch: (JobVideoDto) -> Unit) {
    videos.forEach { video ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${video.kind.displayName} video · ${"%.1f".format(video.sizeBytes / (1024.0 * 1024))} MB" + if (video.sent) " · sent" else " · not sent yet",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { onWatch(video) }) { Text("Watch") }
        }
    }
}

@Composable
private fun UploadProgress(upload: Upload) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Uploading ${upload.kind.displayName.lowercase()} video… ${(upload.progress * 100).toInt()}%")
            LinearProgressIndicator(progress = { upload.progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun QuoteSummary(quote: QuoteDto) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        quote.items.forEach { item ->
            Row {
                Text(item.description, modifier = Modifier.weight(1f))
                Text(formatRupees(item.amount))
            }
        }
        HorizontalDivider()
        Row {
            Text("Total (version ${quote.version})", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(formatRupees(quote.total), fontWeight = FontWeight.SemiBold)
        }
        Text(
            when (quote.status) {
                QuoteStatus.PENDING -> "Waiting for the customer to answer."
                QuoteStatus.ACCEPTED -> "Accepted. Go ahead with the work."
                QuoteStatus.CHANGES_REQUESTED -> "The customer asked for changes."
                QuoteStatus.SUPERSEDED -> "Replaced by a newer quote."
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Line items as text while editing; amounts in rupees, e.g. "1500" or "1,250.50". */
@Composable
private fun QuoteEditor(
    key: String,
    start: List<QuoteItem>,
    startNote: String,
    sendLabel: String,
    enabled: Boolean,
    onSend: (List<QuoteItem>, String) -> Unit,
) {
    // Saved as a flat list so edits survive rotation: description, amount, description, amount...
    var fields by rememberSaveable(key) {
        mutableStateOf(start.flatMap { listOf(it.description, rupeesText(it.amount)) }.ifEmpty { listOf("", "") })
    }
    var note by rememberSaveable(key) { mutableStateOf(startNote) }
    var problem by rememberSaveable(key) { mutableStateOf<String?>(null) }
    val rows = fields.chunked(2)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEachIndexed { index, (description, amount) ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    description, { v -> fields = fields.toMutableList().also { it[index * 2] = v.take(120) } },
                    label = { Text("Work or part") }, singleLine = true, modifier = Modifier.weight(1.6f),
                )
                OutlinedTextField(
                    amount, { v -> fields = fields.toMutableList().also { it[index * 2 + 1] = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(12) } },
                    label = { Text("₹") }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (rows.size > 1) {
                    TextButton(onClick = { fields = fields.toMutableList().also { it.subList(index * 2, index * 2 + 2).clear() } }) { Text("✕") }
                }
            }
        }
        TextButton(onClick = { fields = fields + listOf("", "") }) { Text("+ Add line") }
        OutlinedTextField(note, { note = it.take(500) }, label = { Text("Note for the customer (optional)") }, modifier = Modifier.fillMaxWidth())

        val items = rows.mapNotNull { (d, a) -> if (d.isBlank() && a.isBlank()) null else d.trim() to parsePaise(a) }
        val total = items.sumOf { it.second ?: 0 }
        Text("Total ${formatRupees(total)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = {
                problem = when {
                    items.isEmpty() -> "Add at least one line"
                    items.any { it.first.isEmpty() } -> "Each line needs a description"
                    items.any { it.second == null } -> "Enter a price for each line, e.g. 1500"
                    else -> null
                }
                if (problem == null) onSend(items.map { QuoteItem(it.first, it.second!!) }, note.trim())
            },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(sendLabel) }
        if (!enabled) Text("Record an inspection video first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "1,250.50" -> 125050 paise; null if it isn't a price. */
private fun parsePaise(text: String): Long? = runCatching {
    // More than two decimals (e.g. 12.345) has no exact paise value: toBigIntegerExact rejects it.
    BigDecimal(text.replace(",", "").trim()).movePointRight(2).toBigIntegerExact().toLong().also { require(it >= 0) }
}.getOrNull()

private fun rupeesText(paise: Long): String = if (paise % 100 == 0L) (paise / 100).toString() else BigDecimal(paise).movePointLeft(2).toPlainString()

// ---- Bits ----

@Composable
private fun Plate(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, modifier = modifier)
}

@Composable
fun StageChip(stage: JobStage) {
    val (container, content) = when (stage) {
        JobStage.COMPLETED -> Color(0xFF1B873F) to Color.White
        JobStage.CHANGES_REQUESTED -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        JobStage.QUOTE_ACCEPTED -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    }
    Text(
        stage.displayName, color = content, style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.background(container, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun Banner(text: String, color: Color) {
    Text(text, modifier = Modifier.fillMaxWidth().background(color, RoundedCornerShape(8.dp)).padding(12.dp))
}

@Composable
fun Message(error: String? = null, notice: String? = null) {
    error?.let { Banner(it, MaterialTheme.colorScheme.errorContainer) }
    notice?.let { Banner(it, Color(0x331B873F)) }
}

@Composable
fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}
