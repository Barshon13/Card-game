package com.barshon.dak

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlin.system.exitProcess

/**
 * Built-in crash diagnostic screen.
 *
 * Installed as the default uncaught-exception handler from `MainActivity.onCreate`
 * (before anything else runs). Instead of the Android "DAK closed because this app
 * has a bug" system dialog, the user gets this screen with the exact exception
 * message + stack trace, a "Copy Error Log" button and a "Restart App" button.
 *
 * Deliberately lightweight: no ads, no Firebase, no ViewModel, no app theme
 * resources — only plain Material3 + hardcoded colors — so it can always draw
 * even when the crash came from app init itself.
 */
class CrashReportActivity : ComponentActivity() {

    companion object {
        const val EXTRA_CRASH_TRACE = "dak_crash_trace"
        private const val CRASH_FILE_NAME = "dak_crash_report.txt"

        /** True while the crash screen is on screen; the handler falls through to
         * the system default handler instead of relaunching it (no crash loop). */
        @Volatile
        var isShowing: Boolean = false
            private set

        private val installed = java.util.concurrent.atomic.AtomicBoolean(false)

        /** Idempotent: Application installs first; MainActivity's call is a no-op. */
        fun install(context: Context) {
            if (!installed.compareAndSet(false, true)) return
            val appContext = context.applicationContext
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                if (isShowing) {
                    // The crash screen itself crashed: do not loop, use the default handler.
                    previousHandler?.uncaughtException(thread, throwable)
                    return@setDefaultUncaughtExceptionHandler
                }
                var launched = false
                try {
                    val trace = saveTrace(appContext, throwable)
                    val intent = Intent(appContext, CrashReportActivity::class.java).apply {
                        putExtra(EXTRA_CRASH_TRACE, trace)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    }
                    appContext.startActivity(intent)
                    launched = true
                } catch (_: Exception) {
                    try {
                        previousHandler?.uncaughtException(thread, throwable)
                    } catch (_: Exception) {
                    }
                }
                if (launched) {
                    // Kill the crashing process; the system restarts it to show the
                    // crash report activity (standard custom-crash-activity pattern).
                    Process.killProcess(Process.myPid())
                    exitProcess(10)
                }
            }
        }

        private fun saveTrace(context: Context, throwable: Throwable): String {
            val trace = buildString {
                appendLine("DAK crash report")
                appendLine(
                    "Time: " + java.text.SimpleDateFormat(
                        "yyyy-MM-dd HH:mm:ss",
                        java.util.Locale.US,
                    ).format(java.util.Date())
                )
                appendLine("App version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine()
                appendLine(throwable.toString())
                throwable.stackTrace.forEach { appendLine("    at $it") }
                var cause = throwable.cause
                while (cause != null) {
                    appendLine("Caused by: $cause")
                    cause.stackTrace.forEach { appendLine("    at $it") }
                    cause = cause.cause
                }
            }
            runCatching {
                File(context.cacheDir, CRASH_FILE_NAME).writeText(trace)
            }
            return trace
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isShowing = true
        val trace = intent.getStringExtra(EXTRA_CRASH_TRACE)
            ?: runCatching { File(cacheDir, CRASH_FILE_NAME).readText() }.getOrNull()
            ?: "No crash details were saved."
        setContent {
            CrashReportScreen(trace = trace)
        }
    }

    override fun onDestroy() {
        isShowing = false
        super.onDestroy()
    }
}

@Composable
private fun CrashReportScreen(trace: String) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    MaterialTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF07130E))
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "DAK closed unexpectedly",
                color = Color(0xFFFDE68A),
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
            )
            Text(
                text = "The app hit a bug. Copy the log below and send it to the developer — or restart and keep playing.",
                color = Color(0xFFE5F2EB),
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0B1F16))
                    .verticalScroll(scrollState)
                    .padding(12.dp),
            ) {
                Text(
                    text = trace,
                    color = Color(0xFFD1FAE5),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = {
                        runCatching {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("DAK crash log", trace))
                            Toast.makeText(context, "Error log copied", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF153426),
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text(text = "Copy Error Log", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = {
                        runCatching {
                            val launchIntent = context.packageManager
                                .getLaunchIntentForPackage(context.packageName)?.apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                                }
                            if (launchIntent != null) {
                                context.startActivity(launchIntent)
                            }
                            (context as? Activity)?.finish()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFF59E0B),
                        contentColor = Color(0xFF261403),
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text(text = "Restart App", fontSize = 13.sp, fontWeight = FontWeight.Black)
                }
            }
        }
    }
}
