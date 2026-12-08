package com.barshon.dak.data

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.barshon.dak.engine.AiLearningProfile
import com.barshon.dak.engine.AudioTheme
import com.barshon.dak.engine.SavedOnlineSession
import com.barshon.dak.engine.SeatId
import com.barshon.dak.engine.TableTheme
import com.barshon.dak.engine.TeamId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.util.UUID

private val Context.dakDataStore: DataStore<Preferences> by preferencesDataStore(name = "dak_prefs")

data class DakUserPrefs(
    val playerId: String = "",
    val playerName: String = "",
    val avatarIndex: Int = 0,
    val savedScoreX: Int = 0,
    val savedScoreY: Int = 0,
    val roundsPlayed: Int = 0,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val audioTheme: AudioTheme = AudioTheme.CLASSIC_CASINO,
    val matchTargetScore: Int = 50,
    val teamXName: String = "Team X",
    val teamYName: String = "Team Y",
    val lastOnlineRoomCode: String = "",
    val activeOnlineSession: SavedOnlineSession? = null,
    val hasSavedOfflineMatch: Boolean = false,
    val matchesPlayed: Int = 0,
    val matchesWon: Int = 0,
    val totalPoints: Int = 0,
    val careerRoundsCompleted: Int = 0,
    val careerTricksWon: Int = 0,
    val partnerMatchCounts: Map<String, Int> = emptyMap(),
    val selectedTableTheme: TableTheme = TableTheme.EMERALD,
    val unlockedThemeExpiresAtEpochMs: Map<TableTheme, Long> = emptyMap(),
    val aiLearningProfile: AiLearningProfile = AiLearningProfile(),
) {
    val winRate: Int
        get() = if (matchesPlayed <= 0) 0 else kotlin.math.round((matchesWon * 100f) / matchesPlayed).toInt().coerceIn(0, 100)
}

class DakPreferencesRepository(private val context: Context) {

    private val syncSessionPrefs: SharedPreferences by lazy {
        context.getSharedPreferences("dak_online_session_prefs", Context.MODE_PRIVATE)
    }

    private object SyncKeys {
        const val ACTIVE_ROOM_CODE = "activeRoomCode"
        const val MY_PLAYER_ID = "myPlayerId"
        const val MY_SEAT = "mySeat"
        const val MY_TEAM_ID = "myTeamId"
        const val IS_HOST = "isHost"
        const val HOST_DECK_JSON = "hostDeckJson"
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
        val TOTAL_POINTS = intPreferencesKey("total_points")
        val CAREER_ROUNDS_COMPLETED = intPreferencesKey("career_rounds_completed")
        val CAREER_TRICKS_WON = intPreferencesKey("career_tricks_won")
        val PARTNER_MATCH_COUNTS_JSON = stringPreferencesKey("partner_match_counts_json")
        val SELECTED_TABLE_THEME = stringPreferencesKey("selected_table_theme")
        val UNLOCKED_THEMES_JSON = stringPreferencesKey("unlocked_themes_json")
        val AI_LEARNING_PROFILE_JSON = stringPreferencesKey("ai_learning_profile_json")
    }

    val prefsFlow: Flow<DakUserPrefs> = context.dakDataStore.data.map { p ->
        val rawName = p[Keys.PLAYER_NAME]?.trim().orEmpty()
        val sanitized = if (rawName == "You") "" else rawName.take(32)
        val syncSession = getActiveOnlineSessionSync()
        val activeCode = p[Keys.ACTIVE_ROOM_CODE].orEmpty().trim()
        val activePlayerId = p[Keys.ACTIVE_PLAYER_ID].orEmpty().trim()
        val activeSeat = p[Keys.ACTIVE_SEAT]?.let { runCatching { SeatId.valueOf(it) }.getOrNull() } ?: SeatId.SOUTH
        val activeIsHost = p[Keys.ACTIVE_IS_HOST] ?: false
        val session = syncSession ?: if (activeCode.length == 4 && activePlayerId.isNotBlank()) {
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
        val savedOffline = p[Keys.SAVED_OFFLINE_MATCH_JSON].orEmpty()

        val savedTheme = p[Keys.SELECTED_TABLE_THEME]
            ?.let { runCatching { TableTheme.valueOf(it) }.getOrNull() }
            ?: TableTheme.EMERALD
        val savedAudioTheme = p[Keys.AUDIO_THEME]
            ?.let { runCatching { AudioTheme.valueOf(it) }.getOrNull() }
            ?: AudioTheme.CLASSIC_CASINO
        val unlockedThemes = parseUnlockedThemesJson(p[Keys.UNLOCKED_THEMES_JSON])
        val partnerCounts = parsePartnerMatchCountsJson(p[Keys.PARTNER_MATCH_COUNTS_JSON])

        DakUserPrefs(
            playerId = p[Keys.PLAYER_ID].orEmpty(),
            playerName = sanitized,
            avatarIndex = (p[Keys.AVATAR_INDEX] ?: 0).coerceIn(0, 5),
            savedScoreX = p[Keys.SAVED_SCORE_X] ?: 0,
            savedScoreY = p[Keys.SAVED_SCORE_Y] ?: 0,
            roundsPlayed = p[Keys.ROUNDS_PLAYED] ?: 0,
            soundEnabled = p[Keys.SOUND_ENABLED] ?: true,
            vibrationEnabled = p[Keys.VIBRATION_ENABLED] ?: true,
            audioTheme = savedAudioTheme,
            matchTargetScore = p[Keys.MATCH_TARGET] ?: 50,
            teamXName = p[Keys.TEAM_X_NAME]?.takeIf { it.isNotBlank() } ?: "Team X",
            teamYName = p[Keys.TEAM_Y_NAME]?.takeIf { it.isNotBlank() } ?: "Team Y",
            lastOnlineRoomCode = p[Keys.LAST_ONLINE_ROOM_CODE].orEmpty(),
            activeOnlineSession = session,
            hasSavedOfflineMatch = savedOffline.isNotBlank(),
            matchesPlayed = p[Keys.MATCHES_PLAYED] ?: 0,
            matchesWon = p[Keys.MATCHES_WON] ?: 0,
            totalPoints = p[Keys.TOTAL_POINTS] ?: 0,
            careerRoundsCompleted = p[Keys.CAREER_ROUNDS_COMPLETED] ?: 0,
            careerTricksWon = p[Keys.CAREER_TRICKS_WON] ?: 0,
            partnerMatchCounts = partnerCounts,
            selectedTableTheme = savedTheme,
            unlockedThemeExpiresAtEpochMs = unlockedThemes,
            aiLearningProfile = AiLearningProfile.fromJson(p[Keys.AI_LEARNING_PROFILE_JSON]),
        )
    }

    fun saveActiveOnlineSessionSync(
        roomCode: String,
        playerId: String,
        seat: SeatId,
        teamId: TeamId,
        isHost: Boolean,
    ) {
        val cleanCode = roomCode.trim()
        val cleanId = playerId.trim()
        if (cleanCode.length != 4 || cleanId.isBlank()) return
        syncSessionPrefs.edit()
            .putString(SyncKeys.ACTIVE_ROOM_CODE, cleanCode)
            .putString(SyncKeys.MY_PLAYER_ID, cleanId)
            .putString(SyncKeys.MY_SEAT, seat.name)
            .putString(SyncKeys.MY_TEAM_ID, teamId.name)
            .putBoolean(SyncKeys.IS_HOST, isHost)
            .commit()
    }

    fun getActiveOnlineSessionSync(): SavedOnlineSession? {
        val code = syncSessionPrefs.getString(SyncKeys.ACTIVE_ROOM_CODE, "")?.trim().orEmpty()
        val playerId = syncSessionPrefs.getString(SyncKeys.MY_PLAYER_ID, "")?.trim().orEmpty()
        if (code.length != 4 || playerId.isBlank()) return null
        val seat = syncSessionPrefs.getString(SyncKeys.MY_SEAT, SeatId.SOUTH.name)
            ?.let { runCatching { SeatId.valueOf(it) }.getOrNull() }
            ?: SeatId.SOUTH
        val teamId = syncSessionPrefs.getString(SyncKeys.MY_TEAM_ID, seat.team.name)
            ?.let { runCatching { TeamId.valueOf(it) }.getOrNull() }
            ?: seat.team
        val isHost = syncSessionPrefs.getBoolean(SyncKeys.IS_HOST, false)
        return SavedOnlineSession(
            roomCode = code,
            playerId = playerId,
            seat = seat,
            teamId = teamId,
            isHost = isHost,
        )
    }

    fun clearActiveOnlineSessionSync() {
        syncSessionPrefs.edit().clear().commit()
    }

    fun saveHostDeckBackupSync(deckJson: String) {
        syncSessionPrefs.edit()
            .putString(SyncKeys.HOST_DECK_JSON, deckJson)
            .commit()
    }

    fun loadHostDeckBackupSync(): String? {
        return syncSessionPrefs.getString(SyncKeys.HOST_DECK_JSON, null)?.takeIf { it.isNotBlank() }
    }

    suspend fun getOrCreatePlayerId(): String {
        val current = context.dakDataStore.data.first()[Keys.PLAYER_ID]
        if (!current.isNullOrBlank()) return current
        val generated = "dak_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        context.dakDataStore.edit { prefs ->
            prefs[Keys.PLAYER_ID] = generated
        }
        return generated
    }

    suspend fun saveLastOnlineRoomCode(code: String) {
        context.dakDataStore.edit { prefs ->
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
        context.dakDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_ROOM_CODE] = roomCode.trim()
            prefs[Keys.ACTIVE_PLAYER_ID] = playerId.trim()
            prefs[Keys.ACTIVE_SEAT] = seat.name
            prefs[Keys.ACTIVE_IS_HOST] = isHost
            prefs[Keys.LAST_ONLINE_ROOM_CODE] = roomCode.trim()
        }
    }

    suspend fun clearActiveOnlineSession() {
        clearActiveOnlineSessionSync()
        context.dakDataStore.edit { prefs ->
            prefs.remove(Keys.ACTIVE_ROOM_CODE)
            prefs.remove(Keys.ACTIVE_PLAYER_ID)
            prefs.remove(Keys.ACTIVE_SEAT)
            prefs.remove(Keys.ACTIVE_IS_HOST)
        }
    }

    suspend fun saveOfflineMatchJson(json: String) {
        context.dakDataStore.edit { prefs ->
            prefs[Keys.SAVED_OFFLINE_MATCH_JSON] = json
        }
    }

    suspend fun loadOfflineMatchJson(): String? {
        return context.dakDataStore.data.first()[Keys.SAVED_OFFLINE_MATCH_JSON]?.takeIf { it.isNotBlank() }
    }

    suspend fun clearOfflineMatch() {
        context.dakDataStore.edit { prefs ->
            prefs.remove(Keys.SAVED_OFFLINE_MATCH_JSON)
        }
    }

    suspend fun saveProfile(name: String, avatarIndex: Int) {
        val clean = name.trim().take(32)
        if (clean.isEmpty()) return
        context.dakDataStore.edit { prefs ->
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
        context.dakDataStore.edit { prefs ->
            prefs[Keys.SOUND_ENABLED] = soundEnabled
            prefs[Keys.VIBRATION_ENABLED] = vibrationEnabled
            prefs[Keys.MATCH_TARGET] = matchTargetScore
            prefs[Keys.TEAM_X_NAME] = teamXName.trim().take(14).ifEmpty { "Team X" }
            prefs[Keys.TEAM_Y_NAME] = teamYName.trim().take(14).ifEmpty { "Team Y" }
        }
    }

    suspend fun saveAudioTheme(theme: AudioTheme) {
        context.dakDataStore.edit { prefs ->
            prefs[Keys.AUDIO_THEME] = theme.name
        }
    }

    suspend fun saveMatchProgress(scoreX: Int, scoreY: Int, roundsPlayed: Int) {
        context.dakDataStore.edit { prefs ->
            prefs[Keys.SAVED_SCORE_X] = scoreX
            prefs[Keys.SAVED_SCORE_Y] = scoreY
            prefs[Keys.ROUNDS_PLAYED] = roundsPlayed
        }
    }

    suspend fun resetMatchProgress() {
        saveMatchProgress(0, 0, 0)
    }

    suspend fun recordCareerRoundTricks(tricksWonByMyTeam: Int, partnerName: String? = null) {
        val clampedTricks = tricksWonByMyTeam.coerceIn(0, 13)
        val cleanPartner = partnerName?.trim()?.take(32).orEmpty()
        context.dakDataStore.edit { prefs ->
            val prevRounds = prefs[Keys.CAREER_ROUNDS_COMPLETED] ?: 0
            val prevTricks = prefs[Keys.CAREER_TRICKS_WON] ?: 0
            prefs[Keys.CAREER_ROUNDS_COMPLETED] = prevRounds + 1
            prefs[Keys.CAREER_TRICKS_WON] = prevTricks + clampedTricks
            if (cleanPartner.isNotEmpty()) {
                val counts = parsePartnerMatchCountsJson(prefs[Keys.PARTNER_MATCH_COUNTS_JSON]).toMutableMap()
                if ((counts[cleanPartner] ?: 0) <= 0) {
                    counts[cleanPartner] = 1
                    prefs[Keys.PARTNER_MATCH_COUNTS_JSON] = encodePartnerMatchCountsJson(counts)
                }
            }
        }
    }

    suspend fun recordMatchResult(won: Boolean, pointsEarned: Int, partnerName: String? = null) {
        val cleanPartner = partnerName?.trim()?.take(32).orEmpty()
        context.dakDataStore.edit { prefs ->
            val prevPlayed = prefs[Keys.MATCHES_PLAYED] ?: 0
            val prevWon = prefs[Keys.MATCHES_WON] ?: 0
            val prevPts = prefs[Keys.TOTAL_POINTS] ?: 0
            prefs[Keys.MATCHES_PLAYED] = prevPlayed + 1
            if (won) {
                prefs[Keys.MATCHES_WON] = prevWon + 1
            }
            prefs[Keys.TOTAL_POINTS] = prevPts + pointsEarned.coerceAtLeast(0)
            if (cleanPartner.isNotEmpty()) {
                val counts = parsePartnerMatchCountsJson(prefs[Keys.PARTNER_MATCH_COUNTS_JSON]).toMutableMap()
                counts[cleanPartner] = (counts[cleanPartner] ?: 0) + 1
                prefs[Keys.PARTNER_MATCH_COUNTS_JSON] = encodePartnerMatchCountsJson(counts)
            }
        }
    }

    suspend fun saveAiLearningProfile(profile: AiLearningProfile) {
        context.dakDataStore.edit { prefs ->
            prefs[Keys.AI_LEARNING_PROFILE_JSON] = profile.toJson()
        }
    }

    suspend fun saveSelectedTableTheme(theme: TableTheme) {
        context.dakDataStore.edit { prefs ->
            prefs[Keys.SELECTED_TABLE_THEME] = theme.name
        }
    }

    suspend fun unlockTableThemeFor24Hours(theme: TableTheme): Long {
        val expiresAt = System.currentTimeMillis() + 24L * 60L * 60L * 1000L
        context.dakDataStore.edit { prefs ->
            val currentMap = parseUnlockedThemesJson(prefs[Keys.UNLOCKED_THEMES_JSON]).toMutableMap()
            currentMap[theme] = expiresAt
            val obj = JSONObject()
            currentMap.forEach { (t, exp) -> obj.put(t.name, exp) }
            prefs[Keys.UNLOCKED_THEMES_JSON] = obj.toString()
            prefs[Keys.SELECTED_TABLE_THEME] = theme.name
        }
        return expiresAt
    }

    private fun parseUnlockedThemesJson(raw: String?): Map<TableTheme, Long> {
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
}
