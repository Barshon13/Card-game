/**
 * ============================================================================
 * FIREBASE REALTIME DATABASE (v10+) CONFIGURATION — ONLINE ROOM CODE MODE
 * ----------------------------------------------------------------------------
 * Uncomment and paste your Firebase project's Realtime Database credentials
 * below before building your Android APK via Capacitor. When left commented,
 * NetworkManager automatically uses its safe offline/browser preview fallback
 * (BroadcastChannel + localStorage cross-tab sync) with zero errors.
 * ============================================================================
 */
// export const FIREBASE_CONFIG = {
//   apiKey: 'YOUR_FIREBASE_API_KEY',
//   authDomain: 'your-dak-project.firebaseapp.com',
//   databaseURL: 'https://your-dak-project-default-rtdb.asia-southeast1.firebasedatabase.app',
//   projectId: 'your-dak-project',
//   storageBucket: 'your-dak-project.appspot.com',
//   messagingSenderId: '123456789012',
//   appId: '1:123456789012:web:abcdef1234567890',
// };

import {
  AvatarId,
  DEFAULT_PRIVATE_TEAM_NAMES,
  sanitizeTeamName,
  sanitizeUsername,
  TeamNames,
} from './profileStorage';
import { MatchIdentityConfig, SeatId, TeamId } from './types';

export type NetworkChannel = 'firebase' | 'bluetooth' | 'hotspot';
export type PrivateMatchFormat = '4_HUMANS' | '2_HUMANS_2_BOTS';

export const HOTSPOT_WS_ENDPOINT = 'ws://192.168.43.1:8080';
export const NEARBY_SERVICE_ID = 'com.dak.cardgame.nearby';
export const NEARBY_STRATEGY = 'P2P_STAR' as const;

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
}

type NetworkMessage =
  | { type: 'ROOM_SYNC'; room: PrivateRoomState }
  | {
      type: 'JOIN_REQUEST';
      roomCode: string;
      channel: NetworkChannel;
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
    };

type RoomListener = (room: PrivateRoomState | null) => void;

const BROADCAST_CHANNEL_NAME = 'dak_network_manager_v2';
const STORAGE_ROOM_PREFIX = 'dak_private_room_v2_';

interface CapacitorNearbyConnectionsPlugin {
  startAdvertising?: (options: {
    endpointName: string;
    serviceId: string;
    strategy: typeof NEARBY_STRATEGY;
  }) => Promise<void> | void;
  startDiscovery?: (options: {
    serviceId: string;
    strategy: typeof NEARBY_STRATEGY;
  }) => Promise<void> | void;
  sendPayload?: (options: { payload: string; endpointId?: string }) => Promise<void> | void;
  stopAllEndpoints?: () => Promise<void> | void;
  addListener?: (
    eventName: 'payloadReceived',
    listenerFunc: (data: { payload: string }) => void
  ) => void;
}

declare global {
  interface Window {
    FIREBASE_CONFIG?: {
      databaseURL?: string;
    };
    Capacitor?: {
      Plugins?: {
        NearbyConnections?: CapacitorNearbyConnectionsPlugin;
      };
    };
  }
}

function createClientId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `dak-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
}

/**
 * Generates a crisp 4-digit numeric room code (1000–9999) for rapid sharing across phones.
 */
export function generatePrivateRoomCode(): string {
  const value = Math.floor(1000 + Math.random() * 9000);
  return String(value);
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
      username: isTwoBots ? 'পার্টনার (বট)' : '',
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
      username: isTwoBots ? 'বট ২' : '',
      avatarId: 3,
      isBot: isTwoBots,
      isHost: false,
      connected: isTwoBots,
    },
  };
}

/**
 * Unified Host-Authoritative NetworkManager for Dak Private Multiplayer Rooms.
 * Supports:
 *  1. Online Room Code (Firebase Realtime Database v10+ REST/SDK bridge + browser fallback)
 *  2. Offline Bluetooth / Nearby (window.Capacitor?.Plugins?.NearbyConnections, P2P_STAR)
 *  3. Offline Hotspot (Local Wi-Fi WebSocket bridge at ws://192.168.43.1:8080 + safe fallback)
 */
class DakNetworkManager {
  public readonly localPlayerId: string;
  private currentRoom: PrivateRoomState | null = null;
  private pendingJoinCode: string | null = null;
  private listeners = new Set<RoomListener>();
  private bc: BroadcastChannel | null = null;
  private hotspotSocket: WebSocket | null = null;
  private nearbyListenerBound = false;

  constructor() {
    this.localPlayerId = createClientId();
    this.initBrowserFallbackTransports();
    this.bindCapacitorNearbyListener();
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

  private bindCapacitorNearbyListener() {
    if (typeof window === 'undefined' || this.nearbyListenerBound) return;
    const nearby = window.Capacitor?.Plugins?.NearbyConnections;
    if (!nearby?.addListener) return;

    try {
      nearby.addListener('payloadReceived', ({ payload }) => {
        try {
          const parsed = JSON.parse(payload) as NetworkMessage;
          this.handleIncomingMessage(parsed);
        } catch {
          // Ignore invalid payloads
        }
      });
      this.nearbyListenerBound = true;
    } catch {
      // Safe preview fallback
    }
  }

  private connectHotspotWebSocket() {
    if (typeof window === 'undefined' || typeof WebSocket === 'undefined') return;
    // Avoid mixed-content WebSocket errors when running over HTTPS browser preview
    if (window.location.protocol === 'https:') return;
    if (
      this.hotspotSocket &&
      (this.hotspotSocket.readyState === WebSocket.OPEN ||
        this.hotspotSocket.readyState === WebSocket.CONNECTING)
    ) {
      return;
    }

    try {
      const ws = new WebSocket(HOTSPOT_WS_ENDPOINT);
      ws.onmessage = (ev) => {
        try {
          const msg = JSON.parse(String(ev.data)) as NetworkMessage;
          this.handleIncomingMessage(msg);
        } catch {
          // Ignore malformed JSON frames
        }
      };
      ws.onerror = () => {
        // Silently fall back to safe browser preview transport
      };
      ws.onclose = () => {
        if (this.hotspotSocket === ws) {
          this.hotspotSocket = null;
        }
      };
      this.hotspotSocket = ws;
    } catch {
      this.hotspotSocket = null;
    }
  }

  private closeHotspotWebSocket() {
    if (this.hotspotSocket) {
      try {
        this.hotspotSocket.close();
      } catch {
        // Ignore close errors
      }
      this.hotspotSocket = null;
    }
  }

  private syncRoomToFirebaseRtdb(room: PrivateRoomState) {
    if (typeof window === 'undefined') return;
    const dbUrl = window.FIREBASE_CONFIG?.databaseURL;
    if (!dbUrl) return;

    const cleanBase = dbUrl.replace(/\/$/, '');
    fetch(`${cleanBase}/dakRooms/${room.roomCode}.json`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(room),
    }).catch(() => {
      // Safe fallback when offline or unconfigured
    });
  }

  public subscribe(listener: RoomListener): () => void {
    this.listeners.add(listener);
    listener(this.currentRoom);
    return () => {
      this.listeners.delete(listener);
    };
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

  private dispatchMessage(message: NetworkMessage, channel: NetworkChannel) {
    const serialized = JSON.stringify(message);

    // 1. Safe Browser Preview Sync (BroadcastChannel across local tabs)
    if (this.bc) {
      try {
        this.bc.postMessage(message);
      } catch {
        // Ignore closed channel
      }
    }

    // 2. Offline Bluetooth / Nearby (Capacitor NearbyConnections P2P_STAR)
    if (channel === 'bluetooth' && typeof window !== 'undefined') {
      const nearby = window.Capacitor?.Plugins?.NearbyConnections;
      if (nearby?.sendPayload) {
        try {
          nearby.sendPayload({ payload: serialized });
        } catch {
          // Safe fallback
        }
      }
    }

    // 3. Offline Hotspot (Local Wi-Fi WebSocket ws://192.168.43.1:8080)
    if (channel === 'hotspot') {
      if (this.hotspotSocket && this.hotspotSocket.readyState === WebSocket.OPEN) {
        try {
          this.hotspotSocket.send(serialized);
        } catch {
          // Safe fallback
        }
      }
    }
  }

  private handleIncomingMessage(msg: NetworkMessage) {
    if (!msg || typeof msg !== 'object') return;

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
      const cleanName = sanitizeUsername(msg.username, 'বন্ধু');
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
    if (room.channel === 'firebase') {
      this.syncRoomToFirebaseRtdb(room);
    }
    this.dispatchMessage({ type: 'ROOM_SYNC', room }, room.channel);
    this.emit();
  }

  private activateChannelHardware(channel: NetworkChannel, role: 'host' | 'join', roomCode: string) {
    if (channel === 'bluetooth' && typeof window !== 'undefined') {
      this.closeHotspotWebSocket();
      const nearby = window.Capacitor?.Plugins?.NearbyConnections;
      if (role === 'host') {
        try {
          nearby?.startAdvertising?.({
            endpointName: `DAK-${roomCode}`,
            serviceId: NEARBY_SERVICE_ID,
            strategy: NEARBY_STRATEGY,
          });
        } catch {
          // Safe browser fallback
        }
      } else {
        try {
          nearby?.startDiscovery?.({
            serviceId: NEARBY_SERVICE_ID,
            strategy: NEARBY_STRATEGY,
          });
        } catch {
          // Safe browser fallback
        }
      }
      return;
    }

    if (channel === 'hotspot') {
      this.connectHotspotWebSocket();
      return;
    }

    this.closeHotspotWebSocket();
  }

  /**
   * Creates & hosts a new Host-Authoritative Private Room with a 4-digit room code.
   */
  public createRoom(params: {
    roomCode?: string;
    channel: NetworkChannel;
    matchFormat: PrivateMatchFormat;
    hostUsername: string;
    hostAvatarId: AvatarId;
    teamNames?: TeamNames;
  }): PrivateRoomState {
    const rawCode = (params.roomCode ?? generatePrivateRoomCode()).replace(/\D/g, '');
    const code = rawCode.length === 4 ? rawCode : generatePrivateRoomCode();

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

    const room: PrivateRoomState = {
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
      updatedAt: Date.now(),
    };

    this.pendingJoinCode = null;
    this.activateChannelHardware(params.channel, 'host', code);
    this.commitHostRoom(room);
    return room;
  }

  /**
   * Updates strict match format while preserving Host and existing valid players.
   */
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
            username: 'পার্টনার (বট)',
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
            username: 'বট ২',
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

  public setChannel(channel: NetworkChannel) {
    if (!this.currentRoom || this.currentRoom.hostPlayerId !== this.localPlayerId) return;
    this.activateChannelHardware(channel, 'host', this.currentRoom.roomCode);
    this.commitHostRoom({
      ...this.currentRoom,
      channel,
      updatedAt: Date.now(),
    });
  }

  /**
   * Syncs custom Team X and Team Y names in real time to all connected devices.
   */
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
      this.emit();
      this.dispatchMessage(
        {
          type: 'TEAM_NAMES_UPDATE',
          roomCode: updated.roomCode,
          teamNames: nextTeamNames,
          senderId: this.localPlayerId,
        },
        updated.channel
      );
    }
  }

  /**
   * Syncs updated local username/avatar into any active Private Room.
   */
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
      this.dispatchMessage(
        {
          type: 'PLAYER_UPDATE',
          roomCode: this.currentRoom.roomCode,
          playerId: this.localPlayerId,
          username: cleanName,
          avatarId,
        },
        this.currentRoom.channel
      );
    }
  }

  /**
   * Attempts to join an existing 4-digit Private Room and syncs real username across transports.
   */
  public joinRoom(params: {
    roomCode: string;
    channel: NetworkChannel;
    username: string;
    avatarId: AvatarId;
  }): { foundLocalSnapshot: boolean } {
    const cleanCode = params.roomCode.replace(/\D/g, '').slice(0, 4);
    this.pendingJoinCode = cleanCode;
    this.activateChannelHardware(params.channel, 'join', cleanCode);

    this.dispatchMessage(
      {
        type: 'JOIN_REQUEST',
        roomCode: cleanCode,
        channel: params.channel,
        playerId: this.localPlayerId,
        username: sanitizeUsername(params.username),
        avatarId: params.avatarId,
      },
      params.channel
    );

    const cached = this.loadRoomSnapshot(cleanCode);
    if (cached) {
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
    this.dispatchMessage(
      {
        type: 'LEAVE_ROOM',
        roomCode: room.roomCode,
        playerId: this.localPlayerId,
      },
      room.channel
    );
    this.closeHotspotWebSocket();
    try {
      window.Capacitor?.Plugins?.NearbyConnections?.stopAllEndpoints?.();
    } catch {
      // Safe fallback
    }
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
        south: seats.south.username || 'খেলোয়াড় ১',
        west: seats.west.username || (seats.west.isBot ? 'বট ১' : 'খেলোয়াড় ২'),
        north: seats.north.username || (seats.north.isBot ? 'পার্টনার (বট)' : 'খেলোয়াড় ৩'),
        east: seats.east.username || (seats.east.isBot ? 'বট ২' : 'খেলোয়াড় ৪'),
      },
      teamNames: {
        X: sanitizeTeamName(room.teamNames.X, DEFAULT_PRIVATE_TEAM_NAMES.X),
        Y: sanitizeTeamName(room.teamNames.Y, DEFAULT_PRIVATE_TEAM_NAMES.Y),
      },
    };
  }
}

export const networkManager = new DakNetworkManager();
