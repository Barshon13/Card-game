package com.barshon.dak.admin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener

/**
 * Dak Admin — Barshon's private control app. NOT for Play Store.
 *
 * Security model:
 * - Login is Firebase Auth email/password (enable the provider in the
 *   Firebase console, create ONE admin account there).
 * - Only [ADMIN_UID] gets controls in this UI, and database.rules.json
 *   independently allows /adminConfig writes + room deletes ONLY for
 *   that uid. The UI check is convenience; the rules are the real gate.
 * - Until Barshon creates the admin account and sends its uid, both
 *   this constant and the rules keep the placeholder below, so no
 *   account can write anything. The login screen shows the signed-in
 *   uid so he can copy and send it.
 */
const val ADMIN_UID = "mtdNbsRRNSTqEArYNyGWZd6SQS82"

private const val DATABASE_URL =
    "https://dak-be904-default-rtdb.asia-southeast1.firebasedatabase.app/"

/** Full /adminConfig shape. Real ads ON by default; minRequired 39, latest 41 (v41 guided practice + bot partner signalling, 2026-12-24). */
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
    val bannerAdUnitId: String = "ca-app-pub-5199665754619722/6076513556",
    val interstitialAdUnitId: String = "ca-app-pub-5199665754619722/3287853631",
    val rewardedAdUnitId: String = "ca-app-pub-5199665754619722/1280637398",
    val minRequiredVersionCode: Int = 39,
    val latestVersionCode: Int = 41,
    val updateTitle: String = "Update Available",
    val updateMessage: String =
        "A new version of DAK is available on Google Play with smoother multiplayer and gameplay improvements.",
    val announcementEnabled: Boolean = false,
    val announcementText: String = "",
    val maintenanceEnabled: Boolean = false,
    val maintenanceMessage: String = "",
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
        "bannerAdUnitId" to bannerAdUnitId.trim(),
        "interstitialAdUnitId" to interstitialAdUnitId.trim(),
        "rewardedAdUnitId" to rewardedAdUnitId.trim(),
        "minRequiredVersionCode" to minRequiredVersionCode,
        "latestVersionCode" to latestVersionCode,
        "updateTitle" to updateTitle.trim().take(80),
        "updateMessage" to updateMessage.trim().take(240),
        "title" to "",
        "subtitle" to "",
        "imageUrl" to "",
        "clickUrl" to "",
        "showOnHome" to false,
        "showAfterMatch" to false,
        "announcement" to mapOf(
            "enabled" to announcementEnabled,
            "text" to announcementText.trim().take(300),
        ),
        "maintenance" to mapOf(
            "enabled" to maintenanceEnabled,
            "message" to maintenanceMessage.trim().take(300),
        ),
        "updatedAt" to ServerValue.TIMESTAMP,
    )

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
            val ann = snap.child("announcement")
            val maint = snap.child("maintenance")
            return AdminConfig(
                enabled = bool("enabled", d.enabled),
                admobEnabled = bool("admobEnabled", d.admobEnabled),
                bannerEnabled = bool("bannerEnabled", d.bannerEnabled),
                showBannerOnHome = bool("showBannerOnHome", d.showBannerOnHome),
                showInterstitialAfterMatch =
                    bool("showInterstitialAfterMatch", d.showInterstitialAfterMatch),
                interstitialCooldownSec = int("interstitialCooldownSec", d.interstitialCooldownSec),
                rewardedThemeEnabled = bool("rewardedThemeEnabled", d.rewardedThemeEnabled),
                rewardedCooldownSec = int("rewardedCooldownSec", d.rewardedCooldownSec),
                rewardedDailyCap = int("rewardedDailyCap", d.rewardedDailyCap),
                bannerAdUnitId = str("bannerAdUnitId", d.bannerAdUnitId),
                interstitialAdUnitId = str("interstitialAdUnitId", d.interstitialAdUnitId),
                rewardedAdUnitId = str("rewardedAdUnitId", d.rewardedAdUnitId),
                minRequiredVersionCode = int("minRequiredVersionCode", d.minRequiredVersionCode),
                latestVersionCode = int("latestVersionCode", d.latestVersionCode),
                updateTitle = str("updateTitle", d.updateTitle),
                updateMessage = str("updateMessage", d.updateMessage),
                announcementEnabled =
                    ann.child("enabled").getValue(Boolean::class.java) ?: false,
                announcementText = ann.child("text").getValue(String::class.java) ?: "",
                maintenanceEnabled =
                    maint.child("enabled").getValue(Boolean::class.java) ?: false,
                maintenanceMessage = maint.child("message").getValue(String::class.java) ?: "",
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

class AdminMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val firebaseReady = runCatching {
            if (FirebaseApp.getApps(this).isEmpty()) FirebaseApp.initializeApp(this)
            FirebaseApp.getApps(this).isNotEmpty()
        }.getOrDefault(false)
        setContent {
            // Modern casino restyle (v41): same deep-emerald felt, gold
            // foil and serif headings as the Dak app home.
            MaterialTheme(
                colorScheme = AdminCasinoColors,
                typography = AdminCasinoTypography,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    Color(0xFF0E5139),
                                    Color(0xFF093A29),
                                    Color(0xFF05261A),
                                    Color(0xFF02120B),
                                )
                            )
                        ),
                ) {
                    // Thin gold-foil frame inset, matching Dak Home.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp)
                            .border(
                                1.dp,
                                Color(0xFFE8C974).copy(alpha = 0.40f),
                                RoundedCornerShape(24.dp),
                            ),
                    )
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = Color.Transparent,
                        contentColor = Color(0xFFF3EAD2),
                    ) {
                        if (firebaseReady) AdminRoot() else FirebaseSetupScreen()
                    }
                }
            }
        }
    }
}

// Modern casino tokens (v41) — mirrors DakColors in the main app.
private val AdminCasinoColors = darkColorScheme(
    primary = Color(0xFFE8C974),
    onPrimary = Color(0xFF2A1D05),
    secondary = Color(0xFFD4AF37),
    onSecondary = Color(0xFF2A1D05),
    background = Color(0xFF02120B),
    onBackground = Color(0xFFF3EAD2),
    surface = Color(0xFF05261A),
    onSurface = Color(0xFFF3EAD2),
    surfaceVariant = Color(0xFF093A29),
    onSurfaceVariant = Color(0xFFD6C48C),
    outline = Color(0xFFE8C974).copy(alpha = 0.45f),
    error = Color(0xFFF87171),
)

private val AdminCasinoTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Black,
        fontSize = 28.sp,
        letterSpacing = 4.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        letterSpacing = 2.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        letterSpacing = 0.5.sp,
    ),
)

/** Serif gold-foil wordmark header, same voice as Dak Home. */
@Composable
private fun AdminCasinoHeader(subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "DAK ADMIN",
            style = MaterialTheme.typography.headlineMedium,
            color = Color(0xFFE8C974),
        )
        Text(
            text = subtitle,
            color = Color(0xFFD6C48C),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 3.sp,
        )
    }
}

@Composable
private fun FirebaseSetupScreen() {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AdminCasinoHeader("SETUP বাকি")
        Text(
            "Firebase config এই build-এ নেই। Firebase console-এ project dak-be904-তে " +
                "Android app হিসেবে com.barshon.dak.admin যোগ করে নতুন google-services.json " +
                "নামিয়ে GOOGLE_SERVICES_JSON secret আপডেট করলেই পরের build-এ login চালু হবে।"
        )
        Text(
            "Add com.barshon.dak.admin as an Android app in the Firebase console " +
                "(project dak-be904), download the updated google-services.json and " +
                "update the GOOGLE_SERVICES_JSON GitHub secret."
        )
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
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AdminCasinoHeader("ADMIN LOGIN / অ্যাডমিন লগইন")
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Email") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = !busy && email.isNotBlank() && password.isNotBlank(),
            onClick = {
                busy = true
                error = null
                auth.signInWithEmailAndPassword(email.trim(), password)
                    .addOnCompleteListener { task ->
                        busy = false
                        if (!task.isSuccessful) {
                            error = "Login failed: ${task.exception?.message ?: "unknown"}. " +
                                "Firebase console-এ Email/Password provider চালু আর admin " +
                                "account তৈরি আছে কিনা দেখো।"
                        }
                    }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (busy) "…" else "Login / লগইন") }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun DeniedScreen(uid: String, onSignOut: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Access denied / অনুমতি নেই", style = MaterialTheme.typography.headlineSmall)
        Text(
            "এই account admin হিসেবে সেট করা নেই। নিচের uid-টা কপি করে পাঠাও — " +
                "admin app আর database rules-এ এই uid বসিয়ে নতুন build দিলেই control খুলবে।"
        )
        Text("Your uid:")
        Text(uid, style = MaterialTheme.typography.titleMedium)
        Button(onClick = { clipboard.setText(AnnotatedString(uid)) }) {
            Text("Copy uid / uid কপি করো")
        }
        OutlinedButton(onClick = onSignOut) { Text("Sign out") }
    }
}

@Composable
private fun AdminHome(auth: FirebaseAuth) {
    val db = remember { FirebaseDatabase.getInstance(DATABASE_URL) }
    var config by remember { mutableStateOf(AdminConfig()) }
    var configLoaded by remember { mutableStateOf(false) }
    var rooms by remember { mutableStateOf<List<RoomInfo>>(emptyList()) }
    var roomsError by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var roomToClose by remember { mutableStateOf<RoomInfo?>(null) }

    LaunchedEffect(Unit) {
        db.getReference("adminConfig").get()
            .addOnSuccessListener { snap ->
                config = AdminConfig.fromSnapshot(snap)
                configLoaded = true
                if (!snap.exists()) {
                    status = "/adminConfig এখনো নেই — Save করলেই তৈরি হবে " +
                        "(rules publish + admin uid বসানো থাকতে হবে)।"
                }
            }
            .addOnFailureListener { e ->
                configLoaded = true
                status = "Config পড়া যায়নি: ${e.message}. Rules publish হয়েছে কিনা দেখো।"
            }
    }

    DisposableEffect(Unit) {
        val ref = db.getReference("rooms")
        val listener = object : ValueEventListener {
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
                roomsError = "Rooms পড়া যায়নি: ${error.message}. " +
                    "Database rules publish + admin uid বসানো না থাকলে এমন হবে।"
            }
        }
        ref.addValueEventListener(listener)
        onDispose { ref.removeEventListener(listener) }
    }

    fun save() {
        saving = true
        status = null
        db.getReference("adminConfig").setValue(config.toMap())
            .addOnSuccessListener {
                saving = false
                status = "Saved ✓ Dak app-এ সঙ্গে সঙ্গে apply হবে (live listener)।"
            }
            .addOnFailureListener { e ->
                saving = false
                status = "Save ব্যর্থ: ${e.message}. সম্ভবত rules publish হয়নি বা " +
                    "admin uid বসানো নেই — Firebase console-এ database.rules.json publish করো।"
            }
    }

    val now = System.currentTimeMillis()
    val liveRooms = rooms.filter { it.expiresAt == 0L || it.expiresAt > now }
    val playersOnline = liveRooms.sumOf { it.playersOnline }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AdminCasinoHeader("CONTROL ROOM")
            OutlinedButton(onClick = { auth.signOut() }) { Text("Sign out") }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Live / এখনকার অবস্থা", style = MaterialTheme.typography.titleMedium)
                Text("Live rooms: ${liveRooms.size}  (মোট record: ${rooms.size})")
                Text("Players online (estimate / আনুমানিক): $playersOnline")
                Text("Matches today: নিচের Stats অংশে দেখো (v40 থেকে হিসাব আসে)।")
                roomsError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }

        StatsCrashFeedbackSections(db)

        if (!configLoaded) Text("Config loading…")

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ads / বিজ্ঞাপন", style = MaterialTheme.typography.titleMedium)
                ToggleRow("সব ads (master)", config.enabled) {
                    config = config.copy(enabled = it)
                }
                ToggleRow("AdMob", config.admobEnabled) {
                    config = config.copy(admobEnabled = it)
                }
                ToggleRow("Banner", config.bannerEnabled) {
                    config = config.copy(bannerEnabled = it)
                }
                ToggleRow("Banner on Home", config.showBannerOnHome) {
                    config = config.copy(showBannerOnHome = it)
                }
                ToggleRow("Interstitial after match", config.showInterstitialAfterMatch) {
                    config = config.copy(showInterstitialAfterMatch = it)
                }
                ToggleRow("Rewarded theme unlock", config.rewardedThemeEnabled) {
                    config = config.copy(rewardedThemeEnabled = it)
                }
                NumberField("Interstitial cooldown (sec)", config.interstitialCooldownSec) {
                    config = config.copy(interstitialCooldownSec = it.coerceIn(15, 600))
                }
                NumberField("Rewarded cooldown (sec)", config.rewardedCooldownSec) {
                    // Client floor is 60s (IVT minimum gap); keep admin input inside it.
                    config = config.copy(rewardedCooldownSec = it.coerceIn(60, 86_400))
                }
                NumberField("Rewarded daily cap", config.rewardedDailyCap) {
                    // Client ceiling is 20/day; keep admin input inside it.
                    config = config.copy(rewardedDailyCap = it.coerceIn(1, 20))
                }
                TextField("Banner unit ID", config.bannerAdUnitId) {
                    config = config.copy(bannerAdUnitId = it)
                }
                TextField("Interstitial unit ID", config.interstitialAdUnitId) {
                    config = config.copy(interstitialAdUnitId = it)
                }
                TextField("Rewarded unit ID", config.rewardedAdUnitId) {
                    config = config.copy(rewardedAdUnitId = it)
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Version / Update", style = MaterialTheme.typography.titleMedium)
                NumberField("Min required versionCode (force update)", config.minRequiredVersionCode) {
                    config = config.copy(minRequiredVersionCode = it.coerceAtLeast(1))
                }
                NumberField("Latest versionCode (soft prompt)", config.latestVersionCode) {
                    config = config.copy(latestVersionCode = it.coerceAtLeast(1))
                }
                TextField("Update title", config.updateTitle) {
                    config = config.copy(updateTitle = it)
                }
                TextField("Update message", config.updateMessage) {
                    config = config.copy(updateMessage = it)
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Announcement / ঘোষণা", style = MaterialTheme.typography.titleMedium)
                ToggleRow("ঘোষণা দেখাও", config.announcementEnabled) {
                    config = config.copy(announcementEnabled = it)
                }
                TextField("ঘোষণার লেখা", config.announcementText) {
                    config = config.copy(announcementText = it)
                }
                Spacer(Modifier.height(4.dp))
                Text("Maintenance / রক্ষণাবেক্ষণ", style = MaterialTheme.typography.titleMedium)
                Text("চালু থাকলে online বন্ধ, offline/Bluetooth চলবে।")
                ToggleRow("Maintenance mode", config.maintenanceEnabled) {
                    config = config.copy(maintenanceEnabled = it)
                }
                TextField("Maintenance message", config.maintenanceMessage) {
                    config = config.copy(maintenanceMessage = it)
                }
            }
        }

        Button(
            enabled = !saving && configLoaded,
            onClick = { save() },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (saving) "Saving…" else "Save / সংরক্ষণ করো") }
        status?.let { Text(it) }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Rooms / রুমসমূহ", style = MaterialTheme.typography.titleMedium)
                if (rooms.isEmpty()) Text("কোনো room নেই (বা পড়ার অনুমতি নেই)।")
                rooms.forEach { room ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("#${room.code} · ${room.status} · host: ${room.hostName}")
                            Text(
                                "players online ${room.playersOnline}/${room.playersTotal}" +
                                    if (room.expiresAt in 1..now) " · expired" else ""
                            )
                        }
                        OutlinedButton(onClick = { roomToClose = room }) {
                            Text("Close")
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    roomToClose?.let { room ->
        AlertDialog(
            onDismissRequest = { roomToClose = null },
            title = { Text("Room #${room.code} বন্ধ করবে?") },
            text = { Text("Room-টা মুছে যাবে, ভেতরের খেলোয়াড়দের match ভেঙে যাবে।") },
            confirmButton = {
                TextButton(onClick = {
                    roomToClose = null
                    db.getReference("rooms").child(room.code).removeValue()
                        .addOnSuccessListener { status = "Room #${room.code} বন্ধ হয়েছে ✓" }
                        .addOnFailureListener { e ->
                            status = "Room বন্ধ ব্যর্থ: ${e.message}. Rules publish/" +
                                "admin uid যাচাই করো।"
                        }
                }) { Text("Close room") }
            },
            dismissButton = {
                TextButton(onClick = { roomToClose = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun NumberField(label: String, value: Int, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            text = raw.filter { it.isDigit() }.take(9)
            text.toIntOrNull()?.let(onChange)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun TextField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
    )
}

/** One day of anonymous counters from /stats/daily/<yyyy-MM-dd>. */
data class DayStats(
    val day: String,
    val firstOpens: Long,
    val opens: Long,
    val matches: Long,
)

/** One anonymous crash report from /crashReports. */
data class CrashInfo(
    val id: String,
    val timestamp: Long,
    val appVersion: String,
    val deviceModel: String,
    val androidVersion: String,
    val exceptionClass: String,
    val message: String,
    val stackTrace: String,
)

/** One user feedback entry from /feedback. */
data class FeedbackInfo(
    val id: String,
    val timestamp: Long,
    val category: String,
    val message: String,
    val contact: String,
    val appVersion: String,
    val read: Boolean,
)

private fun formatTimestamp(ts: Long): String =
    if (ts <= 0L) "?" else java.text.SimpleDateFormat(
        "yyyy-MM-dd HH:mm",
        java.util.Locale.US,
    ).format(java.util.Date(ts))

/**
 * Stats / Crash / Feedback sections (2026-12-24). Data comes from the
 * Dak app's anonymous counters (/stats), queued crash reports
 * (/crashReports) and Settings feedback (/feedback). All three paths
 * are admin-read-only in database.rules.json, so these sections show
 * an error until the updated rules are published.
 */
@Composable
private fun StatsCrashFeedbackSections(db: FirebaseDatabase) {
    var days by remember { mutableStateOf<List<DayStats>>(emptyList()) }
    var statsError by remember { mutableStateOf<String?>(null) }
    var crashes by remember { mutableStateOf<List<CrashInfo>>(emptyList()) }
    var crashError by remember { mutableStateOf<String?>(null) }
    var expandedCrash by remember { mutableStateOf<String?>(null) }
    var feedback by remember { mutableStateOf<List<FeedbackInfo>>(emptyList()) }
    var feedbackError by remember { mutableStateOf<String?>(null) }
    var actionStatus by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val statsRef = db.getReference("stats/daily").orderByKey().limitToLast(7)
        val statsListener = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                statsError = null
                days = snap.children.map { day ->
                    DayStats(
                        day = day.key ?: "?",
                        firstOpens = day.child("firstOpens")
                            .getValue(Long::class.java) ?: 0L,
                        opens = day.child("opens")
                            .getValue(Long::class.java) ?: 0L,
                        matches = day.child("matches")
                            .getValue(Long::class.java) ?: 0L,
                    )
                }.sortedByDescending { it.day }
            }

            override fun onCancelled(error: DatabaseError) {
                statsError = "Stats পড়া যায়নি: ${error.message}. " +
                    "নতুন database rules publish হয়েছে কিনা দেখো।"
            }
        }
        statsRef.addValueEventListener(statsListener)

        val crashRef = db.getReference("crashReports")
            .orderByChild("timestamp").limitToLast(30)
        val crashListener = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                crashError = null
                crashes = snap.children.map { c ->
                    CrashInfo(
                        id = c.key ?: "?",
                        timestamp = c.child("timestamp")
                            .getValue(Long::class.java) ?: 0L,
                        appVersion = "${c.child("appVersionName")
                            .getValue(String::class.java) ?: "?"} (" +
                            "${c.child("appVersionCode")
                                .getValue(Long::class.java) ?: "?"})",
                        deviceModel = c.child("deviceModel")
                            .getValue(String::class.java) ?: "?",
                        androidVersion = c.child("androidVersion")
                            .getValue(String::class.java) ?: "?",
                        exceptionClass = c.child("exceptionClass")
                            .getValue(String::class.java) ?: "?",
                        message = c.child("message")
                            .getValue(String::class.java) ?: "",
                        stackTrace = c.child("stackTrace")
                            .getValue(String::class.java) ?: "",
                    )
                }.sortedByDescending { it.timestamp }
            }

            override fun onCancelled(error: DatabaseError) {
                crashError = "Crash report পড়া যায়নি: ${error.message}. " +
                    "নতুন database rules publish হয়েছে কিনা দেখো।"
            }
        }
        crashRef.addValueEventListener(crashListener)

        val feedbackRef = db.getReference("feedback")
            .orderByChild("timestamp").limitToLast(50)
        val feedbackListener = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                feedbackError = null
                feedback = snap.children.map { f ->
                    FeedbackInfo(
                        id = f.key ?: "?",
                        timestamp = f.child("timestamp")
                            .getValue(Long::class.java) ?: 0L,
                        category = f.child("category")
                            .getValue(String::class.java) ?: "other",
                        message = f.child("message")
                            .getValue(String::class.java) ?: "",
                        contact = f.child("contact")
                            .getValue(String::class.java) ?: "",
                        appVersion = "${f.child("appVersionName")
                            .getValue(String::class.java) ?: "?"} (" +
                            "${f.child("appVersionCode")
                                .getValue(Long::class.java) ?: "?"})",
                        read = f.child("read")
                            .getValue(Boolean::class.java) ?: false,
                    )
                }.sortedByDescending { it.timestamp }
            }

            override fun onCancelled(error: DatabaseError) {
                feedbackError = "Feedback পড়া যায়নি: ${error.message}. " +
                    "নতুন database rules publish হয়েছে কিনা দেখো।"
            }
        }
        feedbackRef.addValueEventListener(feedbackListener)

        onDispose {
            statsRef.removeEventListener(statsListener)
            crashRef.removeEventListener(crashListener)
            feedbackRef.removeEventListener(feedbackListener)
        }
    }

    val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        .format(java.util.Date())
    val todayStats = days.firstOrNull { it.day == today }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Stats / হিসাব (শেষ ৭ দিন)", style = MaterialTheme.typography.titleMedium)
            Text(
                "আজ ($today): নতুন install/first open " +
                    "${todayStats?.firstOpens ?: 0}, খুলেছে (install) " +
                    "${todayStats?.opens ?: 0}, শেষ হওয়া match " +
                    "${todayStats?.matches ?: 0}"
            )
            if (days.isEmpty() && statsError == null) {
                Text("এখনো কোনো হিসাব আসেনি — v40 ব্যবহার শুরু হলে আসবে।")
            }
            days.forEach { d ->
                Text(
                    "${d.day}: first open ${d.firstOpens} · " +
                        "opens ${d.opens} · matches ${d.matches}"
                )
            }
            Text(
                "এগুলো anonymous install-এর হিসাব, মানুষের সংখ্যা নয়। " +
                    "একই ফোনে reinstall হলে আবার first open ধরা হবে।"
            )
            statsError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Feedback / মতামত (${feedback.count { !it.read }} unread)",
                style = MaterialTheme.typography.titleMedium,
            )
            if (feedback.isEmpty() && feedbackError == null) {
                Text("কোনো feedback নেই।")
            }
            feedback.forEach { f ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        (if (f.read) "" else "● ") +
                            "[${f.category}] ${formatTimestamp(f.timestamp)} · v${f.appVersion}"
                    )
                    Text(f.message)
                    if (f.contact.isNotBlank()) Text("Contact: ${f.contact}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!f.read) {
                            OutlinedButton(onClick = {
                                db.getReference("feedback").child(f.id)
                                    .child("read").setValue(true)
                                    .addOnFailureListener { e ->
                                        actionStatus = "Mark read ব্যর্থ: ${e.message}"
                                    }
                            }) { Text("Mark read") }
                        }
                        OutlinedButton(onClick = {
                            db.getReference("feedback").child(f.id).removeValue()
                                .addOnSuccessListener {
                                    actionStatus = "Feedback মুছে গেছে ✓"
                                }
                                .addOnFailureListener { e ->
                                    actionStatus = "Feedback মোছা ব্যর্থ: ${e.message}"
                                }
                        }) { Text("Delete") }
                    }
                }
            }
            feedbackError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Crashes / ক্র্যাশ (${crashes.size} latest)",
                style = MaterialTheme.typography.titleMedium,
            )
            if (crashes.isEmpty() && crashError == null) {
                Text("কোনো crash report নেই — ভালো খবর!")
            }
            crashes.forEach { c ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "${formatTimestamp(c.timestamp)} · v${c.appVersion} · " +
                            "${c.deviceModel} · Android ${c.androidVersion}"
                    )
                    Text(
                        c.exceptionClass.substringAfterLast('.') +
                            if (c.message.isNotBlank()) ": ${c.message}" else ""
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            expandedCrash = if (expandedCrash == c.id) null else c.id
                        }) {
                            Text(if (expandedCrash == c.id) "Hide" else "Details")
                        }
                        OutlinedButton(onClick = {
                            db.getReference("crashReports").child(c.id).removeValue()
                                .addOnSuccessListener {
                                    actionStatus = "Crash report মুছে গেছে ✓"
                                }
                                .addOnFailureListener { e ->
                                    actionStatus = "Crash মোছা ব্যর্থ: ${e.message}"
                                }
                        }) { Text("Delete") }
                    }
                    if (expandedCrash == c.id) {
                        Text(c.exceptionClass)
                        Text(c.stackTrace)
                    }
                }
            }
            crashError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }

    actionStatus?.let { Text(it) }
}
