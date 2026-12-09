import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { sfx } from './audio';
import { chooseAiHiddenTrumpCard, computeAiBidDecision } from './biddingAi';
import {
  createOfflinePlayerNames,
  createStandardDeck,
  getClockwiseOrderAfterDealer,
  getNextClockwiseSeat,
  getOppositeTeam,
  PLAYERS,
  shuffleDeck,
  sortHand,
} from './deck';
import {
  canTriggerShowTrump,
  computeAiTrickDecision,
  determineTrickWinner,
  getLegalCards,
} from './playAi';
import {
  GuestMove,
  MoveRejectReasonCode,
  networkManager,
  PeerConnectionStatus,
} from './networkManager';
import {
  DEFAULT_MATCH_TARGET_SCORE,
  DEFAULT_OFFLINE_TEAM_NAMES,
  MatchTargetScore,
  recordCareerRoundAndMatchStats,
  sanitizeMatchTargetScore,
} from './profileStorage';
import { calculateRoundScore, OPPOSITE_TEAM_FIXED_TARGET } from './scoring';
import { clearPersistedMatch, loadPersistedMatch, savePersistedMatch } from './storage';
import { toBnDigits } from './i18n';
import {
  Card,
  DakGameState,
  MatchIdentityConfig,
  RoundHistoryEntry,
  RoundTargets,
  SeatId,
} from './types';

export const TURN_TIMER_SECONDS = 20;
export const PRIVATE_TURN_SECONDS = TURN_TIMER_SECONDS;

export interface ActiveTurnTimer {
  seat: SeatId;
  secondsLeft: number;
  totalSeconds: number;
  startedAt?: number;
  turnKey?: string;
}

export interface SeatReactionDisplay {
  id: number;
  text: string;
}

function createEmptyHands(): Record<SeatId, Card[]> {
  return { south: [], west: [], north: [], east: [] };
}

function createEmptyTable(): Record<SeatId, Card | null> {
  return { south: null, west: null, north: null, east: null };
}

function formatPossessiveBn(name: string): string {
  const trimmed = name.trim();
  if (trimmed === 'আপনি') return 'আপনার';
  return `${trimmed}-এর`;
}

function getCleanTeamShortName(teamName: string): string {
  return teamName.replace(/\s*\([^)]*\)\s*$/, '').trim() || teamName;
}

function createInitialState(identity?: MatchIdentityConfig): DakGameState {
  const saved = loadPersistedMatch();
  const initialDealer: SeatId = saved?.nextDealerSeat ?? 'south';
  const defaultIdentity: MatchIdentityConfig = identity ?? {
    mode: 'OFFLINE',
    playerNames: createOfflinePlayerNames(PLAYERS.south.nameBn),
    teamNames: { ...DEFAULT_OFFLINE_TEAM_NAMES },
  };

  return {
    phase: 'TITLE',
    matchMode: defaultIdentity.mode,
    playerNames: { ...defaultIdentity.playerNames },
    teamNames: { ...defaultIdentity.teamNames },
    roundNumber: saved?.nextRoundNumber ?? 1,
    dealerSeat: initialDealer,
    hands: createEmptyHands(),
    remainingDeck: [],
    biddingOrder: getClockwiseOrderAfterDealer(initialDealer),
    currentBidderIndex: 0,
    bids: {},
    highestBid: null,
    highestBidder: null,
    activeTurnSeat: null,
    isAiThinking: false,
    trump: {
      hiddenCard: null,
      hiddenBy: null,
      isRevealed: false,
      revealedBy: null,
      revealStage: 'none',
      isAnimatingReveal: false,
      cardInCenterSlot: false,
      suit: null,
    },
    trickNumber: 0,
    trickLeader: null,
    leadSuit: null,
    currentTrickPlays: [],
    tableCards: createEmptyTable(),
    trickResolution: null,
    lastCompletedTrick: null,
    roundTricksWon: { X: 0, Y: 0 },
    lastScoredTeam: null,
    cumulativePoints: saved?.cumulativePoints ?? { X: 0, Y: 0 },
    lastRoundScore: null,
    roundHistory: saved?.roundHistory ?? [],
    statusBannerBn: 'ডাক খেলার জন্য প্রস্তুত',
    toast: null,
    dealFlights: [],
    selectedCardId: null,
  };
}

/**
 * Host-side validation for one incoming guest move, against the host's own
 * game state. Returns null when the move is legal, otherwise the rejection
 * reason (Bengali, shown to the guest). The caller must apply NOTHING when
 * a rejection is returned — no state change, only the reason sent back.
 * Mirrors the guards already inside submitBidAction / playCard /
 * triggerShowTrump / commitHiddenTrump, but as a pure pre-check so the host
 * can tell a legal move from an illegal one before applying it.
 */
function validateGuestMove(
  move: GuestMove,
  gameState: DakGameState
): { code: MoveRejectReasonCode; reasonBn: string } | null {
  const room = networkManager.getRoomState();
  if (!room || room.roomCode !== move.roomCode) {
    return { code: 'NOT_A_PLAYER_SEAT', reasonBn: 'রুমটি আর খোলা নেই' };
  }
  const seatState = room.seats[move.seat];
  if (!seatState || seatState.isBot || seatState.playerId !== move.senderId) {
    return { code: 'NOT_A_PLAYER_SEAT', reasonBn: 'এই আসন থেকে চাল দেওয়া যাবে না' };
  }
  if (seatState.isHost) {
    return { code: 'NOT_A_PLAYER_SEAT', reasonBn: 'হোস্ট নিজে চাল পাঠাতে পারে না' };
  }
  const hand = gameState.hands[move.seat];

  if (move.kind === 'bid') {
    if (gameState.phase !== 'BIDDING') {
      return { code: 'NOT_IN_BIDDING', reasonBn: 'এখন ডাকের পালা নয়' };
    }
    const expectedSeat = gameState.biddingOrder[gameState.currentBidderIndex];
    if (expectedSeat !== move.seat) {
      return { code: 'NOT_YOUR_TURN', reasonBn: 'এখন আপনার ডাকের পালা নয়' };
    }
    if (move.amount === undefined) {
      // Pass — forbidden only for the dealer when everyone else passed.
      if (gameState.currentBidderIndex === 3 && gameState.highestBid === null) {
        return { code: 'PASS_NOT_ALLOWED', reasonBn: 'সবাই পাস করেছে — ডিলারকে ৭ ডাকতেই হবে' };
      }
      return null;
    }
    const minLegal = gameState.highestBid === null ? 7 : gameState.highestBid + 1;
    if (move.amount < minLegal || move.amount > 13) {
      return {
        code: 'ILLEGAL_BID',
        reasonBn: `ডাক ${toBnDigits(minLegal)}–${toBnDigits(13)} এর মধ্যে হতে হবে`,
      };
    }
    return null;
  }

  if (move.kind === 'play_card') {
    if (gameState.phase !== 'TRICK_PLAY') {
      return { code: 'NOT_IN_TRICK_PLAY', reasonBn: 'এখন তাস খেলার পালা নয়' };
    }
    if (gameState.activeTurnSeat !== move.seat) {
      return { code: 'NOT_YOUR_TURN', reasonBn: 'এখন আপনার চালের পালা নয়' };
    }
    if (gameState.trump.isAnimatingReveal) {
      return { code: 'NOT_IN_TRICK_PLAY', reasonBn: 'তুরুপ দেখানো হচ্ছে — একটু অপেক্ষা করুন' };
    }
    if (!move.cardId) {
      return { code: 'UNKNOWN_MOVE', reasonBn: 'চালটি বোঝা যায়নি' };
    }
    if (!hand.some((c) => c.id === move.cardId)) {
      return { code: 'CARD_NOT_IN_HAND', reasonBn: 'এই তাসটি আপনার হাতে নেই' };
    }
    const legal = getLegalCards(hand, gameState.leadSuit);
    if (!legal.some((c) => c.id === move.cardId)) {
      return { code: 'ILLEGAL_CARD', reasonBn: 'এই তাসটি এখন খেলা যাবে না — রং মেলাতে হবে' };
    }
    return null;
  }

  if (move.kind === 'show_trump') {
    if (gameState.phase !== 'TRICK_PLAY') {
      return { code: 'NOT_IN_TRICK_PLAY', reasonBn: 'এখন তাস খেলার পালা নয়' };
    }
    if (gameState.activeTurnSeat !== move.seat) {
      return { code: 'NOT_YOUR_TURN', reasonBn: 'এখন আপনার চালের পালা নয়' };
    }
    if (
      !canTriggerShowTrump({
        hand,
        leadSuit: gameState.leadSuit,
        trump: gameState.trump,
      })
    ) {
      return { code: 'TRUMP_NOT_SHOWABLE', reasonBn: 'এখন তুরুপ দেখানো যাবে না' };
    }
    return null;
  }

  // hide_trump
  if (gameState.phase !== 'HIDE_TRUMP') {
    return { code: 'NOT_IN_HIDE_TRUMP', reasonBn: 'এখন তুরুপ লুকানোর পালা নয়' };
  }
  if (gameState.highestBidder !== move.seat) {
    return { code: 'NOT_YOUR_TURN', reasonBn: 'শুধু সর্বোচ্চ ডাকদাতাই তুরুপ লুকাতে পারে' };
  }
  if (!move.cardId) {
    return { code: 'UNKNOWN_MOVE', reasonBn: 'চালটি বোঝা যায়নি' };
  }
  if (!hand.some((c) => c.id === move.cardId)) {
    return { code: 'CARD_NOT_IN_HAND', reasonBn: 'এই তাসটি আপনার হাতে নেই' };
  }
  return null;
}

export function useDakGame(
  initialIdentity?: MatchIdentityConfig,
  matchTargetScore: MatchTargetScore = DEFAULT_MATCH_TARGET_SCORE
) {
  const [state, setState] = useState<DakGameState>(() => createInitialState(initialIdentity));
  const [isMuted, setIsMuted] = useState<boolean>(() => sfx.isMuted());
  const [seatReactions, setSeatReactions] = useState<
    Partial<Record<SeatId, SeatReactionDisplay>>
  >({});
  const [turnTimer, setTurnTimer] = useState<ActiveTurnTimer | null>(null);
  const [peerConnectionStatus, setPeerConnectionStatus] = useState<
    Record<SeatId, PeerConnectionStatus>
  >({
    south: 'connected',
    west: 'connected',
    north: 'connected',
    east: 'connected',
  });

  const timersRef = useRef<number[]>([]);
  const reactionTimersRef = useRef<Partial<Record<SeatId, number>>>({});
  const reactionCounterRef = useRef<number>(0);
  const prevReconnectingRef = useRef<boolean>(false);
  const sessionIdRef = useRef<number>(0);
  const flightCounterRef = useRef<number>(0);
  const toastCounterRef = useRef<number>(0);
  const pulseCounterRef = useRef<number>(0);
  const stateRef = useRef<DakGameState>(state);
  stateRef.current = state;
  const matchTargetScoreRef = useRef<number>(sanitizeMatchTargetScore(matchTargetScore));
  matchTargetScoreRef.current = sanitizeMatchTargetScore(matchTargetScore);
  const offlineUndoSnapshotRef = useRef<DakGameState | null>(null);
  const [hasUsedOfflineUndo, setHasUsedOfflineUndo] = useState<boolean>(false);
  const [canOfferOfflineUndo, setCanOfferOfflineUndo] = useState<boolean>(false);

  // PRIVATE guest → host move in flight: set when a tap is sent to the host,
  // cleared by the host's accept/reject (or by the 15s no-answer timeout).
  // While set, the turn UI stays exactly as it was — the guest never applies
  // its own move locally — and further taps are ignored until it clears.
  const [pendingRemoteMove, setPendingRemoteMove] = useState<{
    moveId: string;
    kind: GuestMove['kind'];
    labelBn: string;
  } | null>(null);
  const [remoteMoveError, setRemoteMoveError] = useState<{
    moveId: string;
    reasonBn: string;
  } | null>(null);
  const pendingRemoteMoveRef = useRef<typeof pendingRemoteMove>(null);
  const remoteMoveTimeoutRef = useRef<number | null>(null);

  const clearAllTimers = useCallback(() => {
    timersRef.current.forEach((id) => window.clearTimeout(id));
    timersRef.current = [];
  }, []);

  const schedule = useCallback((fn: () => void, delayMs: number, expectedSession: number) => {
    const id = window.setTimeout(() => {
      if (sessionIdRef.current !== expectedSession) return;
      fn();
    }, delayMs);
    timersRef.current.push(id);
    return id;
  }, []);

  const toastTimerRef = useRef<number | null>(null);

  const showToast = useCallback(
    (textBn: string, accent: 'gold' | 'emerald' | 'crimson' = 'gold', durationMs = 2200) => {
      const session = sessionIdRef.current;
      if (toastTimerRef.current !== null) {
        window.clearTimeout(toastTimerRef.current);
        toastTimerRef.current = null;
      }
      toastCounterRef.current += 1;
      const id = toastCounterRef.current;
      setState((prev) => ({ ...prev, toast: { id, textBn, accent } }));
      toastTimerRef.current = schedule(
        () => {
          toastTimerRef.current = null;
          setState((prev) => (prev.toast?.id === id ? { ...prev, toast: null } : prev));
        },
        durationMs,
        session
      );
    },
    [schedule]
  );

  const clearPendingRemoteMove = useCallback(() => {
    if (remoteMoveTimeoutRef.current !== null) {
      window.clearTimeout(remoteMoveTimeoutRef.current);
      remoteMoveTimeoutRef.current = null;
    }
    pendingRemoteMoveRef.current = null;
    setPendingRemoteMove(null);
  }, []);

  const dismissRemoteMoveError = useCallback(() => {
    setRemoteMoveError(null);
  }, []);

  /**
   * PRIVATE guest path: route one local tap to the host instead of applying
   * it locally. Returns true when the tap was consumed as a remote move (or
   * dropped because one is already in flight); false when the caller should
   * apply it locally (OFFLINE mode, or this client is the host). The seat
   * always comes from the room roster — App.tsx passes hardcoded 'south' for
   * every tap, which is only correct for the host, so it is ignored here.
   * While a move is in flight the turn UI is untouched: the guest's board
   * only changes when the host's sanitized-state broadcast arrives.
   */
  const sendRemoteMoveIfGuest = useCallback(
    (params: {
      kind: GuestMove['kind'];
      amount?: number;
      cardId?: string;
      labelBn: string;
    }): boolean => {
      const curr = stateRef.current;
      if (curr.matchMode !== 'PRIVATE' || networkManager.isLocalHost()) return false;
      // One move in flight at a time: extra taps while waiting are ignored
      // so the host never sees a duplicate of the same turn action.
      if (pendingRemoteMoveRef.current) return true;
      const seat = networkManager.getLocalSeatId() ?? 'south';
      const sent = networkManager.sendGuestMove({
        seat,
        kind: params.kind,
        amount: params.amount,
        cardId: params.cardId,
      });
      if (!sent) {
        const reasonBn = 'চাল পাঠানো যায়নি — আবার চেষ্টা করুন';
        setRemoteMoveError({ moveId: 'local', reasonBn });
        showToast(reasonBn, 'crimson', 3000);
        return true;
      }
      const pending = { moveId: sent.moveId, kind: sent.kind, labelBn: params.labelBn };
      pendingRemoteMoveRef.current = pending;
      setPendingRemoteMove(pending);
      setRemoteMoveError(null);
      remoteMoveTimeoutRef.current = window.setTimeout(() => {
        remoteMoveTimeoutRef.current = null;
        if (pendingRemoteMoveRef.current?.moveId !== sent.moveId) return;
        pendingRemoteMoveRef.current = null;
        setPendingRemoteMove(null);
        const reasonBn = 'হোস্টের কাছ থেকে সাড়া পাওয়া যায়নি — আবার চেষ্টা করুন';
        setRemoteMoveError({ moveId: sent.moveId, reasonBn });
        showToast(reasonBn, 'crimson', 3000);
      }, 15000);
      return true;
    },
    [showToast]
  );

  const triggerSeatReaction = useCallback((seat: SeatId, text: string) => {
    const existing = reactionTimersRef.current[seat];
    if (existing !== undefined) {
      window.clearTimeout(existing);
    }
    reactionCounterRef.current += 1;
    const id = reactionCounterRef.current;
    setSeatReactions((prev) => ({ ...prev, [seat]: { id, text } }));
    reactionTimersRef.current[seat] = window.setTimeout(() => {
      setSeatReactions((prev) => {
        if (prev[seat]?.id !== id) return prev;
        const next = { ...prev };
        delete next[seat];
        return next;
      });
      delete reactionTimersRef.current[seat];
    }, 2500);
  }, []);

  const sendReaction = useCallback(
    (text: string) => {
      sfx.unlock();
      sfx.playCardTap();
      triggerSeatReaction('south', text);

      const curr = stateRef.current;
      if (curr.matchMode === 'PRIVATE') {
        networkManager.sendChatReaction('south', text);
        return;
      }

      // Smart offline bot reply occasionally when user chats
      if (curr.phase !== 'TITLE' && Math.random() < 0.65) {
        const session = sessionIdRef.current;
        const replySeat: SeatId = text.includes('Trump') ? 'north' : Math.random() < 0.5 ? 'north' : 'west';
        const replyText = text.includes('Hurry')
          ? '😎'
          : text.includes('Trump')
            ? '🔥'
            : text.includes('Nice')
              ? '😎'
              : '😂';
        schedule(
          () => {
            triggerSeatReaction(replySeat, replyText);
          },
          780,
          session
        );
      }
    },
    [schedule, triggerSeatReaction]
  );

  useEffect(() => {
    const unsubReactions = networkManager.subscribeChatReactions((incoming) => {
      if (incoming.senderId === networkManager.localPlayerId) return;
      triggerSeatReaction(incoming.seat, incoming.text);
    });
    const unsubConn = networkManager.subscribeConnectionStatus((statusMap) => {
      setPeerConnectionStatus(statusMap);
      const anyReconnecting = (Object.values(statusMap) as PeerConnectionStatus[]).some(
        (s) => s === 'reconnecting'
      );
      if (
        anyReconnecting &&
        !prevReconnectingRef.current &&
        stateRef.current.matchMode === 'PRIVATE' &&
        stateRef.current.phase !== 'TITLE'
      ) {
        showToast('পুনরায় কানেক্ট হচ্ছে...', 'crimson', 2400);
      }
      prevReconnectingRef.current = anyReconnecting;
    });

    return () => {
      unsubReactions();
      unsubConn();
      clearAllTimers();
      (Object.values(reactionTimersRef.current) as (number | undefined)[]).forEach((t) => {
        if (t !== undefined) window.clearTimeout(t);
      });
    };
  }, [clearAllTimers, showToast, triggerSeatReaction]);

  const toggleMute = useCallback(() => {
    const next = !sfx.isMuted();
    sfx.setMuted(next);
    setIsMuted(next);
    if (!next) {
      sfx.unlock();
      sfx.playCardTap();
    }
  }, []);

  /**
   * Rapid 60fps flying deal helper:
   * Spawns concurrent spinning cards from the central deck stack toward all 4 seats clockwise.
   */
  const runDealWave = useCallback(
    (params: {
      dealerSeat: SeatId;
      cardsPerPlayer: number;
      stepMs: number;
      session: number;
      onComplete: () => void;
    }) => {
      const { dealerSeat, cardsPerPlayer, stepMs, session, onComplete } = params;
      const dealOrder = getClockwiseOrderAfterDealer(dealerSeat);
      const totalCards = cardsPerPlayer * 4;

      for (let step = 0; step < totalCards; step++) {
        const targetSeat = dealOrder[step % 4];
        const spinDeg = (step % 2 === 0 ? 1 : -1) * (10 + (step % 3) * 2.5);

        schedule(
          () => {
            sfx.playCardDeal((step % 4) * 0.45);
            flightCounterRef.current += 1;
            const flightId = flightCounterRef.current;

            setState((prev) => {
              if (prev.remainingDeck.length === 0) return prev;
              const [dealtCard, ...restDeck] = prev.remainingDeck;
              const nextSeatHand =
                targetSeat === 'south'
                  ? sortHand([...prev.hands.south, dealtCard])
                  : [...prev.hands[targetSeat], dealtCard];

              return {
                ...prev,
                remainingDeck: restDeck,
                hands: {
                  ...prev.hands,
                  [targetSeat]: nextSeatHand,
                },
                dealFlights: [
                  ...prev.dealFlights.slice(-5),
                  { id: flightId, toSeat: targetSeat, spinDeg },
                ],
              };
            });

            // Clean up finished flight entry after animation settles
            schedule(
              () => {
                setState((prev) => ({
                  ...prev,
                  dealFlights: prev.dealFlights.filter((f) => f.id !== flightId),
                }));
              },
              320,
              session
            );
          },
          step * stepMs,
          session
        );
      }

      schedule(onComplete, totalCards * stepMs + 280, session);
    },
    [schedule]
  );

  /**
   * Keeps Offline usernames & team names synchronized whenever profile or settings change.
   */
  const syncOfflineIdentity = useCallback((identity: MatchIdentityConfig) => {
    setState((prev) => {
      if (prev.matchMode === 'PRIVATE' && prev.phase !== 'TITLE') return prev;
      return {
        ...prev,
        playerNames: { ...identity.playerNames },
        teamNames: { ...identity.teamNames },
      };
    });
  }, []);

  /**
   * Starts Phase 1 (First Deal - 5 Cards) for a given round & dealer.
   */
  const beginRoundDeal = useCallback(
    (
      dealerSeat: SeatId,
      roundNumber: number,
      keepMatchData: boolean,
      identityOverride?: MatchIdentityConfig
    ) => {
      sfx.unlock();
      clearAllTimers();
      sessionIdRef.current += 1;
      const session = sessionIdRef.current;

      const activeMode = identityOverride?.mode ?? stateRef.current.matchMode;
      if (!keepMatchData && activeMode === 'OFFLINE') {
        clearPersistedMatch();
      }

      const shuffled = shuffleDeck(createStandardDeck());
      const biddingOrder = getClockwiseOrderAfterDealer(dealerSeat);

      setState((prev) => {
        const nextIdentity: MatchIdentityConfig = identityOverride ?? {
          mode: prev.matchMode,
          playerNames: prev.playerNames,
          teamNames: prev.teamNames,
        };
        return {
          ...createInitialState(nextIdentity),
          phase: 'DEALING_WAVE_1',
          roundNumber,
          dealerSeat,
          remainingDeck: shuffled,
          biddingOrder,
          cumulativePoints: keepMatchData ? prev.cumulativePoints : { X: 0, Y: 0 },
          roundHistory: keepMatchData ? prev.roundHistory : [],
          statusBannerBn: `রাউন্ড ${roundNumber} · প্রথম ৫টি করে তাস দেওয়া হচ্ছে...`,
        };
      });

      // Phase 1: Deal 5 cards to each player (20 cards total)
      runDealWave({
        dealerSeat,
        cardsPerPlayer: 5,
        stepMs: 68,
        session,
        onComplete: () => {
          setState((prev) => {
            const first = prev.biddingOrder[0];
            return {
              ...prev,
              phase: 'BIDDING',
              currentBidderIndex: 0,
              activeTurnSeat: first,
              dealFlights: [],
              statusBannerBn: '',
            };
          });
        },
      });
    },
    [clearAllTimers, runDealWave]
  );

  const startOrContinueMatch = useCallback(
    (offlineIdentity?: MatchIdentityConfig) => {
      const saved = loadPersistedMatch();
      const curr = stateRef.current;
      const isReturningFromPrivate = curr.matchMode === 'PRIVATE';

      const dealer = isReturningFromPrivate
        ? saved?.nextDealerSeat ?? 'south'
        : curr.dealerSeat;
      const round = isReturningFromPrivate
        ? saved?.nextRoundNumber ?? 1
        : curr.roundNumber;
      const hasHistory = isReturningFromPrivate
        ? (saved?.roundHistory.length ?? 0) > 0
        : curr.roundHistory.length > 0;

      if (isReturningFromPrivate && saved) {
        setState((prev) => ({
          ...prev,
          cumulativePoints: saved.cumulativePoints,
          roundHistory: saved.roundHistory,
        }));
      }

      beginRoundDeal(dealer, round, hasHistory, offlineIdentity);
    },
    [beginRoundDeal]
  );

  const startPrivateMatch = useCallback(
    (privateIdentity: MatchIdentityConfig) => {
      // PRIVATE: only the host deals (and broadcasts hands/state). A non-host
      // dealing locally would shuffle a different deck on every device.
      // Non-hosts just enter PRIVATE mode and wait for the host's first
      // sanitized state + private hand (see the effect above).
      if (!networkManager.isLocalHost()) {
        setState((prev) => ({
          ...prev,
          matchMode: 'PRIVATE',
          playerNames: { ...privateIdentity.playerNames },
          teamNames: { ...privateIdentity.teamNames },
        }));
        return;
      }
      beginRoundDeal('south', 1, false, privateIdentity);
    },
    [beginRoundDeal]
  );

  const resetMatch = useCallback(
    (initialDealer: SeatId = 'south') => {
      beginRoundDeal(initialDealer, 1, false);
    },
    [beginRoundDeal]
  );

  /**
   * Clears saved scores & history while staying cleanly on the Home Lobby screen.
   */
  const resetSavedProgressOnly = useCallback(() => {
    clearAllTimers();
    sessionIdRef.current += 1;
    clearPersistedMatch();
    setState((prev) =>
      createInitialState({
        mode: 'OFFLINE',
        playerNames: prev.playerNames,
        teamNames: prev.teamNames,
      })
    );
  }, [clearAllTimers]);

  const startNextRound = useCallback(() => {
    const curr = stateRef.current;
    if (curr.phase === 'MATCH_END') return;
    const nextDealer = getNextClockwiseSeat(curr.dealerSeat);
    const nextRound = curr.roundNumber + 1;
    beginRoundDeal(nextDealer, nextRound, true);
  }, [beginRoundDeal]);

  const returnToTitle = useCallback(
    (offlineIdentity?: MatchIdentityConfig) => {
      clearAllTimers();
      sessionIdRef.current += 1;
      const saved = loadPersistedMatch();
      setState((prev) => {
        const nextIdentity: MatchIdentityConfig = offlineIdentity ?? {
          mode: 'OFFLINE',
          playerNames: prev.playerNames,
          teamNames: prev.teamNames,
        };
        if (prev.matchMode === 'PRIVATE') {
          networkManager.leaveRoom();
          return createInitialState(nextIdentity);
        }
        if (prev.phase === 'MATCH_END') {
          // Finished match: start clean on the lobby, do not carry its totals/history.
          return createInitialState(nextIdentity);
        }
        return {
          ...createInitialState(nextIdentity),
          cumulativePoints: saved?.cumulativePoints ?? prev.cumulativePoints,
          roundHistory: saved?.roundHistory ?? prev.roundHistory,
          roundNumber:
            prev.phase === 'ROUND_SUMMARY' ? prev.roundNumber + 1 : prev.roundNumber,
          dealerSeat:
            prev.phase === 'ROUND_SUMMARY'
              ? getNextClockwiseSeat(prev.dealerSeat)
              : prev.dealerSeat,
        };
      });
    },
    [clearAllTimers]
  );

  /**
   * Advances to Phase 3 (Hidden Trump) once bidding completes.
   */
  const transitionToHideTrump = useCallback(
    (session: number) => {
      schedule(
        () => {
          const snap = stateRef.current;
          const winnerSeat = snap.highestBidder ?? snap.dealerSeat;
          const winnerMeta = PLAYERS[winnerSeat];
          const isHumanWinner = winnerMeta.isHuman;

          setState((prev) => ({
            ...prev,
            phase: 'HIDE_TRUMP',
            activeTurnSeat: winnerSeat,
            isAiThinking: !isHumanWinner,
            selectedCardId: null,
            statusBannerBn: '',
          }));
        },
        680,
        session
      );
    },
    [schedule]
  );

  /**
   * Records a bid or pass from the current bidder and advances bidding clockwise.
   */
  const submitBidAction = useCallback(
    (seat: SeatId, action: 'bid' | 'pass', amount?: number) => {
      const session = sessionIdRef.current;

      // PRIVATE guest: send the bid/pass to the host instead of applying it
      // locally (see sendRemoteMoveIfGuest).
      if (
        sendRemoteMoveIfGuest({
          kind: 'bid',
          amount: action === 'bid' ? amount : undefined,
          labelBn: action === 'bid' ? `${amount ?? 7} ডাক` : 'পাস',
        })
      ) {
        return;
      }

      setState((prev) => {
        if (prev.phase !== 'BIDDING') return prev;
        const expectedSeat = prev.biddingOrder[prev.currentBidderIndex];
        if (expectedSeat !== seat) return prev;

        const isForcedAutoSeven =
          action === 'bid' &&
          amount === 7 &&
          prev.currentBidderIndex === 3 &&
          prev.highestBid === null;

        if (action === 'bid') {
          const minLegal = prev.highestBid === null ? 7 : prev.highestBid + 1;
          if (amount === undefined || amount < minLegal || amount > 13) {
            return prev;
          }
          if (isForcedAutoSeven) {
            sfx.playAutoSeven();
          } else {
            sfx.playBidCall(amount);
          }
        } else {
          if (prev.currentBidderIndex === 3 && prev.highestBid === null) {
            return prev;
          }
          sfx.playBidPass();
        }

        const nextHighestBid = action === 'bid' ? amount! : prev.highestBid;
        const nextHighestBidder = action === 'bid' ? seat : prev.highestBidder;
        const nextBids = {
          ...prev.bids,
          [seat]: { seat, action, amount, isAutoSeven: isForcedAutoSeven || undefined },
        };

        const nextIndex = prev.currentBidderIndex + 1;
        const bidderName = prev.playerNames[seat];

        if (nextIndex >= 4) {
          const finalWinner = nextHighestBidder ?? prev.dealerSeat;
          const finalBid = nextHighestBid ?? 7;
          const winnerTeam = PLAYERS[finalWinner].team;
          const winnerName = prev.playerNames[finalWinner];
          const winnerTeamName = prev.teamNames[winnerTeam];
          transitionToHideTrump(session);

          return {
            ...prev,
            bids: nextBids,
            highestBid: finalBid,
            highestBidder: finalWinner,
            currentBidderIndex: 4,
            activeTurnSeat: null,
            isAiThinking: false,
            statusBannerBn: `${winnerName} ${finalBid} ডাক দিয়েছে · ডাক টিম: ${winnerTeamName}`,
          };
        }

        const nextSeat = prev.biddingOrder[nextIndex];
        return {
          ...prev,
          bids: nextBids,
          highestBid: nextHighestBid,
          highestBidder: nextHighestBidder,
          currentBidderIndex: nextIndex,
          activeTurnSeat: nextSeat,
          isAiThinking: false,
          statusBannerBn:
            action === 'bid'
              ? `${bidderName} ${toBnDigits(amount ?? 7)} ডাক দিয়েছে · এখন ${formatPossessiveBn(prev.playerNames[nextSeat])} পালা`
              : `${bidderName} পাস করেছে · এখন ${formatPossessiveBn(prev.playerNames[nextSeat])} পালা`,
        };
      });
    },
    [transitionToHideTrump, sendRemoteMoveIfGuest]
  );

  /**
   * PRIVATE matches: a seat is a bot iff the room roster says so (2_HUMANS_2_BOTS
   * marks north/east as bots; 4_HUMANS marks none). OFFLINE: the static PLAYERS
   * table decides. Never consult PLAYERS alone in PRIVATE — it cannot see the
   * room roster, so it would treat remote humans (west/north/east) as bots.
   */
  const isBotSeatInCurrentMatch = useCallback((seat: SeatId): boolean => {
    const curr = stateRef.current;
    if (curr.matchMode === 'PRIVATE') {
      const room = networkManager.getRoomState();
      const seatState = room?.seats[seat];
      if (seatState) return seatState.isBot;
      return seat !== networkManager.getLocalSeatId(room);
    }
    return !PLAYERS[seat].isHuman;
  }, []);

  /**
   * Drives Auto-7 rule and AI bidding turns during Phase 2.
   */
  useEffect(() => {
    if (state.phase !== 'BIDDING') return;
    if (state.currentBidderIndex >= 4) return;

    const session = sessionIdRef.current;
    const currentSeat = state.biddingOrder[state.currentBidderIndex];

    // AUTO-7 RULE: First 3 players passed -> If AI is Dealer, auto-assign 7 after brief pause;
    // If Human is Dealer, let the Bidding Panel open with Pass disabled and 7 highlighted!
    if (state.currentBidderIndex === 3 && state.highestBid === null) {
      if (!isBotSeatInCurrentMatch(currentSeat)) {
        return;
      }

      const timerId = schedule(
        () => {
          sfx.playAutoSeven();
          setState((prev) => {
            if (prev.phase !== 'BIDDING' || prev.currentBidderIndex !== 3 || prev.highestBid !== null) {
              return prev;
            }
            const dealerName = prev.playerNames[currentSeat];
            return {
              ...prev,
              bids: {
                ...prev.bids,
                [currentSeat]: {
                  seat: currentSeat,
                  action: 'bid',
                  amount: 7,
                  isAutoSeven: true,
                },
              },
              highestBid: 7,
              highestBidder: currentSeat,
              currentBidderIndex: 4,
              activeTurnSeat: null,
              isAiThinking: false,
              statusBannerBn: `সবাই পাস করেছে · অটো-৭ নিয়মে ডিলার ${dealerName} ৭ ডাক দিয়েছে`,
            };
          });
          transitionToHideTrump(session);
        },
        740,
        session
      );

      return () => window.clearTimeout(timerId);
    }

    if (state.matchMode === 'PRIVATE' && !networkManager.isLocalHost()) {
      return;
    }
    if (!isBotSeatInCurrentMatch(currentSeat)) {
      return;
    }

    setState((prev) => (prev.isAiThinking ? prev : { ...prev, isAiThinking: true }));

    // Paced 700ms–900ms bot decision window so clockwise flow is easy to follow
    const botThinkDelayMs = 730 + ((state.currentBidderIndex * 57 + state.roundNumber * 31) % 165);

    const aiTimer = schedule(
      () => {
        const decision = computeAiBidDecision({
          seat: currentSeat,
          hand: state.hands[currentSeat],
          currentHighestBid: state.highestBid,
          currentHighestBidder: state.highestBidder,
        });

        if (decision.action === 'bid') {
          submitBidAction(currentSeat, 'bid', decision.amount);
        } else {
          submitBidAction(currentSeat, 'pass');
        }
      },
      botThinkDelayMs,
      session
    );

    return () => window.clearTimeout(aiTimer);
  }, [
    state.phase,
    state.currentBidderIndex,
    state.biddingOrder,
    state.highestBid,
    state.highestBidder,
    state.hands,
    state.roundNumber,
    schedule,
    submitBidAction,
    transitionToHideTrump,
  ]);

  /**
   * Phase 4: Second & Third Deal (4 + 4 cards), then transitions directly into Trick 1 Play!
   */
  const runSecondAndThirdDeal = useCallback(
    (dealerSeat: SeatId, session: number) => {
      setState((prev) => ({
        ...prev,
        phase: 'DEALING_WAVE_2',
        activeTurnSeat: null,
        isAiThinking: false,
        statusBannerBn: 'দ্বিতীয় ভাগ · সবাইকে আরও ৪টি করে তাস দেওয়া হচ্ছে...',
      }));

      runDealWave({
        dealerSeat,
        cardsPerPlayer: 4,
        stepMs: 60,
        session,
        onComplete: () => {
          setState((prev) => ({
            ...prev,
            phase: 'DEALING_PAUSE',
            dealFlights: [],
            statusBannerBn: 'দ্বিতীয় ভাগ সম্পন্ন · শেষ ৪টি করে তাস দেওয়া হচ্ছে...',
          }));

          schedule(
            () => {
              setState((prev) => ({
                ...prev,
                phase: 'DEALING_WAVE_3',
                statusBannerBn: 'শেষ ভাগ · চূড়ান্ত ৪টি করে তাস দেওয়া হচ্ছে...',
              }));

              runDealWave({
                dealerSeat,
                cardsPerPlayer: 4,
                stepMs: 60,
                session,
                onComplete: () => {
                  sfx.playTrickReady();
                  setState((prev) => {
                    const callingSeat = prev.highestBidder ?? prev.dealerSeat;
                    const firstLeader = getNextClockwiseSeat(callingSeat);
                    return {
                      ...prev,
                      phase: 'TRICK_PLAY',
                      trickNumber: 1,
                      trickLeader: firstLeader,
                      leadSuit: null,
                      currentTrickPlays: [],
                      tableCards: createEmptyTable(),
                      activeTurnSeat: firstLeader,
                      dealFlights: [],
                      statusBannerBn: `চাল ১/১৩ · ${prev.playerNames[firstLeader]} প্রথম চাল দেবে`,
                    };
                  });
                },
              });
            },
            480,
            session
          );
        },
      });
    },
    [runDealWave, schedule]
  );

  /**
   * Commits 1 card as Hidden Trump (Phase 3) with flip & glide into center slot, then deals 4+4.
   */
  const commitHiddenTrump = useCallback(
    (seat: SeatId, cardId: string) => {
      const session = sessionIdRef.current;
      // PRIVATE guest: send the hidden-trump pick to the host instead of
      // applying it locally (see sendRemoteMoveIfGuest). Placed before the
      // phase/highestBidder guard: App.tsx passes 'south' here, which is
      // only the guest's seat when the guest IS south.
      if (sendRemoteMoveIfGuest({ kind: 'hide_trump', cardId, labelBn: 'তুরুপ লুকানো' })) {
        return;
      }
      const curr = stateRef.current;
      if (curr.phase !== 'HIDE_TRUMP' || curr.highestBidder !== seat) return;
      const card = curr.hands[seat].find((c) => c.id === cardId);
      if (!card) return;

      sfx.playTrumpHide();

      setState((prev) => {
        if (prev.phase !== 'HIDE_TRUMP' || prev.highestBidder !== seat) return prev;
        const found = prev.hands[seat].find((c) => c.id === cardId);
        if (!found) return prev;
        const remainingSeatHand = prev.hands[seat].filter((c) => c.id !== cardId);

        return {
          ...prev,
          hands: {
            ...prev.hands,
            [seat]: seat === 'south' ? sortHand(remainingSeatHand) : remainingSeatHand,
          },
          trump: {
            hiddenCard: found,
            hiddenBy: seat,
            isRevealed: false,
            revealedBy: null,
            revealStage: 'hidden',
            isAnimatingReveal: false,
            cardInCenterSlot: true,
            suit: found.suit,
          },
          isAiThinking: false,
          selectedCardId: null,
          statusBannerBn: '',
        };
      });

      schedule(
        () => {
          runSecondAndThirdDeal(curr.dealerSeat, session);
        },
        760,
        session
      );
    },
    [runSecondAndThirdDeal, schedule, sendRemoteMoveIfGuest]
  );

  /**
   * Drives AI hidden trump selection during Phase 3.
   */
  useEffect(() => {
    if (state.phase !== 'HIDE_TRUMP') return;
    if (state.trump.hiddenCard !== null) return;
    const bidderSeat = state.highestBidder;
    if (state.matchMode === 'PRIVATE' && !networkManager.isLocalHost()) return;
    if (!bidderSeat || !isBotSeatInCurrentMatch(bidderSeat)) return;

    const session = sessionIdRef.current;
    const aiTimer = schedule(
      () => {
        const chosen = chooseAiHiddenTrumpCard(state.hands[bidderSeat]);
        if (chosen) {
          commitHiddenTrump(bidderSeat, chosen.id);
        }
      },
      840,
      session
    );

    return () => window.clearTimeout(aiTimer);
  }, [state.phase, state.trump.hiddenCard, state.highestBidder, state.hands, schedule, commitHiddenTrump]);

  /**
   * Triggers "তুরুপ দেখান" (Show Trump):
   * 1. Crisp 3D Y-axis card flip (rotateY 180deg) + golden pulse glow + HUD suit update + Bengali toast.
   * 2. Glides the revealed card back into the highest bidder's hand smoothly.
   */
  const triggerShowTrump = useCallback(
    (triggeredBy: SeatId, _isAutoTrick13 = false) => {
      const session = sessionIdRef.current;
      // PRIVATE guest: send show-trump to the host instead of revealing it
      // locally (see sendRemoteMoveIfGuest).
      if (sendRemoteMoveIfGuest({ kind: 'show_trump', labelBn: 'তুরুপ দেখান' })) {
        return;
      }
      const curr = stateRef.current;
      if (curr.phase !== 'TRICK_PLAY') return;
      if (curr.trump.isRevealed || !curr.trump.hiddenCard || !curr.trump.hiddenBy) return;

      sfx.unlock();
      sfx.playTrumpReveal();

      // Step 1: 3D flip face-up + golden pulse glow in center slot
      setState((prev) => ({
        ...prev,
        isAiThinking: false,
        trump: {
          ...prev.trump,
          isRevealed: true,
          revealedBy: triggeredBy,
          revealStage: 'flipping',
          isAnimatingReveal: true,
          cardInCenterSlot: true,
        },
        statusBannerBn: '',
      }));

      // Step 2: Glide card smoothly toward the bidder's hand
      schedule(
        () => {
          sfx.playCardDeal(0.7);
          setState((prev) => ({
            ...prev,
            trump: {
              ...prev.trump,
              revealStage: 'gliding_back',
            },
          }));
        },
        680,
        session
      );

      // Step 3: Card arrives in bidder's hand & active turn resumes
      schedule(
        () => {
          setState((prev) => {
            if (!prev.trump.hiddenCard || !prev.trump.hiddenBy) return prev;
            const targetSeat = prev.trump.hiddenBy;
            const alreadyReturned = prev.hands[targetSeat].some(
              (c) => c.id === prev.trump.hiddenCard!.id
            );
            const updatedHand = alreadyReturned
              ? prev.hands[targetSeat]
              : targetSeat === 'south'
                ? sortHand([...prev.hands.south, prev.trump.hiddenCard])
                : [...prev.hands[targetSeat], prev.trump.hiddenCard];

            return {
              ...prev,
              hands: {
                ...prev.hands,
                [targetSeat]: updatedHand,
              },
              trump: {
                ...prev.trump,
                revealStage: 'returned',
                isAnimatingReveal: false,
                cardInCenterSlot: false,
              },
              statusBannerBn: '',
            };
          });
        },
        1040,
        session
      );
    },
    [schedule, sendRemoteMoveIfGuest]
  );

  /**
   * Plays a legal card from `seat` into the center cross-cluster and resolves 4-card tricks
   * with exact 600ms hold -> collapse & sweep (scale 0.5 + fade) + winning team pill pulse.
   */
  const playCard = useCallback(
    (seat: SeatId, cardId: string) => {
      const session = sessionIdRef.current;
      // PRIVATE guest: send the card to the host instead of playing it
      // locally (see sendRemoteMoveIfGuest). Placed before the turn guard:
      // App.tsx passes 'south' here, which is only the guest's seat when
      // the guest IS south.
      if (sendRemoteMoveIfGuest({ kind: 'play_card', cardId, labelBn: 'তাস খেলা' })) {
        return;
      }
      const curr = stateRef.current;

      if (curr.phase !== 'TRICK_PLAY') return;
      if (curr.activeTurnSeat !== seat) return;
      if (curr.trump.isAnimatingReveal) return;

      const seatHand = curr.hands[seat];
      const legal = getLegalCards(seatHand, curr.leadSuit);
      const chosenCard = legal.find((c) => c.id === cardId);
      if (!chosenCard) return;

      sfx.unlock();
      sfx.playCardPlay();

      if (seat === 'south' && curr.matchMode === 'OFFLINE' && !hasUsedOfflineUndo) {
        offlineUndoSnapshotRef.current = {
          ...curr,
          hands: {
            south: [...curr.hands.south],
            west: [...curr.hands.west],
            north: [...curr.hands.north],
            east: [...curr.hands.east],
          },
          currentTrickPlays: [...curr.currentTrickPlays],
          tableCards: { ...curr.tableCards },
          roundTricksWon: { ...curr.roundTricksWon },
        };
        setCanOfferOfflineUndo(true);
      }

      const nextHand = seatHand.filter((c) => c.id !== cardId);
      const nextPlays = [...curr.currentTrickPlays, { seat, card: chosenCard }];
      const nextLeadSuit = curr.leadSuit ?? chosenCard.suit;
      const nextTableCards = {
        ...curr.tableCards,
        [seat]: chosenCard,
      };

      if (nextPlays.length < 4) {
        const nextSeat = getNextClockwiseSeat(seat);
        setState((prev) => ({
          ...prev,
          hands: {
            ...prev.hands,
            [seat]: nextHand,
          },
          leadSuit: nextLeadSuit,
          currentTrickPlays: nextPlays,
          tableCards: nextTableCards,
          activeTurnSeat: nextSeat,
          isAiThinking: false,
          selectedCardId: null,
          statusBannerBn: `চাল ${toBnDigits(prev.trickNumber)}/১৩ · ${formatPossessiveBn(prev.playerNames[nextSeat])} পালা`,
        }));
        return;
      }

      offlineUndoSnapshotRef.current = null;
      setCanOfferOfflineUndo(false);

      // 4th card landed -> hold 600ms so winning card is crystal clear!
      const activeTrumpSuit = curr.trump.isRevealed ? curr.trump.suit : null;
      const winnerPlay = determineTrickWinner(nextPlays, activeTrumpSuit)!;
      const winningTeam = PLAYERS[winnerPlay.seat].team;

      setState((prev) => {
        const winnerName = prev.playerNames[winnerPlay.seat];
        const cleanTeam = getCleanTeamShortName(prev.teamNames[winningTeam]);
        const winVerb = winnerName.trim() === 'আপনি' ? 'জিতেছেন' : 'জিতেছে';
        return {
          ...prev,
          phase: 'TRICK_RESOLVING',
          hands: {
            ...prev.hands,
            [seat]: nextHand,
          },
          leadSuit: nextLeadSuit,
          currentTrickPlays: nextPlays,
          tableCards: nextTableCards,
          trickResolution: {
            winnerSeat: winnerPlay.seat,
            winningTeam,
            winningCardId: winnerPlay.card.id,
            sweeping: false,
          },
          lastCompletedTrick: {
            trickNumber: prev.trickNumber,
            plays: nextPlays,
            winnerSeat: winnerPlay.seat,
            winningCardId: winnerPlay.card.id,
          },
          activeTurnSeat: null,
          isAiThinking: false,
          selectedCardId: null,
          statusBannerBn: `${winnerName} এই হাত ${winVerb}! (+১ ${cleanTeam})`,
        };
      });

      // Occasional smart bot reaction in Offline mode when a bot wins a trick
      if (curr.matchMode === 'OFFLINE' && winnerPlay.seat !== 'south' && Math.random() < 0.24) {
        const botLines = ['🔥', '😎', 'Nice! 👏'];
        const pick = botLines[(curr.trickNumber + curr.roundNumber) % botLines.length];
        schedule(
          () => {
            triggerSeatReaction(winnerPlay.seat, pick);
          },
          420,
          session
        );
      }

      // After exact 600ms hold -> collapse & sweep cards toward winning avatar + pulse team pill!
      schedule(
        () => {
          sfx.playTrickWin(winningTeam === 'X');
          pulseCounterRef.current += 1;
          const pulseId = pulseCounterRef.current;

          setState((prev) => ({
            ...prev,
            roundTricksWon: {
              ...prev.roundTricksWon,
              [winningTeam]: prev.roundTricksWon[winningTeam] + 1,
            },
            lastScoredTeam: { team: winningTeam, pulseId },
            trickResolution: prev.trickResolution
              ? { ...prev.trickResolution, sweeping: true }
              : null,
          }));
        },
        600,
        session
      );

      // After sweep completes (~420ms) -> advance to next trick OR open Round Summary after Trick 13
      schedule(
        () => {
          const snapshot = stateRef.current;
          const updatedTricksWon = snapshot.roundTricksWon;

          if (snapshot.trickNumber < 13) {
            const nextTrick = snapshot.trickNumber + 1;
            setState((prev) => ({
              ...prev,
              phase: 'TRICK_PLAY',
              trickNumber: nextTrick,
              trickLeader: winnerPlay.seat,
              leadSuit: null,
              currentTrickPlays: [],
              tableCards: createEmptyTable(),
              trickResolution: null,
              activeTurnSeat: winnerPlay.seat,
              statusBannerBn: `চাল ${nextTrick}/১৩ · ${prev.playerNames[winnerPlay.seat]} চাল দেবে`,
            }));
            return;
          }

          // All 13 tricks completed -> Exact Bid-vs-5 team scoring & persistence
          const callingSeat = snapshot.highestBidder ?? snapshot.dealerSeat;
          const callingTeam = PLAYERS[callingSeat].team;
          const finalBid = snapshot.highestBid ?? 7;

          const scoreResult = calculateRoundScore({
            callingTeam,
            bid: finalBid,
            roundTricksWon: updatedTricksWon,
            teamNames: snapshot.teamNames,
          });

          const nextCumulative = {
            X: snapshot.cumulativePoints.X + scoreResult.teamXDelta,
            Y: snapshot.cumulativePoints.Y + scoreResult.teamYDelta,
          };

          const historyEntry: RoundHistoryEntry = {
            roundNumber: snapshot.roundNumber,
            dealerSeat: snapshot.dealerSeat,
            callingTeam,
            bid: finalBid,
            trumpSuit: snapshot.trump.suit,
            teamXTricks: updatedTricksWon.X,
            teamYTricks: updatedTricksWon.Y,
            teamXDelta: scoreResult.teamXDelta,
            teamYDelta: scoreResult.teamYDelta,
            teamXTotal: nextCumulative.X,
            teamYTotal: nextCumulative.Y,
            outcomeCase: scoreResult.outcomeCase,
          };

          const nextHistory = [...snapshot.roundHistory, historyEntry];

          const activeMatchTarget = sanitizeMatchTargetScore(matchTargetScoreRef.current);
          const isMatchOver =
            (nextCumulative.X >= activeMatchTarget || nextCumulative.Y >= activeMatchTarget) &&
            nextCumulative.X !== nextCumulative.Y;

          if (snapshot.matchMode === 'OFFLINE') {
            if (isMatchOver) {
              // Finished match must not resume: drop the saved mid-match state.
              clearPersistedMatch();
            } else {
              savePersistedMatch({
                cumulativePoints: nextCumulative,
                roundHistory: nextHistory,
                nextRoundNumber: snapshot.roundNumber + 1,
                nextDealerSeat: getNextClockwiseSeat(snapshot.dealerSeat),
              });
            }
          }

          recordCareerRoundAndMatchStats({
            tricksWonByMyTeam: updatedTricksWon.X,
            partnerName: snapshot.playerNames.north || 'AI Partner (Bot)',
            pointsDelta: scoreResult.teamXDelta,
            isMatchCompleted: isMatchOver,
            didWinMatch: nextCumulative.X > nextCumulative.Y,
          });

          offlineUndoSnapshotRef.current = null;
          setHasUsedOfflineUndo(false);
          setCanOfferOfflineUndo(false);

          sfx.playRoundEnd(scoreResult.teamXDelta >= 0);

          setState((prev) => ({
            ...prev,
            phase: isMatchOver ? 'MATCH_END' : 'ROUND_SUMMARY',
            cumulativePoints: nextCumulative,
            lastRoundScore: scoreResult,
            roundHistory: nextHistory,
            tableCards: createEmptyTable(),
            currentTrickPlays: [],
            leadSuit: null,
            trickResolution: null,
            activeTurnSeat: null,
            statusBannerBn: `রাউন্ড ${prev.roundNumber} সমাপ্ত · ${scoreResult.headlineBn}`,
          }));
        },
        1040,
        session
      );
    },
    [schedule, triggerSeatReaction, sendRemoteMoveIfGuest]
  );

  /**
   * Edge Case Auto-Reveal on Trick 13 if trump was never revealed.
   */
  useEffect(() => {
    if (state.phase !== 'TRICK_PLAY') return;
    if (state.matchMode === 'PRIVATE' && !networkManager.isLocalHost()) return;
    if (state.trump.isRevealed || state.trump.isAnimatingReveal) return;
    if (!state.trump.hiddenCard || !state.trump.hiddenBy) return;

    const bidderSeat = state.trump.hiddenBy;
    const bidderHasNoHandCards = state.hands[bidderSeat].length === 0;
    const reachedFinalTrick = state.trickNumber === 13;

    if (reachedFinalTrick || (state.activeTurnSeat === bidderSeat && bidderHasNoHandCards)) {
      const session = sessionIdRef.current;
      const timerId = schedule(
        () => {
          triggerShowTrump(bidderSeat, true);
        },
        360,
        session
      );
      return () => window.clearTimeout(timerId);
    }
  }, [
    state.phase,
    state.trickNumber,
    state.activeTurnSeat,
    state.trump.isRevealed,
    state.trump.isAnimatingReveal,
    state.trump.hiddenCard,
    state.trump.hiddenBy,
    state.hands,
    schedule,
    triggerShowTrump,
  ]);

  const pendingTrick13AutoReveal =
    state.phase === 'TRICK_PLAY' &&
    state.trickNumber === 13 &&
    !state.trump.isRevealed &&
    state.trump.hiddenCard !== null;

  /**
   * Drives AI card play & strategic Show Trump during TRICK_PLAY.
   */
  useEffect(() => {
    if (state.phase !== 'TRICK_PLAY') return;
    if (state.trump.isAnimatingReveal || pendingTrick13AutoReveal) return;
    const turnSeat = state.activeTurnSeat;
    if (state.matchMode === 'PRIVATE' && !networkManager.isLocalHost()) return;
    if (!turnSeat || !isBotSeatInCurrentMatch(turnSeat)) return;

    const hand = state.hands[turnSeat];
    if (hand.length === 0) return;

    const session = sessionIdRef.current;
    setState((prev) => (prev.isAiThinking ? prev : { ...prev, isAiThinking: true }));

    const callingTeam =
      state.highestBidder !== null ? PLAYERS[state.highestBidder].team : null;

    const aiTimer = schedule(
      () => {
        const decision = computeAiTrickDecision({
          seat: turnSeat,
          hand,
          currentTrickPlays: state.currentTrickPlays,
          leadSuit: state.leadSuit,
          trump: state.trump,
          callingTeam,
        });

        if (decision.action === 'show_trump') {
          triggerShowTrump(turnSeat, false);
        } else if (decision.card) {
          playCard(turnSeat, decision.card.id);
        }
      },
      640,
      session
    );

    return () => window.clearTimeout(aiTimer);
  }, [
    state.phase,
    state.activeTurnSeat,
    state.trump,
    state.hands,
    state.currentTrickPlays,
    state.leadSuit,
    state.highestBidder,
    pendingTrick13AutoReveal,
    schedule,
    triggerShowTrump,
    playCard,
  ]);

  /**
   * Universal 20s Turn Timer Ring (active in BOTH Offline and Private modes)
   * + Auto-Play / Auto-Pass fallback when a human player's timer expires so matches never stall.
   */
  const isTimedTurnPhase =
    state.phase !== 'TITLE' &&
    state.activeTurnSeat !== null &&
    !state.trump.isAnimatingReveal &&
    !pendingTrick13AutoReveal &&
    (state.phase === 'BIDDING' || state.phase === 'HIDE_TRUMP' || state.phase === 'TRICK_PLAY');

  const activeTurnSeatForTimer = isTimedTurnPhase ? state.activeTurnSeat : null;
  const turnTimerKey = isTimedTurnPhase
    ? `${state.matchMode}-${state.phase}-${state.roundNumber}-${state.trickNumber}-${state.currentBidderIndex}-${state.currentTrickPlays.length}-${activeTurnSeatForTimer}`
    : null;

  useEffect(() => {
    if (!turnTimerKey || !activeTurnSeatForTimer) {
      setTurnTimer(null);
      return;
    }

    const startedAt = Date.now();
    let remaining = TURN_TIMER_SECONDS;
    setTurnTimer({
      seat: activeTurnSeatForTimer,
      secondsLeft: remaining,
      totalSeconds: TURN_TIMER_SECONDS,
      startedAt,
      turnKey: turnTimerKey,
    });

    const intervalId = window.setInterval(() => {
      remaining -= 1;
      if (remaining > 0) {
        setTurnTimer({
          seat: activeTurnSeatForTimer,
          secondsLeft: remaining,
          totalSeconds: TURN_TIMER_SECONDS,
          startedAt,
          turnKey: turnTimerKey,
        });
        return;
      }

      window.clearInterval(intervalId);
      setTurnTimer(null);

      // Auto-play a valid legal action when the 20s timer expires (in both Offline & Private modes)
      const curr = stateRef.current;
      // PRIVATE: only the host may auto-play on expiry. Non-hosts only display
      // the synced timer (see the subscribeTurnTimer effect); auto-playing here
      // would let a non-host pass/play a remote human's turn from its own
      // divergent local state.
      if (curr.matchMode === 'PRIVATE' && !networkManager.isLocalHost()) return;
      const seat = curr.activeTurnSeat;
      if (!seat || seat !== activeTurnSeatForTimer) return;

      if (curr.phase === 'BIDDING') {
        const mustAutoSeven = curr.currentBidderIndex === 3 && curr.highestBid === null;
        if (mustAutoSeven) {
          submitBidAction(seat, 'bid', 7);
        } else {
          submitBidAction(seat, 'pass');
        }
        return;
      }

      if (curr.phase === 'HIDE_TRUMP' && curr.highestBidder === seat && !curr.trump.hiddenCard) {
        const chosen = chooseAiHiddenTrumpCard(curr.hands[seat]) ?? curr.hands[seat][0];
        if (chosen) {
          commitHiddenTrump(seat, chosen.id);
        }
        return;
      }

      if (curr.phase === 'TRICK_PLAY') {
        const legal = getLegalCards(curr.hands[seat], curr.leadSuit);
        if (legal.length > 0) {
          playCard(seat, legal[0].id);
        }
      }
    }, 1000);

    return () => {
      window.clearInterval(intervalId);
    };
  }, [turnTimerKey, activeTurnSeatForTimer, submitBidAction, commitHiddenTrump, playCard]);

  /**
   * Host-Authoritative sanitized game-state & 25s Turn Timer broadcast to `rooms/{roomCode}`.
   */
  useEffect(() => {
    if (state.matchMode !== 'PRIVATE' || state.phase === 'TITLE') return;
    if (!networkManager.isLocalHost()) return;
    networkManager.broadcastHostGameState(state);
  }, [state]);

  useEffect(() => {
    if (state.matchMode !== 'PRIVATE' || state.phase === 'TITLE') return;
    if (networkManager.isLocalHost()) {
      networkManager.broadcastTurnTimer(turnTimer);
      return;
    }
    return networkManager.subscribeTurnTimer((remoteTimer) => {
      setTurnTimer(remoteTimer);
    });
  }, [state.matchMode, state.phase, turnTimer]);

  /**
   * Non-host PRIVATE clients apply the host's sanitized state (and only their
   * own hand). No local dealing, no local AI, no local timer auto-play — see
   * startPrivateMatch and the AI/timer effects. Deliberately NOT gated on
   * phase === 'TITLE': the first host state is what moves a non-host out of it.
   */
  useEffect(() => {
    if (state.matchMode !== 'PRIVATE') return;
    if (networkManager.isLocalHost()) return;
    const unsubState = networkManager.subscribeSanitizedState((publicState) => {
      setState((prev) => ({
        ...prev,
        phase: publicState.phase,
        roundNumber: publicState.roundNumber,
        dealerSeat: publicState.dealerSeat,
        biddingOrder: publicState.biddingOrder,
        currentBidderIndex: publicState.currentBidderIndex,
        bids: publicState.bids,
        highestBid: publicState.highestBid,
        highestBidder: publicState.highestBidder,
        activeTurnSeat: publicState.activeTurnSeat,
        trump: {
          ...prev.trump,
          suit: publicState.trumpSuitIfRevealed,
          hiddenCard: publicState.trumpCardIfRevealed,
          isRevealed: publicState.trumpIsRevealed,
          hiddenBy: publicState.trumpHiddenBy,
          revealedBy: publicState.trumpRevealedBy,
        },
        trickNumber: publicState.trickNumber,
        trickLeader: publicState.trickLeader,
        leadSuit: publicState.leadSuit,
        currentTrickPlays: publicState.currentTrickPlays,
        tableCards: publicState.tableCards,
        lastCompletedTrick: publicState.lastCompletedTrick,
        roundTricksWon: publicState.roundTricksWon,
        cumulativePoints: publicState.cumulativePoints,
        statusBannerBn: publicState.statusBannerBn,
      }));
    });
    const unsubHand = networkManager.subscribePrivateHand((cards) => {
      const seat = networkManager.getLocalSeatId();
      if (!seat) return;
      setState((prev) => ({
        ...prev,
        hands: {
          ...prev.hands,
          [seat]: seat === 'south' ? sortHand(cards) : cards,
        },
      }));
    });
    return () => {
      unsubState();
      unsubHand();
    };
  }, [state.matchMode]);

  /**
   * HOST side of the guest → host move transport (PRIVATE only): validate
   * each incoming guest move against the host's own game state and apply it
   * only when legal. An invalid move changes nothing and gets its reason
   * back via sendMoveResult. A valid move is applied through the normal
   * local actions, so the existing broadcast effect sends the updated
   * sanitized state to all guests right after.
   */
  useEffect(() => {
    if (state.matchMode !== 'PRIVATE') return;
    if (!networkManager.isLocalHost()) return;
    return networkManager.subscribeGuestMoves((move) => {
      const rejection = validateGuestMove(move, stateRef.current);
      if (rejection) {
        networkManager.sendMoveResult({
          moveId: move.moveId,
          roomCode: move.roomCode,
          seat: move.seat,
          ok: false,
          reasonCode: rejection.code,
          reasonBn: rejection.reasonBn,
        });
        return;
      }
      if (move.kind === 'bid') {
        submitBidAction(move.seat, move.amount === undefined ? 'pass' : 'bid', move.amount);
      } else if (move.kind === 'play_card' && move.cardId) {
        playCard(move.seat, move.cardId);
      } else if (move.kind === 'show_trump') {
        triggerShowTrump(move.seat, false);
      } else if (move.kind === 'hide_trump' && move.cardId) {
        commitHiddenTrump(move.seat, move.cardId);
      }
      networkManager.sendMoveResult({
        moveId: move.moveId,
        roomCode: move.roomCode,
        seat: move.seat,
        ok: true,
      });
    });
  }, [state.matchMode, submitBidAction, playCard, triggerShowTrump, commitHiddenTrump]);

  /**
   * GUEST side: consume the host's answer to the one in-flight move. An
   * accept just clears the sending state — the updated board arrives through
   * the normal sanitized-state broadcast. A reject shows the host's reason
   * and leaves local state untouched, so the turn UI (bid panel / legal
   * cards) is exactly as it was before the tap.
   */
  useEffect(() => {
    if (state.matchMode !== 'PRIVATE') return;
    if (networkManager.isLocalHost()) return;
    return networkManager.subscribeMoveResults((result) => {
      const pending = pendingRemoteMoveRef.current;
      if (!pending || result.moveId !== pending.moveId) return;
      clearPendingRemoteMove();
      networkManager.removeMoveResult(result.moveId);
      if (!result.ok) {
        const reasonBn = result.reasonBn ?? 'চালটি গৃহীত হয়নি — আবার চেষ্টা করুন';
        setRemoteMoveError({ moveId: result.moveId, reasonBn });
        showToast(reasonBn, 'crimson', 3000);
      }
    });
  }, [state.matchMode, clearPendingRemoteMove, showToast]);

  // Leaving PRIVATE mode drops any in-flight move / stale rejection.
  useEffect(() => {
    if (state.matchMode !== 'PRIVATE') {
      clearPendingRemoteMove();
      setRemoteMoveError(null);
    }
  }, [state.matchMode, clearPendingRemoteMove]);

  const selectCardInHand = useCallback((cardId: string | null) => {
    sfx.unlock();
    if (cardId !== null) {
      sfx.playCardTap();
    }
    setState((prev) => ({
      ...prev,
      selectedCardId: prev.selectedCardId === cardId ? null : cardId,
    }));
  }, []);

  const roundTargets: RoundTargets = useMemo(() => {
    if (state.highestBid === null || state.highestBidder === null) {
      return {
        callingTeam: null,
        oppositeTeam: null,
        callingTarget: null,
        oppositeTarget: null,
      };
    }
    const callingTeam = PLAYERS[state.highestBidder].team;
    const oppositeTeam = getOppositeTeam(callingTeam);
    return {
      callingTeam,
      oppositeTeam,
      callingTarget: state.highestBid,
      oppositeTarget: OPPOSITE_TEAM_FIXED_TARGET,
    };
  }, [state.highestBid, state.highestBidder]);

  const localSeat: SeatId =
    state.matchMode === 'PRIVATE' ? (networkManager.getLocalSeatId() ?? 'south') : 'south';

  const isHumanBiddingTurn =
    state.phase === 'BIDDING' &&
    state.currentBidderIndex < 4 &&
    state.biddingOrder[state.currentBidderIndex] === localSeat;

  const isHumanAutoSevenMandatory =
    isHumanBiddingTurn &&
    state.currentBidderIndex === 3 &&
    state.highestBid === null;

  const isHumanHideTrumpTurn =
    state.phase === 'HIDE_TRUMP' &&
    state.highestBidder === localSeat &&
    state.trump.hiddenCard === null;

  const isHumanTrickTurn =
    state.phase === 'TRICK_PLAY' &&
    state.activeTurnSeat === localSeat &&
    !state.trump.isAnimatingReveal &&
    !pendingTrick13AutoReveal;

  const humanLegalCardIds = useMemo(() => {
    if (!isHumanTrickTurn) {
      return new Set(state.hands[localSeat].map((c) => c.id));
    }
    const legal = getLegalCards(state.hands[localSeat], state.leadSuit);
    return new Set(legal.map((c) => c.id));
  }, [isHumanTrickTurn, state.hands, localSeat, state.leadSuit]);

  const canHumanShowTrump = useMemo(() => {
    if (!isHumanTrickTurn) return false;
    return canTriggerShowTrump({
      hand: state.hands[localSeat],
      leadSuit: state.leadSuit,
      trump: state.trump,
    });
  }, [isHumanTrickTurn, state.hands, localSeat, state.leadSeat, state.trump]);

  const performOfflineRewardedUndo = useCallback(() => {
    const snap = offlineUndoSnapshotRef.current;
    if (!snap || hasUsedOfflineUndo) return false;
    clearAllTimers();
    sessionIdRef.current += 1;
    offlineUndoSnapshotRef.current = null;
    setHasUsedOfflineUndo(true);
    setCanOfferOfflineUndo(false);
    sfx.unlock();
    sfx.playCardTap();
    setState({
      ...snap,
      isAiThinking: false,
      selectedCardId: null,
    });
    return true;
  }, [clearAllTimers, hasUsedOfflineUndo]);

  const hasSavedProgress = state.roundHistory.length > 0;

  return {
    state,
    roundTargets,
    isMuted,
    hasSavedProgress,
    isHumanBiddingTurn,
    isHumanAutoSevenMandatory,
    isHumanHideTrumpTurn,
    isHumanTrickTurn,
    humanLegalCardIds,
    canHumanShowTrump,
    canOfferOfflineUndo,
    seatReactions,
    turnTimer,
    peerConnectionStatus,
    pendingRemoteMove,
    remoteMoveError,
    dismissRemoteMoveError,
    sendReaction,
    toggleMute,
    syncOfflineIdentity,
    startOrContinueMatch,
    startPrivateMatch,
    resetMatch,
    resetSavedProgressOnly,
    startNextRound,
    returnToTitle,
    submitBidAction,
    selectCardInHand,
    commitHiddenTrump,
    playCard,
    triggerShowTrump,
    performOfflineRewardedUndo,
  };
}
