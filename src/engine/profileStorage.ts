export type AvatarId = 0 | 1 | 2 | 3 | 4 | 5;
export type MatchTargetScore = number;
export const PRESET_MATCH_TARGETS = [30, 50, 100] as const;
export const MIN_MATCH_TARGET_SCORE = 15;
export const MAX_MATCH_TARGET_SCORE = 500;
export const DEFAULT_MATCH_TARGET_SCORE = 50;
export type AppLanguage = 'bn' | 'en';
export type TableThemeId = 'EMERALD' | 'ROYAL_BLUE' | 'CLASSIC_MAROON' | 'GOLDEN_VIP';

export interface TableThemeMeta {
  id: TableThemeId;
  displayName: string;
  isPremium: boolean;
  feltColors: [string, string, string];
  trimColor: string;
  aestheticNote: string;
}

export const TABLE_THEMES: Record<TableThemeId, TableThemeMeta> = {
  EMERALD: {
    id: 'EMERALD',
    displayName: 'Classic Emerald',
    isPremium: false,
    feltColors: ['#146B43', '#0F5334', '#0A3D26'],
    trimColor: '#D4AF37',
    aestheticNote: 'Signature emerald tournament felt with warm gold pinstripe',
  },
  ROYAL_BLUE: {
    id: 'ROYAL_BLUE',
    displayName: 'Royal Blue',
    isPremium: true,
    feltColors: ['#1D4ED8', '#1E3A8A', '#0F172A'],
    trimColor: '#D4AF37',
    aestheticNote: 'Deep sapphire casino felt with high-contrast gold stitching',
  },
  CLASSIC_MAROON: {
    id: 'CLASSIC_MAROON',
    displayName: 'Classic Maroon',
    isPremium: true,
    feltColors: ['#991B1B', '#7F1D1D', '#450A0A'],
    trimColor: '#D4AF37',
    aestheticNote: 'Velvet crimson club felt with classic mahogany & gold trim',
  },
  GOLDEN_VIP: {
    id: 'GOLDEN_VIP',
    displayName: 'Golden VIP',
    isPremium: true,
    feltColors: ['#B45309', '#78350F', '#3B1706'],
    trimColor: '#FACC15',
    aestheticNote: 'Imperial amber-gold felt with luminous VIP gold accents',
  },
};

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
  selectedTableTheme: TableThemeId;
  unlockedThemeExpiresAt: Partial<Record<TableThemeId, number>>;
}

export interface CareerStats {
  matchesPlayed: number;
  matchesWon: number;
  totalPoints: number;
  careerRoundsCompleted: number;
  careerTricksWon: number;
  partnerMatchCounts: Record<string, number>;
}

const PROFILE_STORAGE_KEY = 'dak_player_profile_v1';
const SETTINGS_STORAGE_KEY = 'dak_game_settings_v1';
const CAREER_STATS_STORAGE_KEY = 'dak_career_stats_v1';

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
  selectedTableTheme: 'EMERALD',
  unlockedThemeExpiresAt: {},
};

export const DEFAULT_CAREER_STATS: CareerStats = {
  matchesPlayed: 0,
  matchesWon: 0,
  totalPoints: 0,
  careerRoundsCompleted: 0,
  careerTricksWon: 0,
  partnerMatchCounts: {},
};

export function isTableThemeUnlocked(
  settings: GameSettings,
  themeId: TableThemeId,
  nowMs = Date.now()
): boolean {
  const meta = TABLE_THEMES[themeId];
  if (!meta || !meta.isPremium) return true;
  const exp = settings.unlockedThemeExpiresAt?.[themeId] ?? 0;
  return exp > nowMs;
}

export function getActiveTableTheme(
  settings: GameSettings,
  nowMs = Date.now()
): TableThemeId {
  const chosen = settings.selectedTableTheme ?? 'EMERALD';
  return isTableThemeUnlocked(settings, chosen, nowMs) ? chosen : 'EMERALD';
}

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

export function sanitizeMatchTargetScore(raw: unknown): MatchTargetScore {
  const n = typeof raw === 'number' ? raw : Number(raw);
  if (!Number.isFinite(n) || n <= 0) return DEFAULT_MATCH_TARGET_SCORE;
  return Math.min(MAX_MATCH_TARGET_SCORE, Math.max(MIN_MATCH_TARGET_SCORE, Math.round(n)));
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
    const language: AppLanguage = parsed.language === 'bn' ? 'bn' : 'en';
    const vibrationEnabled =
      typeof parsed.vibrationEnabled === 'boolean'
        ? parsed.vibrationEnabled
        : DEFAULT_SETTINGS.vibrationEnabled;
    const matchTargetScore = sanitizeMatchTargetScore(parsed.matchTargetScore);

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

    const validThemes: TableThemeId[] = ['EMERALD', 'ROYAL_BLUE', 'CLASSIC_MAROON', 'GOLDEN_VIP'];
    const selectedTableTheme: TableThemeId = validThemes.includes(
      parsed.selectedTableTheme as TableThemeId
    )
      ? (parsed.selectedTableTheme as TableThemeId)
      : 'EMERALD';

    const unlockedThemeExpiresAt: Partial<Record<TableThemeId, number>> = {};
    if (parsed.unlockedThemeExpiresAt && typeof parsed.unlockedThemeExpiresAt === 'object') {
      for (const th of validThemes) {
        const exp = Number((parsed.unlockedThemeExpiresAt as Record<string, unknown>)[th]);
        if (Number.isFinite(exp) && exp > 0) {
          unlockedThemeExpiresAt[th] = exp;
        }
      }
    }

    return {
      language,
      vibrationEnabled,
      matchTargetScore,
      offlineTeamNames,
      selectedTableTheme,
      unlockedThemeExpiresAt,
    };
  } catch {
    return DEFAULT_SETTINGS;
  }
}

export function saveGameSettings(settings: GameSettings): void {
  if (typeof window === 'undefined') return;
  try {
    const normalized: GameSettings = {
      language: settings.language === 'bn' ? 'bn' : 'en',
      vibrationEnabled: settings.vibrationEnabled,
      matchTargetScore: sanitizeMatchTargetScore(settings.matchTargetScore),
      offlineTeamNames: {
        X: sanitizeTeamName(settings.offlineTeamNames.X, DEFAULT_OFFLINE_TEAM_NAMES.X),
        Y: sanitizeTeamName(settings.offlineTeamNames.Y, DEFAULT_OFFLINE_TEAM_NAMES.Y),
      },
      selectedTableTheme: settings.selectedTableTheme ?? 'EMERALD',
      unlockedThemeExpiresAt: settings.unlockedThemeExpiresAt ?? {},
    };
    window.localStorage.setItem(SETTINGS_STORAGE_KEY, JSON.stringify(normalized));
  } catch {
    // Ignore restricted storage errors
  }
}

export function loadCareerStats(): CareerStats {
  if (typeof window === 'undefined') return DEFAULT_CAREER_STATS;
  try {
    const raw = window.localStorage.getItem(CAREER_STATS_STORAGE_KEY);
    if (!raw) return DEFAULT_CAREER_STATS;
    const parsed = JSON.parse(raw) as Partial<CareerStats>;
    const partnerMatchCounts: Record<string, number> = {};
    if (parsed.partnerMatchCounts && typeof parsed.partnerMatchCounts === 'object') {
      for (const [k, v] of Object.entries(parsed.partnerMatchCounts)) {
        const n = Number(v);
        if (k.trim() && Number.isFinite(n) && n > 0) {
          partnerMatchCounts[k.trim()] = Math.floor(n);
        }
      }
    }
    return {
      matchesPlayed: Math.max(0, Math.floor(Number(parsed.matchesPlayed) || 0)),
      matchesWon: Math.max(0, Math.floor(Number(parsed.matchesWon) || 0)),
      totalPoints: Math.max(0, Math.floor(Number(parsed.totalPoints) || 0)),
      careerRoundsCompleted: Math.max(0, Math.floor(Number(parsed.careerRoundsCompleted) || 0)),
      careerTricksWon: Math.max(0, Math.floor(Number(parsed.careerTricksWon) || 0)),
      partnerMatchCounts,
    };
  } catch {
    return DEFAULT_CAREER_STATS;
  }
}

export function saveCareerStats(stats: CareerStats): void {
  if (typeof window === 'undefined') return;
  try {
    window.localStorage.setItem(CAREER_STATS_STORAGE_KEY, JSON.stringify(stats));
  } catch {
    // Ignore restricted storage errors
  }
}

export function recordCareerRoundAndMatchStats(params: {
  tricksWonByMyTeam: number;
  partnerName: string;
  pointsDelta: number;
  isMatchCompleted?: boolean;
  didWinMatch?: boolean;
}): CareerStats {
  const curr = loadCareerStats();
  const cleanPartner =
    params.partnerName && params.partnerName.trim() && params.partnerName.trim() !== 'Bot'
      ? params.partnerName.trim()
      : 'AI Partner (Bot)';
  const nextPartnerCounts = { ...curr.partnerMatchCounts };
  if (params.isMatchCompleted) {
    nextPartnerCounts[cleanPartner] = (nextPartnerCounts[cleanPartner] ?? 0) + 1;
  } else if (!nextPartnerCounts[cleanPartner]) {
    nextPartnerCounts[cleanPartner] = 1;
  }

  const next: CareerStats = {
    matchesPlayed: curr.matchesPlayed + (params.isMatchCompleted ? 1 : 0),
    matchesWon: curr.matchesWon + (params.isMatchCompleted && params.didWinMatch ? 1 : 0),
    totalPoints: curr.totalPoints + Math.max(0, params.pointsDelta),
    careerRoundsCompleted: curr.careerRoundsCompleted + 1,
    careerTricksWon: curr.careerTricksWon + Math.max(0, Math.min(13, params.tricksWonByMyTeam)),
    partnerMatchCounts: nextPartnerCounts,
  };
  saveCareerStats(next);
  return next;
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
