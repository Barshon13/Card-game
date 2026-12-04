export type AvatarId = 0 | 1 | 2 | 3 | 4 | 5;
export type MatchTargetScore = 50 | 100 | 150 | 0; // 0 = Unlimited
export type AppLanguage = 'bn' | 'en';

export const MAX_USERNAME_LENGTH = 12;
export const MAX_TEAM_NAME_LENGTH = 14;

export interface TeamNames {
  X: string;
  Y: string;
}

export interface PlayerProfile {
  name: string;
  avatarId: AvatarId;
}

export interface GameSettings {
  language: AppLanguage;
  vibrationEnabled: boolean;
  matchTargetScore: MatchTargetScore;
  offlineTeamNames: TeamNames;
}

const PROFILE_STORAGE_KEY = 'dak_player_profile_v1';
const SETTINGS_STORAGE_KEY = 'dak_game_settings_v1';

export const DEFAULT_OFFLINE_TEAM_NAMES: TeamNames = {
  X: 'Team X',
  Y: 'Team Y',
};

export const DEFAULT_PRIVATE_TEAM_NAMES: TeamNames = {
  X: 'Team X',
  Y: 'Team Y',
};

export const DEFAULT_PROFILE: PlayerProfile = {
  name: 'You',
  avatarId: 0,
};

export const DEFAULT_SETTINGS: GameSettings = {
  language: 'en',
  vibrationEnabled: true,
  matchTargetScore: 50,
  offlineTeamNames: { ...DEFAULT_OFFLINE_TEAM_NAMES },
};

const LEGACY_TEAM_NAME_MAP: Record<string, string> = {
  'টিম X (আপনি)': 'Team X',
  'টিম Y (বট)': 'Team Y',
  'টিম X': 'Team X',
  'টিম Y': 'Team Y',
  'টিম ১': 'Team X',
  'টিম ২': 'Team Y',
  'Team X (You)': 'Team X',
  'Team Y (Bots)': 'Team Y',
};

function normalizeLegacyTeamName(raw: string, fallback: string): string {
  const mapped = LEGACY_TEAM_NAME_MAP[raw.trim()] ?? raw;
  return sanitizeTeamName(mapped, fallback);
}

export function sanitizeUsername(raw: string, fallback = DEFAULT_PROFILE.name): string {
  const trimmed = raw.trim().slice(0, MAX_USERNAME_LENGTH);
  return trimmed.length > 0 ? trimmed : fallback;
}

export function sanitizeTeamName(raw: string, fallback: string): string {
  const trimmed = raw.trim().slice(0, MAX_TEAM_NAME_LENGTH);
  return trimmed.length > 0 ? trimmed : fallback;
}

/**
 * Returns true if the player has already set and saved their username in localStorage.
 */
export function hasSavedPlayerProfile(): boolean {
  if (typeof window === 'undefined') return true;
  try {
    const raw = window.localStorage.getItem(PROFILE_STORAGE_KEY);
    if (!raw) return false;
    const parsed = JSON.parse(raw) as Partial<PlayerProfile>;
    return typeof parsed.name === 'string' && parsed.name.trim().length > 0;
  } catch {
    return false;
  }
}

export function loadPlayerProfile(): PlayerProfile {
  if (typeof window === 'undefined') return DEFAULT_PROFILE;
  try {
    const raw = window.localStorage.getItem(PROFILE_STORAGE_KEY);
    if (!raw) return DEFAULT_PROFILE;
    const parsed = JSON.parse(raw) as Partial<PlayerProfile>;
    const rawName =
      typeof parsed.name === 'string' && parsed.name.trim().length > 0
        ? parsed.name.trim() === 'আপনি'
          ? DEFAULT_PROFILE.name
          : sanitizeUsername(parsed.name)
        : DEFAULT_PROFILE.name;
    const avatarId =
      typeof parsed.avatarId === 'number' &&
      parsed.avatarId >= 0 &&
      parsed.avatarId <= 5
        ? (parsed.avatarId as AvatarId)
        : DEFAULT_PROFILE.avatarId;
    return { name: rawName, avatarId };
  } catch {
    return DEFAULT_PROFILE;
  }
}

export function savePlayerProfile(profile: PlayerProfile): void {
  if (typeof window === 'undefined') return;
  try {
    const normalized: PlayerProfile = {
      name: sanitizeUsername(profile.name),
      avatarId: profile.avatarId,
    };
    window.localStorage.setItem(PROFILE_STORAGE_KEY, JSON.stringify(normalized));
  } catch {
    // Ignore restricted storage errors
  }
}

export function loadGameSettings(): GameSettings {
  if (typeof window === 'undefined') return DEFAULT_SETTINGS;
  try {
    const raw = window.localStorage.getItem(SETTINGS_STORAGE_KEY);
    if (!raw) return DEFAULT_SETTINGS;
    const parsed = JSON.parse(raw) as Partial<GameSettings>;
    const language: AppLanguage = 'en';
    const vibrationEnabled =
      typeof parsed.vibrationEnabled === 'boolean'
        ? parsed.vibrationEnabled
        : DEFAULT_SETTINGS.vibrationEnabled;
    const validTargets: MatchTargetScore[] = [50, 100, 150, 0];
    const matchTargetScore = validTargets.includes(parsed.matchTargetScore as MatchTargetScore)
      ? (parsed.matchTargetScore as MatchTargetScore)
      : DEFAULT_SETTINGS.matchTargetScore;

    const rawTeamNames = parsed.offlineTeamNames;
    const offlineTeamNames: TeamNames = {
      X:
        typeof rawTeamNames?.X === 'string'
          ? normalizeLegacyTeamName(rawTeamNames.X, DEFAULT_OFFLINE_TEAM_NAMES.X)
          : DEFAULT_OFFLINE_TEAM_NAMES.X,
      Y:
        typeof rawTeamNames?.Y === 'string'
          ? normalizeLegacyTeamName(rawTeamNames.Y, DEFAULT_OFFLINE_TEAM_NAMES.Y)
          : DEFAULT_OFFLINE_TEAM_NAMES.Y,
    };

    return { language, vibrationEnabled, matchTargetScore, offlineTeamNames };
  } catch {
    return DEFAULT_SETTINGS;
  }
}

export function saveGameSettings(settings: GameSettings): void {
  if (typeof window === 'undefined') return;
  try {
    const normalized: GameSettings = {
      language: 'en',
      vibrationEnabled: settings.vibrationEnabled,
      matchTargetScore: settings.matchTargetScore,
      offlineTeamNames: {
        X: sanitizeTeamName(settings.offlineTeamNames.X, DEFAULT_OFFLINE_TEAM_NAMES.X),
        Y: sanitizeTeamName(settings.offlineTeamNames.Y, DEFAULT_OFFLINE_TEAM_NAMES.Y),
      },
    };
    window.localStorage.setItem(SETTINGS_STORAGE_KEY, JSON.stringify(normalized));
  } catch {
    // Ignore restricted storage errors
  }
}

export function triggerHaptic(enabled: boolean, durationMs = 14): void {
  if (!enabled || typeof navigator === 'undefined') return;
  if (typeof navigator.vibrate === 'function') {
    try {
      navigator.vibrate(durationMs);
    } catch {
      // Ignore WebView permission restrictions
    }
  }
}
