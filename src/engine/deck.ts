import { Card, PlayerMeta, Rank, SeatId, Suit, TeamId } from './types';

// Right-hand (counter-clockwise) turn order: South -> East -> North -> West
export const CLOCKWISE_SEATS: readonly SeatId[] = ['south', 'east', 'north', 'west'] as const;

export const PLAYERS: Record<SeatId, PlayerMeta> = {
  south: {
    seat: 'south',
    nameBn: 'You',
    shortNameBn: 'You',
    team: 'X',
    isHuman: true,
  },
  west: {
    seat: 'west',
    nameBn: 'Bot 1',
    shortNameBn: 'Bot 1',
    team: 'Y',
    isHuman: false,
  },
  north: {
    seat: 'north',
    nameBn: 'Partner',
    shortNameBn: 'Partner',
    team: 'X',
    isHuman: false,
  },
  east: {
    seat: 'east',
    nameBn: 'Bot 2',
    shortNameBn: 'Bot 2',
    team: 'Y',
    isHuman: false,
  },
};

export function createOfflinePlayerNames(humanUsername: string): Record<SeatId, string> {
  const clean = humanUsername.trim().slice(0, 12) || PLAYERS.south.nameBn;
  return {
    south: clean,
    west: PLAYERS.west.nameBn,
    north: PLAYERS.north.nameBn,
    east: PLAYERS.east.nameBn,
  };
}

// Alternating black / red suit ordering makes fanned hands effortless to read on mobile
export const SUIT_ORDER: readonly Suit[] = ['spades', 'hearts', 'clubs', 'diamonds'] as const;

export const RANKS: readonly Rank[] = [2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14] as const;

export const SUIT_INFO: Record<
  Suit,
  { symbol: string; nameBn: string; isRed: boolean; colorHex: string }
> = {
  spades: { symbol: '♠', nameBn: 'Spades', isRed: false, colorHex: '#111827' },
  hearts: { symbol: '♥', nameBn: 'Hearts', isRed: true, colorHex: '#C81E1E' },
  clubs: { symbol: '♣', nameBn: 'Clubs', isRed: false, colorHex: '#111827' },
  diamonds: { symbol: '♦', nameBn: 'Diamonds', isRed: true, colorHex: '#C81E1E' },
};

export function formatRank(rank: Rank): string {
  switch (rank) {
    case 14:
      return 'A';
    case 13:
      return 'K';
    case 12:
      return 'Q';
    case 11:
      return 'J';
    default:
      return String(rank);
  }
}

export function formatCardLabelBn(card: Card): string {
  const suit = SUIT_INFO[card.suit];
  return `${suit.nameBn} ${formatRank(card.rank)} (${suit.symbol})`;
}

export function getNextClockwiseSeat(seat: SeatId): SeatId {
  const idx = CLOCKWISE_SEATS.indexOf(seat);
  return CLOCKWISE_SEATS[(idx + 1) % CLOCKWISE_SEATS.length];
}

/**
 * Returns the 4-seat clockwise sequence starting immediately AFTER the dealer
 * and ending with the dealer.
 */
export function getClockwiseOrderAfterDealer(dealerSeat: SeatId): SeatId[] {
  const startIdx = (CLOCKWISE_SEATS.indexOf(dealerSeat) + 1) % 4;
  return [
    CLOCKWISE_SEATS[startIdx],
    CLOCKWISE_SEATS[(startIdx + 1) % 4],
    CLOCKWISE_SEATS[(startIdx + 2) % 4],
    CLOCKWISE_SEATS[(startIdx + 3) % 4],
  ];
}

export function getOppositeTeam(team: TeamId): TeamId {
  return team === 'X' ? 'Y' : 'X';
}

export function getPartnerSeat(seat: SeatId): SeatId {
  switch (seat) {
    case 'south':
      return 'north';
    case 'north':
      return 'south';
    case 'west':
      return 'east';
    case 'east':
      return 'west';
  }
}

export function createStandardDeck(): Card[] {
  const deck: Card[] = [];
  for (const suit of SUIT_ORDER) {
    for (const rank of RANKS) {
      deck.push({
        id: `${suit}-${rank}`,
        suit,
        rank,
      });
    }
  }
  return deck;
}

/**
 * Unbiased Fisher-Yates shuffle using Web Crypto when available.
 */
export function shuffleDeck(cards: Card[]): Card[] {
  const copy = [...cards];
  const randomUnit = (): number => {
    if (typeof crypto !== 'undefined' && typeof crypto.getRandomValues === 'function') {
      const buf = new Uint32Array(1);
      crypto.getRandomValues(buf);
      return buf[0] / 0x100000000;
    }
    return Math.random();
  };

  for (let i = copy.length - 1; i > 0; i--) {
    const j = Math.floor(randomUnit() * (i + 1));
    [copy[i], copy[j]] = [copy[j], copy[i]];
  }
  return copy;
}

/**
 * Sorts a hand by alternating Suit (♠ ♥ ♣ ♦) and Rank descending (A -> 2).
 */
export function sortHand(cards: Card[]): Card[] {
  return [...cards].sort((a, b) => {
    const suitDiff = SUIT_ORDER.indexOf(a.suit) - SUIT_ORDER.indexOf(b.suit);
    if (suitDiff !== 0) return suitDiff;
    return b.rank - a.rank;
  });
}
