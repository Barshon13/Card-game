import { PLAYERS } from './deck';
import { Card, SeatId, Suit, TrickPlay, TrumpState } from './types';

/**
 * Returns the subset of cards in `hand` that are legally playable.
 * Must follow `leadSuit` if held; otherwise any card in hand is legal.
 */
export function getLegalCards(hand: Card[], leadSuit: Suit | null): Card[] {
  if (!leadSuit) return hand;
  const following = hand.filter((c) => c.suit === leadSuit);
  return following.length > 0 ? following : hand;
}

/**
 * Checks whether a player is allowed to trigger "তুরুপ দেখান" (Show Trump).
 * Allowed when:
 * - Trump is currently hidden (and a hidden card exists)
 * - A lead suit has been played on the current trick
 * - The active player has NO cards matching the lead suit
 */
export function canTriggerShowTrump(params: {
  hand: Card[];
  leadSuit: Suit | null;
  trump: TrumpState;
}): boolean {
  const { hand, leadSuit, trump } = params;
  if (trump.isRevealed || !trump.hiddenCard) return false;
  if (!leadSuit) return false;
  return !hand.some((c) => c.suit === leadSuit);
}

/**
 * Determines the current (or final) winning play of a trick.
 * If trump is revealed, any trump beats non-trumps and highest trump wins.
 * Otherwise, highest card of lead suit wins.
 */
export function determineTrickWinner(
  plays: TrickPlay[],
  activeTrumpSuit: Suit | null
): TrickPlay | null {
  if (plays.length === 0) return null;
  const leadSuit = plays[0].card.suit;

  let winning = plays[0];
  for (let i = 1; i < plays.length; i++) {
    const candidate = plays[i];
    const winIsTrump = activeTrumpSuit !== null && winning.card.suit === activeTrumpSuit;
    const candIsTrump = activeTrumpSuit !== null && candidate.card.suit === activeTrumpSuit;

    if (candIsTrump && !winIsTrump) {
      winning = candidate;
    } else if (candIsTrump && winIsTrump) {
      if (candidate.card.rank > winning.card.rank) {
        winning = candidate;
      }
    } else if (!winIsTrump && candidate.card.suit === leadSuit) {
      if (candidate.card.rank > winning.card.rank) {
        winning = candidate;
      }
    }
  }

  return winning;
}

function sortByRankAsc(cards: Card[]): Card[] {
  return [...cards].sort((a, b) => a.rank - b.rank);
}

function sortByRankDesc(cards: Card[]): Card[] {
  return [...cards].sort((a, b) => b.rank - a.rank);
}

/**
 * Picks the least valuable card to discard (protects Aces, guarded Kings, and trumps when possible).
 */
function chooseSafeDiscard(candidates: Card[], trumpSuit: Suit | null): Card {
  const nonTrumps = trumpSuit
    ? candidates.filter((c) => c.suit !== trumpSuit)
    : candidates;
  const pool = nonTrumps.length > 0 ? nonTrumps : candidates;

  // Count suit lengths so we prefer shedding low cards from weak short/mid suits without exposing Kings
  const suitCounts: Record<Suit, number> = {
    spades: 0,
    hearts: 0,
    clubs: 0,
    diamonds: 0,
  };
  for (const c of pool) suitCounts[c.suit] += 1;

  return [...pool].sort((a, b) => {
    const score = (c: Card) => {
      let penalty = c.rank;
      if (c.rank === 14) penalty += 15; // protect Aces
      if (c.rank === 13 && suitCounts[c.suit] >= 2) penalty += 8; // protect guarded Kings
      return penalty;
    };
    return score(a) - score(b);
  })[0];
}

export interface AiPlayDecision {
  action: 'show_trump' | 'play_card';
  card?: Card;
}

/**
 * Smart 2v2 partner-aware AI decision for trick play & strategic Show Trump.
 */
export function computeAiTrickDecision(params: {
  seat: SeatId;
  hand: Card[];
  currentTrickPlays: TrickPlay[];
  leadSuit: Suit | null;
  trump: TrumpState;
  callingTeam: 'X' | 'Y' | null;
}): AiPlayDecision {
  const { seat, hand, currentTrickPlays, leadSuit, trump, callingTeam } = params;
  const myTeam = PLAYERS[seat].team;
  const legal = getLegalCards(hand, leadSuit);
  const activeTrumpSuit = trump.isRevealed ? trump.suit : null;

  // 1. LEADING A TRICK
  if (currentTrickPlays.length === 0) {
    // Cash non-trump Aces first to secure quick team tricks
    const nonTrumpAces = legal.filter((c) => c.rank === 14 && c.suit !== activeTrumpSuit);
    if (nonTrumpAces.length > 0) {
      return { action: 'play_card', card: nonTrumpAces[0] };
    }

    // If on the Calling Team with trump revealed and holding >= 3 trumps including A/K, draw trumps
    if (activeTrumpSuit && callingTeam === myTeam) {
      const trumps = sortByRankDesc(legal.filter((c) => c.suit === activeTrumpSuit));
      if (trumps.length >= 3 && trumps[0].rank >= 13) {
        return { action: 'play_card', card: trumps[0] };
      }
    }

    // Otherwise lead from longest non-trump suit: Ace/King if held, else low/mid card
    const nonTrumps = activeTrumpSuit
      ? legal.filter((c) => c.suit !== activeTrumpSuit)
      : legal;
    const pool = nonTrumps.length > 0 ? nonTrumps : legal;

    const groups = new Map<Suit, Card[]>();
    for (const c of pool) {
      const list = groups.get(c.suit) ?? [];
      list.push(c);
      groups.set(c.suit, list);
    }

    const sortedSuits = Array.from(groups.values()).sort((a, b) => b.length - a.length);
    const bestGroup = sortByRankDesc(sortedSuits[0]);
    if (bestGroup[0].rank >= 13 && bestGroup.length >= 2 && bestGroup[1].rank >= 12) {
      // K-Q sequence -> lead King to force out Ace
      return { action: 'play_card', card: bestGroup[0] };
    }
    // Lead lowest card from longest suit to probe or let partner win
    return { action: 'play_card', card: bestGroup[bestGroup.length - 1] };
  }

  // 2. FOLLOWING ON A TRICK
  const currentWinner = determineTrickWinner(currentTrickPlays, activeTrumpSuit);
  const partnerIsWinning =
    currentWinner !== null && PLAYERS[currentWinner.seat].team === myTeam;
  const isLastToAct = currentTrickPlays.length === 3;
  const hasLeadSuit = leadSuit !== null && hand.some((c) => c.suit === leadSuit);

  // 2A. MUST FOLLOW LEAD SUIT
  if (hasLeadSuit && leadSuit) {
    const asc = sortByRankAsc(legal);
    const winnerCutWithTrump =
      activeTrumpSuit !== null &&
      currentWinner !== null &&
      currentWinner.card.suit === activeTrumpSuit &&
      leadSuit !== activeTrumpSuit;

    if (partnerIsWinning) {
      // Partner is winning safely (last seat, high card >= K, or partner trumped) -> save high cards!
      const partnerSafe =
        isLastToAct ||
        (currentWinner !== null && currentWinner.card.rank >= 13) ||
        winnerCutWithTrump;

      if (partnerSafe) {
        return { action: 'play_card', card: asc[0] };
      }

      // Partner winning with a low card and opponent still to play: overtake only if we hold an Ace
      const ace = asc.find((c) => c.rank === 14);
      if (ace) {
        return { action: 'play_card', card: ace };
      }
      return { action: 'play_card', card: asc[0] };
    }

    // Opponent is currently winning
    if (winnerCutWithTrump) {
      // Opponent already trumped this suit; cannot win by following suit -> play lowest card
      return { action: 'play_card', card: asc[0] };
    }

    const targetRank = currentWinner ? currentWinner.card.rank : 0;
    const beatingCards = asc.filter((c) => c.rank > targetRank);
    if (beatingCards.length > 0) {
      // On 4th seat or 3rd seat, win as cheaply as possible (or take with Ace/King on 3rd seat)
      if (isLastToAct) {
        return { action: 'play_card', card: beatingCards[0] };
      }
      const highSecure = beatingCards[beatingCards.length - 1];
      return {
        action: 'play_card',
        card: highSecure.rank >= 13 ? highSecure : beatingCards[0],
      };
    }

    // Cannot beat opponent -> dump lowest card of lead suit
    return { action: 'play_card', card: asc[0] };
  }

  // 2B. VOID IN LEAD SUIT — TRUMP STILL HIDDEN -> DECIDE WHETHER TO "SHOW TRUMP"
  if (!trump.isRevealed && trump.hiddenCard) {
    const partnerWinningSafely =
      partnerIsWinning &&
      (isLastToAct || (currentWinner !== null && currentWinner.card.rank >= 12));

    if (partnerWinningSafely) {
      // Don't reveal trump when partner already has the trick locked up!
      return { action: 'play_card', card: chooseSafeDiscard(legal, null) };
    }

    // If AI is the bidder, it knows its own trump suit; trigger Show Trump to cut!
    if (trump.hiddenBy === seat) {
      return { action: 'show_trump' };
    }

    // Non-bidder AI void in lead suit when opponent is winning: strategically reveal trump to contest the trick!
    if (!partnerIsWinning) {
      return { action: 'show_trump' };
    }

    return { action: 'play_card', card: chooseSafeDiscard(legal, null) };
  }

  // 2C. VOID IN LEAD SUIT — TRUMP IS REVEALED
  const myTrumps = activeTrumpSuit
    ? sortByRankAsc(legal.filter((c) => c.suit === activeTrumpSuit))
    : [];

  if (partnerIsWinning) {
    const partnerWinningWithTrump =
      activeTrumpSuit !== null && currentWinner?.card.suit === activeTrumpSuit;
    const partnerSafe =
      isLastToAct ||
      partnerWinningWithTrump ||
      (currentWinner !== null && currentWinner.card.rank >= 13);

    if (partnerSafe) {
      // Never waste a trump on partner's winning trick!
      return { action: 'play_card', card: chooseSafeDiscard(legal, activeTrumpSuit) };
    }

    // Partner has a weak lead card and opponent plays after us: cut cheaply if we have plenty of trumps
    if (myTrumps.length >= 3) {
      return { action: 'play_card', card: myTrumps[0] };
    }
    return { action: 'play_card', card: chooseSafeDiscard(legal, activeTrumpSuit) };
  }

  // Opponent is winning and we are void in lead suit -> try to cut / over-trump!
  if (myTrumps.length > 0 && activeTrumpSuit) {
    const winnerIsTrump = currentWinner?.card.suit === activeTrumpSuit;
    if (winnerIsTrump && currentWinner) {
      const overTrumps = myTrumps.filter((c) => c.rank > currentWinner.card.rank);
      if (overTrumps.length > 0) {
        return { action: 'play_card', card: overTrumps[0] };
      }
      // Cannot over-trump -> save our lower trumps and discard a useless side card
      return { action: 'play_card', card: chooseSafeDiscard(legal, activeTrumpSuit) };
    }

    // Cut opponent's lead suit with our lowest trump!
    return { action: 'play_card', card: myTrumps[0] };
  }

  // No trumps available -> discard safest card
  return { action: 'play_card', card: chooseSafeDiscard(legal, activeTrumpSuit) };
}
