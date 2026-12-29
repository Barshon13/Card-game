package com.barshon.dak.engine

/** Single target-score normalization: clamp 15..500, snap to nearest 5. */
fun normalizeMatchTargetScore(score: Int): Int =
    (((score.coerceIn(15, 500) + 2) / 5) * 5).coerceIn(15, 500)

import androidx.compose.runtime.Immutable
import kotlin.math.ceil

/** A Rewarded Ad unlocks a premium theme/song for exactly 1 hour — nothing is permanent. */
const val TIMED_UNLOCK_DURATION_MS = 3600_000L
/** Rewarded-ad views are counted inside a rolling 1-hour window, per item. */
const val TIMED_UNLOCK_AD_VIEW_WINDOW_MS = 3600_000L
/** Max Rewarded Ad views per item inside the rolling 1-hour window. */
const val MAX_TIMED_UNLOCK_AD_VIEWS_PER_HOUR = 2

/**
 * Longest legitimate remaining unlock: one grant is 1 hour and one extension
 * (the 2nd ad inside the per-item hourly cap) adds 1 more, so no honest
 * expiry is ever more than 2 hours ahead of "now". Anything further out is
 * clock manipulation (or corrupt data) and is clamped to this bound, so
 * winding the clock back cannot stretch an unlock indefinitely.
 */
const val MAX_TIMED_UNLOCK_REMAINING_MS = 2 * TIMED_UNLOCK_DURATION_MS

/** [expiryEpochMs] clamped to at most [MAX_TIMED_UNLOCK_REMAINING_MS] past [nowEpochMs]. */
fun clampUnlockExpiry(expiryEpochMs: Long, nowEpochMs: Long): Long =
    minOf(expiryEpochMs, nowEpochMs + MAX_TIMED_UNLOCK_REMAINING_MS)

/** True when a timed unlock with [expiryEpochMs] is still live at [nowEpochMs] (clamped). */
fun isTimedUnlockActive(expiryEpochMs: Long, nowEpochMs: Long): Boolean =
    clampUnlockExpiry(expiryEpochMs, nowEpochMs) > nowEpochMs

/**
 * Expiry after granting/ extending an unlock at [nowEpochMs]: a fresh grant
 * runs 1 hour; extending a still-live unlock adds 1 hour to its current
 * expiry (so the 2nd ad allowed by the per-item hourly cap is never wasted),
 * capped at [MAX_TIMED_UNLOCK_REMAINING_MS] ahead of now.
 */
fun extendedUnlockExpiry(currentExpiryEpochMs: Long, nowEpochMs: Long): Long {
    val base = maxOf(clampUnlockExpiry(currentExpiryEpochMs, nowEpochMs), nowEpochMs)
    return minOf(base + TIMED_UNLOCK_DURATION_MS, nowEpochMs + MAX_TIMED_UNLOCK_REMAINING_MS)
}

/** Minutes left until [expiryEpochMs] (clamped), 0 when already expired. */
fun minutesLeft(expiryEpochMs: Long, nowEpochMs: Long = System.currentTimeMillis()): Int {
    val clamped = clampUnlockExpiry(expiryEpochMs, nowEpochMs)
    if (clamped <= nowEpochMs) return 0
    return ((clamped - nowEpochMs) / 60_000.0).let { ceil(it).toInt().coerceAtLeast(1) }
}

/**
 * Views inside the rolling 1-hour window, oldest first. Future timestamps
 * (clock was wound forward when the ad was watched, then wound back) are
 * clamped to [nowEpochMs] instead of blocking the item for as long as the
 * clock was skewed — the cap can then block for at most one window.
 */
fun adViewsInWindow(views: List<Long>, nowEpochMs: Long): List<Long> =
    views.map { minOf(it, nowEpochMs) }
        .filter { it > nowEpochMs - TIMED_UNLOCK_AD_VIEW_WINDOW_MS }
        .sorted()

/** True when another Rewarded Ad may be watched for this item right now (fewer than 2 views in the last hour). */
fun canWatchAd(views: List<Long>, nowEpochMs: Long): Boolean =
    adViewsInWindow(views, nowEpochMs).size < MAX_TIMED_UNLOCK_AD_VIEWS_PER_HOUR

/** Minutes until the oldest ad view in the window expires (0 when an ad view is still allowed). */
fun adRetryInMinutes(views: List<Long>, nowEpochMs: Long): Int {
    val inWindow = adViewsInWindow(views, nowEpochMs)
    if (inWindow.size < MAX_TIMED_UNLOCK_AD_VIEWS_PER_HOUR) return 0
    val oldest = inWindow.first()
    return ((oldest + TIMED_UNLOCK_AD_VIEW_WINDOW_MS - nowEpochMs) / 60_000.0)
        .let { ceil(it).toInt().coerceAtLeast(1) }
}

/** Appends a Rewarded Ad view timestamp, keeping only views inside the rolling 1-hour window. */
fun recordTimedUnlockAdView(existing: List<Long>?, nowEpochMs: Long): List<Long> =
    (adViewsInWindow(existing ?: emptyList(), nowEpochMs) + nowEpochMs).sorted()

/**
 * Monotonic anchor against in-process clock manipulation: remembers a
 * (wall clock, elapsed-realtime) pair and thereafter reports "now" as the
 * later of the wall clock and the monotonic estimate. Winding the wall
 * clock back mid-process therefore cannot extend a timed unlock; winding
 * it forward only shortens one. Across process death the persisted expiry
 * clamp ([clampUnlockExpiry]) is the bound.
 */
class MonotonicClockAnchor(
    private val anchorWallMs: Long,
    private val anchorElapsedMs: Long,
) {
    fun nowMs(wallMs: Long, elapsedMs: Long): Long {
        val monotonicEstimate = anchorWallMs + (elapsedMs - anchorElapsedMs).coerceAtLeast(0L)
        return maxOf(wallMs, monotonicEstimate)
    }
}

enum class Suit(
    val symbol: String,
    val displayName: String,
    val isRed: Boolean,
    val sortOrder: Int,
) {
    SPADES("♠", "Spades", false, 0),
    HEARTS("♥", "Hearts", true, 1),
    CLUBS("♣", "Clubs", false, 2),
    DIAMONDS("♦", "Diamonds", true, 3),
}

enum class TeamId {
    X, // South (You) + North (Partner)
    Y; // East (Bot 2) + West (Bot 1)

    fun opposite(): TeamId = if (this == X) Y else X
}

enum class SeatId(val team: TeamId) {
    SOUTH(TeamId.X),
    EAST(TeamId.Y),
    NORTH(TeamId.X),
    WEST(TeamId.Y);

    val seatIndex: Int
        get() = when (this) {
            SOUTH -> 0
            EAST -> 1
            NORTH -> 2
            WEST -> 3
        }

    /**
     * Exact Dak right-hand counterclockwise turn order:
     * South -> East -> North -> West -> South.
     */
    fun nextRightSeat(): SeatId = when (this) {
        SOUTH -> EAST
        EAST -> NORTH
        NORTH -> WEST
        WEST -> SOUTH
    }

    fun partnerSeat(): SeatId = when (this) {
        SOUTH -> NORTH
        NORTH -> SOUTH
        EAST -> WEST
        WEST -> EAST
    }

    companion object {
        fun fromIndex(index: Int): SeatId = when (index) {
            0 -> SOUTH
            1 -> EAST
            2 -> NORTH
            3 -> WEST
            else -> SOUTH
        }
    }
}

@Immutable
data class Card(
    val id: String,
    val suit: Suit,
    val rank: Int, // 2..14 (11=J, 12=Q, 13=K, 14=A)
) {
    val rankLabel: String
        get() = when (rank) {
            14 -> "A"
            13 -> "K"
            12 -> "Q"
            11 -> "J"
            else -> rank.toString()
        }

    val shortName: String
        get() = "$rankLabel${suit.symbol}"
}

enum class GamePhase {
    TITLE,
    DEALING_WAVE_1,
    BIDDING,
    HIDE_TRUMP,
    DEALING_WAVE_2,
    DEALING_WAVE_3,
    TRICK_PLAY,
    ROUND_SUMMARY,
    MATCH_OVER,
}

enum class MatchMode {
    OFFLINE,
    PRIVATE,
}

/**
 * Bot strength. [HARD] is the default everywhere (full card counting,
 * partner signalling, endgame solver, simulation-calibrated bidding);
 * [EASY] is deliberately weaker — looser bidding, no solver, no void /
 * signal memory, occasional suboptimal card — so new players can win.
 * Every bot API takes this as a parameter defaulting to [HARD], so
 * existing callers keep today's behaviour unchanged.
 */
enum class BotDifficulty {
    EASY,
    HARD,
}

enum class PrivateChannel {
    ONLINE_ROOM,
    BLUETOOTH_NEARBY,
}

enum class PrivateFormat {
    FOUR_FRIENDS,
    TWO_FRIENDS_TWO_BOTS,
}

enum class BidActionType {
    BID,
    PASS,
}

enum class TableTheme(
    val displayName: String,
    val isPremium: Boolean,
) {
    // v21 design set: Liquid Glass is the free default look; the other four
    // designs are premium (1-hour Rewarded Ad unlock, same as every premium).
    LIQUID_GLASS("Liquid Glass", false),
    CASINO_ROYALE("Casino Royale", true),
    MINIMAL_LIGHT("Minimal Light", true),
    NEON_NIGHT("Neon Night", true),
    HERITAGE("Heritage", true),
    EMERALD("Classic Emerald", false),
    ROYAL_BLUE("Royal Blue", true),
    CLASSIC_MAROON("Classic Maroon", true),
    GOLDEN_VIP("Golden VIP", true),
    ROYAL_CRIMSON_VELVET("Royal Crimson Velvet", true),
    MIDNIGHT_SAPPHIRE_VIP("Midnight Sapphire VIP", true),
    OBSIDIAN_GOLD("Obsidian & 24K Gold", true),
    IMPERIAL_AMETHYST("Imperial Amethyst Lounge", true),
    EMERALD_GRANDMASTER("Emerald Grandmaster", true),
}

/**
 * Procedural background music tracks (100% synthesized, zero audio assets).
 * [CLASSIC_LOUNGE] and [ZEN_GARDEN] are unlocked by default; the rest are
 * premium and unlock for 1 hour per Rewarded Ad (max 2 ads per hour per song).
 */
enum class BackgroundSong(
    val displayName: String,
    val description: String,
    val isPremium: Boolean,
) {
    CLASSIC_LOUNGE("Classic Lounge", "Warm ambient lounge chords — the classic Dak sound", false),
    ZEN_GARDEN("Zen Garden", "Slow pentatonic pads for a calm table", false),
    MIDNIGHT_JAZZ("Midnight Jazz Lounge", "Smoky jazz 7th chords with a soft walking bass", true),
    ROYAL_CASINO_VELVET("Royal Casino Velvet", "Lush velvet chords with a golden shimmer", true),
    GOLDEN_TABLA("Golden Tabla & Chill", "Warm drone with gentle tabla-style pulses", true),
    DEEP_EMERALD("Deep Emerald Ambient", "Deep low drone with slowly evolving pads", true),
    HIGH_STAKES_SYNTH("High Stakes Synth", "Driving synthwave pulse for big hands", true),
}

enum class AudioTheme(
    val displayName: String,
    val shortLabel: String,
    val description: String,
) {
    CLASSIC_CASINO("Classic Casino", "Classic", "Crisp linen card snaps & warm casino chimes"),
    ZEN_WOOD("Zen Wood", "Zen Wood", "Warm hollow wood taps & soft bamboo chimes"),
    MODERN_MINIMALIST("Modern Minimalist", "Minimal", "Clean subtle clicks & airy glass tones"),
}

enum class AppLanguage(
    val code: String,
    val displayLabel: String,
) {
    ENGLISH("en", "English"),
    BENGALI("bn", "বাংলা"),
}

enum class DailyChallengeType(
    val targetCount: Int,
    val titleEn: String,
    val titleBn: String,
    val rewardBadgeEn: String,
    val rewardBadgeBn: String,
) {
    WIN_TWO_MATCHES(
        targetCount = 2,
        titleEn = "Win 2 matches today",
        titleBn = "আজ ২টি ম্যাচ জিতুন",
        rewardBadgeEn = "Daily Victor",
        rewardBadgeBn = "দৈনিক বিজয়ী",
    ),
    WIN_BID_9_PLUS(
        targetCount = 1,
        titleEn = "Win a bid of 9+",
        titleBn = "৯+ ডাকে রাউন্ড জিতুন",
        rewardBadgeEn = "Bold Bidder",
        rewardBadgeBn = "সাহসী ডাকবাজ",
    ),
    CLEAN_TRUMP_MATCH(
        targetCount = 1,
        titleEn = "Win a match without losing a trump trick",
        titleBn = "তুরুপের হাত না হেরে ম্যাচ জিতুন",
        rewardBadgeEn = "Trump Master",
        rewardBadgeBn = "তুরুপ মাস্টার",
    ),
    WIN_EIGHT_TRICKS_ROUND(
        targetCount = 1,
        titleEn = "Win 8+ tricks in a single round",
        titleBn = "এক রাউন্ডে ৮+ হাত জিতুন",
        rewardBadgeEn = "Table King",
        rewardBadgeBn = "টেবিল সম্রাট",
    );

    companion object {
        fun forDayKey(dayKey: String): DailyChallengeType {
            val hash = dayKey.fold(0) { acc, ch -> (acc * 31 + ch.code) and 0x7FFFFFFF }
            return entries[hash % entries.size]
        }
    }
}

@Immutable
data class DailyChallengeState(
    val dayKey: String = "",
    val challenge: DailyChallengeType = DailyChallengeType.WIN_TWO_MATCHES,
    val progress: Int = 0,
    val completedStreak: Int = 0,
    val totalCompletedDays: Int = 0,
    /** Day key whose completion reward was granted (once/day, v46). */
    val rewardClaimedDayKey: String = "",
) {
    val target: Int get() = challenge.targetCount
    val clampedProgress: Int get() = progress.coerceIn(0, target)
    val isCompleted: Boolean get() = progress >= target
    val isRewardClaimed: Boolean get() = isCompleted && rewardClaimedDayKey == dayKey
}

@Immutable
data class LeaderboardEntry(
    // Stable identity key (playerId); display name may change freely.
    // Empty for legacy entries written before v28 (matched by name once,
    // then migrated to the stable key on the next recorded match).
    val playerKey: String = "",
    val playerName: String,
    val wins: Int = 0,
    val losses: Int = 0,
    val currentWinStreak: Int = 0,
    val bestWinStreak: Int = 0,
    val totalPoints: Int = 0,
    val lastPlayedEpochMs: Long = 0L,
) {
    val matchesPlayed: Int get() = (wins + losses).coerceAtLeast(0)
    val winRate: Int
        get() = if (matchesPlayed <= 0) 0 else kotlin.math.round((wins * 100f) / matchesPlayed).toInt().coerceIn(0, 100)
}

@Immutable
data class BidEntry(
    val seat: SeatId,
    val action: BidActionType,
    val amount: Int? = null,
    val isAutoSeven: Boolean = false,
)

enum class RevealStage {
    NONE,
    HIDDEN,
    FLIPPING,
    GLIDING_BACK,
    RETURNED,
}

@Immutable
data class TrumpState(
    val hiddenCard: Card? = null,
    val hiddenBy: SeatId? = null,
    val isRevealed: Boolean = false,
    val revealedBy: SeatId? = null,
    val revealedOnTrick: Int? = null,
    val currentTrickNumber: Int = 1,
    val mustPlayRevealerSeat: SeatId? = null,
    val revealStage: RevealStage = RevealStage.NONE,
    val isAnimatingReveal: Boolean = false,
    val cardInCenterSlot: Boolean = false,
    val suit: Suit? = null,
)

@Immutable
data class TrickPlay(
    val seat: SeatId,
    val card: Card,
)

@Immutable
data class LastCompletedTrick(
    val trickNumber: Int,
    val plays: List<TrickPlay>,
    val winnerSeat: SeatId,
    val winningTeam: TeamId,
)

@Immutable
data class TrickResolution(
    val winnerSeat: SeatId,
    val winningTeam: TeamId,
    val winningCardId: String,
    val sweeping: Boolean = false,
)

@Immutable
data class DealFlight(
    val id: String,
    val toSeat: SeatId,
    val spinDeg: Float,
)

@Immutable
data class RoundScoreResult(
    val callingTeam: TeamId,
    val oppositeTeam: TeamId,
    val bid: Int,
    val callingTricks: Int,
    val oppositeTricks: Int,
    val deltaX: Int,
    val deltaY: Int,
    val trumpSuit: Suit?,
)

@Immutable
data class RoundHistoryEntry(
    val roundNumber: Int,
    val bid: Int,
    val callingTeam: TeamId,
    val trumpSuit: Suit?,
    val deltaX: Int,
    val deltaY: Int,
)

@Immutable
data class ActiveTurnTimer(
    val seat: SeatId,
    val totalSeconds: Int = 20,
    val turnKey: String,
    val turnStartTimestamp: Long = 0L,
    val turnDeadlineEpochMs: Long = 0L,
)

@Immutable
data class SeatReaction(
    val id: Long,
    val text: String,
)

@Immutable
data class NearbyDiscoveredHost(
    val endpointId: String,
    val hostName: String,
)

@Immutable
data class SavedOnlineSession(
    val roomCode: String = "",
    val playerId: String = "",
    val seat: SeatId = SeatId.SOUTH,
    val teamId: TeamId = seat.team,
    val isHost: Boolean = false,
)

@Immutable
data class ScreenshotAlert(
    val id: String,
    val username: String,
    val timestamp: Long,
)

@Immutable
data class PendingSeatSwapRequest(
    val requestId: String,
    val fromSeat: SeatId,
    val toSeat: SeatId,
    val fromPlayerId: String,
    val fromPlayerName: String,
)

@Immutable
data class PrivateRoomState(
    val channel: PrivateChannel = PrivateChannel.ONLINE_ROOM,
    val format: PrivateFormat = PrivateFormat.TWO_FRIENDS_TWO_BOTS,
    val isHost: Boolean = true,
    val hostSeat: SeatId = SeatId.SOUTH,
    val hostId: String = "",
    val isConnected: Boolean = false,
    val isBusy: Boolean = false,
    val isNearbyHosting: Boolean = false,
    val isNearbyScanning: Boolean = false,
    val discoveredNearbyHosts: List<NearbyDiscoveredHost> = emptyList(),
    val roomCode: String = "",
    val joinCodeInput: String = "",
    val connectedPeerCount: Int = 0,
    val localSeat: SeatId = SeatId.SOUTH,
    val teamXName: String = "Team X",
    val teamYName: String = "Team Y",
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val isVersionMismatchError: Boolean = false,
    val lastOnlineRoomCode: String = "",
    val botSeats: Set<SeatId> = setOf(SeatId.NORTH, SeatId.EAST),
    val pendingSwapRequest: PendingSeatSwapRequest? = null,
    val joinedSeats: Map<SeatId, String> = mapOf(
        SeatId.NORTH to "Bot",
        SeatId.EAST to "Bot",
    ),
    val peerPresence: Map<SeatId, Boolean> = mapOf(
        SeatId.SOUTH to true,
        SeatId.NORTH to true,
        SeatId.EAST to true,
    ),
    val joinedAvatarBase64: Map<SeatId, String> = emptyMap(),
    // Bluetooth host approval (audit P1-7): a guest connection waits here
    // until the host approves; digits must match the guest's screen.
    val pendingNearbyApprovalEndpointId: String? = null,
    val pendingNearbyApprovalName: String = "",
    val pendingNearbyApprovalDigits: String = "",
    // Bluetooth guest lost the host mid-match: match is kept, rejoin offered.
    val nearbyReconnectAvailable: Boolean = false,
)

@Immutable
data class DakUiState(
    val phase: GamePhase = GamePhase.TITLE,
    val matchMode: MatchMode = MatchMode.OFFLINE,
    /** Bot strength for offline / bot seats; HARD unless the player picks Easy. */
    val botDifficulty: BotDifficulty = BotDifficulty.HARD,
    val localSeat: SeatId = SeatId.SOUTH,
    val isPrefsLoaded: Boolean = false,
    val localPlayerName: String = "",
    val roundNumber: Int = 1,
    val dealerSeat: SeatId = SeatId.SOUTH,
    val playerNames: Map<SeatId, String> = mapOf(
        SeatId.SOUTH to "",
        SeatId.WEST to "Bot",
        SeatId.NORTH to "Bot",
        SeatId.EAST to "Bot",
    ),
    val teamNames: Map<TeamId, String> = mapOf(
        TeamId.X to "Team X",
        TeamId.Y to "Team Y",
    ),
    val avatarIndex: Int = 0,
    val localAvatarBase64: String? = null,
    val seatAvatarBase64: Map<SeatId, String> = emptyMap(),
    val matchTargetScore: Int = 50,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val musicEnabled: Boolean = true,
    val musicVolume: Float = 0.40f,
    val appLanguage: AppLanguage = AppLanguage.ENGLISH,
    val audioTheme: AudioTheme = AudioTheme.CLASSIC_CASINO,
    val pendingInviteRoomCode: String? = null,
    val hands: Map<SeatId, List<Card>> = mapOf(
        SeatId.SOUTH to emptyList(),
        SeatId.WEST to emptyList(),
        SeatId.NORTH to emptyList(),
        SeatId.EAST to emptyList(),
    ),
    val remainingDeckCount: Int = 52,
    val dealFlights: List<DealFlight> = emptyList(),
    val biddingOrder: List<SeatId> = emptyList(),
    val currentBidderIndex: Int = 0,
    val currentBidderSeat: SeatId? = null,
    val bids: Map<SeatId, BidEntry> = emptyMap(),
    val highestBid: Int? = null,
    val highestBidder: SeatId? = null,
    val activeTurnSeat: SeatId? = null,
    val selectedCardId: String? = null,
    val trump: TrumpState = TrumpState(),
    val stateSeq: Long = 0L,
    // Authority-clock deadline; turnTimer carries the local-clock copy.
    val turnDeadlineEpochMs: Long = 0L,
    val pendingActionSeq: Long = 0L,
    val isWaitingForHostAck: Boolean = false,
    val isTrickResolving: Boolean = false,
    val isPaused: Boolean = false,
    val hasSavedOfflineMatch: Boolean = false,
    val offlinePauseMenuOpen: Boolean = false,
    val offlineResumePromptOpen: Boolean = false,
    val leaveMatchConfirmOpen: Boolean = false,
    val rejoinPromptSession: SavedOnlineSession? = null,
    val dismissedMatchReason: String? = null,
    val versionMismatchPrompt: String? = null,
    val roundSummaryDeadlineMs: Long = 0L,
    val trickNumber: Int = 0,
    val leadSuit: Suit? = null,
    val centerTrickCards: Map<Int, Card> = emptyMap(),
    val currentTrickPlays: List<TrickPlay> = emptyList(),
    val lastCompletedTrick: LastCompletedTrick? = null,
    val trickResolution: TrickResolution? = null,
    val roundTricksWon: Map<TeamId, Int> = mapOf(TeamId.X to 0, TeamId.Y to 0),
    val cumulativePoints: Map<TeamId, Int> = mapOf(TeamId.X to 0, TeamId.Y to 0),
    val roundHistory: List<RoundHistoryEntry> = emptyList(),
    val lastRoundScore: RoundScoreResult? = null,
    val matchWinnerTeam: TeamId? = null,
    val rematchRequestedBySeats: Set<SeatId> = emptySet(),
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
    val turnTimer: ActiveTurnTimer? = null,
    val seatReactions: Map<SeatId, SeatReaction> = emptyMap(),
    val peerOnlineStatus: Map<SeatId, Boolean> = emptyMap(),
    val peerDisconnectDeadlinesMs: Map<SeatId, Long> = emptyMap(),
    val peerPingMs: Map<SeatId, Int> = emptyMap(),
    val remoteHumanSeats: Set<SeatId> = emptySet(),
    val screenshotAlert: ScreenshotAlert? = null,
    val selectedTableTheme: TableTheme = TableTheme.LIQUID_GLASS,
    /** Premium theme unlocks are timed: theme -> expiry epoch ms (1 hour per Rewarded Ad). */
    val unlockedThemeExpiresAtEpochMs: Map<TableTheme, Long> = emptyMap(),
    /** Premium song unlocks are timed: song -> expiry epoch ms (1 hour per Rewarded Ad). */
    val timedSongUnlocks: Map<BackgroundSong, Long> = emptyMap(),
    /** Rewarded Ad view timestamps per theme, for the 2-ads-per-hour limit. */
    val themeAdViews: Map<TableTheme, List<Long>> = emptyMap(),
    /** Rewarded Ad view timestamps per song, for the 2-ads-per-hour limit. */
    val songAdViews: Map<BackgroundSong, List<Long>> = emptyMap(),
    val selectedBackgroundSong: BackgroundSong = BackgroundSong.CLASSIC_LOUNGE,
    val hasUsedOfflineRewardedUndo: Boolean = false,
    val canOfferOfflineRewardedUndo: Boolean = false,
    val privateRoom: PrivateRoomState = PrivateRoomState(),
) {
    fun isThemeUnlocked(theme: TableTheme, nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        if (!theme.isPremium) return true
        return isTimedUnlockActive(unlockedThemeExpiresAtEpochMs[theme] ?: 0L, nowEpochMs)
    }

    fun isBackgroundSongUnlocked(song: BackgroundSong, nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        if (!song.isPremium) return true
        return isTimedUnlockActive(timedSongUnlocks[song] ?: 0L, nowEpochMs)
    }

    fun canWatchAdForTheme(theme: TableTheme, nowEpochMs: Long = System.currentTimeMillis()): Boolean =
        canWatchAd(themeAdViews[theme] ?: emptyList(), nowEpochMs)

    fun canWatchAdForSong(song: BackgroundSong, nowEpochMs: Long = System.currentTimeMillis()): Boolean =
        canWatchAd(songAdViews[song] ?: emptyList(), nowEpochMs)

    /** Derived from [turnTimer]; not stored separately. */
    val turnStartTimestamp: Long
        get() = turnTimer?.turnStartTimestamp ?: 0L

    val activeTableTheme: TableTheme
        get() = if (isThemeUnlocked(selectedTableTheme)) selectedTableTheme else TableTheme.LIQUID_GLASS

    val isOnlinePrivacyProtected: Boolean
        get() = matchMode == MatchMode.PRIVATE &&
            privateRoom.channel == PrivateChannel.ONLINE_ROOM &&
            phase != GamePhase.TITLE &&
            phase != GamePhase.MATCH_OVER

    val winRate: Int
        get() = if (matchesPlayed <= 0) 0 else kotlin.math.round((matchesWon * 100f) / matchesPlayed).toInt().coerceIn(0, 100)

    val averageTricksPerRound: Float
        get() = if (careerRoundsCompleted <= 0) 0f else (careerTricksWon.toFloat() / careerRoundsCompleted.toFloat()).coerceIn(0f, 13f)

    val favoritePartner: String
        get() = partnerMatchCounts.entries
            .filter { it.key.isNotBlank() && it.value > 0 }
            .maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            ?.key
            ?: "None yet"

    val favoritePartnerMatchCount: Int
        get() = partnerMatchCounts[favoritePartner] ?: 0
    val isBiddingFinalized: Boolean
        get() = phase != GamePhase.TITLE &&
            phase != GamePhase.DEALING_WAVE_1 &&
            phase != GamePhase.BIDDING &&
            highestBid != null &&
            highestBidder != null

    val teamXTarget: Int?
        get() {
            if (!isBiddingFinalized) return null
            val callingTeam = highestBidder?.team ?: return null
            return if (callingTeam == TeamId.X) highestBid else 5
        }

    val teamYTarget: Int?
        get() {
            if (!isBiddingFinalized) return null
            val callingTeam = highestBidder?.team ?: return null
            return if (callingTeam == TeamId.Y) highestBid else 5
        }

    val isHumanBiddingTurn: Boolean
        get() = !isPaused &&
            !isWaitingForHostAck &&
            pendingActionSeq == 0L &&
            phase == GamePhase.BIDDING &&
            (currentBidderSeat == localSeat ||
                (currentBidderSeat == null && currentBidderIndex in biddingOrder.indices && biddingOrder[currentBidderIndex] == localSeat))

    val isHumanAutoSevenMandatory: Boolean
        get() = isHumanBiddingTurn &&
            (localSeat == dealerSeat || currentBidderIndex == 3) &&
            highestBid == null

    val isHumanHideTrumpTurn: Boolean
        get() = !isPaused &&
            !isWaitingForHostAck &&
            pendingActionSeq == 0L &&
            phase == GamePhase.HIDE_TRUMP &&
            highestBidder == localSeat &&
            trump.hiddenCard == null

    val isHumanTrickTurn: Boolean
        get() = !isPaused &&
            phase == GamePhase.TRICK_PLAY &&
            activeTurnSeat == localSeat &&
            !trump.isAnimatingReveal &&
            !isTrickResolving &&
            trickResolution == null &&
            !isWaitingForHostAck &&
            pendingActionSeq == 0L
}
