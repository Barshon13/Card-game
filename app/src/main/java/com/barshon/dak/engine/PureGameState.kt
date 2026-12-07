package com.barshon.dak.engine

/**
 * Pure deterministic game phase with zero UI, Android, Compose, or Firebase dependencies.
 */
enum class PureGamePhase {
    DEAL_5,
    BIDDING,
    SELECT_TRUMP,
    DEAL_8,
    PLAYING,
    TRICK_COMPLETE,
    ROUND_OVER,
    MATCH_OVER,
}

/**
 * Pure representation of a card played onto the current trick by `seat` (`0..3`).
 */
data class PlayedCard(
    val seat: Int,
    val card: Card,
)

/**
 * Pure immutable bid record for a seat (`0..3`) during the counter-clockwise bidding phase.
 */
data class PureBidRecord(
    val seat: Int,
    val isPass: Boolean,
    val amount: Int? = null,
    val isForcedSeven: Boolean = false,
)

/**
 * Pure snapshot of a completed 4-card trick.
 */
data class PureCompletedTrick(
    val trickNumber: Int,
    val cards: List<PlayedCard>,
    val winnerSeat: Int,
    val winningTeam: Int,
)

/**
 * Pure round score calculation summary using exact DAK 2v2 "Bid vs 5" scoring.
 * Team 0 = Team X (seats 0 & 2), Team 1 = Team Y (seats 1 & 3).
 */
data class PureRoundScoreSummary(
    val roundNumber: Int,
    val callingTeam: Int,
    val oppositeTeam: Int,
    val bid: Int,
    val callingTricks: Int,
    val oppositeTricks: Int,
    val deltaTeam0: Int,
    val deltaTeam1: Int,
    val trumpSuit: Suit?,
)

/**
 * Immutable Single Source of Truth for the DAK 2v2 card game engine.
 * Contains zero `android.*`, `androidx.compose.*`, `firebase.*`, or coroutine dependencies.
 */
data class PureGameState(
    val roundNumber: Int = 1,
    val dealerSeat: Int = 0,
    val phase: PureGamePhase = PureGamePhase.DEAL_5,
    val hands: Map<Int, List<Card>> = mapOf(
        0 to emptyList(),
        1 to emptyList(),
        2 to emptyList(),
        3 to emptyList(),
    ),
    val biddingTurnSeat: Int? = null,
    val bidTurnIndex: Int = 0,
    val highestBid: Int? = null,
    val highestBidderSeat: Int? = null,
    val passedSeats: Set<Int> = emptySet(),
    val bidsBySeat: Map<Int, PureBidRecord> = emptyMap(),
    val trumpSuit: Suit? = null,
    val hiddenTrumpCard: Card? = null,
    val isTrumpRevealed: Boolean = false,
    val trumpRevealedBySeat: Int? = null,
    val trumpRevealedOnTrick: Int? = null,
    val mustPlayTrumpSeat: Int? = null,
    val currentTurnSeat: Int? = null,
    val trickNumber: Int = 0,
    val leadSuit: Suit? = null,
    val currentTrick: List<PlayedCard> = emptyList(),
    val trickWinnerSeat: Int? = null,
    val lastCompletedTrick: PureCompletedTrick? = null,
    val tricksWon: Pair<Int, Int> = 0 to 0,
    val teamScores: Pair<Int, Int> = 0 to 0,
    val targetScore: Int = 50,
    val winnerTeam: Int? = null,
    val roundSeed: Long = 0L,
    val deckQueue: List<Card> = emptyList(),
    val lastRoundSummary: PureRoundScoreSummary? = null,
    val roundHistory: List<PureRoundScoreSummary> = emptyList(),
    val moveHistory: List<EngineAction> = emptyList(),
) {
    companion object {
        fun teamOfSeat(seat: Int): Int = (seat and 1)

        fun nextCounterClockwiseSeat(seat: Int): Int = (seat + 1) and 3

        fun dealOrderFromDealer(dealerSeat: Int): List<Int> = listOf(
            (dealerSeat + 1) and 3,
            (dealerSeat + 2) and 3,
            (dealerSeat + 3) and 3,
            dealerSeat and 3,
        )
    }
}
