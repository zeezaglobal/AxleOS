package com.zeezaglobal.axleos.customer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zeezaglobal.axleos.api.CustomerProfile
import com.zeezaglobal.axleos.api.MyVehicleDto
import com.zeezaglobal.axleos.platform.SystemBackHandler
import com.zeezaglobal.axleos.ui.ErrorText
import com.zeezaglobal.axleos.ui.FormPage
import com.zeezaglobal.axleos.ui.PrimaryButton

@Composable
fun CustomerApp(viewModel: CustomerViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (val screen = state.screen) {
        CustomerScreen.Starting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        CustomerScreen.EnterPhone -> PhoneScreen(state.busy, state.error, viewModel::sendCode)
        is CustomerScreen.EnterCode -> {
            SystemBackHandler(onBack = viewModel::changeNumber)
            CodeScreen(screen, state.busy, state.error, viewModel::verify, viewModel::resendCode, viewModel::changeNumber)
        }
        is CustomerScreen.Home -> HomeScreen(screen, viewModel::refresh, viewModel::logout)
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
            supportingText = { Text("Use the number your workshop has. We'll text you a code.") },
            singleLine = true,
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
    FormPage(title = "Enter the code", subtitle = "We texted a ${CustomerViewModel.CODE_LENGTH}-digit code to ${screen.phone}.") {
        OutlinedTextField(
            value = code,
            onValueChange = { value ->
                code = value.filter(Char::isDigit).take(CustomerViewModel.CODE_LENGTH)
                // Sign in as soon as the last digit is typed.
                if (code.length == CustomerViewModel.CODE_LENGTH && !busy) onVerify(code)
            },
            label = { Text("Code") },
            singleLine = true,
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
private fun HomeScreen(screen: CustomerScreen.Home, onRefresh: () -> Unit, onLogout: () -> Unit) {
    val profile = screen.profile
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (profile.name.isNotBlank()) "Hi, ${profile.name.substringBefore(' ')}" else "Welcome")
                        Text(profile.phone, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                actions = { Menu(onRefresh, onLogout) },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (screen.loading) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                screen.loadError?.let { message -> item { ErrorCard(message, onRefresh) } }
                item {
                    Text("My vehicles", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
                if (screen.vehicles.isEmpty() && !screen.loading && screen.loadError == null) {
                    item { NoVehicles(profile) }
                }
                items(screen.vehicles, key = { it.id }) { VehicleCard(it) }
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
private fun Menu(onRefresh: () -> Unit, onLogout: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text("⋮", style = MaterialTheme.typography.titleLarge) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Refresh") }, onClick = { open = false; onRefresh() })
            DropdownMenuItem(text = { Text("Sign out") }, onClick = { open = false; onLogout() })
        }
    }
}

@Composable
private fun VehicleCard(vehicle: MyVehicleDto) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                vehicle.registrationNumber,
                style = MaterialTheme.typography.titleLarge,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
            )
            Text(
                listOfNotNull("${vehicle.make} ${vehicle.model}", vehicle.year?.toString(), vehicle.color.ifEmpty { null })
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (vehicle.workshopName.isNotEmpty()) {
                Text(
                    "Serviced at ${vehicle.workshopName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NoVehicles(profile: CustomerProfile) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp)) {
            Text(message, color = MaterialTheme.colorScheme.onErrorContainer)
            TextButton(onClick = onRetry, modifier = Modifier.align(Alignment.End)) { Text("Retry") }
        }
    }
}
