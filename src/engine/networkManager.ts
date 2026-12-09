/**
 * ============================================================================
 * FIREBASE REALTIME DATABASE (v10+) CONFIGURATION — ONLINE ROOM MODE
 * ----------------------------------------------------------------------------
 * Do NOT paste keys here. Real config is supplied WITHOUT committing it:
 *  1. Build-time: VITE_FIREBASE_* variables (see .env.example) in .env.local
 *     or the hosting/build environment — read via import.meta.env below.
 *  2. Runtime override: window.FIREBASE_CONFIG, set by index.html before
 *     the app bundle loads (e.g. by the host's env substitution).
 * While no real config is supplied, Dak runs safely in preview/local mode
 * with zero crashes and shows a gentle setup notice in the Online Room tab.
 * ============================================================================
 */
export const FIREBASE_CONFIG = {
  apiKey: 'YOUR_FIREBASE_API_KEY',
  authDomain: 'YOUR_PROJECT_ID.firebaseapp.com',
  databaseURL: 'https://YOUR_PROJECT_ID-default-rtdb.asia-southeast1.firebasedatabase.app',
  projectId: 'YOUR_PROJECT_ID',
  storageBucket: 'YOUR_PROJECT_ID.appspot.com',
  messagingSenderId: 'YOUR_MESSAGING_SENDER_ID',
  appId: 'YOUR_FIREBASE_APP_ID',
};

import { FirebaseApp, getApps, initializeApp } from 'firebase/app';
import {
  Database,
  get,
  getDatabase,
  off,
  onDisconnect,
  onValue,
  ref,
  remove,
  runTransaction,
  set,
  update,
} from 'firebase/database';
import {
  AvatarId,
  DEFAULT_PRIVATE_TEAM_NAMES,
  sanitizeTeamName,
  sanitizeUsername,
  TeamNames,
} from './profileStorage';
import { Card, DakGameState, MatchIdentityConfig, SeatId, TeamId } from './types';

export type NetworkChannel = 'firebase';
export type PrivateMatchFormat = '4_HUMANS' | '2_HUMANS_2_BOTS';

export type PeerConnectionStatus = 'connected' | 'reconnecting';

export interface IncomingChatReaction {
  roomCode: string;
  seat: SeatId;
  senderId: string;
  text: string;
  timestamp: number;
}

export interface SyncedTurnTimer {
  seat: SeatId;
  secondsLeft: number;
  totalSeconds: number;
  startedAt?: number;
  turnKey?: string;
}

/**
 * Sanitized Host-Authoritative Game State broadcast to `rooms/{roomCode}/publicState`.
 * Other players' hands are sent ONLY as card counts; each player receives only their own
 * hand from `rooms/{roomCode}/privateHands/{seatId}`.
 */
export interface SanitizedPublicGameState {
  phase: DakGameState['phase'];
  roundNumber: number;
  dealerSeat: SeatId;
  handCounts: Record<SeatId, number>;
  biddingOrder: SeatId[];
  currentBidderIndex: number;
  bids: DakGameState['bids'];
  highestBid: number | null;
  highestBidder: SeatId | null;
  activeTurnSeat: SeatId | null;
  trumpSuitIfRevealed: DakGameState['trump']['suit'];
  trumpCardIfRevealed: DakGameState['trump']['hiddenCard'];
  trumpIsRevealed: boolean;
  trumpHiddenBy: SeatId | null;
  trumpRevealedBy: SeatId | null;
  trickNumber: number;
  trickLeader: SeatId | null;
  leadSuit: DakGameState['leadSuit'];
  currentTrickPlays: DakGameState['currentTrickPlays'];
  tableCards: DakGameState['tableCards'];
  lastCompletedTrick: DakGameState['lastCompletedTrick'];
  roundTricksWon: DakGameState['roundTricksWon'];
  cumulativePoints: DakGameState['cumulativePoints'];
  statusBannerBn: string;
  updatedAt: number;
}

/**
 * Guest → host move (non-host human seat → host). One move per message:
 * - bid: `amount` 7..13, or `amount` omitted for Pass
 * - play_card / hide_trump: `cardId`
 * - show_trump: no payload beyond the seat
 * The host validates every move against its own game state and answers with
 * a GuestMoveResult; a guest never applies its own move locally.
 */
export type GuestMoveKind = 'bid' | 'play_card' | 'show_trump' | 'hide_trump';

export interface GuestMove {
  moveId: string;
  roomCode: string;
  seat: SeatId;
  senderId: string;
  kind: GuestMoveKind;
  amount?: number;
  cardId?: string;
  sentAt: number;
}

export type MoveRejectReasonCode =
  | 'NOT_YOUR_TURN'
  | 'NOT_IN_BIDDING'
  | 'NOT_IN_TRICK_PLAY'
  | 'NOT_IN_HIDE_TRUMP'
  | 'ILLEGAL_BID'
  | 'PASS_NOT_ALLOWED'
  | 'CARD_NOT_IN_HAND'
  | 'ILLEGAL_CARD'
  | 'TRUMP_NOT_SHOWABLE'
  | 'NOT_A_PLAYER_SEAT'
  | 'UNKNOWN_MOVE';

export interface GuestMoveResult {
  moveId: string;
  roomCode: string;
  seat: SeatId;
  ok: boolean;
  reasonCode?: MoveRejectReasonCode;
  reasonBn?: string;
}

export interface NetworkSeatState {
  seatNumber: 1 | 2 | 3 | 4;
  seatId: SeatId;
  team: TeamId;
  playerId: string | null;
  username: string;
  avatarId: AvatarId;
  isBot: boolean;
  isHost: boolean;
  connected: boolean;
}

export interface PrivateRoomState {
  roomCode: string; // 4-digit numeric code (e.g., "4829")
  channel: NetworkChannel;
  matchFormat: PrivateMatchFormat;
  hostPlayerId: string;
  teamNames: TeamNames;
  seats: Record<SeatId, NetworkSeatState>;
  matchStarted: boolean;
  updatedAt: number;
  createdAt?: number;
  expiresAt?: number; // createdAt + ROOM_TTL_MS (2h); stale rooms are deleted on sight
}

export interface SavedPrivateSession {
  roomCode: string;
  playerId: string;
  seatId?: SeatId;
  channel: NetworkChannel;
  savedAt: number;
}

export type JoinRoomErrorCode =
  | 'INVALID_CODE'
  | 'ROOM_NOT_FOUND'
  | 'ROOM_FULL'
  | 'MATCH_ALREADY_STARTED'
  | 'ROOM_EXPIRED';

export interface JoinOnlineRoomResult {
  ok: boolean;
  room?: PrivateRoomState;
  rejoined?: boolean;
  errorCode?: JoinRoomErrorCode;
  errorBn?: string;
}

type NetworkMessage =
  | { type: 'ROOM_SYNC'; room: PrivateRoomState }
  | {
      type: 'JOIN_REQUEST';
      roomCode: string;
      playerId: string;
      username: string;
      avatarId: AvatarId;
    }
  | {
      type: 'TEAM_NAMES_UPDATE';
      roomCode: string;
      teamNames: TeamNames;
      senderId: string;
    }
  | {
      type: 'PLAYER_UPDATE';
      roomCode: string;
      playerId: string;
      username: string;
      avatarId: AvatarId;
    }
  | {
      type: 'LEAVE_ROOM';
      roomCode: string;
      playerId: string;
    }
  | {
      type: 'CHAT_REACTION';
      roomCode: string;
      seat: SeatId;
      senderId: string;
      text: string;
      timestamp: number;
    }
  | {
      type: 'TURN_TIMER_SYNC';
      roomCode: string;
      timer: SyncedTurnTimer | null;
    }
  | {
      type: 'SANITIZED_STATE_SYNC';
      roomCode: string;
      publicState: SanitizedPublicGameState;
    }
  | { type: 'GUEST_MOVE'; move: GuestMove }
  | { type: 'GUEST_MOVE_RESULT'; result: GuestMoveResult };

type RoomListener = (room: PrivateRoomState | null) => void;
type SanitizedStateListener = (publicState: SanitizedPublicGameState) => void;
type ReactionListener = (reaction: IncomingChatReaction) => void;
type ConnectionStatusListener = (statusMap: Record<SeatId, PeerConnectionStatus>) => void;
type TurnTimerListener = (timer: SyncedTurnTimer | null) => void;
type PrivateHandListener = (hand: Card[]) => void;
type GuestMoveListener = (move: GuestMove) => void;
type MoveResultListener = (result: GuestMoveResult) => void;

const BROADCAST_CHANNEL_NAME = 'dak_network_manager_v3';
const STORAGE_ROOM_PREFIX = 'dak_private_room_v2_';
const SESSION_STORAGE_KEY = 'dak_private_session_v1';

declare global {
  interface Window {
    FIREBASE_CONFIG?: Partial<typeof FIREBASE_CONFIG>;
  }
}

function readViteFirebaseConfig(): Partial<typeof FIREBASE_CONFIG> {
  const env = import.meta.env;
  const pick = (v: string | undefined): string | undefined =>
    v && !v.includes('YOUR_') ? v : undefined;
  const cfg: Partial<typeof FIREBASE_CONFIG> = {};
  const apiKey = pick(env.VITE_FIREBASE_API_KEY);
  if (apiKey) cfg.apiKey = apiKey;
  const authDomain = pick(env.VITE_FIREBASE_AUTH_DOMAIN);
  if (authDomain) cfg.authDomain = authDomain;
  const databaseURL = pick(env.VITE_FIREBASE_DATABASE_URL);
  if (databaseURL) cfg.databaseURL = databaseURL;
  const projectId = pick(env.VITE_FIREBASE_PROJECT_ID);
  if (projectId) cfg.projectId = projectId;
  const storageBucket = pick(env.VITE_FIREBASE_STORAGE_BUCKET);
  if (storageBucket) cfg.storageBucket = storageBucket;
  const messagingSenderId = pick(env.VITE_FIREBASE_MESSAGING_SENDER_ID);
  if (messagingSenderId) cfg.messagingSenderId = messagingSenderId;
  const appId = pick(env.VITE_FIREBASE_APP_ID);
  if (appId) cfg.appId = appId;
  return cfg;
}

function getEffectiveFirebaseConfig(): typeof FIREBASE_CONFIG {
  const merged = { ...FIREBASE_CONFIG, ...readViteFirebaseConfig() };
  if (typeof window !== 'undefined' && window.FIREBASE_CONFIG) {
    return { ...merged, ...window.FIREBASE_CONFIG };
  }
  return merged;
}

/**
 * Returns true only when real (non-placeholder) Firebase Spark Plan keys are configured.
 */
export function isFirebaseConfigured(): boolean {
  const cfg = getEffectiveFirebaseConfig();
  return (
    Boolean(cfg.apiKey) &&
    !cfg.apiKey.includes('YOUR_') &&
    Boolean(cfg.databaseURL) &&
    !cfg.databaseURL.includes('YOUR_') &&
    Boolean(cfg.projectId) &&
    !cfg.projectId.includes('YOUR_')
  );
}

let cachedRtdb: Database | null = null;

function getFirebaseRtdb(): Database | null {
  if (!isFirebaseConfigured()) return null;
  if (cachedRtdb) return cachedRtdb;
  try {
    const cfg = getEffectiveFirebaseConfig();
    const app: FirebaseApp = getApps().length > 0 ? getApps()[0] : initializeApp(cfg);
    cachedRtdb = getDatabase(app);
    return cachedRtdb;
  } catch {
    return null;
  }
}

function createClientId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `dak-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
}

function readSavedSession(): SavedPrivateSession | null {
  if (typeof window === 'undefined') return null;
  try {
    const raw = window.sessionStorage.getItem(SESSION_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as SavedPrivateSession;
    if (!parsed?.roomCode || !parsed?.playerId) return null;
    return parsed;
  } catch {
    return null;
  }
}

function writeSavedSession(session: SavedPrivateSession | null) {
  if (typeof window === 'undefined') return;
  try {
    if (!session) {
      window.sessionStorage.removeItem(SESSION_STORAGE_KEY);
    } else {
      window.sessionStorage.setItem(SESSION_STORAGE_KEY, JSON.stringify(session));
    }
  } catch {
    // Ignore sessionStorage restrictions
  }
}

/**
 * Generates a crisp 4-digit numeric room code (1000–9999) for rapid sharing across phones.
 */
export function generatePrivateRoomCode(): string {
  const value = Math.floor(1000 + Math.random() * 9000);
  return String(value);
}

export const ROOM_TTL_MS = 2 * 60 * 60 * 1000; // 2 hours, matching Android ROOM_EXPIRY

export function isRoomExpired(room: PrivateRoomState | null | undefined): boolean {
  if (!room) return true;
  const expiresAt = room.expiresAt ?? room.updatedAt + ROOM_TTL_MS;
  return Date.now() > expiresAt;
}

async function deleteStaleFirebaseRoom(db: Database, roomCode: string): Promise<void> {
  await remove(ref(db, `rooms/${roomCode}`)).catch(() => {});
}

function createInitialSeats(params: {
  hostPlayerId: string;
  hostUsername: string;
  hostAvatarId: AvatarId;
  matchFormat: PrivateMatchFormat;
}): Record<SeatId, NetworkSeatState> {
  const { hostPlayerId, hostUsername, hostAvatarId, matchFormat } = params;
  const isTwoBots = matchFormat === '2_HUMANS_2_BOTS';

  return {
    south: {
      seatNumber: 1,
      seatId: 'south',
      team: 'X',
      playerId: hostPlayerId,
      username: sanitizeUsername(hostUsername),
      avatarId: hostAvatarId,
      isBot: false,
      isHost: true,
      connected: true,
    },
    west: {
      seatNumber: 2,
      seatId: 'west',
      team: 'Y',
      playerId: null,
      username: '',
      avatarId: 1,
      isBot: false,
      isHost: false,
      connected: false,
    },
    north: {
      seatNumber: 3,
      seatId: 'north',
      team: 'X',
      playerId: isTwoBots ? 'bot-partner' : null,
      username: isTwoBots ? 'Partner' : '',
      avatarId: 2,
      isBot: isTwoBots,
      isHost: false,
      connected: isTwoBots,
    },
    east: {
      seatNumber: 4,
      seatId: 'east',
      team: 'Y',
      playerId: isTwoBots ? 'bot-2' : null,
      username: isTwoBots ? 'Bot 2' : '',
      avatarId: 3,
      isBot: isTwoBots,
      isHost: false,
      connected: isTwoBots,
    },
  };
}

/**
 * Unified Host-Authoritative NetworkManager for Dak Private Multiplayer Rooms.
 * Supports Online Rooms through Firebase Realtime Database and browser preview snapshots.
 */
class DakNetworkManager {
  public readonly localPlayerId: string;
  private currentRoom: PrivateRoomState | null = null;
  private pendingJoinCode: string | null = null;
  private listeners = new Set<RoomListener>();
  private reactionListeners = new Set<ReactionListener>();
  private connectionListeners = new Set<ConnectionStatusListener>();
  private turnTimerListeners = new Set<TurnTimerListener>();
  private privateHandListeners = new Set<PrivateHandListener>();
  private sanitizedStateListeners = new Set<SanitizedStateListener>();
  private guestMoveListeners = new Set<GuestMoveListener>();
  private moveResultListeners = new Set<MoveResultListener>();
  // Move ids already delivered to the host handler (dedupes the Firebase
  // `moves` listener against the BroadcastChannel copy of the same move).
  private processedGuestMoveIds = new Set<string>();
  private peerStatus: Record<SeatId, PeerConnectionStatus> = {
    south: 'connected',
    west: 'connected',
    north: 'connected',
    east: 'connected',
  };
  private bc: BroadcastChannel | null = null;

  // Active Firebase RTDB listener cleanup handles for `rooms/{roomCode}`
  private activeFirebaseRoomCode: string | null = null;
  private firebaseUnsubs: (() => void)[] = [];

  constructor() {
    const existingSession = readSavedSession();
    this.localPlayerId = existingSession?.playerId ?? createClientId();
    this.initBrowserFallbackTransports();
    this.bindOnlineOfflinePresence();
  }

  private bindOnlineOfflinePresence() {
    if (typeof window === 'undefined') return;
    window.addEventListener('offline', () => {
      if (!this.currentRoom) return;
      const mySeat = this.getLocalSeatId(this.currentRoom) ?? 'south';
      this.setPeerStatus(mySeat, 'reconnecting');
    });
    window.addEventListener('online', () => {
      if (!this.currentRoom) return;
      const mySeat = this.getLocalSeatId(this.currentRoom) ?? 'south';
      this.setPeerStatus(mySeat, 'connected');
      if (this.currentRoom.channel === 'firebase') {
        this.attachFirebaseRoomListeners(this.currentRoom.roomCode, mySeat);
      }
    });
  }

  private initBrowserFallbackTransports() {
    if (typeof window === 'undefined') return;

    if (typeof BroadcastChannel !== 'undefined') {
      try {
        this.bc = new BroadcastChannel(BROADCAST_CHANNEL_NAME);
        this.bc.onmessage = (event: MessageEvent<NetworkMessage>) => {
          this.handleIncomingMessage(event.data);
        };
      } catch {
        this.bc = null;
      }
    }

    window.addEventListener('storage', (event) => {
      if (!event.key || !event.key.startsWith(STORAGE_ROOM_PREFIX) || !event.newValue) {
        return;
      }
      try {
        const room = JSON.parse(event.newValue) as PrivateRoomState;
        this.handleIncomingMessage({ type: 'ROOM_SYNC', room });
      } catch {
        // Ignore malformed frames
      }
    });
  }

  private detachFirebaseRoomListeners() {
    this.firebaseUnsubs.forEach((fn) => {
      try {
        fn();
      } catch {
        // Ignore cleanup errors
      }
    });
    this.firebaseUnsubs = [];
    this.activeFirebaseRoomCode = null;
  }

  /**
   * Attaches live Firebase RTDB v10+ listeners to `rooms/{roomCode}`:
   * - `rooms/{roomCode}/meta` for lobby/roster/team names/matchStarted
   * - `.info/connected` + `onDisconnect()` for live presence (`rooms/{roomCode}/presence/{seat}`)
   * - `rooms/{roomCode}/reactions` for real-time Bengali chat/emoji bubbles
   * - `rooms/{roomCode}/turnTimer` for synchronized 25s Turn Timer Ring
   * - `rooms/{roomCode}/privateHands/{localSeat}` so each player receives ONLY their own hand
   */
  private attachFirebaseRoomListeners(roomCode: string, localSeat: SeatId) {
    const db = getFirebaseRtdb();
    if (!db) return;
    if (this.activeFirebaseRoomCode === roomCode && this.firebaseUnsubs.length > 0) return;

    this.detachFirebaseRoomListeners();
    this.activeFirebaseRoomCode = roomCode;

    // 1. Live room metadata sync
    const metaRef = ref(db, `rooms/${roomCode}/meta`);
    const metaCb = onValue(metaRef, (snap) => {
      const incoming = snap.val() as PrivateRoomState | null;
      if (!incoming) return;
      if (isRoomExpired(incoming)) return;
      if (!this.currentRoom || incoming.updatedAt >= this.currentRoom.updatedAt) {
        this.currentRoom = incoming;
        this.persistRoomSnapshot(incoming);
        this.emit();
      }
    });
    this.firebaseUnsubs.push(() => off(metaRef, 'value', metaCb));

    // 2. `.info/connected` + `onDisconnect()` presence tracking
    const connectedRef = ref(db, '.info/connected');
    const myPresenceRef = ref(db, `rooms/${roomCode}/presence/${localSeat}`);
    const connCb = onValue(connectedRef, (snap) => {
      const isOnline = snap.val() === true;
      if (isOnline) {
        onDisconnect(myPresenceRef)
          .set('reconnecting')
          .catch(() => {});
        set(myPresenceRef, 'connected').catch(() => {});
        this.setPeerStatus(localSeat, 'connected');
      } else {
        this.setPeerStatus(localSeat, 'reconnecting');
      }
    });
    this.firebaseUnsubs.push(() => off(connectedRef, 'value', connCb));

    // 3. Observe all 4 seats' presence dots
    const presenceRef = ref(db, `rooms/${roomCode}/presence`);
    const presenceCb = onValue(presenceRef, (snap) => {
      const val = snap.val() as Partial<Record<SeatId, PeerConnectionStatus>> | null;
      if (!val) return;
      (['south', 'west', 'north', 'east'] as SeatId[]).forEach((seat) => {
        if (val[seat] === 'connected' || val[seat] === 'reconnecting') {
          this.peerStatus[seat] = val[seat]!;
        }
      });
      this.emitConnectionStatus();
    });
    this.firebaseUnsubs.push(() => off(presenceRef, 'value', presenceCb));

    // 4. Real-time Quick Chat / Emoji Reactions
    const reactionRef = ref(db, `rooms/${roomCode}/lastReaction`);
    const reactionCb = onValue(reactionRef, (snap) => {
      const val = snap.val() as IncomingChatReaction | null;
      if (!val || !val.text || val.senderId === this.localPlayerId) return;
      for (const listener of this.reactionListeners) {
        listener(val);
      }
    });
    this.firebaseUnsubs.push(() => off(reactionRef, 'value', reactionCb));

    // 5. Synchronized 25s Turn Timer Ring
    const timerRef = ref(db, `rooms/${roomCode}/turnTimer`);
    const timerCb = onValue(timerRef, (snap) => {
      const val = snap.val() as SyncedTurnTimer | null;
      for (const listener of this.turnTimerListeners) {
        listener(val);
      }
    });
    this.firebaseUnsubs.push(() => off(timerRef, 'value', timerCb));

    // 6. Sanitized private hand channel — player receives ONLY their own hand
    const myHandRef = ref(db, `rooms/${roomCode}/privateHands/${localSeat}`);
    const handCb = onValue(myHandRef, (snap) => {
      const cards = snap.val() as Card[] | null;
      if (!Array.isArray(cards)) return;
      for (const listener of this.privateHandListeners) {
        listener(cards);
      }
    });
    this.firebaseUnsubs.push(() => off(myHandRef, 'value', handCb));

    // 7. Host-authoritative sanitized game state — non-hosts apply this (see
    // useDakGame); hands arrive separately via privateHands/{localSeat} above.
    const publicStateRef = ref(db, `rooms/${roomCode}/publicState`);
    const publicStateCb = onValue(publicStateRef, (snap) => {
      const val = snap.val() as SanitizedPublicGameState | null;
      if (!val) return;
      for (const listener of this.sanitizedStateListeners) {
        listener(val);
      }
    });
    this.firebaseUnsubs.push(() => off(publicStateRef, 'value', publicStateCb));

    // 8. Host-only guest-move inbox — a guest writes one move at a time under
    // `rooms/{roomCode}/moves/{moveId}` (see sendGuestMove). Only the host
    // listens here; the host validates each move against its own game state
    // (useDakGame) and answers under `moveResults/{moveId}`. Moves are
    // consumed (deleted) after delivery so a re-attach never replays one.
    if (this.isLocalHost()) {
      const movesRef = ref(db, `rooms/${roomCode}/moves`);
      const movesCb = onValue(movesRef, (snap) => {
        const val = snap.val() as Record<string, GuestMove> | null;
        if (!val) return;
        for (const move of Object.values(val)) {
          if (!move || typeof move !== 'object' || typeof move.moveId !== 'string') continue;
          if (this.processedGuestMoveIds.has(move.moveId)) continue;
          this.processedGuestMoveIds.add(move.moveId);
          if (this.processedGuestMoveIds.size > 200) {
            const oldest = this.processedGuestMoveIds.values().next().value as
              | string
              | undefined;
            if (oldest) this.processedGuestMoveIds.delete(oldest);
          }
          try {
            for (const listener of this.guestMoveListeners) {
              listener(move);
            }
          } catch {
            // A listener failure must not stall the inbox.
          }
          remove(ref(db, `rooms/${roomCode}/moves/${move.moveId}`)).catch(() => {});
        }
      });
      this.firebaseUnsubs.push(() => off(movesRef, 'value', movesCb));
    }

    // 9. Guest-move results — the host answers each move under
    // `rooms/{roomCode}/moveResults/{moveId}`; the sending guest consumes it
    // (and deletes it) once its in-flight move id matches.
    const moveResultsRef = ref(db, `rooms/${roomCode}/moveResults`);
    const moveResultsCb = onValue(moveResultsRef, (snap) => {
      const val = snap.val() as Record<string, GuestMoveResult> | null;
      if (!val) return;
      for (const result of Object.values(val)) {
        if (!result || typeof result !== 'object' || typeof result.moveId !== 'string') continue;
        for (const listener of this.moveResultListeners) {
          try {
            listener(result);
          } catch {
            // A listener failure must not stall result delivery.
          }
        }
      }
    });
    this.firebaseUnsubs.push(() => off(moveResultsRef, 'value', moveResultsCb));
  }

  private syncRoomToFirebaseRtdb(room: PrivateRoomState) {
    const db = getFirebaseRtdb();
    if (!db) return;
    set(ref(db, `rooms/${room.roomCode}/meta`), room).catch(() => {
      // Safe fallback when offline or unconfigured
    });
  }

  public getLocalSeatId(room: PrivateRoomState | null = this.currentRoom): SeatId | null {
    if (!room) return null;
    const found = (Object.values(room.seats) as NetworkSeatState[]).find(
      (s) => s.playerId === this.localPlayerId
    );
    return found?.seatId ?? null;
  }

  public isLocalHost(): boolean {
    return Boolean(this.currentRoom && this.currentRoom.hostPlayerId === this.localPlayerId);
  }

  public getSavedSession(): SavedPrivateSession | null {
    return readSavedSession();
  }

  public clearSavedSession() {
    writeSavedSession(null);
  }

  /**
   * Attempts automatic session recovery using `{ roomCode, playerId }` in `sessionStorage`
   * if mobile data dropped or the user briefly switched apps.
   */
  public async attemptAutoRejoin(
    username: string,
    avatarId: AvatarId
  ): Promise<{ restored: boolean; room?: PrivateRoomState; identity?: MatchIdentityConfig }> {
    const saved = readSavedSession();
    if (!saved) return { restored: false };

    // 1. Try live Firebase RTDB first if configured
    const db = getFirebaseRtdb();
    if (db && saved.channel === 'firebase') {
      try {
        const snap = await get(ref(db, `rooms/${saved.roomCode}/meta`));
        const remoteRoom = snap.val() as PrivateRoomState | null;
        if (remoteRoom && isRoomExpired(remoteRoom)) {
          await deleteStaleFirebaseRoom(db, saved.roomCode);
          writeSavedSession(null);
          return { restored: false };
        }
        if (remoteRoom) {
          const seat = (Object.values(remoteRoom.seats) as NetworkSeatState[]).find(
            (s) => s.playerId === saved.playerId
          );
          if (seat) {
            const refreshed: PrivateRoomState = {
              ...remoteRoom,
              seats: {
                ...remoteRoom.seats,
                [seat.seatId]: {
                  ...seat,
                  username: sanitizeUsername(username, seat.username),
                  avatarId,
                  connected: true,
                },
              },
              updatedAt: Date.now(),
            };
            this.currentRoom = refreshed;
            this.persistRoomSnapshot(refreshed);
            this.attachFirebaseRoomListeners(refreshed.roomCode, seat.seatId);
            update(ref(db, `rooms/${refreshed.roomCode}/meta/seats/${seat.seatId}`), {
              connected: true,
              username: refreshed.seats[seat.seatId].username,
              avatarId,
            }).catch(() => {});
            this.emit();
            return {
              restored: true,
              room: refreshed,
              identity: refreshed.matchStarted ? this.buildMatchIdentity(refreshed) : undefined,
            };
          }
        }
      } catch {
        // Fall through to local snapshot
      }
    }

    // 2. Fallback to local session snapshot
    const cached = this.loadRoomSnapshot(saved.roomCode);
    if (!cached) return { restored: false };
    if (isRoomExpired(cached)) return { restored: false };

    const matchingSeat = (Object.values(cached.seats) as NetworkSeatState[]).find(
      (s) => s.playerId === saved.playerId
    );
    if (!matchingSeat) return { restored: false };

    this.currentRoom = cached;
    this.emit();
    return {
      restored: true,
      room: cached,
      identity: cached.matchStarted ? this.buildMatchIdentity(cached) : undefined,
    };
  }

  /**
   * Host-Authoritative sanitized game state broadcast:
   * - Sends ONLY card counts (`handCounts`) in `rooms/{roomCode}/publicState`
   * - Sends each player's private hand to `rooms/{roomCode}/privateHands/{seatId}`
   * - Keeps hidden trump suit masked until revealed.
   */
  public broadcastHostGameState(gameState: DakGameState) {
    const room = this.currentRoom;
    if (!room || room.hostPlayerId !== this.localPlayerId) return;

    const publicState: SanitizedPublicGameState = {
      phase: gameState.phase,
      roundNumber: gameState.roundNumber,
      dealerSeat: gameState.dealerSeat,
      handCounts: {
        south: gameState.hands.south.length,
        west: gameState.hands.west.length,
        north: gameState.hands.north.length,
        east: gameState.hands.east.length,
      },
      biddingOrder: gameState.biddingOrder,
      currentBidderIndex: gameState.currentBidderIndex,
      bids: gameState.bids,
      highestBid: gameState.highestBid,
      highestBidder: gameState.highestBidder,
      activeTurnSeat: gameState.activeTurnSeat,
      trumpSuitIfRevealed: gameState.trump.isRevealed ? gameState.trump.suit : null,
      trumpCardIfRevealed: gameState.trump.isRevealed ? gameState.trump.hiddenCard : null,
      trumpIsRevealed: gameState.trump.isRevealed,
      trumpHiddenBy: gameState.trump.hiddenBy,
      trumpRevealedBy: gameState.trump.revealedBy,
      trickNumber: gameState.trickNumber,
      trickLeader: gameState.trickLeader,
      leadSuit: gameState.leadSuit,
      currentTrickPlays: gameState.currentTrickPlays,
      tableCards: gameState.tableCards,
      lastCompletedTrick: gameState.lastCompletedTrick,
      roundTricksWon: gameState.roundTricksWon,
      cumulativePoints: gameState.cumulativePoints,
      statusBannerBn: gameState.statusBannerBn,
      updatedAt: Date.now(),
    };

    const db = getFirebaseRtdb();
    if (db && room.channel === 'firebase') {
      update(ref(db, `rooms/${room.roomCode}`), {
        publicState,
        'privateHands/south': gameState.hands.south,
        'privateHands/west': gameState.hands.west,
        'privateHands/north': gameState.hands.north,
        'privateHands/east': gameState.hands.east,
      }).catch(() => {});
    }

    this.dispatchMessage({
      type: 'SANITIZED_STATE_SYNC',
      roomCode: room.roomCode,
      publicState,
    });
  }

  /**
   * Broadcasts the live 25s Turn Timer Ring state across devices.
   */
  public broadcastTurnTimer(timer: SyncedTurnTimer | null) {
    const room = this.currentRoom;
    if (!room || room.hostPlayerId !== this.localPlayerId) return;

    const db = getFirebaseRtdb();
    if (db && room.channel === 'firebase') {
      set(ref(db, `rooms/${room.roomCode}/turnTimer`), timer).catch(() => {});
    }

    this.dispatchMessage({
      type: 'TURN_TIMER_SYNC',
      roomCode: room.roomCode,
      timer,
    });
  }

  /**
   * Guest → host move transport (WEB online via Firebase RTDB + same-browser
   * preview via BroadcastChannel, mirroring sendChatReaction).
   *
   * - Firebase: one write to `rooms/{roomCode}/moves/{moveId}`; the host's
   *   `moves` listener (attached in attachFirebaseRoomListeners) picks it up.
   * - Preview: the same move is also dispatched as a GUEST_MOVE
   *   BroadcastChannel message, so two tabs on one browser can play without
   *   Firebase configured.
   * - Bluetooth: the web app has NO Bluetooth transport — NetworkChannel is
   *   `'firebase'` only and no web Bluetooth/Nearby channel exists in this
   *   file — so there is deliberately no Bluetooth send path here. (Android
   *   Nearby/Bluetooth lives in the native app, not the web build.)
   * Returns the stamped move, or null when there is no room or the caller is
   * the host (hosts apply moves locally, they never send them).
   */
  public sendGuestMove(params: {
    seat: SeatId;
    kind: GuestMoveKind;
    amount?: number;
    cardId?: string;
  }): GuestMove | null {
    const room = this.currentRoom;
    if (!room) return null;
    if (room.hostPlayerId === this.localPlayerId) return null;
    const move: GuestMove = {
      moveId: createClientId(),
      roomCode: room.roomCode,
      seat: params.seat,
      senderId: this.localPlayerId,
      kind: params.kind,
      amount: params.amount,
      cardId: params.cardId,
      sentAt: Date.now(),
    };
    const db = getFirebaseRtdb();
    if (db && room.channel === 'firebase') {
      set(ref(db, `rooms/${room.roomCode}/moves/${move.moveId}`), move).catch(() => {});
    }
    this.dispatchMessage({ type: 'GUEST_MOVE', move });
    return move;
  }

  /**
   * Host → guest answer for one move. Firebase: one write to
   * `rooms/{roomCode}/moveResults/{moveId}`; preview: GUEST_MOVE_RESULT
   * BroadcastChannel message. Host-only: silently ignored otherwise.
   */
  public sendMoveResult(result: GuestMoveResult): void {
    const room = this.currentRoom;
    if (!room || room.hostPlayerId !== this.localPlayerId) return;
    const db = getFirebaseRtdb();
    if (db && room.channel === 'firebase') {
      set(ref(db, `rooms/${room.roomCode}/moveResults/${result.moveId}`), result).catch(
        () => {}
      );
    }
    this.dispatchMessage({ type: 'GUEST_MOVE_RESULT', result });
  }

  /** Best-effort cleanup of a move result the guest has already consumed. */
  public removeMoveResult(moveId: string): void {
    const room = this.currentRoom;
    if (!room) return;
    const db = getFirebaseRtdb();
    if (db && room.channel === 'firebase') {
      remove(ref(db, `rooms/${room.roomCode}/moveResults/${moveId}`)).catch(() => {});
    }
  }

  public subscribeGuestMoves(listener: GuestMoveListener): () => void {
    this.guestMoveListeners.add(listener);
    return () => {
      this.guestMoveListeners.delete(listener);
    };
  }

  public subscribeMoveResults(listener: MoveResultListener): () => void {
    this.moveResultListeners.add(listener);
    return () => {
      this.moveResultListeners.delete(listener);
    };
  }

  public subscribe(listener: RoomListener): () => void {
    this.listeners.add(listener);
    listener(this.currentRoom);
    return () => {
      this.listeners.delete(listener);
    };
  }

  public subscribeChatReactions(listener: ReactionListener): () => void {
    this.reactionListeners.add(listener);
    return () => {
      this.reactionListeners.delete(listener);
    };
  }

  public subscribeConnectionStatus(listener: ConnectionStatusListener): () => void {
    this.connectionListeners.add(listener);
    listener({ ...this.peerStatus });
    return () => {
      this.connectionListeners.delete(listener);
    };
  }

  public subscribeTurnTimer(listener: TurnTimerListener): () => void {
    this.turnTimerListeners.add(listener);
    return () => {
      this.turnTimerListeners.delete(listener);
    };
  }

  public subscribePrivateHand(listener: PrivateHandListener): () => void {
    this.privateHandListeners.add(listener);
    return () => {
      this.privateHandListeners.delete(listener);
    };
  }

  public subscribeSanitizedState(listener: SanitizedStateListener): () => void {
    this.sanitizedStateListeners.add(listener);
    return () => {
      this.sanitizedStateListeners.delete(listener);
    };
  }

  private emitConnectionStatus() {
    const snap = { ...this.peerStatus };
    for (const listener of this.connectionListeners) {
      listener(snap);
    }
  }

  public setPeerStatus(seat: SeatId, status: PeerConnectionStatus) {
    if (this.peerStatus[seat] === status) return;
    this.peerStatus = { ...this.peerStatus, [seat]: status };
    this.emitConnectionStatus();
  }

  private setAllPeerStatuses(status: PeerConnectionStatus) {
    this.peerStatus = {
      south: status,
      west: status,
      north: status,
      east: status,
    };
    this.emitConnectionStatus();
  }

  public sendChatReaction(seat: SeatId, text: string) {
    const room = this.currentRoom;
    const timestamp = Date.now();
    const roomCode = room?.roomCode ?? 'LOCAL';
    const payload: IncomingChatReaction = {
      roomCode,
      seat,
      senderId: this.localPlayerId,
      text,
      timestamp,
    };

    if (room) {
      const db = getFirebaseRtdb();
      if (db && room.channel === 'firebase') {
        set(ref(db, `rooms/${room.roomCode}/lastReaction`), payload).catch(() => {});
      }
      this.dispatchMessage({ type: 'CHAT_REACTION', ...payload });
    }
  }

  public getRoomState(): PrivateRoomState | null {
    return this.currentRoom;
  }

  private emit() {
    for (const listener of this.listeners) {
      listener(this.currentRoom);
    }
  }

  private persistRoomSnapshot(room: PrivateRoomState) {
    if (typeof window === 'undefined') return;
    try {
      window.localStorage.setItem(
        `${STORAGE_ROOM_PREFIX}${room.roomCode}`,
        JSON.stringify(room)
      );
    } catch {
      // Ignore storage quota restrictions
    }
  }

  private loadRoomSnapshot(roomCode: string): PrivateRoomState | null {
    if (typeof window === 'undefined') return null;
    try {
      const raw = window.localStorage.getItem(`${STORAGE_ROOM_PREFIX}${roomCode}`);
      if (!raw) return null;
      return JSON.parse(raw) as PrivateRoomState;
    } catch {
      return null;
    }
  }

  private dispatchMessage(message: NetworkMessage) {
    // 1. Safe Browser Preview Sync (BroadcastChannel across local tabs)
    if (this.bc) {
      try {
        this.bc.postMessage(message);
      } catch {
        // Ignore closed channel
      }
    }

  }

  private handleIncomingMessage(msg: NetworkMessage) {
    if (!msg || typeof msg !== 'object') return;

    if (msg.type === 'CHAT_REACTION') {
      if (this.currentRoom && msg.roomCode !== this.currentRoom.roomCode) return;
      for (const listener of this.reactionListeners) {
        listener({
          roomCode: msg.roomCode,
          seat: msg.seat,
          senderId: msg.senderId,
          text: msg.text,
          timestamp: msg.timestamp,
        });
      }
      return;
    }

    if (msg.type === 'TURN_TIMER_SYNC') {
      if (this.currentRoom && msg.roomCode !== this.currentRoom.roomCode) return;
      for (const listener of this.turnTimerListeners) {
        listener(msg.timer);
      }
      return;
    }

    if (msg.type === 'SANITIZED_STATE_SYNC') {
      if (this.currentRoom && msg.roomCode !== this.currentRoom.roomCode) return;
      for (const listener of this.sanitizedStateListeners) {
        listener(msg.publicState);
      }
      return;
    }

    if (msg.type === 'GUEST_MOVE') {
      if (!this.currentRoom || msg.move.roomCode !== this.currentRoom.roomCode) return;
      if (this.currentRoom.hostPlayerId !== this.localPlayerId) return;
      if (this.processedGuestMoveIds.has(msg.move.moveId)) return;
      this.processedGuestMoveIds.add(msg.move.moveId);
      for (const listener of this.guestMoveListeners) {
        try {
          listener(msg.move);
        } catch {
          // A listener failure must not stall the inbox.
        }
      }
      return;
    }

    if (msg.type === 'GUEST_MOVE_RESULT') {
      if (!this.currentRoom || msg.result.roomCode !== this.currentRoom.roomCode) return;
      for (const listener of this.moveResultListeners) {
        try {
          listener(msg.result);
        } catch {
          // A listener failure must not stall result delivery.
        }
      }
      return;
    }

    if (msg.type === 'ROOM_SYNC') {
      const incoming = msg.room;
      const matchesActive =
        this.currentRoom?.roomCode === incoming.roomCode ||
        this.pendingJoinCode === incoming.roomCode;
      if (!matchesActive) return;

      if (!this.currentRoom || incoming.updatedAt >= this.currentRoom.updatedAt) {
        this.currentRoom = incoming;
        if (this.pendingJoinCode === incoming.roomCode) {
          this.pendingJoinCode = null;
        }
        this.emit();
      }
      return;
    }

    if (!this.currentRoom || this.currentRoom.roomCode !== msg.roomCode) return;

    const isHost = this.currentRoom.hostPlayerId === this.localPlayerId;

    if (msg.type === 'JOIN_REQUEST' && isHost) {
      const room = this.currentRoom;
      const cleanName = sanitizeUsername(msg.username, 'Player');
      const existingSeat = (Object.values(room.seats) as NetworkSeatState[]).find(
        (s) => s.playerId === msg.playerId
      );

      if (existingSeat) {
        const updated: PrivateRoomState = {
          ...room,
          seats: {
            ...room.seats,
            [existingSeat.seatId]: {
              ...existingSeat,
              username: cleanName,
              avatarId: msg.avatarId,
              connected: true,
            },
          },
          updatedAt: Date.now(),
        };
        this.commitHostRoom(updated);
        return;
      }

      if (room.matchStarted) return;

      // Assign first available human seat (Seat 2 -> Seat 3 -> Seat 4)
      const seatPriority: SeatId[] = ['west', 'north', 'east'];
      const openSeatId = seatPriority.find(
        (id) => !room.seats[id].isBot && !room.seats[id].connected
      );
      if (!openSeatId) return;

      const updated: PrivateRoomState = {
        ...room,
        seats: {
          ...room.seats,
          [openSeatId]: {
            ...room.seats[openSeatId],
            playerId: msg.playerId,
            username: cleanName,
            avatarId: msg.avatarId,
            connected: true,
          },
        },
        updatedAt: Date.now(),
      };
      this.commitHostRoom(updated);
      return;
    }

    if (msg.type === 'TEAM_NAMES_UPDATE') {
      const nextNames: TeamNames = {
        X: sanitizeTeamName(msg.teamNames.X, DEFAULT_PRIVATE_TEAM_NAMES.X),
        Y: sanitizeTeamName(msg.teamNames.Y, DEFAULT_PRIVATE_TEAM_NAMES.Y),
      };
      const updated: PrivateRoomState = {
        ...this.currentRoom,
        teamNames: nextNames,
        updatedAt: Date.now(),
      };
      if (isHost) {
        this.commitHostRoom(updated);
      } else {
        this.currentRoom = updated;
        this.emit();
      }
      return;
    }

    if (msg.type === 'PLAYER_UPDATE' && isHost) {
      const targetSeat = (Object.values(this.currentRoom.seats) as NetworkSeatState[]).find(
        (s) => s.playerId === msg.playerId
      );
      if (!targetSeat) return;

      const updated: PrivateRoomState = {
        ...this.currentRoom,
        seats: {
          ...this.currentRoom.seats,
          [targetSeat.seatId]: {
            ...targetSeat,
            username: sanitizeUsername(msg.username, targetSeat.username),
            avatarId: msg.avatarId,
          },
        },
        updatedAt: Date.now(),
      };
      this.commitHostRoom(updated);
      return;
    }

    if (msg.type === 'LEAVE_ROOM' && isHost) {
      const targetSeat = (Object.values(this.currentRoom.seats) as NetworkSeatState[]).find(
        (s) => s.playerId === msg.playerId && !s.isHost
      );
      if (!targetSeat) return;

      const updated: PrivateRoomState = {
        ...this.currentRoom,
        seats: {
          ...this.currentRoom.seats,
          [targetSeat.seatId]: {
            ...targetSeat,
            playerId: null,
            username: '',
            connected: false,
          },
        },
        updatedAt: Date.now(),
      };
      this.commitHostRoom(updated);
    }
  }

  private commitHostRoom(room: PrivateRoomState) {
    this.currentRoom = room;
    this.persistRoomSnapshot(room);
    writeSavedSession({
      roomCode: room.roomCode,
      playerId: this.localPlayerId,
      seatId: 'south',
      channel: room.channel,
      savedAt: Date.now(),
    });
    if (room.channel === 'firebase') {
      this.syncRoomToFirebaseRtdb(room);
      this.attachFirebaseRoomListeners(room.roomCode, 'south');
    }
    this.dispatchMessage({ type: 'ROOM_SYNC', room });
    this.emit();
  }

  /**
   * Creates & hosts a new Host-Authoritative Private Room with a unique 4-digit room code.
   */
  public async createRoom(params: {
    roomCode?: string;
    channel: NetworkChannel;
    matchFormat: PrivateMatchFormat;
    hostUsername: string;
    hostAvatarId: AvatarId;
    teamNames?: TeamNames;
  }): Promise<PrivateRoomState | null> {
    const db = getFirebaseRtdb();
    // Claim the 4-digit code atomically: abort if a live room already owns it,
    // overwrite only a stale (expired) one, retry with a fresh code on collision.
    for (let attempt = 0; attempt < 5; attempt++) {
      const rawCode = (
        attempt === 0 ? (params.roomCode ?? generatePrivateRoomCode()) : generatePrivateRoomCode()
      ).replace(/\D/g, '');
      const code = rawCode.length === 4 ? rawCode : generatePrivateRoomCode();
      if (db && params.channel === 'firebase') {
        const built = this.buildRoomForCreate(params, code);
        const result = await runTransaction(
          ref(db, `rooms/${code}/meta`),
          (current: PrivateRoomState | null) => {
            if (current === null) return built;
            if (isRoomExpired(current)) return built;
            return; // abort: live room already owns this code
          }
        ).catch(() => null);
        if (result?.committed) {
          this.pendingJoinCode = null;
          this.setAllPeerStatuses('connected');
          this.commitHostRoom(built);
          return built;
        }
        if (params.roomCode) return null; // explicit code is taken; do not silently re-code
        continue;
      }
      return this.createRoomLocal(params, code);
    }
    return null;
  }

  private buildRoomForCreate(
    params: {
      channel: NetworkChannel;
      matchFormat: PrivateMatchFormat;
      hostUsername: string;
      hostAvatarId: AvatarId;
      teamNames?: TeamNames;
    },
    code: string
  ): PrivateRoomState {
    const teamNames: TeamNames = {
      X: sanitizeTeamName(
        params.teamNames?.X ?? DEFAULT_PRIVATE_TEAM_NAMES.X,
        DEFAULT_PRIVATE_TEAM_NAMES.X
      ),
      Y: sanitizeTeamName(
        params.teamNames?.Y ?? DEFAULT_PRIVATE_TEAM_NAMES.Y,
        DEFAULT_PRIVATE_TEAM_NAMES.Y
      ),
    };
    const now = Date.now();
    return {
      roomCode: code,
      channel: params.channel,
      matchFormat: params.matchFormat,
      hostPlayerId: this.localPlayerId,
      teamNames,
      seats: createInitialSeats({
        hostPlayerId: this.localPlayerId,
        hostUsername: params.hostUsername,
        hostAvatarId: params.hostAvatarId,
        matchFormat: params.matchFormat,
      }),
      matchStarted: false,
      updatedAt: now,
      createdAt: now,
      expiresAt: now + ROOM_TTL_MS,
    };
  }

  private createRoomLocal(
    params: {
      channel: NetworkChannel;
      matchFormat: PrivateMatchFormat;
      hostUsername: string;
      hostAvatarId: AvatarId;
      teamNames?: TeamNames;
    },
    code: string
  ): PrivateRoomState {
    const room = this.buildRoomForCreate(params, code);
    this.pendingJoinCode = null;
    this.setAllPeerStatuses('connected');
    this.commitHostRoom(room);
    return room;
  }

  /**
   * Validates and joins an Online Room (`rooms/{roomCode}`) via Firebase RTDB or local preview snapshot.
   * Returns crisp Bengali errors:
   * - "ভুল রুম কোড"
   * - "রুমটি পূর্ণ হয়ে গেছে"
   * - "খেলা ইতিমধ্যে শুরু হয়ে গেছে"
   */
  public async joinOnlineRoom(params: {
    roomCode: string;
    username: string;
    avatarId: AvatarId;
  }): Promise<JoinOnlineRoomResult> {
    const cleanCode = params.roomCode.replace(/\D/g, '').slice(0, 4);
    if (cleanCode.length !== 4) {
      return {
        ok: false,
        errorCode: 'INVALID_CODE',
        errorBn: 'Invalid Room Code',
      };
    }

    const cleanName = sanitizeUsername(params.username, 'Player');
    let targetRoom: PrivateRoomState | null = null;
    const db = getFirebaseRtdb();

    if (db) {
      try {
        const snap = await get(ref(db, `rooms/${cleanCode}/meta`));
        targetRoom = (snap.val() as PrivateRoomState | null) ?? null;
      } catch {
        targetRoom = null;
      }
    }

    if (!targetRoom) {
      targetRoom = this.loadRoomSnapshot(cleanCode);
    }

    if (!targetRoom) {
      return {
        ok: false,
        errorCode: 'ROOM_NOT_FOUND',
        errorBn: 'Invalid Room Code',
      };
    }

    if (isRoomExpired(targetRoom)) {
      if (db) {
        await deleteStaleFirebaseRoom(db, cleanCode);
      }
      return {
        ok: false,
        errorCode: 'ROOM_EXPIRED',
        errorBn: 'Room expired',
      };
    }

    // Check if this player is already seated (automatic reconnect even if match started)
    const existingSeat = (Object.values(targetRoom.seats) as NetworkSeatState[]).find(
      (s) => s.playerId === this.localPlayerId
    );
    if (existingSeat) {
      const updatedRoom: PrivateRoomState = {
        ...targetRoom,
        seats: {
          ...targetRoom.seats,
          [existingSeat.seatId]: {
            ...existingSeat,
            username: cleanName,
            avatarId: params.avatarId,
            connected: true,
          },
        },
        updatedAt: Date.now(),
      };
      this.currentRoom = updatedRoom;
      this.persistRoomSnapshot(updatedRoom);
      writeSavedSession({
        roomCode: cleanCode,
        playerId: this.localPlayerId,
        seatId: existingSeat.seatId,
        channel: 'firebase',
        savedAt: Date.now(),
      });
      if (db) {
        update(ref(db, `rooms/${cleanCode}/meta/seats/${existingSeat.seatId}`), {
          username: cleanName,
          avatarId: params.avatarId,
          connected: true,
        }).catch(() => {});
        this.attachFirebaseRoomListeners(cleanCode, existingSeat.seatId);
      }
      this.emit();
      return { ok: true, room: updatedRoom, rejoined: true };
    }

    if (targetRoom.matchStarted) {
      return {
        ok: false,
        errorCode: 'MATCH_ALREADY_STARTED',
        errorBn: 'Match already started',
      };
    }

    const seatPriority: SeatId[] = ['west', 'north', 'east'];
    const openSeatId = seatPriority.find(
      (id) => !targetRoom!.seats[id].isBot && !targetRoom!.seats[id].connected
    );
    if (!openSeatId) {
      return {
        ok: false,
        errorCode: 'ROOM_FULL',
        errorBn: 'Room is full',
      };
    }

    const updatedRoom: PrivateRoomState = {
      ...targetRoom,
      seats: {
        ...targetRoom.seats,
        [openSeatId]: {
          ...targetRoom.seats[openSeatId],
          playerId: this.localPlayerId,
          username: cleanName,
          avatarId: params.avatarId,
          connected: true,
        },
      },
      updatedAt: Date.now(),
    };

    this.pendingJoinCode = cleanCode;
    this.currentRoom = updatedRoom;
    this.persistRoomSnapshot(updatedRoom);
    writeSavedSession({
      roomCode: cleanCode,
      playerId: this.localPlayerId,
      seatId: openSeatId,
      channel: 'firebase',
      savedAt: Date.now(),
    });

    if (db) {
      // Claim exactly the seat computed above, atomically: abort if the seat
      // was taken, the match started, or the room expired since the read.
      // On abort the caller retries joinOnlineRoom and is offered the next seat.
      const result = await runTransaction(
        ref(db, `rooms/${cleanCode}/meta`),
        (current: PrivateRoomState | null) => {
          if (!current || isRoomExpired(current)) return;
          if (current.matchStarted) return;
          const seat = current.seats[openSeatId];
          if (!seat || seat.isBot || seat.connected || seat.playerId) return;
          return {
            ...current,
            seats: {
              ...current.seats,
              [openSeatId]: {
                ...seat,
                playerId: this.localPlayerId,
                username: cleanName,
                avatarId: params.avatarId,
                connected: true,
              },
            },
            updatedAt: Date.now(),
          };
        }
      ).catch(() => null);
      if (!result?.committed) {
        return {
          ok: false,
          errorCode: 'ROOM_FULL',
          errorBn: 'Room is full',
        };
      }
      this.attachFirebaseRoomListeners(cleanCode, openSeatId);
    }

    this.dispatchMessage({
      type: 'JOIN_REQUEST',
      roomCode: cleanCode,
      playerId: this.localPlayerId,
      username: cleanName,
      avatarId: params.avatarId,
    });
    this.emit();
    return { ok: true, room: updatedRoom };
  }

  public setMatchFormat(matchFormat: PrivateMatchFormat) {
    if (!this.currentRoom || this.currentRoom.hostPlayerId !== this.localPlayerId) return;
    const prev = this.currentRoom;
    const isTwoBots = matchFormat === '2_HUMANS_2_BOTS';

    const nextSeats: Record<SeatId, NetworkSeatState> = {
      ...prev.seats,
      north: isTwoBots
        ? {
            seatNumber: 3,
            seatId: 'north',
            team: 'X',
            playerId: 'bot-partner',
            username: 'Partner',
            avatarId: 2,
            isBot: true,
            isHost: false,
            connected: true,
          }
        : prev.seats.north.isBot
          ? {
              seatNumber: 3,
              seatId: 'north',
              team: 'X',
              playerId: null,
              username: '',
              avatarId: 2,
              isBot: false,
              isHost: false,
              connected: false,
            }
          : prev.seats.north,
      east: isTwoBots
        ? {
            seatNumber: 4,
            seatId: 'east',
            team: 'Y',
            playerId: 'bot-2',
            username: 'Bot 2',
            avatarId: 3,
            isBot: true,
            isHost: false,
            connected: true,
          }
        : prev.seats.east.isBot
          ? {
              seatNumber: 4,
              seatId: 'east',
              team: 'Y',
              playerId: null,
              username: '',
              avatarId: 3,
              isBot: false,
              isHost: false,
              connected: false,
            }
          : prev.seats.east,
    };

    this.commitHostRoom({
      ...prev,
      matchFormat,
      seats: nextSeats,
      updatedAt: Date.now(),
    });
  }

  public updateTeamNames(partial: Partial<TeamNames>) {
    if (!this.currentRoom) return;
    const nextTeamNames: TeamNames = {
      X:
        partial.X !== undefined
          ? sanitizeTeamName(partial.X, DEFAULT_PRIVATE_TEAM_NAMES.X)
          : this.currentRoom.teamNames.X,
      Y:
        partial.Y !== undefined
          ? sanitizeTeamName(partial.Y, DEFAULT_PRIVATE_TEAM_NAMES.Y)
          : this.currentRoom.teamNames.Y,
    };

    const updated: PrivateRoomState = {
      ...this.currentRoom,
      teamNames: nextTeamNames,
      updatedAt: Date.now(),
    };

    if (this.currentRoom.hostPlayerId === this.localPlayerId) {
      this.commitHostRoom(updated);
    } else {
      this.currentRoom = updated;
      const db = getFirebaseRtdb();
      if (db && updated.channel === 'firebase') {
        update(ref(db, `rooms/${updated.roomCode}/meta`), {
          teamNames: nextTeamNames,
          updatedAt: updated.updatedAt,
        }).catch(() => {});
      }
      this.emit();
      this.dispatchMessage({
        type: 'TEAM_NAMES_UPDATE',
        roomCode: updated.roomCode,
        teamNames: nextTeamNames,
        senderId: this.localPlayerId,
      });
    }
  }

  public updateLocalPlayer(username: string, avatarId: AvatarId) {
    if (!this.currentRoom) return;
    const cleanName = sanitizeUsername(username);
    const localSeat = (Object.values(this.currentRoom.seats) as NetworkSeatState[]).find(
      (s) => s.playerId === this.localPlayerId
    );
    if (!localSeat) return;

    if (this.currentRoom.hostPlayerId === this.localPlayerId) {
      this.commitHostRoom({
        ...this.currentRoom,
        seats: {
          ...this.currentRoom.seats,
          [localSeat.seatId]: {
            ...localSeat,
            username: cleanName,
            avatarId,
          },
        },
        updatedAt: Date.now(),
      });
    } else {
      const db = getFirebaseRtdb();
      if (db && this.currentRoom.channel === 'firebase') {
        update(ref(db, `rooms/${this.currentRoom.roomCode}/meta/seats/${localSeat.seatId}`), {
          username: cleanName,
          avatarId,
        }).catch(() => {});
      }
      this.dispatchMessage({
        type: 'PLAYER_UPDATE',
        roomCode: this.currentRoom.roomCode,
        playerId: this.localPlayerId,
        username: cleanName,
        avatarId,
      });
    }
  }

  public joinRoom(params: {
    roomCode: string;
    channel: NetworkChannel;
    username: string;
    avatarId: AvatarId;
  }): { foundLocalSnapshot: boolean } {
    const cleanCode = params.roomCode.replace(/\D/g, '').slice(0, 4);
    this.pendingJoinCode = cleanCode;
    writeSavedSession({
      roomCode: cleanCode,
      playerId: this.localPlayerId,
      channel: params.channel,
      savedAt: Date.now(),
    });

    this.dispatchMessage({
      type: 'JOIN_REQUEST',
      roomCode: cleanCode,
      playerId: this.localPlayerId,
      username: sanitizeUsername(params.username),
      avatarId: params.avatarId,
    });

    const cached = this.loadRoomSnapshot(cleanCode);
    if (cached && !isRoomExpired(cached)) {
      this.currentRoom = cached;
      this.emit();
      return { foundLocalSnapshot: true };
    }
    return { foundLocalSnapshot: false };
  }

  public startRoomMatch(): MatchIdentityConfig | null {
    if (!this.currentRoom) return null;
    if (this.currentRoom.hostPlayerId === this.localPlayerId) {
      this.commitHostRoom({
        ...this.currentRoom,
        matchStarted: true,
        updatedAt: Date.now(),
      });
    }
    return this.buildMatchIdentity(this.currentRoom);
  }

  public leaveRoom() {
    if (!this.currentRoom) return;
    const room = this.currentRoom;
    this.dispatchMessage({
      type: 'LEAVE_ROOM',
      roomCode: room.roomCode,
      playerId: this.localPlayerId,
    });
    this.detachFirebaseRoomListeners();
    writeSavedSession(null);
    this.currentRoom = null;
    this.pendingJoinCode = null;
    this.emit();
  }

  public getHumanCounts(room: PrivateRoomState): {
    joinedHumans: number;
    requiredHumans: number;
    isReady: boolean;
  } {
    const seats = Object.values(room.seats) as NetworkSeatState[];
    const joinedHumans = seats.filter((s) => !s.isBot && s.connected).length;
    const requiredHumans = room.matchFormat === '4_HUMANS' ? 4 : 2;
    return {
      joinedHumans,
      requiredHumans,
      isReady: joinedHumans >= requiredHumans,
    };
  }

  public buildMatchIdentity(room: PrivateRoomState): MatchIdentityConfig {
    const seats = room.seats;
    return {
      mode: 'PRIVATE',
      playerNames: {
        south: seats.south.username || 'Player 1',
        west: seats.west.username || (seats.west.isBot ? 'Bot 1' : 'Player 2'),
        north: seats.north.username || (seats.north.isBot ? 'Partner' : 'Player 3'),
        east: seats.east.username || (seats.east.isBot ? 'Bot 2' : 'Player 4'),
      },
      teamNames: {
        X: sanitizeTeamName(room.teamNames.X, DEFAULT_PRIVATE_TEAM_NAMES.X),
        Y: sanitizeTeamName(room.teamNames.Y, DEFAULT_PRIVATE_TEAM_NAMES.Y),
      },
    };
  }
}

export const networkManager = new DakNetworkManager();
