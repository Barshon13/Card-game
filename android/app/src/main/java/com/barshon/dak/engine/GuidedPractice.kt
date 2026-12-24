package com.barshon.dak.engine

/**
 * Guided practice hand (v41): a scripted, deterministic first-time tutorial
 * round. It reuses the real [Card]/[Suit]/[SeatId] model and mirrors the
 * settled rules (bidding starts at 7, follow suit if you can, Show Trump
 * only when void in the led suit, then a trump must be played) without
 * touching match state, scores, saves or the network — so skipping or
 * finishing it can never disturb a real match.
 *
 * The script is fixed on purpose: every new player sees the same teaching
 * moments in the same order.
 */
enum class GuidedPracticeStep {
    WELCOME,
    BIDDING,
    HIDE_TRUMP,
    FOLLOW_SUIT,
    SHOW_TRUMP,
    PARTNER_SIGNAL,
    DONE,
}

object GuidedPractice {

    /** Steps in teaching order; the UI shows progress from this list. */
    val steps: List<GuidedPracticeStep> = GuidedPracticeStep.entries

    private fun card(suit: Suit, rank: Int) = Card("practice-${suit.name}-$rank", suit, rank)

    /**
     * Your first 5 cards. Four spades headed by A-K-Q is a clear, safe
     * opening bid of 7 and an obvious trump suit — strong enough to teach
     * with, not so strong that 8+ looks right for a first hand.
     */
    val openingHand: List<Card> = listOf(
        card(Suit.SPADES, 14),
        card(Suit.SPADES, 13),
        card(Suit.SPADES, 12),
        card(Suit.SPADES, 2),
        card(Suit.HEARTS, 5),
    )

    /** Trump suit of the scripted hand (the suit you hide a card from). */
    val trumpSuit: Suit = Suit.SPADES

    /** The bid the tutorial teaches: the minimum opening bid. */
    const val TEACHING_BID: Int = 7

    /** True only for the taught bid; Pass/8+ get a hint, not progress. */
    fun isTeachingBid(amount: Int?): Boolean = amount == TEACHING_BID

    /** Hiding any card of the trump suit is correct; the low 2♠ is ideal. */
    fun isCorrectHiddenTrump(card: Card): Boolean = card.suit == trumpSuit

    fun isIdealHiddenTrump(card: Card): Boolean =
        card.suit == trumpSuit && card.rank == openingHand.filter { it.suit == trumpSuit }.minOf { it.rank }

    // ---- Follow-suit trick -------------------------------------------------
    // East leads 9♥, partner (North) plays Q♥, West plays 4♥. You are last
    // and hold hearts, so you MUST follow suit.
    val followSuitLeadSuit: Suit = Suit.HEARTS
    val followSuitTable: List<TrickPlay> = listOf(
        TrickPlay(SeatId.EAST, card(Suit.HEARTS, 9)),
        TrickPlay(SeatId.NORTH, card(Suit.HEARTS, 12)),
        TrickPlay(SeatId.WEST, card(Suit.HEARTS, 4)),
    )
    val followSuitHand: List<Card> = listOf(
        card(Suit.HEARTS, 7),
        card(Suit.HEARTS, 3),
        card(Suit.CLUBS, 13),
        card(Suit.SPADES, 3),
    )

    /** Following suit = playing a card of the led suit while you hold one. */
    fun isCorrectFollowSuit(card: Card): Boolean =
        card.suit == followSuitLeadSuit && followSuitHand.any { it.suit == followSuitLeadSuit }

    // ---- Show Trump trick --------------------------------------------------
    // East leads A♦. You hold no diamonds (void), trump is still hidden.
    // First tap Show Trump to reveal spades, then you must play a trump.
    val showTrumpLeadSuit: Suit = Suit.DIAMONDS
    val showTrumpTable: List<TrickPlay> = listOf(
        TrickPlay(SeatId.EAST, card(Suit.DIAMONDS, 14)),
        TrickPlay(SeatId.NORTH, card(Suit.DIAMONDS, 6)),
        TrickPlay(SeatId.WEST, card(Suit.DIAMONDS, 10)),
    )
    val showTrumpHand: List<Card> = listOf(
        card(Suit.SPADES, 3),
        card(Suit.SPADES, 11),
        card(Suit.CLUBS, 8),
        card(Suit.HEARTS, 10),
    )

    /** You are void in the led suit — the only moment Show Trump is legal. */
    fun isVoidInShowTrumpLead(hand: List<Card> = showTrumpHand): Boolean =
        hand.none { it.suit == showTrumpLeadSuit }

    /** After revealing, the revealer must play a trump if they hold one. */
    fun isCorrectTrumpPlay(card: Card): Boolean = card.suit == trumpSuit

    // ---- Partner signal ----------------------------------------------------
    // Partner (North) leads K♣ early: a high lead signals a strong suit.
    // A low early lead (7 or under) signals weak / trump saved instead.
    val partnerSignalLead: TrickPlay = TrickPlay(SeatId.NORTH, card(Suit.CLUBS, 13))

    fun signalForLead(card: Card): DakBotAi.PartnerSignal? = DakBotAi.signalFromLead(card)

    /** Correct reading of partner's K♣ lead. */
    fun isCorrectSignalReading(signal: DakBotAi.PartnerSignal?): Boolean =
        signal == DakBotAi.PartnerSignal.STRONG

    /** Next step, or null at DONE (the UI then offers Play / Close). */
    fun nextStep(step: GuidedPracticeStep): GuidedPracticeStep? =
        steps.getOrNull(step.ordinal + 1)
}
