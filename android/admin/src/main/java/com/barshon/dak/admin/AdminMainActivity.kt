package com.barshon.dak.admin

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.launch

/** Dak Admin — Barshon's private control app. NOT for Play Store, never share. */
const val ADMIN_UID = "mtdNbsRRNSTqEArYNyGWZd6SQS82"

private const val DATABASE_URL =
    "https://dak-be904-default-rtdb.asia-southeast1.firebasedatabase.app/"

/**
 * Short Bengali status copy for a raw Firebase/Auth failure. The raw
 * SDK message goes to logcat only; the screen shows [prefix] plus a
 * plain hint (permission / connection / credentials / retry).
 */
private fun adminErrorText(prefix: String, raw: String?): String {
    Log.w("DakAdmin", "$prefix: $raw")
    val text = raw.orEmpty()
    val hint = when {
        text.contains("permission", ignoreCase = true) ||
            text.contains("PERMISSION_DENIED") ->
            "অনুমতি মেলেনি — admin account ও rules দেখো"
        text.contains("password", ignoreCase = true) ||
            text.contains("credential", ignoreCase = true) ||
            text.contains("no user record", ignoreCase = true) ||
            text.contains("badly formatted", ignoreCase = true) ->
            "email/password ঠিক আছে কিনা দেখো"
        text.contains("too many", ignoreCase = true) ||
            text.contains("TOO_MANY", ignoreCase = true) ->
            "অনেকবার চেষ্টা হয়েছে — একটু পরে আবার করো"
        text.contains("network", ignoreCase = true) ||
            text.contains("unavailable", ignoreCase = true) ||
            text.contains("disconnected", ignoreCase = true) ||
            text.contains("timeout", ignoreCase = true) ->
            "internet সংযোগ দেখে আবার চেষ্টা করো"
        else -> "আবার চেষ্টা করো"
    }
    return "$prefix: $hint"
}

private fun adminErrorText(prefix: String, error: Throwable?): String =
    adminErrorText(prefix, error?.message)

/** Full /adminConfig shape. Real ads ON by default (v48: Unity+Vungle direct; admobEnabled = direct-ads master, legacy name). minRequired 39, latest 48. */
data class AdminConfig(
    val enabled: Boolean = true,
    val admobEnabled: Boolean = true,
    val bannerEnabled: Boolean = true,
    val showBannerOnHome: Boolean = true,
    val showInterstitialAfterMatch: Boolean = true,
    val interstitialCooldownSec: Int = 180,
    val rewardedThemeEnabled: Boolean = true,
    val rewardedCooldownSec: Int = 900,
    val rewardedDailyCap: Int = 8,
    // v57: Vungle only by default; Unity off until Barshon turns it on.
    val unityEnabled: Boolean = false,
    val vungleEnabled: Boolean = true,
    val unityGameId: String = "800560219",
    val vungleAppId: String = "6b2feed39f50059c6e7f4ab8",
    val unityBannerPlacement: String = "DAK_BANNER",
    val unityInterstitialPlacement: String = "DAK_INTERSTITIAL",
    val unityRewardedPlacement: String = "DAK_REWARDED",
    // v50: fullscreen Vungle-first (shorter ads); preserved on Save,
    // no Admin toggle yet — flip in remote-ads.json / RTDB if needed.
    val fullscreenVungleFirst: Boolean = true,
    val vungleBannerPlacement: String = "DAK_BANNER-2382960",
    val vungleInterstitialPlacement: String = "DAK_INTERSTITIAL-8998352",
    val vungleRewardedPlacement: String = "DAK_REWARDED-8122290",
    val minRequiredVersionCode: Int = 48,
    val latestVersionCode: Int = 57,
    /** Version actually serving on Play; Force above this locks players out. */
    val playLiveVersionCode: Int = 50,
    val updateTitle: String = "Update Available",
    val updateMessage: String =
        "A new version of DAK is available on Google Play with smoother multiplayer and gameplay improvements.",
    val announcementEnabled: Boolean = false,
    val announcementText: String = "",
    val announcementStartAt: Long = 0L,
    val announcementEndAt: Long = 0L,
    val maintenanceEnabled: Boolean = false,
    val maintenanceMessage: String = "",
    val title: String = "DAK 2v2 Card Game",
    val subtitle: String = "Play Solo, Online Room & Offline Bluetooth",
    // Sponsor fields: carried through load/save so an Admin save never
    // blanks a sponsor set in RTDB / remote-ads.json.
    val imageUrl: String = "",
    val clickUrl: String = "",
    val showOnHome: Boolean = false,
    val showAfterMatch: Boolean = false,
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "enabled" to enabled,
        "admobEnabled" to admobEnabled,
        "bannerEnabled" to bannerEnabled,
        "showBannerOnHome" to showBannerOnHome,
        "showInterstitialAfterMatch" to showInterstitialAfterMatch,
        "interstitialCooldownSec" to interstitialCooldownSec,
        "rewardedThemeEnabled" to rewardedThemeEnabled,
        "rewardedCooldownSec" to rewardedCooldownSec,
        "rewardedDailyCap" to rewardedDailyCap,
        "unityEnabled" to unityEnabled,
        "vungleEnabled" to vungleEnabled,
        "unityGameId" to unityGameId.trim(),
        "vungleAppId" to vungleAppId.trim(),
        "unityBannerPlacement" to unityBannerPlacement.trim(),
        "unityInterstitialPlacement" to unityInterstitialPlacement.trim(),
        "unityRewardedPlacement" to unityRewardedPlacement.trim(),
        "fullscreenVungleFirst" to fullscreenVungleFirst,
        "vungleBannerPlacement" to vungleBannerPlacement.trim(),
        "vungleInterstitialPlacement" to vungleInterstitialPlacement.trim(),
        "vungleRewardedPlacement" to vungleRewardedPlacement.trim(),
        "minRequiredVersionCode" to minRequiredVersionCode,
        "latestVersionCode" to latestVersionCode,
        "playLiveVersionCode" to playLiveVersionCode,
        "updateTitle" to updateTitle.trim().take(80),
        "updateMessage" to updateMessage.trim().take(240),
        "title" to title,
        "subtitle" to subtitle,
        "imageUrl" to imageUrl.trim(),
        "clickUrl" to clickUrl.trim(),
        "showOnHome" to showOnHome,
        "showAfterMatch" to showAfterMatch,
        "announcement" to mapOf(
            "enabled" to announcementEnabled,
            "text" to announcementText.trim().take(300),
            "startAt" to announcementStartAt,
            "endAt" to announcementEndAt,
        ),
        "maintenance" to mapOf(
            "enabled" to maintenanceEnabled,
            "message" to maintenanceMessage.trim().take(300),
        ),
        "updatedAt" to ServerValue.TIMESTAMP,
    )

    /**
     * Subset the currently-published RTDB rules accept. Newer fields
     * (placements, order, schedule, play-live) are rejected by the old
     * $other:false rules until database.rules.json is redeployed, so
     * Save retries with this map instead of failing outright.
     */
    fun toLegacyMap(): Map<String, Any?> {
        val full = toMap().toMutableMap()
        listOf(
            "unityEnabled", "vungleEnabled", "unityGameId", "vungleAppId",
            "unityBannerPlacement", "unityInterstitialPlacement", "unityRewardedPlacement",
            "fullscreenVungleFirst", "vungleBannerPlacement", "vungleInterstitialPlacement",
            "vungleRewardedPlacement", "playLiveVersionCode",
        ).forEach { full.remove(it) }
        full["announcement"] = mapOf(
            "enabled" to announcementEnabled,
            "text" to announcementText.trim().take(300),
        )
        return full
    }

    companion object {
        fun fromSnapshot(snap: DataSnapshot): AdminConfig {
            val d = AdminConfig()
            if (!snap.exists()) return d
            fun bool(key: String, fallback: Boolean) =
                snap.child(key).getValue(Boolean::class.java) ?: fallback
            fun int(key: String, fallback: Int) =
                snap.child(key).getValue(Long::class.java)?.toInt() ?: fallback
            fun str(key: String, fallback: String) =
                snap.child(key).getValue(String::class.java) ?: fallback
            fun long(key: String, fallback: Long) =
                snap.child(key).getValue(Long::class.java) ?: fallback
            val ann = snap.child("announcement")
            val maint = snap.child("maintenance")
            return AdminConfig(
                enabled = bool("enabled", d.enabled),
                admobEnabled = bool("admobEnabled", d.admobEnabled),
                bannerEnabled = bool("bannerEnabled", d.bannerEnabled),
                showBannerOnHome = bool("showBannerOnHome", d.showBannerOnHome),
                showInterstitialAfterMatch =
                    bool("showInterstitialAfterMatch", d.showInterstitialAfterMatch),
                interstitialCooldownSec = int("interstitialCooldownSec", d.interstitialCooldownSec).coerceIn(15, 600),
                rewardedThemeEnabled = bool("rewardedThemeEnabled", d.rewardedThemeEnabled),
                rewardedCooldownSec = int("rewardedCooldownSec", d.rewardedCooldownSec).coerceIn(60, 3600),
                rewardedDailyCap = int("rewardedDailyCap", d.rewardedDailyCap).coerceIn(1, 20),
                unityEnabled = bool("unityEnabled", d.unityEnabled),
                vungleEnabled = bool("vungleEnabled", d.vungleEnabled),
                unityGameId = str("unityGameId", d.unityGameId),
                vungleAppId = str("vungleAppId", d.vungleAppId),
                unityBannerPlacement = str("unityBannerPlacement", d.unityBannerPlacement),
                unityInterstitialPlacement = str("unityInterstitialPlacement", d.unityInterstitialPlacement),
                unityRewardedPlacement = str("unityRewardedPlacement", d.unityRewardedPlacement),
                fullscreenVungleFirst = bool("fullscreenVungleFirst", d.fullscreenVungleFirst),
                vungleBannerPlacement = str("vungleBannerPlacement", d.vungleBannerPlacement),
                vungleInterstitialPlacement = str("vungleInterstitialPlacement", d.vungleInterstitialPlacement),
                vungleRewardedPlacement = str("vungleRewardedPlacement", d.vungleRewardedPlacement),
                playLiveVersionCode = int("playLiveVersionCode", d.playLiveVersionCode).coerceIn(1, 100000),
                minRequiredVersionCode = int("minRequiredVersionCode", d.minRequiredVersionCode).coerceIn(1, 100000),
                latestVersionCode = int("latestVersionCode", d.latestVersionCode).coerceIn(1, 100000),
                updateTitle = str("updateTitle", d.updateTitle),
                updateMessage = str("updateMessage", d.updateMessage),
                announcementEnabled =
                    ann.child("enabled").getValue(Boolean::class.java) ?: false,
                announcementText = ann.child("text").getValue(String::class.java) ?: "",
                announcementStartAt = ann.child("startAt").getValue(Long::class.java) ?: 0L,
                announcementEndAt = ann.child("endAt").getValue(Long::class.java) ?: 0L,
                maintenanceEnabled =
                    maint.child("enabled").getValue(Boolean::class.java) ?: false,
                maintenanceMessage = maint.child("message").getValue(String::class.java) ?: "",
                title = str("title", d.title).ifBlank { d.title },
                subtitle = str("subtitle", d.subtitle).ifBlank { d.subtitle },
                imageUrl = str("imageUrl", d.imageUrl),
                clickUrl = str("clickUrl", d.clickUrl),
                showOnHome = bool("showOnHome", d.showOnHome),
                showAfterMatch = bool("showAfterMatch", d.showAfterMatch),
            )
        }
    }
}

data class RoomInfo(
    val code: String,
    val status: String,
    val hostName: String,
    val playersOnline: Int,
    val playersTotal: Int,
    val createdAt: Long,
    val expiresAt: Long,
)

// ── Dashboard redesign (2026-12-24) ─────────────────────────────
// Modern casino dashboard: stat tiles, 7-day chart, bottom tabs.
// All controls/data paths unchanged; only presentation.

private val Gold = Color(0xFFE8C974)
private val GoldSoft = Color(0xFFF3D98B)
private val Cream = Color(0xFFF7F0DC)
private val Muted = Color(0xFFB9C9BC)
private val CardBg = Color(0xFF0A3524)
private val CardBg2 = Color(0xFF0E4530)
private val Danger = Color(0xFFF87171)

private val AdminColors = darkColorScheme(
    primary = Gold,
    onPrimary = Color(0xFF2A1D05),
    secondary = GoldSoft,
    onSecondary = Color(0xFF2A1D05),
    background = Color(0xFF02120B),
    onBackground = Cream,
    surface = CardBg,
    onSurface = Cream,
    surfaceVariant = CardBg2,
    onSurfaceVariant = Muted,
    outline = Gold.copy(alpha = 0.35f),
    error = Danger,
)

class AdminMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val firebaseReady = runCatching {
            if (FirebaseApp.getApps(this).isEmpty()) FirebaseApp.initializeApp(this)
            FirebaseApp.getApps(this).isNotEmpty()
        }.getOrDefault(false)
        setContent {
            MaterialTheme(colorScheme = AdminColors) {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF0B4630), Color(0xFF052A1C), Color(0xFF02120B))
                        )
                    )
                ) {
                    Surface(Modifier.fillMaxSize(), color = Color.Transparent, contentColor = Cream) {
                        if (firebaseReady) AdminRoot() else FirebaseSetupScreen()
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.verticalGradient(listOf(CardBg2, CardBg)))
            .border(1.dp, Gold.copy(alpha = 0.22f), RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun SectionTitle(icon: String, title: String, badge: Int = 0) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(icon, fontSize = 18.sp)
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Cream)
        if (badge > 0) {
            Box(
                Modifier.clip(CircleShape).background(Color(0xFFC0392B))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) { Text("$badge", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White) }
        }
    }
}

@Composable
private fun FirebaseSetupScreen() {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text("♠ DAK ADMIN", fontSize = 26.sp, fontWeight = FontWeight.Black, color = Gold)
            Text("Firebase config এই build-এ নেই। google-services.json আপডেট করে নতুন build দিলেই login চালু হবে।", color = Muted)
        }
    }
}

@Composable
private fun AdminRoot() {
    val auth = remember { FirebaseAuth.getInstance() }
    var uid by remember { mutableStateOf(auth.currentUser?.uid) }
    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { uid = it.currentUser?.uid }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }
    when {
        uid == null -> LoginScreen(auth)
        uid != ADMIN_UID -> DeniedScreen(uid.orEmpty()) { auth.signOut() }
        else -> AdminHome(auth)
    }
}

@Composable
private fun LoginScreen(auth: FirebaseAuth) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("♠", fontSize = 54.sp, color = Gold, modifier = Modifier.align(Alignment.CenterHorizontally))
        Text(
            "DAK ADMIN", fontSize = 30.sp, fontWeight = FontWeight.Black, color = Gold,
            letterSpacing = 3.sp, modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Text(
            "কন্ট্রোল রুম", color = Muted, fontSize = 14.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 24.dp),
        )
        GlassCard(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = email, onValueChange = { email = it },
                label = { Text("Email") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password, onValueChange = { password = it },
                label = { Text("Password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                enabled = !busy && email.isNotBlank() && password.isNotBlank(),
                onClick = {
                    busy = true; error = null
                    auth.signInWithEmailAndPassword(email.trim(), password)
                        .addOnCompleteListener { task ->
                            busy = false
                            if (!task.isSuccessful) {
                                error = adminErrorText("Login হয়নি", task.exception)
                            }
                        }
                },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(14.dp),
            ) { Text(if (busy) "…" else "লগইন", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            error?.let { Text(it, color = Danger, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun DeniedScreen(uid: String, onSignOut: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text("⛔ অনুমতি নেই", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Danger)
            Text("এই account admin নয়। নিচের uid পাঠাও।", color = Muted)
            Text(uid, fontSize = 13.sp, color = GoldSoft)
            Button(
                onClick = { clipboard.setText(AnnotatedString(uid)) },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
            ) { Text("uid কপি করো", fontWeight = FontWeight.Bold) }
            OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("Sign out") }
        }
    }
}

// ── Data holders ────────────────────────────────────────────────

data class DayStats(val day: String, val firstOpens: Long, val opens: Long, val matches: Long)

data class CrashInfo(
    val id: String, val timestamp: Long, val appVersion: String,
    val deviceModel: String, val androidVersion: String,
    val exceptionClass: String, val message: String, val stackTrace: String,
)

data class MatchEventInfo(
    val id: String, val timestamp: Long, val startedAt: Long,
    val durationSec: Long, val mode: String, val targetScore: Long,
    val winnerTeam: String, val rounds: Long, val scoreX: Long, val scoreY: Long,
    val playerUid: String = "", val appVersionCode: Long = 0L,
    val language: String = "", val country: String = "",
)

data class FeedbackInfo(
    val id: String, val timestamp: Long, val category: String,
    val message: String, val contact: String, val appVersion: String, val read: Boolean,
)

private fun formatTimestamp(ts: Long): String =
    if (ts <= 0L) "?" else java.text.SimpleDateFormat("dd MMM, HH:mm", java.util.Locale.US)
        .format(java.util.Date(ts))

private enum class Tab(val icon: String, val label: String) {
    DASH("📊", "ড্যাশবোর্ড"),
    CONTROL("🎛️", "কন্ট্রোল"),
    INBOX("💬", "মতামত"),
    ROOMS("🃏", "রুম"),
}

@Composable
private fun AdminHome(auth: FirebaseAuth) {
    val db = remember { FirebaseDatabase.getInstance(DATABASE_URL) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var githubTokenSaved by remember { mutableStateOf(GithubTokenStore.hasToken(context)) }
    var firebaseStatus by remember { mutableStateOf<String?>(null) }
    var githubStatus by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf(Tab.DASH) }
    var config by remember { mutableStateOf(AdminConfig()) }
    var configLoaded by remember { mutableStateOf(false) }
    var rooms by remember { mutableStateOf<List<RoomInfo>>(emptyList()) }
    var roomsError by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var roomToClose by remember { mutableStateOf<RoomInfo?>(null) }
    var confirmDangerousSave by remember { mutableStateOf(false) }
    var fontScale by remember {
        mutableStateOf(
            context.getSharedPreferences("dak_admin_ui", android.content.Context.MODE_PRIVATE)
                .getFloat("font_scale", 1f).coerceIn(0.85f, 1.4f)
        )
    }
    var days by remember { mutableStateOf<List<DayStats>>(emptyList()) }
    var statsError by remember { mutableStateOf<String?>(null) }
    var crashes by remember { mutableStateOf<List<CrashInfo>>(emptyList()) }
    var crashError by remember { mutableStateOf<String?>(null) }
    var feedback by remember { mutableStateOf<List<FeedbackInfo>>(emptyList()) }
    var feedbackError by remember { mutableStateOf<String?>(null) }
    var matchEvents by remember { mutableStateOf<List<MatchEventInfo>>(emptyList()) }
    var matchEventsError by remember { mutableStateOf<String?>(null) }

    var configLoadAttempt by remember { mutableStateOf(0) }
    var configLoadError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(configLoadAttempt) {
        configLoaded = false; configLoadError = null
        var settled = false
        db.getReference("adminConfig").get()
            .addOnSuccessListener { snap ->
                if (settled) return@addOnSuccessListener
                settled = true
                config = AdminConfig.fromSnapshot(snap); configLoaded = true
                if (!snap.exists()) status = "Config এখনো নেই — Save করলেই তৈরি হবে।"
            }
            .addOnFailureListener { e ->
                if (settled) return@addOnFailureListener
                settled = true
                configLoaded = false
                configLoadError = adminErrorText("Config পড়া যায়নি", e)
                status = configLoadError
            }
        kotlinx.coroutines.delay(10_000)
        if (!settled) {
            settled = true
            configLoaded = false
            configLoadError = "Config লোডে সময় শেষ — internet দেখে আবার চেষ্টা করো"
            status = configLoadError
        }
    }

    DisposableEffect(Unit) {
        val roomsRef = db.getReference("rooms")
        val roomsListener = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                roomsError = null
                rooms = snap.children.map { room ->
                    val players = room.child("players").children.toList()
                    val hostId = room.child("hostId").getValue(String::class.java) ?: ""
                    RoomInfo(
                        code = room.key ?: "?",
                        status = room.child("status").getValue(String::class.java) ?: "?",
                        hostName = players.firstOrNull { it.key == hostId }
                            ?.child("name")?.getValue(String::class.java) ?: "?",
                        playersOnline = players.count {
                            it.child("online").getValue(Boolean::class.java) == true &&
                                it.child("isBot").getValue(Boolean::class.java) != true
                        },
                        playersTotal = players.count {
                            it.child("isBot").getValue(Boolean::class.java) != true
                        },
                        createdAt = room.child("createdAt").getValue(Long::class.java) ?: 0L,
                        expiresAt = room.child("expiresAt").getValue(Long::class.java) ?: 0L,
                    )
                }.sortedByDescending { it.createdAt }
            }
            override fun onCancelled(error: DatabaseError) {
                roomsError = adminErrorText("রুম পড়া যায়নি", error.message)
            }
        }
        roomsRef.addValueEventListener(roomsListener)

        val statsRef = db.getReference("stats/daily").orderByKey().limitToLast(7)
        val statsListener = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                statsError = null
                days = snap.children.map { day ->
                    DayStats(
                        day = day.key ?: "?",
                        firstOpens = day.child("firstOpens").getValue(Long::class.java) ?: 0L,
                        opens = day.child("opens").getValue(Long::class.java) ?: 0L,
                        matches = day.child("matches").getValue(Long::class.java) ?: 0L,
                    )
                }.sortedBy { it.day }
            }
            override fun onCancelled(error: DatabaseError) {
                statsError = adminErrorText("হিসাব পড়া যায়নি", error.message)
            }
        }
        statsRef.addValueEventListener(statsListener)

        val crashRef = db.getReference("crashReports").orderByChild("timestamp").limitToLast(30)
        val crashListener = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                crashError = null
                crashes = snap.children.map { c ->
                    CrashInfo(
                        id = c.key ?: "?",
                        timestamp = c.child("timestamp").getValue(Long::class.java) ?: 0L,
                        appVersion = "${c.child("appVersionName").getValue(String::class.java) ?: "?"} (" +
                            "${c.child("appVersionCode").getValue(Long::class.java) ?: "?"})",
                        deviceModel = c.child("deviceModel").getValue(String::class.java) ?: "?",
                        androidVersion = c.child("androidVersion").getValue(String::class.java) ?: "?",
                        exceptionClass = c.child("exceptionClass").getValue(String::class.java) ?: "?",
                        message = c.child("message").getValue(String::class.java) ?: "",
                        stackTrace = c.child("stackTrace").getValue(String::class.java) ?: "",
                    )
                }.sortedByDescending { it.timestamp }
            }
            override fun onCancelled(error: DatabaseError) {
                crashError = adminErrorText("Crash পড়া যায়নি", error.message)
            }
        }
        crashRef.addValueEventListener(crashListener)

        val feedbackRef = db.getReference("feedback").orderByChild("timestamp").limitToLast(50)
        val feedbackListener = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                feedbackError = null
                feedback = snap.children.map { f ->
                    FeedbackInfo(
                        id = f.key ?: "?",
                        timestamp = f.child("timestamp").getValue(Long::class.java) ?: 0L,
                        category = f.child("category").getValue(String::class.java) ?: "other",
                        message = f.child("message").getValue(String::class.java) ?: "",
                        contact = f.child("contact").getValue(String::class.java) ?: "",
                        appVersion = "${f.child("appVersionName").getValue(String::class.java) ?: "?"} (" +
                            "${f.child("appVersionCode").getValue(Long::class.java) ?: "?"})",
                        read = f.child("read").getValue(Boolean::class.java) ?: false,
                    )
                }.sortedByDescending { it.timestamp }
            }
            override fun onCancelled(error: DatabaseError) {
                feedbackError = adminErrorText("মতামত পড়া যায়নি", error.message)
            }
        }
        feedbackRef.addValueEventListener(feedbackListener)

        val matchRef = db.getReference("matchEvents").orderByChild("timestamp").limitToLast(500)
        val matchListener = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                matchEventsError = null
                matchEvents = snap.children.map { m ->
                    MatchEventInfo(
                        id = m.key ?: "?",
                        timestamp = m.child("timestamp").getValue(Long::class.java) ?: 0L,
                        startedAt = m.child("startedAt").getValue(Long::class.java) ?: 0L,
                        durationSec = m.child("durationSec").getValue(Long::class.java) ?: 0L,
                        mode = m.child("mode").getValue(String::class.java) ?: "?",
                        targetScore = m.child("targetScore").getValue(Long::class.java) ?: 0L,
                        winnerTeam = m.child("winnerTeam").getValue(String::class.java) ?: "?",
                        rounds = m.child("rounds").getValue(Long::class.java) ?: 0L,
                        scoreX = m.child("scoreX").getValue(Long::class.java) ?: 0L,
                        scoreY = m.child("scoreY").getValue(Long::class.java) ?: 0L,
                        playerUid = m.child("playerUid").getValue(String::class.java) ?: "",
                        appVersionCode = m.child("appVersionCode").getValue(Long::class.java) ?: 0L,
                        language = m.child("language").getValue(String::class.java) ?: "",
                        country = m.child("country").getValue(String::class.java) ?: "",
                    )
                }.sortedByDescending { it.timestamp }
            }
            override fun onCancelled(error: DatabaseError) {
                matchEventsError = adminErrorText("Match হিসাব পড়া যায়নি", error.message)
            }
        }
        matchRef.addValueEventListener(matchListener)

        onDispose {
            roomsRef.removeEventListener(roomsListener)
            statsRef.removeEventListener(statsListener)
            crashRef.removeEventListener(crashListener)
            feedbackRef.removeEventListener(feedbackListener)
            matchRef.removeEventListener(matchListener)
        }
    }

    fun save(forceConfirmed: Boolean = false) {
        if (config.minRequiredVersionCode < 1 || config.latestVersionCode < 1) {
            status = "✗ Force/latest খালি বা 0 — ঠিক সংখ্যা বসিয়ে Save করো"
            return
        }
        if (config.minRequiredVersionCode > config.latestVersionCode) {
            status = "✗ Force (min) latest-এর চেয়ে বড় হতে পারে না"
            return
        }
        if (config.minRequiredVersionCode > 100000 || config.latestVersionCode > 100000 ||
            config.playLiveVersionCode !in 1..100000
        ) {
            status = "✗ Force/latest/Play-live 1..100000-এর মধ্যে হতে হবে"
            return
        }
        if (config.announcementStartAt > 0L && config.announcementEndAt > 0L &&
            config.announcementEndAt <= config.announcementStartAt
        ) {
            status = "✗ ঘোষণার শেষ সময় শুরুর পরে হতে হবে"
            return
        }
        val placementPattern = Regex("^([A-Za-z0-9_-]{1,64})?$")
        if (listOf(
                config.unityGameId, config.vungleAppId,
                config.unityBannerPlacement, config.unityInterstitialPlacement,
                config.unityRewardedPlacement, config.vungleBannerPlacement,
                config.vungleInterstitialPlacement, config.vungleRewardedPlacement,
            ).any { !placementPattern.matches(it.trim()) }
        ) {
            status = "✗ Placement ID শুধু A-Z a-z 0-9 _ - (সর্বোচ্চ 64) হতে পারে, নয়তো খালি রাখো"
            return
        }
        // Version safety: Force above the Play-live version locks out
        // every older install with no update to take. Confirm first.
        if (!forceConfirmed && config.playLiveVersionCode in 1 until config.minRequiredVersionCode) {
            confirmDangerousSave = true
            return
        }
        // Save goes to BOTH places: Firebase RTDB /adminConfig (live)
        // and GitHub remote-ads.json (fallback Dak reads if Firebase
        // is unreachable). Each result is shown separately.
        saving = true; status = null
        firebaseStatus = "Firebase: সংরক্ষণ হচ্ছে…"
        githubStatus = "GitHub: সংরক্ষণ হচ্ছে…"
        var firebaseDone = false
        var githubDone = false
        var firebaseOk = false
        var githubOk = false
        fun maybeFinish() {
            if (!firebaseDone || !githubDone) return
            saving = false
            status = when {
                firebaseOk && githubOk -> "✓ দুই জায়গাতেই সংরক্ষিত — Firebase + GitHub"
                firebaseOk -> "⚠ Firebase-এ হয়েছে, GitHub-এ হয়নি — নিচে দেখো"
                githubOk -> "⚠ GitHub-এ হয়েছে, Firebase-এ হয়নি — নিচে দেখো"
                else -> "✗ Save হয়নি — নিচে দেখো"
            }
        }
        val configRef = db.getReference("adminConfig")
        configRef.setValue(config.toMap())
            .addOnSuccessListener {
                firebaseDone = true; firebaseOk = true
                firebaseStatus = "✓ Firebase: সংরক্ষিত — app-এ সঙ্গে সঙ্গে চালু"
                maybeFinish()
            }
            .addOnFailureListener { e ->
                // Published rules may predate the new fields
                // ($other:false). Retry with the legacy subset so the
                // core controls still link; GitHub carries everything.
                configRef.setValue(config.toLegacyMap())
                    .addOnSuccessListener {
                        firebaseDone = true; firebaseOk = true
                        firebaseStatus = "⚠ Firebase: মূল setting সংরক্ষিত, নতুন field (placement/order/schedule) " +
                            "rules পুরনো বলে যায়নি — database.rules.json deploy করলে যাবে। GitHub-এ সব গেছে।"
                        maybeFinish()
                    }
                    .addOnFailureListener { e2 ->
                        firebaseDone = true; firebaseOk = false
                        firebaseStatus = adminErrorText("Firebase: Save হয়নি", e2.message ?: e.message)
                        maybeFinish()
                    }
            }
        val token = GithubTokenStore.loadToken(context)
        if (token.isNullOrBlank()) {
            githubDone = true; githubOk = false
            githubStatus = "GitHub: token দেওয়া নেই — Control-এ token বসালে remote-ads.json-ও আপডেট হবে"
            maybeFinish()
        } else {
            val snapshot = config
            scope.launch {
                val result = syncRemoteAdsToGithub(token, snapshot)
                githubDone = true; githubOk = result.success
                githubStatus = result.message
                maybeFinish()
            }
        }
    }

    val now = System.currentTimeMillis()
    val liveRooms = rooms.filter { it.expiresAt == 0L || it.expiresAt > now }
    val playersOnline = liveRooms.sumOf { it.playersOnline }
    val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
    val todayStats = days.firstOrNull { it.day == today }
    val unread = feedback.count { !it.read }

    val baseDensity = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(baseDensity.density, baseDensity.fontScale * fontScale)
    ) {
    Column(Modifier.fillMaxSize()) {
        // Header
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 16.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("♠ DAK ADMIN", fontSize = 21.sp, fontWeight = FontWeight.Black, color = Gold, letterSpacing = 2.sp)
                Text(
                    (if (config.maintenanceEnabled) "🔧 Maintenance চালু" else "● সব চলছে") + " · Admin v6",
                    fontSize = 12.sp,
                    color = if (config.maintenanceEnabled) Danger else Color(0xFF4ADE80),
                )
            }
            TextButton(onClick = { auth.signOut() }) { Text("Sign out", color = Muted) }
        }

        Box(Modifier.weight(1f)) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 14.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                status?.let { msg ->
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(
                            msg,
                            color = when {
                                msg.startsWith("✓") -> Color(0xFF4ADE80)
                                msg.startsWith("⚠") -> GoldSoft
                                else -> Danger
                            },
                            fontSize = 13.sp,
                        )
                        firebaseStatus?.let { Text(it, color = Muted, fontSize = 12.sp) }
                        githubStatus?.let { Text(it, color = Muted, fontSize = 12.sp) }
                    }
                }
                when (tab) {
                    Tab.DASH -> DashboardTab(
                        liveRooms = liveRooms.size, totalRooms = rooms.size,
                        playersOnline = playersOnline, todayStats = todayStats,
                        days = days, unread = unread, crashCount = crashes.size,
                        matchEvents = matchEvents, config = config,
                        errors = listOfNotNull(roomsError, statsError, matchEventsError),
                        onOpenInbox = { tab = Tab.INBOX },
                    )
                    Tab.CONTROL -> ControlTab(
                        config = config, configLoaded = configLoaded,
                        saving = saving,
                        configLoadError = configLoadError,
                        onRetryConfigLoad = { configLoadAttempt++ },
                        status = status,
                        firebaseStatus = firebaseStatus, githubStatus = githubStatus,
                        githubTokenSaved = githubTokenSaved,
                        onSaveGithubToken = { token ->
                            GithubTokenStore.saveToken(context, token)
                            githubTokenSaved = true
                            githubStatus = "✓ GitHub token এই ফোনে সংরক্ষিত — পরের Save থেকে remote-ads.json-ও যাবে"
                        },
                        onClearGithubToken = {
                            GithubTokenStore.clearToken(context)
                            githubTokenSaved = false
                            githubStatus = "GitHub token মুছে ফেলা হয়েছে"
                        },
                        fontScale = fontScale,
                        onFontScale = { v ->
                            fontScale = v
                            context.getSharedPreferences("dak_admin_ui", android.content.Context.MODE_PRIVATE)
                                .edit().putFloat("font_scale", v).apply()
                        },
                        onChange = { config = it }, onSave = { save() },
                    )
                    Tab.INBOX -> InboxTab(
                        db = db, feedback = feedback, crashes = crashes,
                        errors = listOfNotNull(feedbackError, crashError),
                        onStatus = { status = it },
                    )
                    Tab.ROOMS -> RoomsTab(
                        rooms = rooms, now = now, error = roomsError,
                        onClose = { roomToClose = it },
                        onCloseExpired = {
                            val expired = rooms.filter { it.expiresAt in 1..now }
                            expired.forEach { db.getReference("rooms").child(it.code).removeValue() }
                            status = "মেয়াদ-শেষ ${expired.size}টা রুম বন্ধ করা হয়েছে ✓"
                        },
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }

        // Bottom nav
        Row(
            Modifier.fillMaxWidth()
                .background(Color(0xFF04180F))
                .border(1.dp, Gold.copy(alpha = 0.18f))
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            Tab.entries.forEach { t ->
                val selected = tab == t
                Column(
                    Modifier.clip(RoundedCornerShape(14.dp))
                        .background(if (selected) Gold.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable { tab = t }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        Text(t.icon, fontSize = 20.sp)
                        if (t == Tab.INBOX && unread > 0) {
                            Box(
                                Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-4).dp)
                                    .clip(CircleShape).background(Color(0xFFC0392B))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text("$unread", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                    }
                    Text(
                        t.label, fontSize = 11.sp,
                        color = if (selected) Gold else Muted,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }

    } // CompositionLocalProvider (font scale)

    if (confirmDangerousSave) {
        AlertDialog(
            onDismissRequest = { confirmDangerousSave = false },
            title = { Text("⚠ Player আটকে যাবে") },
            text = {
                Text(
                    "Force version ${config.minRequiredVersionCode}, কিন্তু Play-live " +
                        "${config.playLiveVersionCode}। এর নিচের সব install update চাইবে, " +
                        "কিন্তু Play-তে update নেই — তারা খেলতে পারবে না। তবু Save করবে?"
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmDangerousSave = false; save(forceConfirmed = true) }) {
                    Text("তবু Save", color = Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDangerousSave = false }) { Text("না, থাক") }
            },
        )
    }

    roomToClose?.let { room ->
        AlertDialog(
            onDismissRequest = { roomToClose = null },
            title = { Text("রুম #${room.code} বন্ধ করবে?") },
            text = { Text("ভেতরের খেলোয়াড়দের match ভেঙে যাবে।") },
            confirmButton = {
                TextButton(onClick = {
                    roomToClose = null
                    db.getReference("rooms").child(room.code).removeValue()
                        .addOnSuccessListener { status = "রুম #${room.code} বন্ধ ✓" }
                        .addOnFailureListener { e -> status = adminErrorText("বন্ধ হয়নি", e) }
                }) { Text("বন্ধ করো", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { roomToClose = null }) { Text("না") }
            },
        )
    }
}

// ── Dashboard ───────────────────────────────────────────────────

@Composable
private fun StatTile(icon: String, label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.verticalGradient(listOf(CardBg2, CardBg)))
            .border(1.dp, Gold.copy(alpha = 0.22f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(icon, fontSize = 18.sp)
        Text(value, fontSize = 30.sp, fontWeight = FontWeight.Black, color = Cream)
        Text(label, fontSize = 12.sp, color = Muted)
    }
}

@Composable
private fun DashboardTab(
    liveRooms: Int, totalRooms: Int, playersOnline: Int,
    todayStats: DayStats?, days: List<DayStats>,
    unread: Int, crashCount: Int, matchEvents: List<MatchEventInfo>, errors: List<String>,
    config: AdminConfig = AdminConfig(),
    onOpenInbox: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var uidQuery by remember { mutableStateOf("") }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile("🃏", "Live রুম (মোট $totalRooms)", "$liveRooms", Modifier.weight(1f))
        StatTile("👥", "খেলোয়াড় online", "$playersOnline", Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile("⬇️", "আজ নতুন install", "${todayStats?.firstOpens ?: 0}", Modifier.weight(1f))
        StatTile("▶️", "আজ খুলেছে", "${todayStats?.opens ?: 0}", Modifier.weight(1f))
        StatTile("🏆", "আজ match শেষ", "${todayStats?.matches ?: 0}", Modifier.weight(1f))
    }

    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("📈", "শেষ ৭ দিন")
        if (days.isEmpty()) {
            Text("এখনো হিসাব আসেনি — নতুন version ব্যবহার শুরু হলে আসবে।", color = Muted, fontSize = 13.sp)
        } else {
            WeekChart(days)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("■ খুলেছে", color = Gold, fontSize = 12.sp)
                Text("■ match", color = Color(0xFF4ADE80), fontSize = 12.sp)
            }
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                .background(Brush.verticalGradient(listOf(CardBg2, CardBg)))
                .border(1.dp, Gold.copy(alpha = 0.22f), RoundedCornerShape(18.dp))
                .clickable { onOpenInbox() }.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text("💬", fontSize = 18.sp)
            Text("$unread", fontSize = 30.sp, fontWeight = FontWeight.Black, color = if (unread > 0) GoldSoft else Cream)
            Text("না-পড়া মতামত", fontSize = 12.sp, color = Muted)
        }
        StatTile("💥", "Crash report", "$crashCount", Modifier.weight(1f))
    }

    // Detailed anonymous match events (v43+): today by mode + recent list.
    val dayStart = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    val todayEvents = matchEvents.filter { it.timestamp >= dayStart }
    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("🏆", "আজকের match (mode অনুযায়ী)", badge = todayEvents.size)
        if (matchEvents.isEmpty()) {
            Text("এখনো বিস্তারিত match আসেনি — v43 থেকে আসবে।", color = Muted, fontSize = 13.sp)
        } else {
            Text(
                "🌐 Online ${todayEvents.count { it.mode == "online" }}  ·  " +
                    "📶 Bluetooth ${todayEvents.count { it.mode == "bluetooth" }}  ·  " +
                    "🤖 Offline ${todayEvents.count { it.mode == "offline" }}",
                color = Cream, fontSize = 14.sp,
            )
            val withUid = matchEvents.filter { it.playerUid.isNotBlank() }
            Text(
                "🆔 UIDসহ match ${withUid.size}/${matchEvents.size} · আলাদা player " +
                    "${withUid.map { it.playerUid }.distinct().size}" +
                    if (withUid.isEmpty()) " — UID v51 থেকে আসবে (rules deploy লাগবে)" else "",
                color = GoldSoft, fontSize = 13.sp,
            )
            OutlinedTextField(
                value = uidQuery, onValueChange = { uidQuery = it },
                label = { Text("UID দিয়ে খোঁজো") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val shown = matchEvents
                .filter { uidQuery.isBlank() || it.playerUid.contains(uidQuery.trim(), ignoreCase = true) }
                .take(20)
            shown.forEach { m ->
                val modeLabel = when (m.mode) {
                    "online" -> "🌐 Online"; "bluetooth" -> "📶 Bluetooth"; else -> "🤖 Offline"
                }
                Column {
                    Text(
                        "$modeLabel · শুরু ${formatTimestamp(m.startedAt)} · " +
                            "${m.durationSec / 60} মি ${m.durationSec % 60} সে · " +
                            "target ${m.targetScore} · ${m.rounds} round · " +
                            "X ${m.scoreX}–${m.scoreY} Y · জিতেছে ${m.winnerTeam}" +
                            if (m.appVersionCode > 0) " · v${m.appVersionCode}" else "",
                        color = Muted, fontSize = 12.sp,
                    )
                    if (m.playerUid.isNotBlank()) {
                        Text(
                            "🆔 ${m.playerUid}" +
                                if (m.language.isNotBlank()) " · ${m.language}/${m.country}" else "",
                            color = GoldSoft, fontSize = 12.sp,
                            modifier = Modifier.clickable {
                                clipboard.setText(AnnotatedString(m.playerUid))
                            },
                        )
                    }
                }
            }
            OutlinedButton(onClick = {
                val csv = buildString {
                    appendLine("timestamp,mode,playerUid,appVersionCode,language,country,durationSec,targetScore,rounds,scoreX,scoreY,winnerTeam")
                    matchEvents.forEach { m ->
                        appendLine(
                            "${m.timestamp},${m.mode},${m.playerUid},${m.appVersionCode}," +
                                "${m.language},${m.country},${m.durationSec},${m.targetScore}," +
                                "${m.rounds},${m.scoreX},${m.scoreY},${m.winnerTeam}"
                        )
                    }
                }
                clipboard.setText(AnnotatedString(csv))
            }) { Text("📋 Match CSV কপি করো") }
        }
    }

    // Player stats from match events (UID grouping, v51+).
    val byUid = matchEvents.filter { it.playerUid.isNotBlank() }.groupBy { it.playerUid }
    if (byUid.isNotEmpty()) {
        GlassCard(Modifier.fillMaxWidth()) {
            SectionTitle("👤", "Player (UID অনুযায়ী)", badge = byUid.size)
            Text(
                "মোট match ${matchEvents.size} · আলাদা player (unique UID) ${byUid.size}" +
                    " · UID ছাড়া ${matchEvents.size - byUid.values.sumOf { it.size }}",
                color = Cream, fontSize = 14.sp,
            )
            byUid.entries.sortedByDescending { it.value.size }.take(20).forEach { (uid, list) ->
                Text(
                    "🆔 $uid · ${list.size} match · শেষ ${formatTimestamp(list.maxOf { it.timestamp })}" +
                        " · online ${list.count { it.mode == "online" }}" +
                        " · bluetooth ${list.count { it.mode == "bluetooth" }}" +
                        " · offline ${list.count { it.mode == "offline" }}",
                    color = Muted, fontSize = 12.sp,
                )
            }
            val versions = matchEvents.filter { it.appVersionCode > 0 }
                .groupingBy { it.appVersionCode }.eachCount()
            if (versions.isNotEmpty()) {
                Text(
                    "Version: " + versions.entries.sortedByDescending { it.key }
                        .joinToString(" · ") { "v${it.key}: ${it.value}" },
                    color = Cream, fontSize = 13.sp,
                )
            }
            val langs = matchEvents.filter { it.language.isNotBlank() }
                .groupingBy { "${it.language}/${it.country}" }.eachCount()
            if (langs.isNotEmpty()) {
                Text(
                    "ভাষা/দেশ: " + langs.entries.sortedByDescending { it.value }
                        .joinToString(" · ") { "${it.key}: ${it.value}" },
                    color = Cream, fontSize = 13.sp,
                )
            }
        }
    }

    // Ads status as configured (fill itself is only visible on a phone).
    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("📺", "Ads status (setting অনুযায়ী)")
        Text(
            when {
                !config.enabled || !config.admobEnabled -> "🔴 সব ads বন্ধ"
                else -> "🟢 Ads চালু · Banner ${if (config.bannerEnabled) "on" else "off"}" +
                    " · Interstitial ${if (config.showInterstitialAfterMatch) "on" else "off"}" +
                    " · Rewarded ${if (config.rewardedThemeEnabled) "on" else "off"}"
            },
            color = Cream, fontSize = 14.sp,
        )
        Text(
            "Network: Unity ${if (config.unityEnabled) "on" else "off"} · Vungle ${if (config.vungleEnabled) "on" else "off"}" +
                " · Fullscreen আগে: ${if (config.fullscreenVungleFirst) "Vungle (ছোট)" else "Unity"}" +
                " · Unity ${config.unityBannerPlacement}/${config.unityInterstitialPlacement}/${config.unityRewardedPlacement}" +
                " · Vungle ${config.vungleBannerPlacement}/${config.vungleInterstitialPlacement}/${config.vungleRewardedPlacement}",
            color = Muted, fontSize = 12.sp,
        )
        Text(
            "Force ${config.minRequiredVersionCode} · Latest ${config.latestVersionCode}" +
                " · Play-live ${config.playLiveVersionCode}" +
                if (config.minRequiredVersionCode > config.playLiveVersionCode)
                    " · ⚠ Force Play-live-এর উপরে!" else "",
            color = if (config.minRequiredVersionCode > config.playLiveVersionCode) Danger else Muted,
            fontSize = 12.sp,
        )
    }

    errors.forEach { Text(it, color = Danger, fontSize = 13.sp) }
}

@Composable
private fun WeekChart(days: List<DayStats>) {
    val maxVal = maxOf(1L, days.maxOf { maxOf(it.opens, it.matches) })
    Row(
        Modifier.fillMaxWidth().height(130.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Bottom,
    ) {
        days.forEach { d ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Box(
                        Modifier.width(13.dp)
                            .height((8f + 82f * d.opens / maxVal).dp)
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(Gold)
                    )
                    Box(
                        Modifier.width(13.dp)
                            .height((8f + 82f * d.matches / maxVal).dp)
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(Color(0xFF4ADE80))
                    )
                }
                Text(d.day.takeLast(2), fontSize = 11.sp, color = Muted)
                Text("${d.opens}/${d.matches}", fontSize = 10.sp, color = Muted)
            }
        }
    }
}

// ── Control ─────────────────────────────────────────────────────

@Composable
private fun ToggleRow(icon: String, label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(icon, fontSize = 17.sp, modifier = Modifier.padding(end = 10.dp))
        Text(label, fontSize = 15.sp, color = Cream, modifier = Modifier.weight(1f))
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF2A1D05),
                checkedTrackColor = Gold,
                uncheckedThumbColor = Muted,
                uncheckedTrackColor = Color(0xFF1C3A2C),
            ),
        )
    }
}

@Composable
private fun SliderRow(
    icon: String, label: String, valueText: String,
    value: Float, range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(icon, fontSize = 17.sp, modifier = Modifier.padding(end = 10.dp))
            Text(label, fontSize = 15.sp, color = Cream, modifier = Modifier.weight(1f))
            Text(valueText, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = GoldSoft)
        }
        Slider(
            value = value, onValueChange = onChange, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = Gold, activeTrackColor = Gold),
        )
    }
}

@Composable
private fun NumberField(label: String, value: Int, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            text = raw.filter { it.isDigit() }.take(9)
            // Clearing must update config too (was silent old value).
            onChange(text.toIntOrNull() ?: 0)
        },
        label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun TextField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange,
        label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ControlTab(
    config: AdminConfig, configLoaded: Boolean, saving: Boolean,
    configLoadError: String? = null, onRetryConfigLoad: () -> Unit = {},
    status: String?,
    firebaseStatus: String?, githubStatus: String?,
    githubTokenSaved: Boolean,
    onSaveGithubToken: (String) -> Unit, onClearGithubToken: () -> Unit,
    fontScale: Float = 1f, onFontScale: (Float) -> Unit = {},
    onChange: (AdminConfig) -> Unit, onSave: () -> Unit,
) {
    var githubTokenInput by remember { mutableStateOf("") }
    if (!configLoaded) {
        if (configLoadError != null) {
            Text(configLoadError, color = Danger)
            OutlinedButton(onClick = onRetryConfigLoad) { Text("আবার চেষ্টা করো") }
        } else {
            Text("লোড হচ্ছে…", color = Muted)
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("📺", "বিজ্ঞাপন")
        ToggleRow("🔌", "সব ads", config.enabled) { onChange(config.copy(enabled = it)) }
        ToggleRow("🎯", "Ads (direct network)", config.admobEnabled) { onChange(config.copy(admobEnabled = it)) }
        ToggleRow("🟣", "Vungle ads", config.vungleEnabled) { onChange(config.copy(vungleEnabled = it)) }
        ToggleRow("⚪", "Unity ads", config.unityEnabled) { onChange(config.copy(unityEnabled = it)) }
        ToggleRow("🖼️", "Banner", config.bannerEnabled) { onChange(config.copy(bannerEnabled = it)) }
        ToggleRow("🏠", "Home-এ banner", config.showBannerOnHome) { onChange(config.copy(showBannerOnHome = it)) }
        ToggleRow("🎬", "Match শেষে interstitial", config.showInterstitialAfterMatch) {
            onChange(config.copy(showInterstitialAfterMatch = it))
        }
        ToggleRow("🎁", "Rewarded theme unlock", config.rewardedThemeEnabled) {
            onChange(config.copy(rewardedThemeEnabled = it))
        }
        ToggleRow("⚡", "Fullscreen-এ Vungle আগে (ছোট ad)", config.fullscreenVungleFirst) {
            onChange(config.copy(fullscreenVungleFirst = it))
        }
        Text("Quick preset (Save করলে চালু হবে):", color = Muted, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                onChange(config.copy(enabled = false, admobEnabled = false))
            }) { Text("🚫 Ads বন্ধ") }
            OutlinedButton(onClick = {
                onChange(
                    config.copy(
                        enabled = true, admobEnabled = true, bannerEnabled = true,
                        showBannerOnHome = true, showInterstitialAfterMatch = false,
                        rewardedThemeEnabled = false,
                    )
                )
            }) { Text("🖼️ শুধু banner") }
            OutlinedButton(onClick = {
                onChange(
                    config.copy(
                        enabled = true, admobEnabled = true, bannerEnabled = true,
                        showBannerOnHome = true, showInterstitialAfterMatch = true,
                        rewardedThemeEnabled = true, fullscreenVungleFirst = true,
                        unityEnabled = false, vungleEnabled = true,
                    )
                )
            }) { Text("✅ সব ads") }
        }
        SliderRow(
            "⏱️", "Interstitial বিরতি", "${config.interstitialCooldownSec} সে.",
            config.interstitialCooldownSec.toFloat(), 15f..600f,
        ) { onChange(config.copy(interstitialCooldownSec = it.toInt().coerceIn(15, 600))) }
        SliderRow(
            "⏳", "Rewarded বিরতি", "${config.rewardedCooldownSec / 60} মি.",
            (config.rewardedCooldownSec / 60).toFloat(), 1f..60f,
        ) { onChange(config.copy(rewardedCooldownSec = (it.toInt() * 60).coerceIn(60, 86_400))) }
        SliderRow(
            "🔢", "Rewarded দিনে সর্বোচ্চ", "${config.rewardedDailyCap} বার",
            config.rewardedDailyCap.toFloat(), 1f..20f,
        ) { onChange(config.copy(rewardedDailyCap = it.toInt().coerceIn(1, 20))) }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("🔄", "Update")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                NumberField("Force update (min)", config.minRequiredVersionCode) {
                    onChange(config.copy(minRequiredVersionCode = it))
                }
            }
            Column(Modifier.weight(1f)) {
                NumberField("সর্বশেষ (latest)", config.latestVersionCode) {
                    onChange(config.copy(latestVersionCode = it))
                }
            }
        }
        NumberField("Play-তে live version", config.playLiveVersionCode) {
            onChange(config.copy(playLiveVersionCode = it))
        }
        if (config.minRequiredVersionCode > config.playLiveVersionCode && config.playLiveVersionCode > 0) {
            Text(
                "🔴 সতর্কতা: Force ${config.minRequiredVersionCode} Play-live ${config.playLiveVersionCode}-এর উপরে — " +
                    "Save করলে পুরনো player আটকে যাবে। নিশ্চিতকরণ ছাড়া Save হবে না।",
                color = Danger, fontSize = 13.sp,
            )
        }
        TextField("Update শিরোনাম", config.updateTitle) { onChange(config.copy(updateTitle = it)) }
        TextField("Update বার্তা", config.updateMessage) { onChange(config.copy(updateMessage = it)) }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("📣", "ঘোষণা")
        ToggleRow("👁️", "ঘোষণা দেখাও", config.announcementEnabled) {
            onChange(config.copy(announcementEnabled = it))
        }
        if (config.announcementEnabled) {
            TextField("ঘোষণার লেখা", config.announcementText) { onChange(config.copy(announcementText = it)) }
            if (config.announcementText.isNotBlank()) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF062117)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("👁️ Preview — Home-এ এমন দেখাবে", color = Muted, fontSize = 11.sp)
                    Text("📣 ঘোষণা", color = GoldSoft, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(config.announcementText, color = Cream, fontSize = 15.sp)
                }
            }
            Text(
                "Schedule: " + when {
                    config.announcementStartAt > 0L ->
                        "${formatTimestamp(config.announcementStartAt)} থেকে" +
                            if (config.announcementEndAt > 0L) " ${formatTimestamp(config.announcementEndAt)} পর্যন্ত" else ""
                    config.announcementEndAt > 0L -> "${formatTimestamp(config.announcementEndAt)} পর্যন্ত"
                    else -> "এখনই, মেয়াদ নেই"
                },
                color = Muted, fontSize = 13.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    onChange(config.copy(announcementStartAt = 0L, announcementEndAt = 0L))
                }) { Text("এখনই") }
                OutlinedButton(onClick = {
                    val start = System.currentTimeMillis() + 24L * 3600_000L
                    onChange(config.copy(announcementStartAt = start, announcementEndAt = start + 24L * 3600_000L))
                }) { Text("কাল ২৪ ঘণ্টা") }
                OutlinedButton(onClick = {
                    onChange(
                        config.copy(
                            announcementStartAt = 0L,
                            announcementEndAt = System.currentTimeMillis() + 7L * 24 * 3600_000L,
                        )
                    )
                }) { Text("৭ দিন") }
            }
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("🔧", "Maintenance")
        Text("চালু থাকলে online বন্ধ, offline/Bluetooth চলবে।", color = Muted, fontSize = 13.sp)
        ToggleRow("🚧", "Maintenance mode", config.maintenanceEnabled) {
            onChange(config.copy(maintenanceEnabled = it))
        }
        if (config.maintenanceEnabled) {
            TextField("বার্তা", config.maintenanceMessage) { onChange(config.copy(maintenanceMessage = it)) }
            if (config.maintenanceMessage.isNotBlank()) {
                Text("👁️ Preview: 🔧 ${config.maintenanceMessage}", color = GoldSoft, fontSize = 14.sp)
            }
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("🆔", "Ads code (remote — build লাগবে না)")
        Text("নতুন network যোগ করতে SDKসহ build লাগবে; Unity/Vungle-এর code এখান থেকে বদলানো যাবে।", color = Muted, fontSize = 12.sp)
        TextField("Unity Game ID", config.unityGameId) { onChange(config.copy(unityGameId = it)) }
        TextField("Vungle App ID", config.vungleAppId) { onChange(config.copy(vungleAppId = it)) }
        SectionTitle("🆔", "Unity placement ID (remote)")
        TextField("Unity Banner", config.unityBannerPlacement) { onChange(config.copy(unityBannerPlacement = it)) }
        TextField("Unity Interstitial", config.unityInterstitialPlacement) { onChange(config.copy(unityInterstitialPlacement = it)) }
        TextField("Unity Rewarded", config.unityRewardedPlacement) { onChange(config.copy(unityRewardedPlacement = it)) }
        SectionTitle("🆔", "Vungle placement ID (remote)")
        TextField("Vungle Banner", config.vungleBannerPlacement) { onChange(config.copy(vungleBannerPlacement = it)) }
        TextField("Vungle Interstitial", config.vungleInterstitialPlacement) { onChange(config.copy(vungleInterstitialPlacement = it)) }
        TextField("Vungle Rewarded", config.vungleRewardedPlacement) { onChange(config.copy(vungleRewardedPlacement = it)) }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("🔤", "Admin লেখার আকার")
        SliderRow(
            "🔤", "Font size", "${(fontScale * 100).toInt()}%",
            fontScale, 0.85f..1.4f,
        ) { onFontScale(it) }
        Text("শুধু এই Admin app-এর লেখা বড়/ছোট হবে, Dak-এর নয়।", color = Muted, fontSize = 12.sp)
    }

    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("🐙", "GitHub sync")
        Text(
            "Save করলে Firebase-এর সঙ্গে GitHub-এর remote-ads.json-ও আপডেট হবে। " +
                "Token শুধু এই ফোনে encrypted থাকে, কোথাও পাঠানো হয় না। " +
                "Fine-grained token-এ শুধু Card-game repo-র Contents read/write দিলেই চলবে।",
            color = Muted, fontSize = 13.sp,
        )
        if (githubTokenSaved) {
            Text("✓ Token এই ফোনে আছে", color = Color(0xFF4ADE80), fontSize = 14.sp)
            OutlinedButton(onClick = onClearGithubToken) {
                Text("Token মুছে ফেলো", color = Danger)
            }
        } else {
            OutlinedTextField(
                value = githubTokenInput,
                onValueChange = { githubTokenInput = it },
                label = { Text("GitHub token") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                enabled = githubTokenInput.isNotBlank(),
                onClick = {
                    onSaveGithubToken(githubTokenInput.trim())
                    githubTokenInput = ""
                },
            ) {
                Text("Token এই ফোনে রাখো", color = GoldSoft)
            }
        }
    }

    Button(
        enabled = !saving && configLoaded, onClick = onSave,
        modifier = Modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        Text(if (saving) "সংরক্ষণ হচ্ছে…" else "💾 সংরক্ষণ করো (Firebase + GitHub)", fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
    status?.let { Text(it, color = GoldSoft, fontSize = 14.sp) }
    firebaseStatus?.let { Text(it, color = Muted, fontSize = 13.sp) }
    githubStatus?.let { Text(it, color = Muted, fontSize = 13.sp) }
}

// ── Inbox: feedback + crashes ───────────────────────────────────

@Composable
private fun InboxTab(
    db: FirebaseDatabase, feedback: List<FeedbackInfo>, crashes: List<CrashInfo>,
    errors: List<String>, onStatus: (String) -> Unit,
) {
    var expandedCrash by remember { mutableStateOf<String?>(null) }

    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("💬", "মতামত", badge = feedback.count { !it.read })
        if (feedback.any { !it.read }) {
            OutlinedButton(onClick = {
                feedback.filter { !it.read }.forEach {
                    db.getReference("feedback").child(it.id).child("read").setValue(true)
                }
                onStatus("সব মতামত পড়া হয়েছে ✓")
            }) { Text("✓ সব পড়া হয়েছে") }
        }
        if (feedback.isEmpty()) Text("কোনো মতামত নেই।", color = Muted)
        feedback.forEach { f ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF062117)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!f.read) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Gold))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        when (f.category) {
                            "bug" -> "🐞 সমস্যা"; "suggestion" -> "💡 পরামর্শ"; else -> "💬 অন্য"
                        },
                        fontWeight = FontWeight.Bold, color = GoldSoft, fontSize = 13.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    Text("${formatTimestamp(f.timestamp)} · v${f.appVersion}", color = Muted, fontSize = 11.sp)
                }
                Text(f.message, color = Cream, fontSize = 15.sp)
                if (f.contact.isNotBlank()) Text("📩 ${f.contact}", color = Muted, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!f.read) {
                        OutlinedButton(onClick = {
                            db.getReference("feedback").child(f.id).child("read").setValue(true)
                                .addOnFailureListener { e -> onStatus(adminErrorText("হয়নি", e)) }
                        }) { Text("✓ পড়া হয়েছে") }
                    }
                    OutlinedButton(onClick = {
                        db.getReference("feedback").child(f.id).removeValue()
                            .addOnSuccessListener { onStatus("মতামত মুছে গেছে ✓") }
                            .addOnFailureListener { e -> onStatus(adminErrorText("মোছা হয়নি", e)) }
                    }) { Text("🗑️ মুছো", color = Danger) }
                }
            }
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("💥", "Crash", badge = crashes.size)
        if (crashes.isEmpty()) Text("কোনো crash নেই — ভালো খবর! 🎉", color = Muted)
        crashes.forEach { c ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF062117)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    c.exceptionClass.substringAfterLast('.') +
                        if (c.message.isNotBlank()) ": ${c.message}" else "",
                    color = Cream, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                )
                Text(
                    "${formatTimestamp(c.timestamp)} · v${c.appVersion} · ${c.deviceModel} · Android ${c.androidVersion}",
                    color = Muted, fontSize = 11.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        expandedCrash = if (expandedCrash == c.id) null else c.id
                    }) { Text(if (expandedCrash == c.id) "লুকাও" else "বিস্তারিত") }
                    OutlinedButton(onClick = {
                        db.getReference("crashReports").child(c.id).removeValue()
                            .addOnSuccessListener { onStatus("Crash মুছে গেছে ✓") }
                            .addOnFailureListener { e -> onStatus(adminErrorText("মোছা হয়নি", e)) }
                    }) { Text("🗑️ মুছো", color = Danger) }
                }
                if (expandedCrash == c.id) {
                    Text(c.exceptionClass, color = GoldSoft, fontSize = 12.sp)
                    Text(c.stackTrace, color = Muted, fontSize = 11.sp)
                }
            }
        }
    }

    errors.forEach { Text(it, color = Danger, fontSize = 13.sp) }
}

// ── Rooms ───────────────────────────────────────────────────────

@Composable
private fun RoomsTab(
    rooms: List<RoomInfo>, now: Long, error: String?,
    onClose: (RoomInfo) -> Unit, onCloseExpired: () -> Unit = {},
) {
    GlassCard(Modifier.fillMaxWidth()) {
        SectionTitle("🃏", "রুম (${rooms.size})")
        val expiredCount = rooms.count { it.expiresAt in 1..now }
        if (expiredCount > 0) {
            OutlinedButton(onClick = onCloseExpired) {
                Text("🧹 মেয়াদ-শেষ ${expiredCount}টা রুম বন্ধ করো", color = Danger)
            }
        }
        if (rooms.isEmpty()) Text("কোনো রুম নেই।", color = Muted)
        rooms.forEach { room ->
            val expired = room.expiresAt in 1..now
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF062117)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "#${room.code} · ${room.hostName}",
                        fontWeight = FontWeight.Bold, color = Cream, fontSize = 15.sp,
                    )
                    Text(
                        "👥 ${room.playersOnline}/${room.playersTotal} · ${room.status}" +
                            if (expired) " · মেয়াদ শেষ" else "",
                        color = if (expired) Danger else Muted, fontSize = 12.sp,
                    )
                }
                OutlinedButton(onClick = { onClose(room) }) { Text("বন্ধ", color = Danger) }
            }
        }
        error?.let { Text(it, color = Danger, fontSize = 13.sp) }
    }
}
