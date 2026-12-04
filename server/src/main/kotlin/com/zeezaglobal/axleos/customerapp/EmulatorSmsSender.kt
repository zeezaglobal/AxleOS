package com.zeezaglobal.axleos.customerapp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Development stand-in: logs the message like [LogSmsSender], then delivers it as an incoming SMS
 * to every running Android emulator (`adb emu sms send`), so codes and links show up in the
 * emulator's Messages app. The recipient's number is ignored: every emulator gets every message.
 *
 * Turn it on with SMS_TO_EMULATOR=true. A failure to reach adb is logged and never fails the
 * request, since the message is in the log either way.
 */
class EmulatorSmsSender(
    private val adb: String = findAdb(),
    private val sender: String = "AXLEOS",
) : SmsSender {
    private val log = LoggerFactory.getLogger(EmulatorSmsSender::class.java)
    private val fallback = LogSmsSender()

    override suspend fun send(phone: String, message: SmsMessage) {
        fallback.send(phone, message)
        withContext(Dispatchers.IO) {
            try {
                val emulators = emulators()
                if (emulators.isEmpty()) {
                    log.warn("[SMS emulator] no running emulator found with {}", adb)
                    return@withContext
                }
                // The emulator console reads one command per line, so a newline in the text
                // would start a new console command.
                val text = message.text.replace(Regex("[\\p{Cntrl}]+"), " ").trim()
                for (serial in emulators) {
                    val (code, out) = run(listOf(adb, "-s", serial, "emu", "sms", "send", sender, text))
                    if (code == 0 && out.contains("OK")) log.info("[SMS emulator] delivered to {} (for {})", serial, phone)
                    else log.warn("[SMS emulator] {} refused the message: {}", serial, out.trim())
                }
            } catch (e: Exception) {
                log.warn("[SMS emulator] could not run adb ({}): {}", adb, e.message)
            }
        }
    }

    /** Serials of running emulators, e.g. "emulator-5554". Real phones are left alone. */
    private fun emulators(): List<String> =
        run(listOf(adb, "devices")).second.lineSequence()
            .map { it.trim().split(Regex("\\s+")) }
            .filter { it.size >= 2 && it[0].startsWith("emulator-") && it[1] == "device" }
            .map { it[0] }
            .toList()

    private fun run(command: List<String>): Pair<Int, String> {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(10, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return -1 to "timed out"
        }
        return process.exitValue() to out
    }

    companion object {
        /** ADB_PATH, else adb in the Android SDK (ANDROID_HOME, ANDROID_SDK_ROOT, the default install), else "adb" on the PATH. */
        fun findAdb(env: (String) -> String? = System::getenv): String {
            env("ADB_PATH")?.takeIf { it.isNotBlank() }?.let { return it }
            val exe = if (System.getProperty("os.name").startsWith("Windows")) "adb.exe" else "adb"
            val sdks = listOfNotNull(
                env("ANDROID_HOME"),
                env("ANDROID_SDK_ROOT"),
                env("LOCALAPPDATA")?.let { "$it/Android/Sdk" },
                env("HOME")?.let { "$it/Library/Android/sdk" },
                env("HOME")?.let { "$it/Android/Sdk" },
            )
            return sdks.map { File(it, "platform-tools/$exe") }.firstOrNull { it.isFile }?.path ?: "adb"
        }
    }
}
