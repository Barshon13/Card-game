import { RoundHistoryEntry, SeatId, TeamId } from './types';

const STORAGE_KEY = 'dak_match_persistence_v1';

export interface PersistedMatchData {
  cumulativePoints: Record<TeamId, number>;
  roundHistory: RoundHistoryEntry[];
  nextRoundNumber: number;
  nextDealerSeat: SeatId;
}

const VALID_SEATS: SeatId[] = ['south', 'west', 'north', 'east'];

export function loadPersistedMatch(): PersistedMatchData | null {
  if (typeof window === 'undefined') return null;
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<PersistedMatchData>;

    if (
      !parsed ||
      typeof parsed.cumulativePoints?.X !== 'number' ||
      typeof parsed.cumulativePoints?.Y !== 'number' ||
      !Array.isArray(parsed.roundHistory)
    ) {
      return null;
    }

    const nextDealerSeat: SeatId = VALID_SEATS.includes(parsed.nextDealerSeat as SeatId)
      ? (parsed.nextDealerSeat as SeatId)
      : 'south';

    const nextRoundNumber =
      typeof parsed.nextRoundNumber === 'number' && parsed.nextRoundNumber >= 1
        ? parsed.nextRoundNumber
        : parsed.roundHistory.length + 1;

    return {
      cumulativePoints: {
        X: parsed.cumulativePoints.X,
        Y: parsed.cumulativePoints.Y,
      },
      roundHistory: parsed.roundHistory,
      nextRoundNumber,
      nextDealerSeat,
    };
  } catch {
    return null;
  }
}

export function savePersistedMatch(data: PersistedMatchData): void {
  if (typeof window === 'undefined') return;
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(data));
  } catch {
    // Ignore quota or WebView storage restrictions
  }
}

export function clearPersistedMatch(): void {
  if (typeof window === 'undefined') return;
  try {
    window.localStorage.removeItem(STORAGE_KEY);
  } catch {
    // Ignore storage errors
  }
}
