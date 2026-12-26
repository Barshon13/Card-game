package com.barshon.dak.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.barshon.dak.engine.AppLanguage
import com.barshon.dak.engine.AudioTheme
import com.barshon.dak.engine.BackgroundSong
import com.barshon.dak.engine.DailyChallengeState
import com.barshon.dak.engine.DailyChallengeType
import com.barshon.dak.engine.LeaderboardEntry
import com.barshon.dak.engine.SavedOnlineSession
import com.barshon.dak.engine.SeatId
import com.barshon.dak.engine.adViewsInWindow
import com.barshon.dak.engine.clampUnlockExpiry
import com.barshon.dak.engine.extendedUnlockExpiry
import com.barshon.dak.engine.TableTheme
import com.barshon.dak.engine.TeamId
import com.barshon.dak.engine.recordTimedUnlockAdView
import com.barshon.dak.network.BluetoothProtocol
import com.barshon.dak.network.OnlineProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.UUID

private val Context.dakDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "dak_prefs",
    // P1-15: a corrupt DataStore file must heal to empty prefs (safe
    // defaults / "no save") instead of throwing CorruptionException on
    // every read and autosave for the life of the install.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

private fun normalizeMatchTargetScore(score: Int): Int =
    (((score.coerceIn(15, 500) + 2) / 5) * 5).coerceIn(15, 500)

/**
 * Persisted offline-bot difficulty preference. Kept in the data layer so
 * UI/settings do not depend on the engine's `BotDifficulty` contract;
 * the ViewModel maps this 1:1 (`EASY`/`HARD`, default [HARD]) when it
 * starts an offline match.
 */
enum class BotDifficultyPref { EASY, HARD }

data class DakUserPrefs(
    val playerId: String = "",
    val playerName: String = "",
    val avatarIndex: Int = 0,
    val savedScoreX: Int = 0,
    val savedScoreY: Int = 0,
    val roundsPlayed: Int = 0,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    /** Card deal/throw/sweep animations; off = instant cards (item 9). */
    val animationsEnabled: Boolean = true,
    /** Offline bot difficulty; default HARD (item 7). */
    val botDifficulty: BotDifficultyPref = BotDifficultyPref.HARD,
    val musicEnabled: Boolean = true,
    val musicVolume: Float = 0.40f,
    val appLanguage: AppLanguage = AppLanguage.ENGLISH,
    val audioTheme: AudioTheme = AudioTheme.CLASSIC_CASINO,
    val matchTargetScore: Int = 50,
    val teamXName: String = "Team X",
    val teamYName: String = "Team Y",
    val lastOnlineRoomCode: String = "",
    val activeOnlineSession: SavedOnlineSession? = null,
    val hasSavedOfflineMatch: Boolean = false,
    val matchesPlayed: Int = 0,
    val matchesWon: Int = 0,
    val currentWinStreak: Int = 0,
    val bestWinStreak: Int = 0,
    val totalPoints: Int = 0,
    val careerRoundsCompleted: Int = 0,
    val careerTricksWon: Int = 0,
    val partnerMatchCounts: Map<String, Int> = emptyMap(),
    val dailyChallenge: DailyChallengeState = DailyChallengeState(),
    val leaderboardEntries: List<LeaderboardEntry> = emptyList(),
    val selectedTableTheme: TableTheme = TableTheme.LIQUID_GLASS,
    /** Premium theme unlocks are timed: theme -> expiry epoch ms (1 hour per Rewarded Ad). */
    val unlockedThemeExpiresAtEpochMs: Map<TableTheme, Long> = emptyMap(),
    val selectedBackgroundSong: BackgroundSong = BackgroundSong.CLASSIC_LOUNGE,
    /** Premium song unlocks are timed: song -> expiry epoch ms (1 hour per Rewarded Ad). Classic Lounge + Zen Garden are always free. */
    val timedSongUnlocks: Map<BackgroundSong, Long> = emptyMap(),
    /** Rewarded Ad view timestamps per theme, for the 2-ads-per-hour limit. */
    val themeAdViews: Map<TableTheme, List<Long>> = emptyMap(),
    /** Rewarded Ad view timestamps per song, for the 2-ads-per-hour limit. */
    val songAdViews: Map<BackgroundSong, List<Long>> = emptyMap(),
) {
    val winRate: Int
        get() = if (matchesPlayed <= 0) 0 else kotlin.math.round((matchesWon * 100f) / matchesPlayed).toInt().coerceIn(0, 100)
}

/** Daily-mission completion reward: +1h premium theme time (v46). */
const val DAILY_REWARD_THEME_MS: Long = 60L * 60L * 1000L

class DakPreferencesRepository(private val context: Context) {

    private val syncSessionPrefs: SharedPreferences by lazy {
        context.getSharedPreferences("dak_online_session_prefs", Context.MODE_PRIVATE)
    }

    /**
     * Mirror of the identity/stats/unlock fields in plain
     * SharedPreferences. If the DataStore file is ever corrupted, its
     * ReplaceFileCorruptionHandler heals to empty preferences — without
     * this mirror that would silently wipe stats, profile, unlocks and
     * the player ID. The mirror is refreshed on every prefs emission and
     * restored (and re-written into DataStore) when a wiped store is
     * detected. An intentional stats reset keeps name/player ID, so it
     * never triggers a restore.
     */
    private val backupPrefs: SharedPreferences by lazy {
        context.getSharedPreferences("dak_prefs_backup", Context.MODE_PRIVATE)
    }
    private val backupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var backupRestoreAttempted: Boolean = false
    @Volatile private var lastBackupJson: String? = null

    /** Type-safe read: a stale value stored with the wrong type reads as absent, not a crash/reset. */
    private inline fun <reified T> Preferences.safe(key: Preferences.Key<T>): T? =
        asMap()[key] as? T

    private object SyncKeys {
        const val ACTIVE_ROOM_CODE = "activeRoomCode"
        const val MY_PLAYER_ID = "myPlayerId"
        const val MY_SEAT = "mySeat"
        const val MY_TEAM_ID = "myTeamId"
        const val IS_HOST = "isHost"
        const val HOST_DECK_JSON = "hostDeckJson"
        const val BT_RECLAIM_TOKEN = "btReclaimToken"
        const val BT_HOST_NAME = "btHostName"
        const val BT_HOST_ID = "btHostId"
    }

    private object Keys {
        val PLAYER_ID = stringPreferencesKey("player_id")
        val PLAYER_NAME = stringPreferencesKey("player_name")
        val AVATAR_INDEX = intPreferencesKey("avatar_index")
        val SAVED_SCORE_X = intPreferencesKey("saved_score_x")
        val SAVED_SCORE_Y = intPreferencesKey("saved_score_y")
        val ROUNDS_PLAYED = intPreferencesKey("rounds_played")
        val SOUND_ENABLED = booleanPreferencesKey("sound_enabled")
        val VIBRATION_ENABLED = booleanPreferencesKey("vibration_enabled")
        val ANIMATIONS_ENABLED = booleanPreferencesKey("animations_enabled")
        val BOT_DIFFICULTY = stringPreferencesKey("bot_difficulty")
        val MUSIC_ENABLED = booleanPreferencesKey("music_enabled")
        val MUSIC_VOLUME = floatPreferencesKey("music_volume")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val AUDIO_THEME = stringPreferencesKey("audio_theme")
        val MATCH_TARGET = intPreferencesKey("match_target_score")
        val TEAM_X_NAME = stringPreferencesKey("team_x_name")
        val TEAM_Y_NAME = stringPreferencesKey("team_y_name")
        val LAST_ONLINE_ROOM_CODE = stringPreferencesKey("last_online_room_code")
        val ACTIVE_ROOM_CODE = stringPreferencesKey("active_online_room_code")
        val ACTIVE_PLAYER_ID = stringPreferencesKey("active_online_player_id")
        val ACTIVE_SEAT = stringPreferencesKey("active_online_seat")
        val ACTIVE_IS_HOST = booleanPreferencesKey("active_online_is_host")
        val SAVED_OFFLINE_MATCH_JSON = stringPreferencesKey("saved_offline_match_json")
        val MATCHES_PLAYED = intPreferencesKey("matches_played")
        val MATCHES_WON = intPreferencesKey("matches_won")
        val CURRENT_WIN_STREAK = intPreferencesKey("current_win_streak")
        val BEST_WIN_STREAK = intPreferencesKey("best_win_streak")
        val TOTAL_POINTS = intPreferencesKey("total_points")
        val CAREER_ROUNDS_COMPLETED = intPreferencesKey("career_rounds_completed")
        val CAREER_TRICKS_WON = intPreferencesKey("career_tricks_won")
        val PARTNER_MATCH_COUNTS_JSON = stringPreferencesKey("partner_match_counts_json")
        val LEADERBOARD_ENTRIES_JSON = stringPreferencesKey("leaderboard_entries_json")
        val DAILY_CHALLENGE_DAY_KEY = stringPreferencesKey("daily_challenge_day_key")
        val DAILY_CHALLENGE_PROGRESS = intPreferencesKey("daily_challenge_progress")
        val DAILY_CHALLENGE_STREAK = intPreferencesKey("daily_challenge_streak")
        val DAILY_CHALLENGE_LAST_COMPLETED_DAY = stringPreferencesKey("daily_challenge_last_completed_day")
        val DAILY_CHALLENGE_TOTAL_COMPLETED = intPreferencesKey("daily_challenge_total_completed")
        val DAILY_REWARD_CLAIMED_DAY = stringPreferencesKey("daily_reward_claimed_day")
        val SELECTED_TABLE_THEME = stringPreferencesKey("selected_table_theme")
        val V21_THEME_MIGRATED = booleanPreferencesKey("v21_theme_migrated")
        val TIMED_THEME_UNLOCKS_JSON = stringPreferencesKey("timed_theme_unlocks_json")
        val THEME_AD_VIEWS_JSON = stringPreferencesKey("theme_ad_views_json")
        val SELECTED_BACKGROUND_SONG = stringPreferencesKey("selected_background_song")
        val TIMED_SONG_UNLOCKS_JSON = stringPreferencesKey("timed_song_unlocks_json")
        val SONG_AD_VIEWS_JSON = stringPreferencesKey("song_ad_views_json")
    }

    val prefsFlow: Flow<DakUserPrefs> = context.dakDataStore.data
        .catch { e ->
            // A corrupt DataStore file (or a stale value stored with the wrong
            // type by an older version) must never crash startup: fall back to
            // empty prefs, which the mapping below turns into safe defaults
            // (matchTargetScore = 50, language = English, volume = 0.40, ...).
            Log.w("DakPrefs", "prefs read failed, using defaults: ${e.message}")
            emit(emptyPreferences())
        }
        .map { p -> healWipedPrefs(safeMapPrefs(p)) }

    /**
     * Every prefs write goes through here: a corrupt/full/failing DataStore
     * must never crash the caller (autosave runs on every backgrounding).
     * The write is simply dropped; reads fall back to defaults/no-save.
     */
    /**
     * Returns false when the write failed (corrupt/full store) so callers
     * that care — offline autosave above all — can surface it instead of
     * silently believing the match was saved.
     */
    private suspend fun safeEdit(block: (MutablePreferences) -> Unit): Boolean {
        return try {
            context.dakDataStore.edit { prefs -> block(prefs) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("DakPrefs", "prefs write failed: ${e.message}")
            false
        }
    }

    private fun safeMapPrefs(p: Preferences): DakUserPrefs {
        // Any single stale/mistyped value (ClassCastException) must only reset
        // prefs to defaults, never kill the prefs flow / startup.
        return runCatching { mapPrefs(p) }.getOrDefault(DakUserPrefs())
    }

    private fun mapPrefs(p: Preferences): DakUserPrefs {
        val rawName = p.safe(Keys.PLAYER_NAME)?.trim().orEmpty()
        val sanitized = if (rawName == "You") "" else rawName.take(32)
        val syncSession = getActiveOnlineSessionSync()
        val activeCode = p.safe(Keys.ACTIVE_ROOM_CODE).orEmpty().trim()
        val activePlayerId = p.safe(Keys.ACTIVE_PLAYER_ID).orEmpty().trim()
        val activeSeat = p.safe(Keys.ACTIVE_SEAT)?.let { runCatching { SeatId.valueOf(it) }.getOrNull() } ?: SeatId.SOUTH
        val activeIsHost = p.safe(Keys.ACTIVE_IS_HOST) ?: false
        val session = syncSession ?: if (OnlineProtocol.isValidRoomCode(activeCode) && activePlayerId.isNotBlank()) {
            SavedOnlineSession(
                roomCode = activeCode,
                playerId = activePlayerId,
                seat = activeSeat,
                teamId = activeSeat.team,
                isHost = activeIsHost,
            )
        } else {
            null
        }
        val savedOffline = p.safe(Keys.SAVED_OFFLINE_MATCH_JSON).orEmpty()

        // v21: Liquid Glass is the new default look. Only a TRUE default
        // migrates: an absent stored theme reads as LIQUID_GLASS. A stored
        // EMERALD is an explicit Classic Emerald pick (the old default was
        // never written to prefs) and is always kept — it must not be
        // silently migrated away.
        val storedTheme = p.safe(Keys.SELECTED_TABLE_THEME)
            ?.let { runCatching { TableTheme.valueOf(it) }.getOrNull() }
        val savedTheme = storedTheme ?: TableTheme.LIQUID_GLASS
        val savedAudioTheme = p.safe(Keys.AUDIO_THEME)
            ?.let { runCatching { AudioTheme.valueOf(it) }.getOrNull() }
            ?: AudioTheme.CLASSIC_CASINO
        val savedLanguage = p.safe(Keys.APP_LANGUAGE)
            ?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
            ?: AppLanguage.ENGLISH
        val savedMusicVolume = (p.safe(Keys.MUSIC_VOLUME) ?: 0.40f).coerceIn(0f, 1f)
        val unlockedThemes = parseTimedThemeUnlocksJson(p.safe(Keys.TIMED_THEME_UNLOCKS_JSON))
        val selectedBackgroundSong = p.safe(Keys.SELECTED_BACKGROUND_SONG)
            ?.let { runCatching { BackgroundSong.valueOf(it) }.getOrNull() }
            ?: BackgroundSong.CLASSIC_LOUNGE
        val timedSongUnlocks = parseTimedSongUnlocksJson(p.safe(Keys.TIMED_SONG_UNLOCKS_JSON))
        val themeAdViews = parseAdViewsJson<TableTheme>(p.safe(Keys.THEME_AD_VIEWS_JSON))
        val songAdViews = parseAdViewsJson<BackgroundSong>(p.safe(Keys.SONG_AD_VIEWS_JSON))
        val partnerCounts = parsePartnerMatchCountsJson(p.safe(Keys.PARTNER_MATCH_COUNTS_JSON))
        val leaderboard = parseLeaderboardJson(p.safe(Keys.LEADERBOARD_ENTRIES_JSON))
        val todayKey = currentCalendarDayKey()
        val storedDayKey = p.safe(Keys.DAILY_CHALLENGE_DAY_KEY).orEmpty()
        val todayChallenge = DailyChallengeType.forDayKey(todayKey)
        val todayProgress = if (storedDayKey == todayKey) (p.safe(Keys.DAILY_CHALLENGE_PROGRESS) ?: 0) else 0
        val lastCompletedDay = p.safe(Keys.DAILY_CHALLENGE_LAST_COMPLETED_DAY).orEmpty()
        val rawStreak = p.safe(Keys.DAILY_CHALLENGE_STREAK) ?: 0
        val activeDailyStreak = if (lastCompletedDay == todayKey || lastCompletedDay == previousCalendarDayKey()) {
            rawStreak
        } else {
            0
        }
        val dailyChallengeState = DailyChallengeState(
            dayKey = todayKey,
            challenge = todayChallenge,
            progress = todayProgress,
            completedStreak = activeDailyStreak,
            totalCompletedDays = p.safe(Keys.DAILY_CHALLENGE_TOTAL_COMPLETED) ?: 0,
            rewardClaimedDayKey = p.safe(Keys.DAILY_REWARD_CLAIMED_DAY).orEmpty(),
        )

        return DakUserPrefs(
            playerId = p.safe(Keys.PLAYER_ID).orEmpty(),
            playerName = sanitized,
            avatarIndex = (p.safe(Keys.AVATAR_INDEX) ?: 0).coerceIn(0, 5),
            savedScoreX = p.safe(Keys.SAVED_SCORE_X) ?: 0,
            savedScoreY = p.safe(Keys.SAVED_SCORE_Y) ?: 0,
            roundsPlayed = p.safe(Keys.ROUNDS_PLAYED) ?: 0,
            soundEnabled = p.safe(Keys.SOUND_ENABLED) ?: true,
            vibrationEnabled = p.safe(Keys.VIBRATION_ENABLED) ?: true,
            animationsEnabled = p.safe(Keys.ANIMATIONS_ENABLED) ?: true,
            botDifficulty = p.safe(Keys.BOT_DIFFICULTY)
                ?.let { runCatching { BotDifficultyPref.valueOf(it) }.getOrNull() }
                ?: BotDifficultyPref.HARD,
            musicEnabled = p.safe(Keys.MUSIC_ENABLED) ?: true,
            musicVolume = savedMusicVolume,
            appLanguage = savedLanguage,
            audioTheme = savedAudioTheme,
            matchTargetScore = (p.safe(Keys.MATCH_TARGET) ?: 50).let {
                normalizeMatchTargetScore(if (it <= 0) 50 else it)
            },
            teamXName = p.safe(Keys.TEAM_X_NAME)?.takeIf { it.isNotBlank() } ?: "Team X",
            teamYName = p.safe(Keys.TEAM_Y_NAME)?.takeIf { it.isNotBlank() } ?: "Team Y",
            lastOnlineRoomCode = p.safe(Keys.LAST_ONLINE_ROOM_CODE).orEmpty(),
            activeOnlineSession = session,
            hasSavedOfflineMatch = savedOffline.isNotBlank(),
            matchesPlayed = p.safe(Keys.MATCHES_PLAYED) ?: 0,
            matchesWon = p.safe(Keys.MATCHES_WON) ?: 0,
            currentWinStreak = p.safe(Keys.CURRENT_WIN_STREAK) ?: 0,
            bestWinStreak = p.safe(Keys.BEST_WIN_STREAK) ?: 0,
            totalPoints = p.safe(Keys.TOTAL_POINTS) ?: 0,
            careerRoundsCompleted = p.safe(Keys.CAREER_ROUNDS_COMPLETED) ?: 0,
            careerTricksWon = p.safe(Keys.CAREER_TRICKS_WON) ?: 0,
            partnerMatchCounts = partnerCounts,
            dailyChallenge = dailyChallengeState,
            leaderboardEntries = leaderboard,
            selectedTableTheme = savedTheme,
            unlockedThemeExpiresAtEpochMs = unlockedThemes,
            selectedBackgroundSong = selectedBackgroundSong,
            timedSongUnlocks = timedSongUnlocks,
            themeAdViews = themeAdViews,
            songAdViews = songAdViews,
        )
    }

    fun saveActiveOnlineSessionSync(
        roomCode: String,
        playerId: String,
        seat: SeatId,
        teamId: TeamId,
        isHost: Boolean,
    ) {
        val cleanCode = OnlineProtocol.normalizeRoomCode(roomCode)
        val cleanId = playerId.trim()
        if (!OnlineProtocol.isValidRoomCode(cleanCode) || cleanId.isBlank()) return
        runCatching {
            syncSessionPrefs.edit()
                .putString(SyncKeys.ACTIVE_ROOM_CODE, cleanCode)
                .putString(SyncKeys.MY_PLAYER_ID, cleanId)
                .putString(SyncKeys.MY_SEAT, seat.name)
                .putString(SyncKeys.MY_TEAM_ID, teamId.name)
                .putBoolean(SyncKeys.IS_HOST, isHost)
                .commit()
        }
    }

    fun getActiveOnlineSessionSync(): SavedOnlineSession? {
        return runCatching {
            val code = OnlineProtocol.normalizeRoomCode(
                syncSessionPrefs.getString(SyncKeys.ACTIVE_ROOM_CODE, "").orEmpty(),
            )
            val playerId = syncSessionPrefs.getString(SyncKeys.MY_PLAYER_ID, "")?.trim().orEmpty()
            if (!OnlineProtocol.isValidRoomCode(code) || playerId.isBlank()) return@runCatching null
            val seat = syncSessionPrefs.getString(SyncKeys.MY_SEAT, SeatId.SOUTH.name)
                ?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
                ?: SeatId.SOUTH
            val teamId = syncSessionPrefs.getString(SyncKeys.MY_TEAM_ID, seat.team.name)
                ?.let { runCatching { TeamId.valueOf(it) }.getOrNull() }
                ?: seat.team
            val isHost = syncSessionPrefs.getBoolean(SyncKeys.IS_HOST, false)
            SavedOnlineSession(
                roomCode = code,
                playerId = playerId,
                seat = seat,
                teamId = teamId,
                isHost = isHost,
            )
        }.getOrNull()
    }

    fun clearActiveOnlineSessionSync() {
        // Remove ONLY the online-session keys. This prefs file also holds
        // the Bluetooth reclaim token and the host deck backup; the old
        // clear() wiped those too, breaking BT seat reclaim / host
        // recovery whenever an online session ended.
        runCatching {
            syncSessionPrefs.edit()
                .remove(SyncKeys.ACTIVE_ROOM_CODE)
                .remove(SyncKeys.MY_PLAYER_ID)
                .remove(SyncKeys.MY_SEAT)
                .remove(SyncKeys.MY_TEAM_ID)
                .remove(SyncKeys.IS_HOST)
                .commit()
        }
    }

    fun saveHostDeckBackupSync(deckJson: String) {
        runCatching {
            syncSessionPrefs.edit()
                .putString(SyncKeys.HOST_DECK_JSON, deckJson)
                .commit()
        }
    }

    fun loadHostDeckBackupSync(): String? {
        return runCatching {
            syncSessionPrefs.getString(SyncKeys.HOST_DECK_JSON, null)?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /**
     * Bluetooth seat-reclaim token (host-issued), bound to the issuing
     * host's name AND playerId (H3): the guest only presents the token
     * when a SEAT_RECLAIM_CHALLENGE carries the same hostId, so a spoofed
     * host with the same advertised name never receives it. Stored only
     * on-device, excluded from backup (see res/xml/backup_rules.xml).
     * [loadBluetoothReclaimSync] returns (token, hostName, hostId).
     */
    fun saveBluetoothReclaimSync(token: String, hostName: String, hostId: String) {
        runCatching {
            syncSessionPrefs.edit()
                .putString(SyncKeys.BT_RECLAIM_TOKEN, token)
                .putString(SyncKeys.BT_HOST_NAME, hostName)
                .putString(SyncKeys.BT_HOST_ID, hostId)
                .apply()
        }
    }

    fun loadBluetoothReclaimSync(): Triple<String, String, String>? = runCatching {
        val token = syncSessionPrefs.getString(SyncKeys.BT_RECLAIM_TOKEN, "")?.trim().orEmpty()
        val host = syncSessionPrefs.getString(SyncKeys.BT_HOST_NAME, "")?.trim().orEmpty()
        val hostId = syncSessionPrefs.getString(SyncKeys.BT_HOST_ID, "")?.trim().orEmpty()
        if (token.isBlank()) null else Triple(token, host, hostId)
    }.getOrNull()

    fun clearBluetoothReclaimSync() {
        runCatching {
            syncSessionPrefs.edit()
                .remove(SyncKeys.BT_RECLAIM_TOKEN)
                .remove(SyncKeys.BT_HOST_NAME)
                .remove(SyncKeys.BT_HOST_ID)
                .apply()
        }
    }

    suspend fun getOrCreatePlayerId(): String {
        val current = runCatching { context.dakDataStore.data.first().safe(Keys.PLAYER_ID) }.getOrNull()
        if (!current.isNullOrBlank()) return current
        // Wiped/corrupt store: restore the mirrored identity instead of
        // minting a new player ID over the old stats/profile.
        val backup = readBackupPrefs()
        if (backup != null && backup.playerId.isNotBlank()) {
            restoreBackupIntoDataStore(backup)
            return backup.playerId
        }
        val generated = "dak_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        runCatching {
            safeEdit { prefs ->
                prefs[Keys.PLAYER_ID] = generated
            }
        }
        return generated
    }

    suspend fun saveLastOnlineRoomCode(code: String) {
        safeEdit { prefs ->
            prefs[Keys.LAST_ONLINE_ROOM_CODE] = code.trim()
        }
    }

    suspend fun saveActiveOnlineSession(
        roomCode: String,
        playerId: String,
        seat: SeatId,
        isHost: Boolean,
    ) {
        saveActiveOnlineSessionSync(
            roomCode = roomCode,
            playerId = playerId,
            seat = seat,
            teamId = seat.team,
            isHost = isHost,
        )
        safeEdit { prefs ->
            prefs[Keys.ACTIVE_ROOM_CODE] = roomCode.trim()
            prefs[Keys.ACTIVE_PLAYER_ID] = playerId.trim()
            prefs[Keys.ACTIVE_SEAT] = seat.name
            prefs[Keys.ACTIVE_IS_HOST] = isHost
            prefs[Keys.LAST_ONLINE_ROOM_CODE] = roomCode.trim()
        }
    }

    suspend fun clearActiveOnlineSession() {
        clearActiveOnlineSessionSync()
        safeEdit { prefs ->
            prefs.remove(Keys.ACTIVE_ROOM_CODE)
            prefs.remove(Keys.ACTIVE_PLAYER_ID)
            prefs.remove(Keys.ACTIVE_SEAT)
            prefs.remove(Keys.ACTIVE_IS_HOST)
        }
    }

    suspend fun saveOfflineMatchJson(json: String): Boolean =
        safeEdit { prefs ->
            prefs[Keys.SAVED_OFFLINE_MATCH_JSON] = json
        }

    suspend fun loadOfflineMatchJson(): String? {
        // Corrupt store reads as "no save", never a crash on Resume (P1-15).
        return try {
            context.dakDataStore.data.first().safe(Keys.SAVED_OFFLINE_MATCH_JSON)?.takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("DakPrefs", "offline save load failed, treating as no save: ${e.message}")
            null
        }
    }

    suspend fun clearOfflineMatch(): Boolean =
        safeEdit { prefs ->
            prefs.remove(Keys.SAVED_OFFLINE_MATCH_JSON)
        }

    suspend fun saveProfile(name: String, avatarIndex: Int) {
        val clean = name.trim().take(32)
        if (clean.isEmpty() || clean.equals("You", ignoreCase = true)) return
        safeEdit { prefs ->
            prefs[Keys.PLAYER_NAME] = clean
            prefs[Keys.AVATAR_INDEX] = avatarIndex.coerceIn(0, 5)
        }
    }

    suspend fun saveSettings(
        soundEnabled: Boolean,
        vibrationEnabled: Boolean,
        matchTargetScore: Int,
        teamXName: String,
        teamYName: String,
    ) {
        safeEdit { prefs ->
            prefs[Keys.SOUND_ENABLED] = soundEnabled
            prefs[Keys.VIBRATION_ENABLED] = vibrationEnabled
            prefs[Keys.MATCH_TARGET] = normalizeMatchTargetScore(matchTargetScore)
            prefs[Keys.TEAM_X_NAME] = teamXName.trim().take(14).ifEmpty { "Team X" }
            prefs[Keys.TEAM_Y_NAME] = teamYName.trim().take(14).ifEmpty { "Team Y" }
        }
    }

    suspend fun saveAnimationsEnabled(enabled: Boolean) {
        safeEdit { prefs ->
            prefs[Keys.ANIMATIONS_ENABLED] = enabled
        }
    }

    suspend fun saveBotDifficulty(difficulty: BotDifficultyPref) {
        safeEdit { prefs ->
            prefs[Keys.BOT_DIFFICULTY] = difficulty.name
        }
    }

    suspend fun saveMatchTargetScore(targetScore: Int) {
        safeEdit { prefs ->
            prefs[Keys.MATCH_TARGET] = normalizeMatchTargetScore(targetScore)
        }
    }

    suspend fun saveAudioTheme(theme: AudioTheme) {
        safeEdit { prefs ->
            prefs[Keys.AUDIO_THEME] = theme.name
        }
    }

    suspend fun saveAppLanguage(language: AppLanguage) {
        safeEdit { prefs ->
            prefs[Keys.APP_LANGUAGE] = language.name
        }
    }

    suspend fun saveMusicSettings(enabled: Boolean, volume: Float) {
        safeEdit { prefs ->
            prefs[Keys.MUSIC_ENABLED] = enabled
            prefs[Keys.MUSIC_VOLUME] = volume.coerceIn(0f, 1f)
        }
    }

    suspend fun saveMatchProgress(scoreX: Int, scoreY: Int, roundsPlayed: Int) {
        safeEdit { prefs ->
            prefs[Keys.SAVED_SCORE_X] = scoreX
            prefs[Keys.SAVED_SCORE_Y] = scoreY
            prefs[Keys.ROUNDS_PLAYED] = roundsPlayed
        }
    }

    suspend fun resetMatchProgress() {
        saveMatchProgress(0, 0, 0)
    }

    suspend fun resetLocalStats() {
        safeEdit { prefs ->
            prefs[Keys.MATCHES_PLAYED] = 0
            prefs[Keys.MATCHES_WON] = 0
            prefs[Keys.CURRENT_WIN_STREAK] = 0
            prefs[Keys.BEST_WIN_STREAK] = 0
            prefs[Keys.TOTAL_POINTS] = 0
            prefs[Keys.CAREER_ROUNDS_COMPLETED] = 0
            prefs[Keys.CAREER_TRICKS_WON] = 0
            prefs[Keys.PARTNER_MATCH_COUNTS_JSON] = "{}"
            prefs[Keys.LEADERBOARD_ENTRIES_JSON] = "[]"
            prefs[Keys.DAILY_CHALLENGE_DAY_KEY] = currentCalendarDayKey()
            prefs[Keys.DAILY_CHALLENGE_PROGRESS] = 0
            prefs[Keys.DAILY_CHALLENGE_STREAK] = 0
            prefs[Keys.DAILY_CHALLENGE_LAST_COMPLETED_DAY] = ""
            prefs[Keys.DAILY_CHALLENGE_TOTAL_COMPLETED] = 0
        }
    }

    suspend fun recordCareerRoundTricks(tricksWonByMyTeam: Int, partnerName: String? = null) {
        val clampedTricks = tricksWonByMyTeam.coerceIn(0, 13)
        val cleanPartner = partnerName?.trim()?.take(32).orEmpty()
        safeEdit { prefs ->
            val prevRounds = prefs.safe(Keys.CAREER_ROUNDS_COMPLETED) ?: 0
            val prevTricks = prefs.safe(Keys.CAREER_TRICKS_WON) ?: 0
            prefs[Keys.CAREER_ROUNDS_COMPLETED] = prevRounds + 1
            prefs[Keys.CAREER_TRICKS_WON] = prevTricks + clampedTricks
            if (cleanPartner.isNotEmpty()) {
                val counts = parsePartnerMatchCountsJson(prefs.safe(Keys.PARTNER_MATCH_COUNTS_JSON)).toMutableMap()
                if ((counts[cleanPartner] ?: 0) <= 0) {
                    counts[cleanPartner] = 1
                    prefs[Keys.PARTNER_MATCH_COUNTS_JSON] = encodePartnerMatchCountsJson(counts)
                }
            }
        }
    }

    suspend fun recordMatchResult(
        won: Boolean,
        pointsEarned: Int,
        partnerName: String? = null,
        playerName: String? = null,
        matchTargetScore: Int = 50,
        playerKey: String = "",
    ) {
        val cleanPartner = partnerName?.trim()?.take(32).orEmpty()
        // Leaderboard points are normalized to the 50-point target so a
        // long-target match cannot inflate the board (audit P2).
        val safePoints = BluetoothProtocol.normalizedLeaderboardPoints(pointsEarned, matchTargetScore)
        safeEdit { prefs ->
            val prevPlayed = prefs.safe(Keys.MATCHES_PLAYED) ?: 0
            val prevWon = prefs.safe(Keys.MATCHES_WON) ?: 0
            val prevPts = prefs.safe(Keys.TOTAL_POINTS) ?: 0
            val prevStreak = prefs.safe(Keys.CURRENT_WIN_STREAK) ?: 0
            val prevBestStreak = prefs.safe(Keys.BEST_WIN_STREAK) ?: 0
            val newStreak = if (won) prevStreak + 1 else 0
            val newBestStreak = maxOf(prevBestStreak, newStreak)

            prefs[Keys.MATCHES_PLAYED] = prevPlayed + 1
            if (won) {
                prefs[Keys.MATCHES_WON] = prevWon + 1
            }
            prefs[Keys.CURRENT_WIN_STREAK] = newStreak
            prefs[Keys.BEST_WIN_STREAK] = newBestStreak
            prefs[Keys.TOTAL_POINTS] = prevPts + safePoints

            if (cleanPartner.isNotEmpty()) {
                val counts = parsePartnerMatchCountsJson(prefs.safe(Keys.PARTNER_MATCH_COUNTS_JSON)).toMutableMap()
                counts[cleanPartner] = (counts[cleanPartner] ?: 0) + 1
                prefs[Keys.PARTNER_MATCH_COUNTS_JSON] = encodePartnerMatchCountsJson(counts)
            }

            // Update Top 10 Local Leaderboard entry for this player
            val resolvedName = playerName?.trim()?.take(24)?.ifBlank { null }
                ?: prefs.safe(Keys.PLAYER_NAME)?.trim()?.take(24)?.ifBlank { null }
                ?: "Player"
            val entries = parseLeaderboardJson(prefs.safe(Keys.LEADERBOARD_ENTRIES_JSON)).toMutableList()
            // Stable key first (rename-proof); legacy name-keyed entries
            // (playerKey blank) match by name once and migrate below.
            val stableKey = playerKey.trim().ifBlank { prefs.safe(Keys.PLAYER_ID)?.trim().orEmpty() }
            val idx = entries.indexOfFirst {
                (stableKey.isNotBlank() && it.playerKey == stableKey) ||
                    (it.playerKey.isBlank() && it.playerName.equals(resolvedName, ignoreCase = true))
            }
            val nowMs = System.currentTimeMillis()
            if (idx >= 0) {
                val old = entries[idx]
                val entryStreak = if (won) old.currentWinStreak + 1 else 0
                entries[idx] = old.copy(
                    playerKey = stableKey.ifBlank { old.playerKey },
                    playerName = resolvedName,
                    wins = old.wins + if (won) 1 else 0,
                    losses = old.losses + if (won) 0 else 1,
                    currentWinStreak = entryStreak,
                    bestWinStreak = maxOf(old.bestWinStreak, entryStreak),
                    totalPoints = old.totalPoints + safePoints,
                    lastPlayedEpochMs = nowMs,
                )
            } else {
                entries.add(
                    LeaderboardEntry(
                        playerKey = stableKey,
                        playerName = resolvedName,
                        wins = if (won) 1 else 0,
                        losses = if (won) 0 else 1,
                        currentWinStreak = if (won) 1 else 0,
                        bestWinStreak = if (won) 1 else 0,
                        totalPoints = safePoints,
                        lastPlayedEpochMs = nowMs,
                    )
                )
            }
            val topTen = entries
                .sortedWith(
                    compareByDescending<LeaderboardEntry> { it.wins }
                        .thenByDescending { it.winRate }
                        .thenByDescending { it.bestWinStreak }
                        .thenByDescending { it.totalPoints }
                )
                .take(10)
            prefs[Keys.LEADERBOARD_ENTRIES_JSON] = encodeLeaderboardJson(topTen)
        }
    }

    suspend fun recordDailyChallengeProgress(type: DailyChallengeType, delta: Int = 1) {
        if (delta <= 0) return
        val todayKey = currentCalendarDayKey()
        val todayChallenge = DailyChallengeType.forDayKey(todayKey)
        if (todayChallenge != type) return
        val yesterdayKey = previousCalendarDayKey()
        safeEdit { prefs ->
            val storedDay = prefs.safe(Keys.DAILY_CHALLENGE_DAY_KEY).orEmpty()
            val prevProgress = if (storedDay == todayKey) (prefs.safe(Keys.DAILY_CHALLENGE_PROGRESS) ?: 0) else 0
            val wasAlreadyCompleted = prevProgress >= todayChallenge.targetCount
            val nextProgress = (prevProgress + delta).coerceAtMost(todayChallenge.targetCount)
            prefs[Keys.DAILY_CHALLENGE_DAY_KEY] = todayKey
            prefs[Keys.DAILY_CHALLENGE_PROGRESS] = nextProgress

            if (!wasAlreadyCompleted && nextProgress >= todayChallenge.targetCount) {
                val lastCompletedDay = prefs.safe(Keys.DAILY_CHALLENGE_LAST_COMPLETED_DAY).orEmpty()
                val prevStreak = prefs.safe(Keys.DAILY_CHALLENGE_STREAK) ?: 0
                val nextStreak = when (lastCompletedDay) {
                    todayKey -> prevStreak.coerceAtLeast(1)
                    yesterdayKey -> prevStreak + 1
                    else -> 1
                }
                prefs[Keys.DAILY_CHALLENGE_STREAK] = nextStreak
                prefs[Keys.DAILY_CHALLENGE_LAST_COMPLETED_DAY] = todayKey
                prefs[Keys.DAILY_CHALLENGE_TOTAL_COMPLETED] = (prefs.safe(Keys.DAILY_CHALLENGE_TOTAL_COMPLETED) ?: 0) + 1

                // Completion reward (v46), once per day: +1 hour on
                // every premium table theme (same timed-unlock economy
                // as rewarded ads). Guarded by the claimed-day key in
                // the same edit, so it can never double-grant.
                if (prefs.safe(Keys.DAILY_REWARD_CLAIMED_DAY).orEmpty() != todayKey) {
                    prefs[Keys.DAILY_REWARD_CLAIMED_DAY] = todayKey
                    val nowMs = System.currentTimeMillis()
                    val existing = parseTimedThemeUnlocksJson(
                        prefs.safe(Keys.TIMED_THEME_UNLOCKS_JSON),
                    )
                    val extended = existing.toMutableMap()
                    TableTheme.entries.filter { it.isPremium }.forEach { theme ->
                        val from = maxOf(nowMs, existing[theme] ?: 0L)
                        extended[theme] = from + DAILY_REWARD_THEME_MS
                    }
                    prefs[Keys.TIMED_THEME_UNLOCKS_JSON] = JSONObject().apply {
                        extended.forEach { (t, exp) -> put(t.name, exp) }
                    }.toString()
                }
            }
        }
    }


    suspend fun saveSelectedTableTheme(theme: TableTheme) {
        safeEdit { prefs ->
            prefs[Keys.SELECTED_TABLE_THEME] = theme.name
            // An explicit pick ends the v21 default migration for good.
            prefs[Keys.V21_THEME_MIGRATED] = true
        }
    }

    /**
     * One-time v21 migration: only installs with NO stored theme (true
     * default) move to LIQUID_GLASS. A stored EMERALD is an explicit
     * Classic Emerald pick and is kept. Writes the flag either way.
     */
    /**
     * Clamp-and-persist timed-unlock state once at startup. The read-side
     * clamps ([clampUnlockExpiry], [adViewsInWindow]) are stateless: a
     * far-future expiry/view (clock wound forward, then back) would be
     * re-clamped against every later "now" and never age out. Writing the
     * clamped values back makes the bound real — the unlock then expires
     * and the ad cap frees up on schedule.
     */
    suspend fun clampPersistTimedUnlocks(nowEpochMs: Long = System.currentTimeMillis()) {
        safeEdit { prefs ->
            val themes = parseTimedThemeUnlocksJson(prefs.safe(Keys.TIMED_THEME_UNLOCKS_JSON))
            val clampedThemes = themes.mapValues { clampUnlockExpiry(it.value, nowEpochMs) }
            if (clampedThemes != themes) {
                prefs[Keys.TIMED_THEME_UNLOCKS_JSON] = JSONObject().apply {
                    clampedThemes.forEach { (t, exp) -> put(t.name, exp) }
                }.toString()
            }
            val songs = parseTimedSongUnlocksJson(prefs.safe(Keys.TIMED_SONG_UNLOCKS_JSON))
            val clampedSongs = songs.mapValues { clampUnlockExpiry(it.value, nowEpochMs) }
            if (clampedSongs != songs) {
                prefs[Keys.TIMED_SONG_UNLOCKS_JSON] = JSONObject().apply {
                    clampedSongs.forEach { (s, exp) -> put(s.name, exp) }
                }.toString()
            }
            val themeViews = parseAdViewsJson<TableTheme>(prefs.safe(Keys.THEME_AD_VIEWS_JSON))
            val clampedThemeViews = themeViews.mapValues { adViewsInWindow(it.value, nowEpochMs) }
            if (clampedThemeViews != themeViews) {
                prefs[Keys.THEME_AD_VIEWS_JSON] = encodeAdViewsJson(clampedThemeViews)
            }
            val songViews = parseAdViewsJson<BackgroundSong>(prefs.safe(Keys.SONG_AD_VIEWS_JSON))
            val clampedSongViews = songViews.mapValues { adViewsInWindow(it.value, nowEpochMs) }
            if (clampedSongViews != songViews) {
                prefs[Keys.SONG_AD_VIEWS_JSON] = encodeAdViewsJson(clampedSongViews)
            }
        }
    }

    suspend fun migrateDefaultThemeOnce() {
        safeEdit { prefs ->
            if (prefs.safe(Keys.V21_THEME_MIGRATED) != true) {
                if (prefs.safe(Keys.SELECTED_TABLE_THEME) == null) {
                    prefs[Keys.SELECTED_TABLE_THEME] = TableTheme.LIQUID_GLASS.name
                }
                prefs[Keys.V21_THEME_MIGRATED] = true
            }
        }
    }

    /**
     * Unlocks a premium Table Theme for 1 hour (Rewarded Ad reward) and records the ad view.
     * Every premium theme uses this same timed flow — nothing is permanent.
     */
    suspend fun unlockTableThemeForOneHour(
        theme: TableTheme,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Long {
        val now = nowEpochMs
        var expiresAt = 0L
        safeEdit { prefs ->
            val currentMap = parseTimedThemeUnlocksJson(prefs.safe(Keys.TIMED_THEME_UNLOCKS_JSON)).toMutableMap()
            // Extension-aware: re-unlocking a live theme adds an hour.
            expiresAt = extendedUnlockExpiry(currentMap[theme] ?: 0L, now)
            currentMap[theme] = expiresAt
            val obj = JSONObject()
            currentMap.forEach { (t, exp) -> obj.put(t.name, exp) }
            prefs[Keys.TIMED_THEME_UNLOCKS_JSON] = obj.toString()
            prefs[Keys.SELECTED_TABLE_THEME] = theme.name
            prefs[Keys.V21_THEME_MIGRATED] = true
            val views = parseAdViewsJson<TableTheme>(prefs.safe(Keys.THEME_AD_VIEWS_JSON)).toMutableMap()
            views[theme] = recordTimedUnlockAdView(views[theme], now)
            prefs[Keys.THEME_AD_VIEWS_JSON] = encodeAdViewsJson(views)
        }
        return expiresAt
    }

    suspend fun saveSelectedBackgroundSong(song: BackgroundSong) {
        safeEdit { prefs ->
            prefs[Keys.SELECTED_BACKGROUND_SONG] = song.name
        }
    }

    /**
     * Unlocks a premium background song for 1 hour (Rewarded Ad reward), records the ad view,
     * and selects it. Classic Lounge + Zen Garden are always free and never need this.
     */
    suspend fun unlockBackgroundSongForOneHour(
        song: BackgroundSong,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Long {
        val now = nowEpochMs
        var expiresAt = 0L
        safeEdit { prefs ->
            val currentMap = parseTimedSongUnlocksJson(prefs.safe(Keys.TIMED_SONG_UNLOCKS_JSON)).toMutableMap()
            expiresAt = extendedUnlockExpiry(currentMap[song] ?: 0L, now)
            currentMap[song] = expiresAt
            val obj = JSONObject()
            currentMap.forEach { (s, exp) -> obj.put(s.name, exp) }
            prefs[Keys.TIMED_SONG_UNLOCKS_JSON] = obj.toString()
            prefs[Keys.SELECTED_BACKGROUND_SONG] = song.name
            val views = parseAdViewsJson<BackgroundSong>(prefs.safe(Keys.SONG_AD_VIEWS_JSON)).toMutableMap()
            views[song] = recordTimedUnlockAdView(views[song], now)
            prefs[Keys.SONG_AD_VIEWS_JSON] = encodeAdViewsJson(views)
        }
        return expiresAt
    }

    /**
     * Called on every prefs emission: refreshes the SharedPreferences
     * mirror, or — when the store reads as wiped while a meaningful
     * mirror exists — restores the mirror into DataStore and emits the
     * restored values so identity/stats/unlocks survive corruption.
     */
    private fun healWipedPrefs(prefs: DakUserPrefs): DakUserPrefs {
        val wiped = prefs.playerId.isBlank() && prefs.playerName.isBlank() &&
            prefs.matchesPlayed == 0 && prefs.careerRoundsCompleted == 0 &&
            !prefs.hasSavedOfflineMatch
        if (wiped) {
            val backup = readBackupPrefs()
            if (backup != null &&
                (backup.playerId.isNotBlank() || backup.playerName.isNotBlank() ||
                    backup.matchesPlayed > 0 || backup.careerRoundsCompleted > 0)
            ) {
                if (!backupRestoreAttempted) {
                    backupRestoreAttempted = true
                    Log.w("DakPrefs", "DataStore read as wiped; restoring mirrored prefs")
                    backupScope.launch { restoreBackupIntoDataStore(backup) }
                }
                return backup.copy(hasSavedOfflineMatch = prefs.hasSavedOfflineMatch)
            }
            return prefs
        }
        writeBackupPrefs(prefs)
        return prefs
    }

    private fun writeBackupPrefs(prefs: DakUserPrefs) {
        runCatching {
            val obj = JSONObject().apply {
                put("playerId", prefs.playerId)
                put("playerName", prefs.playerName)
                put("avatarIndex", prefs.avatarIndex)
                put("matchesPlayed", prefs.matchesPlayed)
                put("matchesWon", prefs.matchesWon)
                put("currentWinStreak", prefs.currentWinStreak)
                put("bestWinStreak", prefs.bestWinStreak)
                put("totalPoints", prefs.totalPoints)
                put("careerRoundsCompleted", prefs.careerRoundsCompleted)
                put("careerTricksWon", prefs.careerTricksWon)
                put("partnerMatchCounts", encodePartnerMatchCountsJson(prefs.partnerMatchCounts))
                put("leaderboard", encodeLeaderboardJson(prefs.leaderboardEntries))
                put("selectedTableTheme", prefs.selectedTableTheme.name)
                put("themeUnlocks", JSONObject().apply {
                    prefs.unlockedThemeExpiresAtEpochMs.forEach { (t, exp) -> put(t.name, exp) }
                }.toString())
                put("selectedBackgroundSong", prefs.selectedBackgroundSong.name)
                put("songUnlocks", JSONObject().apply {
                    prefs.timedSongUnlocks.forEach { (song, exp) -> put(song.name, exp) }
                }.toString())
                put("themeAdViews", encodeAdViewsJson(prefs.themeAdViews))
                put("songAdViews", encodeAdViewsJson(prefs.songAdViews))
                put("dailyStreak", prefs.dailyChallenge.completedStreak)
                put("dailyTotalCompleted", prefs.dailyChallenge.totalCompletedDays)
                put("matchTargetScore", prefs.matchTargetScore)
                put("appLanguage", prefs.appLanguage.name)
                put("teamXName", prefs.teamXName)
                put("teamYName", prefs.teamYName)
            }
            val json = obj.toString()
            if (json != lastBackupJson) {
                lastBackupJson = json
                backupPrefs.edit().putString("backup_json", json).apply()
            }
        }
    }

    private fun readBackupPrefs(): DakUserPrefs? = runCatching {
        val raw = backupPrefs.getString("backup_json", null)?.takeIf { it.isNotBlank() }
            ?: return null
        val obj = JSONObject(raw)
        DakUserPrefs(
            playerId = obj.optString("playerId"),
            playerName = obj.optString("playerName"),
            avatarIndex = obj.optInt("avatarIndex", 0).coerceIn(0, 5),
            matchesPlayed = obj.optInt("matchesPlayed", 0),
            matchesWon = obj.optInt("matchesWon", 0),
            currentWinStreak = obj.optInt("currentWinStreak", 0),
            bestWinStreak = obj.optInt("bestWinStreak", 0),
            totalPoints = obj.optInt("totalPoints", 0),
            careerRoundsCompleted = obj.optInt("careerRoundsCompleted", 0),
            careerTricksWon = obj.optInt("careerTricksWon", 0),
            partnerMatchCounts = parsePartnerMatchCountsJson(obj.optString("partnerMatchCounts")),
            leaderboardEntries = parseLeaderboardJson(obj.optString("leaderboard")),
            selectedTableTheme = runCatching {
                TableTheme.valueOf(obj.optString("selectedTableTheme"))
            }.getOrDefault(TableTheme.LIQUID_GLASS),
            unlockedThemeExpiresAtEpochMs = parseTimedThemeUnlocksJson(obj.optString("themeUnlocks")),
            selectedBackgroundSong = runCatching {
                BackgroundSong.valueOf(obj.optString("selectedBackgroundSong"))
            }.getOrDefault(BackgroundSong.CLASSIC_LOUNGE),
            timedSongUnlocks = parseTimedSongUnlocksJson(obj.optString("songUnlocks")),
            themeAdViews = parseAdViewsJson<TableTheme>(obj.optString("themeAdViews")),
            songAdViews = parseAdViewsJson<BackgroundSong>(obj.optString("songAdViews")),
            dailyChallenge = DailyChallengeState(
                dayKey = currentCalendarDayKey(),
                challenge = DailyChallengeType.forDayKey(currentCalendarDayKey()),
                progress = 0,
                completedStreak = obj.optInt("dailyStreak", 0),
                totalCompletedDays = obj.optInt("dailyTotalCompleted", 0),
            ),
            matchTargetScore = normalizeMatchTargetScore(obj.optInt("matchTargetScore", 50)),
            appLanguage = runCatching {
                AppLanguage.valueOf(obj.optString("appLanguage"))
            }.getOrDefault(AppLanguage.ENGLISH),
            teamXName = obj.optString("teamXName").ifBlank { "Team X" },
            teamYName = obj.optString("teamYName").ifBlank { "Team Y" },
        )
    }.getOrNull()

    private suspend fun restoreBackupIntoDataStore(backup: DakUserPrefs) {
        safeEdit { prefs ->
            if (backup.playerId.isNotBlank()) prefs[Keys.PLAYER_ID] = backup.playerId
            if (backup.playerName.isNotBlank()) prefs[Keys.PLAYER_NAME] = backup.playerName
            prefs[Keys.AVATAR_INDEX] = backup.avatarIndex
            prefs[Keys.MATCHES_PLAYED] = backup.matchesPlayed
            prefs[Keys.MATCHES_WON] = backup.matchesWon
            prefs[Keys.CURRENT_WIN_STREAK] = backup.currentWinStreak
            prefs[Keys.BEST_WIN_STREAK] = backup.bestWinStreak
            prefs[Keys.TOTAL_POINTS] = backup.totalPoints
            prefs[Keys.CAREER_ROUNDS_COMPLETED] = backup.careerRoundsCompleted
            prefs[Keys.CAREER_TRICKS_WON] = backup.careerTricksWon
            prefs[Keys.PARTNER_MATCH_COUNTS_JSON] =
                encodePartnerMatchCountsJson(backup.partnerMatchCounts)
            prefs[Keys.LEADERBOARD_ENTRIES_JSON] =
                encodeLeaderboardJson(backup.leaderboardEntries)
            prefs[Keys.SELECTED_TABLE_THEME] = backup.selectedTableTheme.name
            prefs[Keys.V21_THEME_MIGRATED] = true
            prefs[Keys.TIMED_THEME_UNLOCKS_JSON] = JSONObject().apply {
                backup.unlockedThemeExpiresAtEpochMs.forEach { (t, exp) -> put(t.name, exp) }
            }.toString()
            prefs[Keys.SELECTED_BACKGROUND_SONG] = backup.selectedBackgroundSong.name
            prefs[Keys.TIMED_SONG_UNLOCKS_JSON] = JSONObject().apply {
                backup.timedSongUnlocks.forEach { (song, exp) -> put(song.name, exp) }
            }.toString()
            prefs[Keys.THEME_AD_VIEWS_JSON] = encodeAdViewsJson(backup.themeAdViews)
            prefs[Keys.SONG_AD_VIEWS_JSON] = encodeAdViewsJson(backup.songAdViews)
            prefs[Keys.DAILY_CHALLENGE_STREAK] = backup.dailyChallenge.completedStreak
            prefs[Keys.DAILY_CHALLENGE_TOTAL_COMPLETED] =
                backup.dailyChallenge.totalCompletedDays
            prefs[Keys.MATCH_TARGET] = normalizeMatchTargetScore(backup.matchTargetScore)
            prefs[Keys.APP_LANGUAGE] = backup.appLanguage.name
            prefs[Keys.TEAM_X_NAME] = backup.teamXName
            prefs[Keys.TEAM_Y_NAME] = backup.teamYName
        }
    }

    private fun parseTimedThemeUnlocksJson(raw: String?): Map<TableTheme, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = mutableMapOf<TableTheme, Long>()
            for (theme in TableTheme.entries) {
                val exp = obj.optLong(theme.name, 0L)
                if (exp > 0L) {
                    result[theme] = exp
                }
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun parseTimedSongUnlocksJson(raw: String?): Map<BackgroundSong, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = mutableMapOf<BackgroundSong, Long>()
            for (song in BackgroundSong.entries) {
                val exp = obj.optLong(song.name, 0L)
                if (exp > 0L) {
                    result[song] = exp
                }
            }
            result
        }.getOrDefault(emptyMap())
    }

    /** Parses per-item Rewarded Ad view timestamps: { "THEME_NAME": [epochMs, ...], ... }. */
    private inline fun <reified E : Enum<E>> parseAdViewsJson(raw: String?): Map<E, List<Long>> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = mutableMapOf<E, List<Long>>()
            for (entry in enumValues<E>()) {
                val arr = obj.optJSONArray(entry.name) ?: continue
                val list = mutableListOf<Long>()
                for (i in 0 until arr.length()) {
                    val ts = arr.optLong(i, 0L)
                    if (ts > 0L) list.add(ts)
                }
                if (list.isNotEmpty()) result[entry] = list.sorted()
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun encodeAdViewsJson(map: Map<out Enum<*>, List<Long>>): String {
        val obj = JSONObject()
        map.forEach { (key, list) ->
            val arr = JSONArray()
            list.sorted().forEach { arr.put(it) }
            obj.put(key.name, arr)
        }
        return obj.toString()
    }

    private fun parsePartnerMatchCountsJson(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = mutableMapOf<String, Int>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next().trim()
                val count = obj.optInt(k, 0)
                if (k.isNotEmpty() && count > 0) {
                    result[k] = count
                }
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun encodePartnerMatchCountsJson(map: Map<String, Int>): String {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            if (k.isNotBlank() && v > 0) {
                obj.put(k, v)
            }
        }
        return obj.toString()
    }

    private fun currentCalendarDayKey(): String {
        val cal = Calendar.getInstance()
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
    }

    private fun previousCalendarDayKey(): String {
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
    }

    private fun parseLeaderboardJson(raw: String?): List<LeaderboardEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<LeaderboardEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("playerName", "").trim()
                if (name.isEmpty()) continue
                list.add(
                    LeaderboardEntry(
                        playerKey = obj.optString("playerKey", "").trim(),
                        playerName = name,
                        wins = obj.optInt("wins", 0).coerceAtLeast(0),
                        losses = obj.optInt("losses", 0).coerceAtLeast(0),
                        currentWinStreak = obj.optInt("currentWinStreak", 0).coerceAtLeast(0),
                        bestWinStreak = obj.optInt("bestWinStreak", 0).coerceAtLeast(0),
                        totalPoints = obj.optInt("totalPoints", 0).coerceAtLeast(0),
                        lastPlayedEpochMs = obj.optLong("lastPlayedEpochMs", 0L),
                    )
                )
            }
            list.sortedWith(
                compareByDescending<LeaderboardEntry> { it.wins }
                    .thenByDescending { it.winRate }
                    .thenByDescending { it.bestWinStreak }
                    .thenByDescending { it.totalPoints }
            ).take(10)
        }.getOrDefault(emptyList())
    }

    private fun encodeLeaderboardJson(entries: List<LeaderboardEntry>): String {
        val arr = JSONArray()
        entries.take(10).forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("playerKey", e.playerKey)
                    put("playerName", e.playerName)
                    put("wins", e.wins)
                    put("losses", e.losses)
                    put("currentWinStreak", e.currentWinStreak)
                    put("bestWinStreak", e.bestWinStreak)
                    put("totalPoints", e.totalPoints)
                    put("lastPlayedEpochMs", e.lastPlayedEpochMs)
                }
            )
        }
        return arr.toString()
    }
}
