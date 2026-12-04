package com.zeezaglobal.axleos.mechanic

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zeezaglobal.axleos.api.VideoKind
import com.zeezaglobal.axleos.mechanic.data.MechanicApi
import com.zeezaglobal.axleos.mechanic.data.MechanicSession
import com.zeezaglobal.axleos.mechanic.push.MechanicPush
import com.zeezaglobal.axleos.mechanic.ui.JobActions
import com.zeezaglobal.axleos.mechanic.ui.JobScreen
import com.zeezaglobal.axleos.mechanic.ui.JobsScreen
import com.zeezaglobal.axleos.mechanic.ui.Loading
import com.zeezaglobal.axleos.mechanic.ui.RecordVideo
import com.zeezaglobal.axleos.mechanic.ui.Recordings
import com.zeezaglobal.axleos.mechanic.ui.SignInScreen
import com.zeezaglobal.axleos.ui.AxleTheme
import com.zeezaglobal.axleos.ui.SplashScreen
import java.io.File

/** Set at build time, same as the customer app (axleos.serverUrl Gradle property; default localhost:8080 via adb reverse). */
private val SERVER_URL = BuildConfig.SERVER_URL

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        MechanicPush.attach(this)

        setContent {
            val context = LocalContext.current
            val vm = viewModel {
                val api = MechanicApi(SERVER_URL)
                MechanicViewModel(api, MechanicSession(api, context.applicationContext), MechanicPush(context))
            }
            val state by vm.state.collectAsStateWithLifecycle()
            var showSplash by remember { mutableStateOf(true) }

            // The camera app records into a file of ours; remember which across the trip (and rotation).
            var recording by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) } // job id + kind, file path
            var recordingFile by rememberSaveable { mutableStateOf<String?>(null) }
            val record = rememberLauncherForActivityResult(RecordVideo()) { result ->
                val target = recording
                val path = recordingFile
                recording = null
                recordingFile = null
                if (target == null || path == null) return@rememberLauncherForActivityResult
                val file = File(path)
                if (!result.ok) {
                    file.delete()
                    return@rememberLauncherForActivityResult
                }
                val input = Recordings.input(context, file, result.data)
                if (input == null) {
                    file.delete()
                    Toast.makeText(context, "The camera didn't return a video. Try again.", Toast.LENGTH_LONG).show()
                } else {
                    val compressed = Recordings.newFile(context)
                    vm.upload(
                        target.first,
                        VideoKind.valueOf(target.second),
                        prepare = { progress -> Recordings.compressed(context, input, compressed, progress) },
                    ) {
                        file.delete()
                        compressed.delete()
                    }
                }
            }

            AxleTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    if (showSplash) {
                        SplashScreen(logo = painterResource(R.drawable.axle_logo)) { showSplash = false }
                    } else when (val screen = state.screen) {
                        Screen.Starting -> Loading()
                        Screen.SignIn -> SignInScreen(state.busy, state.error, vm::signIn)
                        Screen.Jobs -> JobsScreen(state, vm::open, vm::refresh, vm::logout)
                        is Screen.Job -> {
                            BackHandler(onBack = vm::back)
                            val job = state.job(screen.id)
                            if (job == null) Loading() else JobScreen(
                                job, state,
                                JobActions(
                                    onBack = vm::back,
                                    onRefresh = vm::refresh,
                                    onRecord = { kind ->
                                        val file = Recordings.newFile(context)
                                        recording = job.id to kind.name
                                        recordingFile = file.path
                                        try {
                                            record.launch(Recordings.uriFor(context, file))
                                        } catch (_: ActivityNotFoundException) {
                                            Toast.makeText(context, "No camera app found on this phone", Toast.LENGTH_LONG).show()
                                        }
                                    },
                                    onWatch = { video -> open(Uri.parse(SERVER_URL + video.url)) },
                                    onCall = { open(Uri.parse("tel:${job.customerPhone}"), Intent.ACTION_DIAL) },
                                    onIntroduce = { vm.introduce(job.id) },
                                    onSendQuote = { items, note -> vm.sendQuote(job.id, items, note) },
                                    onComplete = { vm.complete(job.id) },
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun open(uri: Uri, action: String = Intent.ACTION_VIEW) {
        try {
            startActivity(Intent(action, uri))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No app on this phone can open that", Toast.LENGTH_LONG).show()
        }
    }
}
