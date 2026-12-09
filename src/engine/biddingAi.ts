import { PLAYERS, SUIT_ORDER } from './deck';
import { Card, SeatId, Suit } from './types';

interface SuitEvaluation {
  suit: Suit;
  cards: Card[];
  score: number;
}

/**
 * Evaluates each suit in a 5-card hand to estimate trump suitability and trick strength.
 */
function evaluateSuits(hand: Card[]): SuitEvaluation[] {
  const groups: Record<Suit, Card[]> = {
    spades: [],
    hearts: [],
    clubs: [],
    diamonds: [],
  };

  for (const card of hand) {
    groups[card.suit].push(card);
  }

  return SUIT_ORDER.map((suit) => {
    const cards = [...groups[suit]].sort((a, b) => b.rank - a.rank);
    let score = 0;

    // Suit length is huge in 5-card Dak bidding
    if (cards.length === 2) score += 2.2;
    else if (cards.length === 3) score += 5.4;
    else if (cards.length === 4) score += 8.6;
    else if (cards.length >= 5) score += 11.5;

    // High-card honors inside the suit
    for (const c of cards) {
      if (c.rank === 14) score += 3.6; // Ace
      else if (c.rank === 13) score += 2.4; // King
      else if (c.rank === 12) score += 1.4; // Queen
      else if (c.rank === 11) score += 0.8; // Jack
      else if (c.rank === 10) score += 0.45;
    }

    return { suit, cards, score };
  }).sort((a, b) => b.score - a.score);
}

/**
 * Estimates the maximum realistic bid (7..13) an AI player can make with its 5-card hand.
 */
export function computeAiBidDecision(params: {
  seat: SeatId;
  hand: Card[];
  currentHighestBid: number | null;
  currentHighestBidder: SeatId | null;
}): { action: 'bid'; amount: number } | { action: 'pass' } {
  const { seat, hand, currentHighestBid, currentHighestBidder } = params;
  const suitEvals = evaluateSuits(hand);
  const bestSuit = suitEvals[0];

  // Side-suit Aces and Kings add strong trick potential
  let sideHonors = 0;
  for (const card of hand) {
    if (card.suit === bestSuit.suit) continue;
    if (card.rank === 14) sideHonors += 2.4;
    else if (card.rank === 13) sideHonors += 1.1;
    else if (card.rank === 12) sideHonors += 0.45;
  }

  // Slight organic variance so bots feel human rather than mechanical
  const jitter = (Math.random() - 0.5) * 1.1;
  const totalPower = bestSuit.score + sideHonors + jitter;

  // Map hand strength onto Dak's 7..13 bidding scale
  let maxWillingBid = 0;
  if (totalPower >= 17.5) maxWillingBid = 13;
  else if (totalPower >= 16.0) maxWillingBid = 12;
  else if (totalPower >= 15.0) maxWillingBid = 11;
  else if (totalPower >= 12.6) maxWillingBid = 10;
  else if (totalPower >= 10.4) maxWillingBid = 9;
  else if (totalPower >= 8.3) maxWillingBid = 8;
  else if (totalPower >= 6.4) maxWillingBid = 7;

  // If partner already holds the highest bid, avoid overbidding unless hand is monstrous
  const myTeam = PLAYERS[seat].team;
  const partnerLeading =
    currentHighestBidder !== null && PLAYERS[currentHighestBidder].team === myTeam;
  if (partnerLeading && maxWillingBid <= (currentHighestBid ?? 0) + 1) {
    return { action: 'pass' };
  }

  const minLegalBid = currentHighestBid === null ? 7 : currentHighestBid + 1;
  if (minLegalBid <= 13 && maxWillingBid >= minLegalBid) {
    // Bid the minimum legal step up (disciplined Dak bidding)
    return { action: 'bid', amount: minLegalBid };
  }

  return { action: 'pass' };
}

/**
 * Intelligently chooses 1 card from the AI bidder's 5-card hand to hide as Trump.
 * Selects the strongest suit and hides a smart card from that suit (preferring a lower/mid
 * trump card so high honors stay immediately playable, or its strongest single card if short).
 */
export function chooseAiHiddenTrumpCard(hand: Card[]): Card {
  const suitEvals = evaluateSuits(hand);
  const strongestSuit = suitEvals[0];
  const candidates = strongestSuit.cards; // sorted high -> low

  if (candidates.length === 0) {
    return hand[0];
  }

  // Hide the lowest card of the strongest trump suit (classic Dak tactic: keeps high trumps in hand
  // while locking the suit and recovering the hidden trump card upon reveal)
  return candidates[candidates.length - 1];
}
