package com.barshon.dak.engine

/**
 * Pure, deterministic sealed actions consumed by `DakPureEngine.reduce(...)`.
 * Zero `android.*`, `androidx.compose.*`, `firebase.*`, or coroutine dependencies.
 */
sealed class EngineAction {

    data class StartRound(
        val seed: Long,
        val dealerSeat: Int,
        val roundNumber: Int = 1,
        val targetScore: Int = 50,
        val initialTeamScores: Pair<Int, Int>? = null,
        val keepHistory: Boolean = true,
    ) : EngineAction()

    data class PlaceBid(
        val seat: Int,
        val bidAmount: Int,
    ) : EngineAction()

    data class PassBid(
        val seat: Int,
    ) : EngineAction()

    data class SelectTrump(
        val seat: Int,
        val suit: Suit,
        val cardId: String? = null,
    ) : EngineAction()

    data class RevealTrump(
        val seat: Int,
    ) : EngineAction()

    data class PlayCard(
        val seat: Int,
        val card: Card,
    ) : EngineAction()

    data object CollectTrick : EngineAction()
}
