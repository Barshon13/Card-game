export type Suit = 'spades' | 'hearts' | 'clubs' | 'diamonds';

export type Rank =
  | 2
  | 3
  | 4
  | 5
  | 6
  | 7
  | 8
  | 9
  | 10
  | 11 // J
  | 12 // Q
  | 13 // K
  | 14; // A

export interface Card {
  id: string; // e.g., "spades-14"
  suit: Suit;
  rank: Rank;
}

/**
 * Clockwise seating order around the table:
 * Bottom (South) -> Left (West) -> Top (North) -> Right (East)
 */
export type SeatId = 'south' | 'west' | 'north' | 'east';

export type TeamId = 'X' | 'Y';

export interface PlayerMeta {
  seat: SeatId;
  nameBn: string;
  shortNameBn: string;
  team: TeamId;
  isHuman: boolean;
}

export interface BidEntry {
  seat: SeatId;
  action: 'bid' | 'pass';
  amount?: number; // 7..13 when action === 'bid'
  isAutoSeven?: boolean;
}

export type GamePhase =
  | 'TITLE'
  | 'DEALING_WAVE_1' // Phase 1: 5 cards each
  | 'BIDDING' // Phase 2: 7..13 or Pass, clockwise after Dealer, Auto-7 for Dealer
  | 'HIDE_TRUMP' // Phase 3: Highest bidder hides 1 card from 5-card hand
  | 'DEALING_WAVE_2' // Phase 4a: 4 more cards each
  | 'DEALING_PAUSE' // Brief pause between Wave 2 and Wave 3
  | 'DEALING_WAVE_3' // Phase 4b: Final 4 cards each (total 13 per player)
  | 'TRICK_PLAY' // Tricks 1..13 active play
  | 'TRICK_RESOLVING' // 600ms hold + collapse & sweep of completed 4-card trick
  | 'ROUND_SUMMARY' // End of 13 tricks — Bid-vs-5 scoring & history modal
  | 'MATCH_END'; // Target reached with a clear winner — winner screen, no Next Round

export type TrumpRevealStage = 'none' | 'hidden' | 'flipping' | 'gliding_back' | 'returned';

export interface TrumpState {
  hiddenCard: Card | null;
  hiddenBy: SeatId | null;
  isRevealed: boolean;
  revealedBy: SeatId | null;
  revealStage: TrumpRevealStage;
  /** True while the card is mid-flip or gliding back into the bidder's hand */
  isAnimatingReveal: boolean;
  /** True while the hidden card physically sits in the center slot (false once returned to bidder) */
  cardInCenterSlot: boolean;
  suit: Suit | null;
}

export interface TrickPlay {
  seat: SeatId;
  card: Card;
}

export interface DealFlightAnimation {
  id: number;
  toSeat: SeatId;
  spinDeg: number;
}

export interface RoundTargets {
  callingTeam: TeamId | null;
  oppositeTeam: TeamId | null;
  callingTarget: number | null; // B (7..13)
  oppositeTarget: number | null; // Fixed 5
}

export interface RoundScoreResult {
  callingTeam: TeamId;
  oppositeTeam: TeamId;
  bid: number;
  callingTricks: number;
  oppositeTricks: number;
  teamXDelta: number;
  teamYDelta: number;
  outcomeCase: 'CALLING_FAILED' | 'OPPOSITE_FAILED' | 'BOTH_SUCCEEDED';
  headlineBn: string;
  detailBn: string;
}

export interface RoundHistoryEntry {
  roundNumber: number;
  dealerSeat: SeatId;
  callingTeam: TeamId;
  bid: number;
  trumpSuit: Suit | null;
  teamXTricks: number;
  teamYTricks: number;
  teamXDelta: number;
  teamYDelta: number;
  teamXTotal: number;
  teamYTotal: number;
  outcomeCase: RoundScoreResult['outcomeCase'];
}

export interface ToastNotice {
  id: number;
  textBn: string;
  accent?: 'gold' | 'emerald' | 'crimson';
}

export interface TrickResolutionBanner {
  winnerSeat: SeatId;
  winningTeam: TeamId;
  winningCardId: string;
  sweeping: boolean;
}

export interface LastTrickSnapshot {
  trickNumber: number;
  plays: TrickPlay[];
  winnerSeat: SeatId;
  winningCardId: string;
}

export interface ChatReactionEvent {
  id: number;
  seat: SeatId;
  text: string;
  timestamp: number;
}

export type MatchMode = 'OFFLINE' | 'PRIVATE';

export interface MatchIdentityConfig {
  mode: MatchMode;
  playerNames: Record<SeatId, string>;
  teamNames: Record<TeamId, string>;
}

export interface DakGameState {
  phase: GamePhase;
  matchMode: MatchMode;
  playerNames: Record<SeatId, string>;
  teamNames: Record<TeamId, string>;
  roundNumber: number;
  dealerSeat: SeatId;
  hands: Record<SeatId, Card[]>;
  remainingDeck: Card[];

  // Bidding state
  biddingOrder: SeatId[];
  currentBidderIndex: number; // 0..4
  bids: Partial<Record<SeatId, BidEntry>>;
  highestBid: number | null;
  highestBidder: SeatId | null;
  activeTurnSeat: SeatId | null;
  isAiThinking: boolean;

  // Trump state
  trump: TrumpState;

  // Trick-taking state (Tricks 1..13)
  trickNumber: number;
  trickLeader: SeatId | null;
  leadSuit: Suit | null;
  currentTrickPlays: TrickPlay[];
  lastCompletedTrick: LastTrickSnapshot | null;
  tableCards: Record<SeatId, Card | null>;
  trickResolution: TrickResolutionBanner | null;
  roundTricksWon: Record<TeamId, number>;
  /** Increments on team trick win to trigger score pill pulse animation */
  lastScoredTeam: { team: TeamId; pulseId: number } | null;

  // Persistent match scoring & history
  cumulativePoints: Record<TeamId, number>;
  lastRoundScore: RoundScoreResult | null;
  roundHistory: RoundHistoryEntry[];

  // Visual feedback
  statusBannerBn: string;
  toast: ToastNotice | null;
  dealFlights: DealFlightAnimation[];
  selectedCardId: string | null;
}
