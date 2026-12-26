package com.barshon.dak.engine

object DakRulesAndAi {

    const val OPPOSITE_TEAM_FIXED_TARGET = 5

    val QUICK_CHAT_REACTIONS = listOf(
        "🔥 Nice move!",
        "😎 Too easy!",
        "👏 Well played!",
        "🍀 Good luck!",
        "⚡ Hurry up!",
        "😂 Haha!",
        "😱 What a play!",
        "🤝 Good partner!",
        "💪 Let's go!",
        "🏆 GG!",
    )

    val QUICK_CHAT_REACTIONS_BENGALI = listOf(
        "🔥 দারুণ চাল!",
        "🃏 তুরুপ দেখাও",
        "⚡ তাড়াতাড়ি খেলো",
        "👏 ভালো খেলেছো!",
        "🔁 আরেকটা ম্যাচ?",
        "😎 খুব সহজ!",
        "😂 হাহা!",
        "🤝 দারুণ পার্টনার!",
    )

    /**
     * Sorts the human hand in alternating Red/Black suit order, high-to-low rank.
     * Default order: Spades -> Hearts -> Clubs -> Diamonds, so no two suits of
     * the same colour ever sit side-by-side while an opposite-colour suit exists.
     * Smart edge cases: both Red suits + only one Black suit -> the single Black
     * suit separates the Reds (Hearts -> Black -> Diamonds); both Black suits +
     * only one Red suit -> the Red suit sits in the middle (Spades -> Red -> Clubs).
     * Within each suit group, cards run A, K, Q, J, 10 ... 2.
     */
    fun sortHand(cards: List<Card>): List<Card> {
        if (cards.isEmpty()) return cards
        val bySuit = cards.groupBy { it.suit }
        val present = bySuit.keys
        val reds = listOf(Suit.HEARTS, Suit.DIAMONDS).filter { it in present }
        val blacks = listOf(Suit.SPADES, Suit.CLUBS).filter { it in present }
        val order: List<Suit> = when {
            reds.size == 2 && blacks.size == 1 -> listOf(reds[0], blacks[0], reds[1])
            blacks.size == 2 && reds.size == 1 -> listOf(Suit.SPADES, reds[0], Suit.CLUBS)
            else -> listOf(Suit.SPADES, Suit.HEARTS, Suit.CLUBS, Suit.DIAMONDS).filter { it in present }
        }
        return order.flatMap { suit -> bySuit[suit].orEmpty().sortedByDescending { it.rank } }
    }

    /**
     * Exact Dak right-hand order starting from the seat to the right of `anchor`.
     */
    fun getOrderStartingRightOf(anchor: SeatId): List<SeatId> {
        val first = anchor.nextRightSeat()
        val second = first.nextRightSeat()
        val third = second.nextRightSeat()
        val fourth = third.nextRightSeat()
        return listOf(first, second, third, fourth)
    }

    /**
     * Legal cards for trick play — delegates directly to `DakPureEngine.computeLegalPlayableCardsForHand(...)`
     * so UI card dimming, Bot AI, and pure engine validation are 100% identical.
     */
    fun getLegalCards(
        hand: List<Card>,
        leadSuit: Suit?,
        trump: TrumpState? = null,
        seat: SeatId? = null,
    ): List<Card> {
        return DakPureEngine.computeLegalPlayableCardsForHand(
            hand = hand,
            seat = seat?.seatIndex,
            leadSuit = leadSuit,
            trumpSuit = trump?.suit ?: trump?.hiddenCard?.suit,
            isTrumpRevealed = trump?.isRevealed ?: false,
            highestBidderSeat = trump?.hiddenBy?.seatIndex,
            trumpRevealedBySeat = trump?.revealedBy?.seatIndex,
            trumpRevealedOnTrick = trump?.revealedOnTrick,
            mustPlayTrumpSeat = trump?.mustPlayRevealerSeat?.seatIndex,
            currentTrickNumber = trump?.currentTrickNumber ?: 1,
        )
    }

    /**
     * True iff the player is allowed to trigger Show Trump:
     * - Trump is still hidden with a hidden card
     * - A lead suit exists on the current trick
     * - Player holds NO cards of the lead suit
     */
    fun canTriggerShowTrump(hand: List<Card>, leadSuit: Suit?, trump: TrumpState): Boolean {
        if (trump.isRevealed || trump.hiddenCard == null) return false
        if (leadSuit == null) return false
        return hand.none { it.suit == leadSuit }
    }

    /**
     * Continuously determines which play is currently winning the trick
     * (Lead Suit rules + Revealed Trump Suit if trump has been revealed).
     */
    fun determineTrickWinner(plays: List<TrickPlay>, activeTrumpSuit: Suit?): TrickPlay? {
        if (plays.isEmpty()) return null
        val pureWinner = DakPureEngine.evaluateTrickWinner(
            trick = plays.map { PlayedCard(seat = it.seat.seatIndex, card = it.card) },
            activeTrumpSuit = activeTrumpSuit,
        ) ?: return plays.first()
        return plays.firstOrNull { it.seat.seatIndex == pureWinner.seat && it.card.id == pureWinner.card.id }
            ?: plays.first()
    }

    /**
     * Evaluates a 5-card Wave-1 hand for AI bidding (7..13 or PASS, with mandatory Auto-7).
     */
    data class AiBidDecision(val action: BidActionType, val amount: Int? = null)

    fun computeAiBidDecision(
        hand: List<Card>,
        highestBid: Int?,
        mustAutoSeven: Boolean,
        mySeat: SeatId? = null,
        highestBidderSeat: SeatId? = null,
        bidTurnIndex: Int = 0,
        myTeamScore: Int = 0,
        opponentTeamScore: Int = 0,
        targetScore: Int = 50,
        difficulty: BotDifficulty = BotDifficulty.HARD,
    ): AiBidDecision = DakBotAi.computeBidDecision(
        hand = hand,
        highestBid = highestBid,
        mustAutoSeven = mustAutoSeven,
        mySeat = mySeat,
        highestBidderSeat = highestBidderSeat,
        bidTurnIndex = bidTurnIndex,
        myTeamScore = myTeamScore,
        opponentTeamScore = opponentTeamScore,
        targetScore = targetScore,
        difficulty = difficulty,
    )

    /**
     * Suggested bid for the human player: amount to bid, or null to
     * pass. Respects the current minimum and the absolute cap of 10.
     * See [DakBotAi.suggestedBid].
     */
    fun suggestedBid(
        hand: List<Card>,
        highestBid: Int?,
        mustAutoSeven: Boolean = false,
        mySeat: SeatId? = null,
        highestBidderSeat: SeatId? = null,
        bidTurnIndex: Int = 0,
        myTeamScore: Int = 0,
        opponentTeamScore: Int = 0,
        targetScore: Int = 50,
        difficulty: BotDifficulty = BotDifficulty.HARD,
    ): Int? = DakBotAi.suggestedBid(
        hand = hand,
        highestBid = highestBid,
        mustAutoSeven = mustAutoSeven,
        mySeat = mySeat,
        highestBidderSeat = highestBidderSeat,
        bidTurnIndex = bidTurnIndex,
        myTeamScore = myTeamScore,
        opponentTeamScore = opponentTeamScore,
        targetScore = targetScore,
        difficulty = difficulty,
    )

    /**
     * AI selects the strongest suit's lowest-safe card to hide as Hidden Trump.
     */
    fun chooseAiHiddenTrumpCard(
        hand: List<Card>,
        difficulty: BotDifficulty = BotDifficulty.HARD,
    ): Card? = DakBotAi.chooseHiddenTrumpCard(hand, difficulty)

    sealed class AiTrickDecision {
        data object ShowTrump : AiTrickDecision()
        data class PlayCard(val card: Card) : AiTrickDecision()
    }

    /**
     * Smart 2v2 partner-aware trick-play AI (strictly obeys Show Trump Case A & Case B rules).
     */
    fun computeAiTrickDecision(
        seat: SeatId,
        hand: List<Card>,
        currentTrickPlays: List<TrickPlay>,
        leadSuit: Suit?,
        trump: TrumpState,
        callingTeam: TeamId?,
        trickNumber: Int = 1,
        memory: CardMemorySnapshot = CardMemorySnapshot(),
        bidAmount: Int? = null,
        bidderSeat: SeatId? = null,
        roundTricksWon: Map<TeamId, Int> = emptyMap(),
        difficulty: BotDifficulty = BotDifficulty.HARD,
    ): AiTrickDecision = DakBotAi.computeTrickDecision(
        seat = seat,
        hand = hand,
        currentTrickPlays = currentTrickPlays,
        leadSuit = leadSuit,
        trump = trump,
        callingTeam = callingTeam,
        trickNumber = trickNumber,
        memory = memory,
        bidAmount = bidAmount,
        bidderSeat = bidderSeat,
        roundTricksWon = roundTricksWon,
        difficulty = difficulty,
    )

    /**
     * Best legal card hint for the human player, or null when Show
     * Trump is recommended first / hand is empty. Public information
     * only — no hidden-trump leak. See [DakBotAi.hintCard].
     */
    fun hintCard(
        seat: SeatId,
        hand: List<Card>,
        currentTrickPlays: List<TrickPlay>,
        leadSuit: Suit?,
        trump: TrumpState,
        callingTeam: TeamId?,
        trickNumber: Int = 1,
        memory: CardMemorySnapshot = CardMemorySnapshot(),
        bidAmount: Int? = null,
        bidderSeat: SeatId? = null,
        roundTricksWon: Map<TeamId, Int> = emptyMap(),
        difficulty: BotDifficulty = BotDifficulty.HARD,
    ): Card? = DakBotAi.hintCard(
        seat = seat,
        hand = hand,
        currentTrickPlays = currentTrickPlays,
        leadSuit = leadSuit,
        trump = trump,
        callingTeam = callingTeam,
        trickNumber = trickNumber,
        memory = memory,
        bidAmount = bidAmount,
        bidderSeat = bidderSeat,
        roundTricksWon = roundTricksWon,
        difficulty = difficulty,
    )

    /**
     * Exact Dak 2v2 "Bid vs 5" round scoring formula.
     */
    fun calculateRoundScore(
        callingTeam: TeamId,
        bid: Int,
        tricksWonX: Int,
        tricksWonY: Int,
        trumpSuit: Suit?,
    ): RoundScoreResult {
        val oppositeTeam = callingTeam.opposite()
        val callingTricks = if (callingTeam == TeamId.X) tricksWonX else tricksWonY
        val oppositeTricks = if (oppositeTeam == TeamId.X) tricksWonX else tricksWonY

        val callingDelta: Int
        val oppositeDelta: Int

        when {
            callingTricks < bid -> {
                callingDelta = -bid
                oppositeDelta = +OPPOSITE_TEAM_FIXED_TARGET
            }
            oppositeTricks < OPPOSITE_TEAM_FIXED_TARGET -> {
                callingDelta = +bid
                oppositeDelta = -OPPOSITE_TEAM_FIXED_TARGET
            }
            else -> {
                callingDelta = +bid
                oppositeDelta = +OPPOSITE_TEAM_FIXED_TARGET
            }
        }

        val deltaX = if (callingTeam == TeamId.X) callingDelta else oppositeDelta
        val deltaY = if (callingTeam == TeamId.Y) callingDelta else oppositeDelta

        return RoundScoreResult(
            callingTeam = callingTeam,
            oppositeTeam = oppositeTeam,
            bid = bid,
            callingTricks = callingTricks,
            oppositeTricks = oppositeTricks,
            deltaX = deltaX,
            deltaY = deltaY,
            trumpSuit = trumpSuit,
        )
    }
}
