package com.barshon.dak.engine

/**
 * Pure domain events emitted by `DakPureEngine.reduce(...)` to drive UI animations,
 * sound effects, haptics, and turn timers without coupling the engine to UI or coroutines.
 */
sealed class DomainEvent {

    data class RoundStarted(
        val roundNumber: Int,
        val seed: Long,
        val dealerSeat: Int,
        val firstBidderSeat: Int,
        val wave1Hands: Map<Int, List<Card>>,
        val remainingDeckCount: Int,
    ) : DomainEvent()

    data class BidPlaced(
        val seat: Int,
        val bidAmount: Int,
        val isForcedSeven: Boolean,
        val nextBidderSeat: Int?,
    ) : DomainEvent()

    data class BidPassed(
        val seat: Int,
        val nextBidderSeat: Int?,
    ) : DomainEvent()

    data class BiddingCompleted(
        val highestBidderSeat: Int,
        val highestBid: Int,
    ) : DomainEvent()

    data class TrumpSelected(
        val bidderSeat: Int,
        val trumpSuit: Suit,
        val hiddenCard: Card,
        val wave2And3Cards: List<Card>,
        val wave2BySeat: Map<Int, List<Card>>,
        val wave3BySeat: Map<Int, List<Card>>,
        val firstLeaderSeat: Int,
    ) : DomainEvent()

    data class TrumpRevealed(
        val revealedBySeat: Int,
        val bidderSeat: Int,
        val hiddenCard: Card,
        val trumpSuit: Suit,
        val trickNumber: Int,
        val isAutoTrick13: Boolean,
    ) : DomainEvent()

    data class CardPlayed(
        val seat: Int,
        val card: Card,
        val leadSuit: Suit,
        val nextTurnSeat: Int?,
    ) : DomainEvent()

    data class TrickCompleted(
        val trickNumber: Int,
        val trickCards: List<PlayedCard>,
        val winnerSeat: Int,
        val winningTeam: Int,
        val tricksWon: Pair<Int, Int>,
    ) : DomainEvent()

    data class TrickCollected(
        val completedTrickNumber: Int,
        val winnerSeat: Int,
        val nextTrickNumber: Int,
        val isRoundOver: Boolean,
    ) : DomainEvent()

    data class RoundEnded(
        val roundNumber: Int,
        val summary: PureRoundScoreSummary,
        val teamScores: Pair<Int, Int>,
        val nextDealerSeat: Int,
    ) : DomainEvent()

    data class MatchEnded(
        val winnerTeam: Int,
        val teamScores: Pair<Int, Int>,
        val roundNumber: Int,
    ) : DomainEvent()
}

/**
 * Pure result of applying an `EngineAction` to a `PureGameState`.
 */
sealed class EngineResult {
    data class Success(
        val newState: PureGameState,
        val domainEvents: List<DomainEvent>,
    ) : EngineResult()

    data class Rejected(
        val reason: String,
    ) : EngineResult()
}
