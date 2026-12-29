package com.barshon.dak.network

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.barshon.dak.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Privacy-light usage stats, crash reports and user feedback for the
 * Dak Admin app (Barshon, 2026-12-24).
 *
 * What leaves the device:
 * - Anonymous daily counters only: /stats/daily/<yyyy-MM-dd>/
 *   {firstOpens, opens, matches} incremented by 1. No uid, no name,
 *   no device id is stored with the counts. "opens" counts at most
 *   once per day per install (local flag), "firstOpens" once ever
 *   per install, "matches" once per completed match (local daily
 *   cap). These are install counts, not people counts.
 * - Crash reports: timestamp, app version, device model, Android
 *   version, exception class/message and a truncated stack trace.
 *   No uid or personal data. Queued on disk (max [MAX_QUEUED_CRASHES])
 *   and uploaded on a later launch, so offline crashes still arrive.
 * - Feedback the user explicitly types in Settings and sends, with an
 *   optional contact they may leave blank.
 *
 * Writes need an authenticated user (database rules), so we reuse the
 * anonymous Firebase sign-in the online mode already uses. Every
 * entry point is guarded: stats must never crash or block the game.
 */
object StatsReporter {

    private const val TAG = "DakStats"
    private const val DATABASE_URL =
        "https://dak-be904-default-rtdb.asia-southeast1.firebasedatabase.app/"
    private const val PREFS = "dak_stats"
    private const val KEY_FIRST_OPEN_DONE = "first_open_done"
    private const val KEY_LAST_OPEN_DAY = "last_open_day"
    private const val KEY_MATCH_DAY = "match_day"
    private const val KEY_MATCH_COUNT = "match_count"
    private const val KEY_FEEDBACK_DAY = "feedback_day"
    private const val KEY_FEEDBACK_COUNT = "feedback_count"
    private const val KEY_FEEDBACK_LAST_AT = "feedback_last_at"

    private const val MAX_MATCHES_PER_DAY = 50
    private const val MAX_FEEDBACK_PER_DAY = 3
    private const val FEEDBACK_MIN_GAP_MS = 60_000L
    const val MAX_FEEDBACK_CHARS = 1_000
    const val MAX_CONTACT_CHARS = 120

    private const val CRASH_DIR = "crash_queue"
    private const val MAX_QUEUED_CRASHES = 5
    private const val MAX_STACK_CHARS = 6_000
    private const val MAX_MESSAGE_CHARS = 500

    /** Queued crashes older than this are dropped, not uploaded stale. */
    private const val CRASH_QUEUE_TTL_MS = 7L * 24 * 60 * 60 * 1000

    /** A queued crash file larger than this is corrupt/hostile: drop it. */
    private const val MAX_CRASH_FILE_BYTES = 64L * 1024

    /** Auth/write callbacks that never arrive must not wedge callers. */
    private const val AUTH_TIMEOUT_MS = 15_000L

    /** Auth (above) plus the write itself; see [increment]. */
    private const val INCREMENT_TIMEOUT_MS = 30_000L
    private const val FEEDBACK_TIMEOUT_MS = 15_000L

    private val mainHandler = Handler(Looper.getMainLooper())

    // In-flight daily-counter increments, so a flag that is only set
    // on success (below) cannot double-count while its write is
    // still pending, and the match cap counts pending writes too.
    private val pendingIncrements = mutableSetOf<String>()
    private var pendingMatchIncrements = 0

    private fun today(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /**
     * Runs [block] once a Firebase user (anonymous is fine) exists.
     * Exactly one of [block]/[onFailure] runs: if sign-in never calls
     * back, [AUTH_TIMEOUT_MS] settles as failure and a late sign-in
     * success is ignored instead of writing twice / after the caller
     * already gave up.
     */
    private fun withAuth(
        context: Context,
        onFailure: () -> Unit = {},
        block: () -> Unit,
    ) {
        val settled = AtomicBoolean(false)
        fun failOnce() {
            if (settled.compareAndSet(false, true)) runCatching(onFailure)
        }
        val timeout = Runnable {
            Log.w(TAG, "anonymous sign-in timed out; reset")
            failOnce()
        }
        mainHandler.postDelayed(timeout, AUTH_TIMEOUT_MS)
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
            val auth = FirebaseAuth.getInstance()
            if (auth.currentUser != null) {
                mainHandler.removeCallbacks(timeout)
                if (settled.compareAndSet(false, true)) {
                    runCatching(block).onFailure { runCatching(onFailure) }
                }
            } else {
                auth.signInAnonymously()
                    .addOnSuccessListener {
                        mainHandler.removeCallbacks(timeout)
                        if (settled.compareAndSet(false, true)) {
                            runCatching(block).onFailure { runCatching(onFailure) }
                        }
                    }
                    .addOnFailureListener { e ->
                        mainHandler.removeCallbacks(timeout)
                        Log.w(TAG, "anonymous sign-in failed: ${e.message}")
                        failOnce()
                    }
            }
        }.onFailure {
            mainHandler.removeCallbacks(timeout)
            Log.w(TAG, "stats init failed: ${it.message}")
            failOnce()
        }
    }

    /**
     * Increments one daily counter for [day] (captured by the caller,
     * so a write landing after midnight still counts the right day).
     * [onSuccess] runs only after the write is acknowledged — local
     * "already counted" flags are set there, never optimistically, so
     * a failed/offline write is retried on a later launch/match
     * instead of being silently lost. [onFailure] runs exactly once
     * on auth failure/timeout/write failure.
     */
    private fun increment(
        context: Context,
        field: String,
        day: String,
        onSuccess: () -> Unit = {},
        onFailure: () -> Unit = {},
    ) {
        val settled = AtomicBoolean(false)
        fun succeedOnce() {
            if (settled.compareAndSet(false, true)) runCatching(onSuccess)
        }
        fun failOnce() {
            if (settled.compareAndSet(false, true)) runCatching(onFailure)
        }
        // The write itself can also hang without a callback; bound it
        // the same way so pending-increment guards always clear.
        val timeout = Runnable {
            Log.w(TAG, "stats increment $field timed out; reset")
            failOnce()
        }
        mainHandler.postDelayed(timeout, INCREMENT_TIMEOUT_MS)
        withAuth(context, onFailure = {
            mainHandler.removeCallbacks(timeout)
            failOnce()
        }) {
            FirebaseDatabase.getInstance(DATABASE_URL)
                .getReference("stats/daily/$day/$field")
                .setValue(ServerValue.increment(1))
                .addOnSuccessListener {
                    mainHandler.removeCallbacks(timeout)
                    succeedOnce()
                }
                .addOnFailureListener { e ->
                    mainHandler.removeCallbacks(timeout)
                    Log.w(TAG, "stats increment $field failed: ${e.message}")
                    failOnce()
                }
        }
    }

    /**
     * Call once per process start (DakApplication). Counts this
     * install at most once per day, plus a one-time first-open, and
     * flushes any queued crash reports.
     */
    fun reportOpen(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val day = today()
            // Flags are written only on acknowledged success: setting
            // them before the write lost the count forever whenever
            // the write failed (offline first launch). Pending guards
            // stop a repeat call double-counting while in flight.
            if (!prefs.getBoolean(KEY_FIRST_OPEN_DONE, false) &&
                synchronized(pendingIncrements) { pendingIncrements.add("firstOpens") }
            ) {
                increment(
                    appContext, "firstOpens", day,
                    onSuccess = {
                        synchronized(pendingIncrements) {
                            pendingIncrements.remove("firstOpens")
                        }
                        prefs.edit().putBoolean(KEY_FIRST_OPEN_DONE, true).apply()
                    },
                    onFailure = {
                        synchronized(pendingIncrements) {
                            pendingIncrements.remove("firstOpens")
                        }
                    },
                )
            }
            if (prefs.getString(KEY_LAST_OPEN_DAY, null) != day &&
                synchronized(pendingIncrements) { pendingIncrements.add("opens:$day") }
            ) {
                increment(
                    appContext, "opens", day,
                    onSuccess = {
                        synchronized(pendingIncrements) {
                            pendingIncrements.remove("opens:$day")
                        }
                        prefs.edit().putString(KEY_LAST_OPEN_DAY, day).apply()
                    },
                    onFailure = {
                        synchronized(pendingIncrements) {
                            pendingIncrements.remove("opens:$day")
                        }
                    },
                )
            }
        }.onFailure { Log.w(TAG, "reportOpen failed: ${it.message}") }
        flushPendingCrashes(appContext)
    }

    /** Call when a match finishes (any mode). Locally capped per day. */
    fun reportMatch(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val day = today()
            val count = if (prefs.getString(KEY_MATCH_DAY, null) == day) {
                prefs.getInt(KEY_MATCH_COUNT, 0)
            } else {
                0
            }
            // Cap counts acknowledged + still-pending writes; the
            // persisted count itself advances only on success, so a
            // failed write neither loses the match nor burns cap.
            val pending = synchronized(pendingIncrements) { pendingMatchIncrements }
            if (count + pending >= MAX_MATCHES_PER_DAY) return
            synchronized(pendingIncrements) { pendingMatchIncrements++ }
            increment(
                appContext, "matches", day,
                onSuccess = {
                    synchronized(pendingIncrements) {
                        pendingMatchIncrements =
                            (pendingMatchIncrements - 1).coerceAtLeast(0)
                    }
                    // Re-read: other matches may have landed meanwhile.
                    val current = if (prefs.getString(KEY_MATCH_DAY, null) == day) {
                        prefs.getInt(KEY_MATCH_COUNT, 0)
                    } else {
                        0
                    }
                    prefs.edit()
                        .putString(KEY_MATCH_DAY, day)
                        .putInt(KEY_MATCH_COUNT, current + 1)
                        .apply()
                },
                onFailure = {
                    synchronized(pendingIncrements) {
                        pendingMatchIncrements =
                            (pendingMatchIncrements - 1).coerceAtLeast(0)
                    }
                },
            )
        }.onFailure { Log.w(TAG, "reportMatch failed: ${it.message}") }
    }

    /**
     * Completed-match event for Admin detail (2026-12-26; player
     * UID added v51 at Barshon's request). No names, no room code.
     * Caller ensures only one device
     * per match writes (offline device, or private-match host).
     * Local daily cap shares the match counter cap.
     */
    fun reportMatchEvent(
        context: Context, mode: String, startedAtMs: Long,
        targetScore: Int, winnerTeam: String, rounds: Int,
        scoreX: Int, scoreY: Int, playerUid: String = "",
    ) {
        val appContext = context.applicationContext
        runCatching {
            val now = System.currentTimeMillis()
            val start = if (startedAtMs in 1..now) startedAtMs else now
            val cleanUid = playerUid.trim().take(40)
                .takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) } ?: ""
            val locale = java.util.Locale.getDefault()
            val event = mapOf<String, Any>(
                "timestamp" to now,
                "startedAt" to start,
                "durationSec" to ((now - start) / 1000L).coerceIn(0L, 86_400L),
                "mode" to mode,
                "targetScore" to targetScore.coerceIn(1, 500),
                "winnerTeam" to winnerTeam,
                "rounds" to rounds.coerceIn(0, 200),
                "scoreX" to scoreX.coerceIn(-500, 2000),
                "scoreY" to scoreY.coerceIn(-500, 2000),
                "appVersionCode" to BuildConfig.VERSION_CODE,
                // v51: writer's player UID (dak_…) so Admin match
                // statistics can group by player. No name/room code.
                "playerUid" to cleanUid,
                "language" to locale.language.take(8),
                "country" to locale.country.take(8),
            )
            withAuth(appContext) {
                val ref = FirebaseDatabase.getInstance(DATABASE_URL)
                    .getReference("matchEvents")
                ref.push().setValue(event)
                    .addOnFailureListener { e ->
                        // Older published rules reject the new fields
                        // ($other: false). Retry once without them so
                        // the match is still counted until the updated
                        // database.rules.json is deployed.
                        Log.w(TAG, "match event with uid failed, retrying legacy: ${e.message}")
                        val legacy = event - "playerUid" - "language" - "country"
                        ref.push().setValue(legacy)
                            .addOnFailureListener { e2 ->
                                Log.w(TAG, "match event failed: ${e2.message}")
                            }
                    }
            }
        }.onFailure { Log.w(TAG, "reportMatchEvent failed: ${it.message}") }
    }

    /**
     * Queues a crash report on disk. Called from the uncaught
     * exception handler, so it must be fast, synchronous and never
     * throw. Upload happens on the next launch ([flushPendingCrashes]).
     */
    fun queueCrash(context: Context, throwable: Throwable) {
        runCatching {
            val dir = File(context.filesDir, CRASH_DIR)
            if (!dir.exists()) dir.mkdirs()
            val existing = dir.listFiles()?.sortedBy { it.name } ?: emptyList()
            // Expired queue entries are dropped, never uploaded stale.
            val cutoffMs = System.currentTimeMillis() - CRASH_QUEUE_TTL_MS
            existing.filter { it.lastModified() in 1 until cutoffMs }
                .forEach { it.delete() }
            // Keep only the newest few; a crash loop must not fill disk.
            existing.filter { it.exists() }
                .dropLast(MAX_QUEUED_CRASHES - 1).forEach { it.delete() }
            val stack = buildString {
                appendLine(throwable.toString())
                throwable.stackTrace.forEach { appendLine("    at $it") }
                val seen = java.util.Collections.newSetFromMap(
                    java.util.IdentityHashMap<Throwable, Boolean>(),
                )
                seen.add(throwable)
                var cause = throwable.cause
                while (cause != null && seen.add(cause)) {
                    appendLine("Caused by: $cause")
                    cause.stackTrace.forEach { appendLine("    at $it") }
                    cause = cause.cause
                }
            }.take(MAX_STACK_CHARS)
            val json = JSONObject()
                .put("timestamp", System.currentTimeMillis())
                .put("appVersionCode", BuildConfig.VERSION_CODE)
                .put("appVersionName", BuildConfig.VERSION_NAME)
                .put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}".take(80))
                .put("androidVersion", "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})".take(40))
                .put("exceptionClass", throwable.javaClass.name.take(200))
                .put("message", (throwable.message ?: "").take(MAX_MESSAGE_CHARS))
                .put("stackTrace", stack)
            File(dir, "crash_${System.currentTimeMillis()}.json")
                .writeText(json.toString())
        }
    }

    /** Uploads queued crash reports; deletes each only after success. */
    fun flushPendingCrashes(context: Context) {
        val appContext = context.applicationContext
        val cutoffMs = System.currentTimeMillis() - CRASH_QUEUE_TTL_MS
        val files = runCatching {
            File(appContext.filesDir, CRASH_DIR)
                .listFiles()?.sortedBy { it.name } ?: emptyList()
        }.getOrDefault(emptyList()).filter { file ->
            // Expiry + size bound before any read: a crash queued
            // weeks ago (or a corrupt oversized file) is dropped
            // instead of uploaded / read whole into memory.
            val keep = file.length() in 1..MAX_CRASH_FILE_BYTES &&
                (file.lastModified() == 0L || file.lastModified() >= cutoffMs)
            if (!keep) runCatching { file.delete() }
            keep
        }
        if (files.isEmpty()) return
        withAuth(appContext) {
            val ref = FirebaseDatabase.getInstance(DATABASE_URL)
                .getReference("crashReports")
            files.forEach { file ->
                runCatching {
                    val json = JSONObject(file.readText())
                    // A timestamp past the TTL (file mtime can be
                    // refreshed by a copy/restore) also expires.
                    val crashAtMs = json.optLong("timestamp")
                    if (crashAtMs in 1 until cutoffMs) {
                        runCatching { file.delete() }
                        return@runCatching
                    }
                    // Re-cap every field on upload: the queue file is
                    // on-disk input, not trusted to still be bounded.
                    val payload = mapOf<String, Any?>(
                        "timestamp" to crashAtMs,
                        "appVersionCode" to json.optInt("appVersionCode"),
                        "appVersionName" to json.optString("appVersionName").take(40),
                        "deviceModel" to json.optString("deviceModel").take(80),
                        "androidVersion" to json.optString("androidVersion").take(40),
                        "exceptionClass" to json.optString("exceptionClass").take(200),
                        "message" to json.optString("message").take(MAX_MESSAGE_CHARS),
                        "stackTrace" to json.optString("stackTrace").take(MAX_STACK_CHARS),
                    )
                    ref.push().setValue(payload)
                        .addOnSuccessListener { runCatching { file.delete() } }
                        .addOnFailureListener { e ->
                            Log.w(TAG, "crash upload failed: ${e.message}")
                        }
                }.onFailure {
                    // Corrupt queue file: drop it instead of retrying forever.
                    runCatching { file.delete() }
                }
            }
        }
    }

    sealed interface FeedbackResult {
        data object Sent : FeedbackResult
        data object RateLimited : FeedbackResult
        data object Failed : FeedbackResult
    }

    /**
     * Sends user-typed feedback to /feedback. Category is one of
     * "bug", "suggestion", "other". Contact is optional and blank by
     * default; nothing identifying is attached automatically.
     * Locally rate-limited to [MAX_FEEDBACK_PER_DAY] per day with a
     * minimum gap between sends.
     */
    fun submitFeedback(
        context: Context,
        category: String,
        message: String,
        contact: String,
        onResult: (FeedbackResult) -> Unit,
    ) {
        val appContext = context.applicationContext
        val cleanMessage = message.trim().take(MAX_FEEDBACK_CHARS)
        if (cleanMessage.length < 3) {
            onResult(FeedbackResult.Failed)
            return
        }
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val day = today()
        val count = if (prefs.getString(KEY_FEEDBACK_DAY, null) == day) {
            prefs.getInt(KEY_FEEDBACK_COUNT, 0)
        } else {
            0
        }
        val lastAt = prefs.getLong(KEY_FEEDBACK_LAST_AT, 0L)
        if (count >= MAX_FEEDBACK_PER_DAY ||
            System.currentTimeMillis() - lastAt < FEEDBACK_MIN_GAP_MS
        ) {
            onResult(FeedbackResult.RateLimited)
            return
        }
        val payload = mapOf<String, Any?>(
            "timestamp" to ServerValue.TIMESTAMP,
            "category" to when (category) {
                "bug", "suggestion" -> category
                else -> "other"
            },
            "message" to cleanMessage,
            "contact" to contact.trim().take(MAX_CONTACT_CHARS),
            "appVersionCode" to BuildConfig.VERSION_CODE,
            "appVersionName" to BuildConfig.VERSION_NAME,
            "read" to false,
        )
        val completed = AtomicBoolean(false)
        var timeout: Runnable? = null
        fun finish(result: FeedbackResult) {
            if (!completed.compareAndSet(false, true)) return
            timeout?.let { mainHandler.removeCallbacks(it) }
            if (result == FeedbackResult.Sent) {
                prefs.edit()
                    .putString(KEY_FEEDBACK_DAY, day)
                    .putInt(KEY_FEEDBACK_COUNT, count + 1)
                    .putLong(KEY_FEEDBACK_LAST_AT, System.currentTimeMillis())
                    .apply()
            }
            onResult(result)
        }
        // Timeout/reset: auth or the write never calling back must
        // still deliver exactly one result (the UI waits on it) and
        // must not consume the daily rate-limit allowance. A late
        // success after the timeout no-ops on the completed guard.
        timeout = Runnable {
            Log.w(TAG, "feedback send timed out; reset")
            finish(FeedbackResult.Failed)
        }.also { mainHandler.postDelayed(it, FEEDBACK_TIMEOUT_MS) }
        runCatching {
            if (FirebaseApp.getApps(appContext).isEmpty()) {
                FirebaseApp.initializeApp(appContext)
            }
            val auth = FirebaseAuth.getInstance()
            val send = {
                FirebaseDatabase.getInstance(DATABASE_URL)
                    .getReference("feedback")
                    .push()
                    .setValue(payload)
                    .addOnSuccessListener { finish(FeedbackResult.Sent) }
                    .addOnFailureListener { e ->
                        Log.w(TAG, "feedback send failed: ${e.message}")
                        finish(FeedbackResult.Failed)
                    }
            }
            if (auth.currentUser != null) {
                send()
            } else {
                auth.signInAnonymously()
                    .addOnSuccessListener { runCatching(send) }
                    .addOnFailureListener { finish(FeedbackResult.Failed) }
            }
        }.onFailure { finish(FeedbackResult.Failed) }
    }
}
