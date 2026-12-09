import React, { useEffect, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  AlertCircle,
  Bluetooth,
  Check,
  Clock,
  Copy,
  Globe,
  Loader2,
  Lock,
  Pencil,
  Play,
  Radio,
  RefreshCw,
  RotateCcw,
  Share2,
  Shield,
  ShieldCheck,
  Sparkles,
  UserPlus,
  Users,
  Vibrate,
  Volume2,
  VolumeX,
  Wifi,
  X,
} from 'lucide-react';
import {
  generatePrivateRoomCode,
  HOTSPOT_DEFAULT_IP,
  HOTSPOT_DEFAULT_PORT,
  HOTSPOT_WS_ENDPOINT,
  isFirebaseConfigured,
  NEARBY_STRATEGY,
  NearbyHostInfo,
  NetworkChannel,
  networkManager,
  PrivateMatchFormat,
  PrivateRoomState,
} from '../engine/networkManager';
import {
  AvatarId,
  CareerStats,
  DEFAULT_MATCH_TARGET_SCORE,
  DEFAULT_OFFLINE_TEAM_NAMES,
  DEFAULT_PRIVATE_TEAM_NAMES,
  GameSettings,
  getActiveTableTheme,
  isTableThemeUnlocked,
  loadCareerStats,
  MatchTargetScore,
  MAX_MATCH_TARGET_SCORE,
  MAX_TEAM_NAME_LENGTH,
  MAX_USERNAME_LENGTH,
  MIN_MATCH_TARGET_SCORE,
  PlayerProfile,
  PRESET_MATCH_TARGETS,
  sanitizeMatchTargetScore,
  sanitizeTeamName,
  sanitizeUsername,
  TABLE_THEMES,
  TableThemeId,
} from '../engine/profileStorage';
import { MatchIdentityConfig } from '../engine/types';
import { useLanguage } from '../engine/i18n';

/**
 * Reusable 6-style circular SVG Player Avatar artwork used in Lobby, Profile Popup, and Table.
 */
export const PlayerAvatarArt: React.FC<{
  avatarId: AvatarId;
  className?: string;
}> = ({ avatarId, className = 'w-full h-full' }) => {
  const presets: Record<
    AvatarId,
    {
      bg1: string;
      bg2: string;
      shirt: string;
      accent: string;
      skin: string;
      hair: string;
      accessory: 'none' | 'crown' | 'glasses' | 'cap' | 'scarf' | 'headband';
    }
  > = {
    0: {
      bg1: '#1E7A50',
      bg2: '#0A3320',
      shirt: '#D9A726',
      accent: '#FEF3C7',
      skin: '#E0AC82',
      hair: '#1C1917',
      accessory: 'none',
    },
    1: {
      bg1: '#2563EB',
      bg2: '#172554',
      shirt: '#E2E8F0',
      accent: '#38BDF8',
      skin: '#D69E73',
      hair: '#1E1B18',
      accessory: 'glasses',
    },
    2: {
      bg1: '#B91C1C',
      bg2: '#450A0A',
      shirt: '#F59E0B',
      accent: '#FFFBEB',
      skin: '#E4B58E',
      hair: '#292524',
      accessory: 'crown',
    },
    3: {
      bg1: '#7C3AED',
      bg2: '#2E1065',
      shirt: '#34D399',
      accent: '#ECFDF5',
      skin: '#CF976C',
      hair: '#18181B',
      accessory: 'cap',
    },
    4: {
      bg1: '#0F766E',
      bg2: '#042F2E',
      shirt: '#F43F5E',
      accent: '#FFE4E6',
      skin: '#E2AE86',
      hair: '#27201C',
      accessory: 'scarf',
    },
    5: {
      bg1: '#B45309',
      bg2: '#451A03',
      shirt: '#38BDF8',
      accent: '#F0F9FF',
      skin: '#D3976B',
      hair: '#1C1917',
      accessory: 'headband',
    },
  };

  const p = presets[avatarId] ?? presets[0];

  return (
    <svg viewBox="0 0 64 64" className={`${className} block`} aria-hidden="true">
      <defs>
        <radialGradient id={`player-av-${avatarId}`} cx="35%" cy="28%" r="72%">
          <stop offset="0%" stopColor={p.bg1} />
          <stop offset="100%" stopColor={p.bg2} />
        </radialGradient>
      </defs>
      <rect width="64" height="64" fill={`url(#player-av-${avatarId})`} />
      <path d="M9 64 C11 48 21 43 32 43 C43 43 53 48 55 64 Z" fill={p.shirt} />
      <path d="M25 44 L32 53 L39 44" fill="none" stroke={p.accent} strokeWidth="2.2" />
      {p.accessory === 'scarf' && (
        <path d="M21 45 Q32 51 43 45 L45 52 Q32 56 19 52 Z" fill={p.accent} />
      )}
      <rect x="27.5" y="36" width="9" height="9" rx="4" fill={p.skin} />
      <ellipse cx="32" cy="27" rx="12" ry="13.5" fill={p.skin} />
      <path
        d="M20 25 C20 15 26 11 33 11.5 C40 12 44 17 44 25 C41 20 36 18.5 30 19 C25 19.5 22 21 20 25 Z"
        fill={p.hair}
      />
      {p.accessory === 'crown' && (
        <path
          d="M22 15 L24 7 L29 12 L32 5 L35 12 L40 7 L42 15 Z"
          fill="#FACC15"
          stroke="#92400E"
          strokeWidth="1"
        />
      )}
      {p.accessory === 'cap' && (
        <>
          <path d="M19 20 C20 11 26 9 32 9 C38 9 44 11 45 20 Z" fill="#10B981" />
          <rect x="17" y="18.5" width="30" height="3.2" rx="1.6" fill="#047857" />
        </>
      )}
      {p.accessory === 'headband' && (
        <rect x="20" y="18" width="24" height="3.5" rx="1.5" fill="#FDE047" />
      )}
      <circle cx="27.5" cy="27" r="1.5" fill="#1C1917" />
      <circle cx="36.5" cy="27" r="1.5" fill="#1C1917" />
      {p.accessory === 'glasses' && (
        <g fill="none" stroke="#1E293B" strokeWidth="1.4">
          <rect x="23" y="24" width="8" height="6" rx="2" />
          <rect x="33" y="24" width="8" height="6" rx="2" />
          <line x1="31" y1="27" x2="33" y2="27" />
        </g>
      )}
      <path
        d="M28 33 Q32 36 36 33"
        fill="none"
        stroke="#7C3F23"
        strokeWidth="1.5"
        strokeLinecap="round"
      />
    </svg>
  );
};

const AVATAR_IDS: AvatarId[] = [0, 1, 2, 3, 4, 5];

/* ============================================================================
   0. FIRST-TIME USERNAME SETUP MODAL (Shown on first launch if no name saved)
============================================================================ */
interface FirstTimeUsernameModalProps {
  open: boolean;
  initialAvatarId: AvatarId;
  onComplete: (profile: PlayerProfile) => void;
}

export const FirstTimeUsernameModal: React.FC<FirstTimeUsernameModalProps> = ({
  open,
  initialAvatarId,
  onComplete,
}) => {
  const { t, formatNum } = useLanguage();
  const [name, setName] = useState('');
  const [avatarId, setAvatarId] = useState<AvatarId>(initialAvatarId);
  const [hasNameError, setHasNameError] = useState(false);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = name.trim().slice(0, MAX_USERNAME_LENGTH);
    if (!trimmed) {
      setHasNameError(true);
      return;
    }
    onComplete({ name: trimmed, avatarId });
  };

  return (
    <AnimatePresence>
      {open && (
        <motion.div
          key="onboarding-backdrop"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.2, ease: 'easeOut' }}
          className="fixed inset-0 z-50 flex items-center justify-center p-2 sm:p-3 bg-black/78 backdrop-blur-xs will-change-[opacity]"
          role="dialog"
          aria-modal="true"
          aria-labelledby="dak-onboarding-title"
        >
          <motion.form
            onSubmit={handleSubmit}
            initial={{ opacity: 0, scale: 0.9, y: 12 }}
            animate={{
              opacity: 1,
              scale: 1,
              y: 0,
              transition: { duration: 0.24, ease: [0.34, 1.56, 0.64, 1] },
            }}
            exit={{
              opacity: 0,
              scale: 0.92,
              y: 8,
              transition: { duration: 0.16, ease: 'easeOut' },
            }}
            className="m-auto w-[min(92vw,420px)] max-h-[88dvh] flex flex-col rounded-2xl bg-[#072618] border-2 border-[#E7BD4B]/55 shadow-2xl overflow-hidden will-change-[transform,opacity]"
          >
            <div className="shrink-0 px-[16px] py-[8px] border-b border-[#D4AF37]/25 bg-gradient-to-r from-[#0A3320] via-[#072416] to-[#0A3320] flex items-center gap-2">
              <Sparkles className="w-4 h-4 text-[#F6D365] shrink-0" />
              <div>
                <h2 id="dak-onboarding-title" className="text-sm sm:text-base font-extrabold text-[#F6D365]">
                  Welcome to DAK
                </h2>
                <p className="text-[10.5px] text-[#B3D4C2]">
                  Set your display name for the table
                </p>
              </div>
            </div>

            <div className="flex-1 min-h-0 p-3 sm:p-4 overflow-y-auto space-y-3">
              <div className="flex items-center gap-3.5">
                <div className="w-14 h-14 rounded-full border-2 border-[#F6D365] overflow-hidden shadow-lg shrink-0">
                  <PlayerAvatarArt avatarId={avatarId} />
                </div>
                <div className="min-w-0 flex-1">
                  <div className="flex items-center justify-between mb-1">
                    <label
                      htmlFor="dak-first-username"
                      className="text-xs font-bold text-[#C7E2D3]"
                    >
                      Your Name
                    </label>
                    <span className="text-[10px] font-bold text-[#8DB5A0] tabular-nums">
                      {formatNum(name.length)}/{formatNum(MAX_USERNAME_LENGTH)}
                    </span>
                  </div>
                  <input
                    id="dak-first-username"
                    type="text"
                    autoFocus
                    value={name}
                    onChange={(e) => {
                      setName(e.target.value.slice(0, MAX_USERNAME_LENGTH));
                      setHasNameError(false);
                    }}
                    maxLength={MAX_USERNAME_LENGTH}
                    placeholder="e.g. Alex, Sam..."
                    className="w-full h-10 px-3 rounded-lg bg-[#04170E] border border-[#D4AF37]/50 text-sm font-bold text-white focus:outline-none focus:border-[#F6D365]"
                    style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                  />
                  {hasNameError && (
                    <span className="mt-1 block text-[11px] font-semibold text-[#FCA5A5]">
                      Please enter your name.
                    </span>
                  )}
                </div>
              </div>

              <div>
                <span className="block text-xs font-semibold text-[#9CC2AE] mb-2">
                  Choose Avatar
                </span>
                <div className="grid grid-cols-6 gap-2">
                  {AVATAR_IDS.map((id) => {
                    const active = avatarId === id;
                    return (
                      <button
                        key={id}
                        type="button"
                        onClick={() => setAvatarId(id)}
                        aria-label={`Avatar ${id + 1}`}
                        aria-pressed={active}
                        className={`relative aspect-square rounded-full border-2 overflow-hidden transition-transform cursor-pointer ${
                          active
                            ? 'border-[#F6D365] scale-108 shadow-[0_0_12px_rgba(246,211,101,0.55)]'
                            : 'border-white/45 opacity-80 hover:opacity-100'
                        }`}
                      >
                        <PlayerAvatarArt avatarId={id} />
                      </button>
                    );
                  })}
                </div>
              </div>
            </div>

            <div className="shrink-0 px-[16px] py-[8px] border-t border-[#D4AF37]/20 bg-[#051B11] flex items-center justify-between gap-2">
              <button
                type="button"
                onClick={() => onComplete({ name: 'You', avatarId })}
                className="h-8 px-3 rounded-lg text-xs font-semibold text-[#9AC2AD] hover:text-white hover:bg-white/8 cursor-pointer"
              >
                Skip
              </button>
              <button
                type="submit"
                className="dak-gold-button h-8 sm:h-9 px-5 rounded-lg text-xs sm:text-sm font-extrabold text-[#251403] cursor-pointer hover:brightness-105"
              >
                Start
              </button>
            </div>
          </motion.form>
        </motion.div>
      )}
    </AnimatePresence>
  );
};

/* ============================================================================
   1. PROFILE POPUP MODAL (Update Username max 12 chars + Avatar anytime)
============================================================================ */
interface ProfileModalProps {
  open: boolean;
  profile: PlayerProfile;
  savedPoints: number;
  roundsPlayed: number;
  onSave: (next: PlayerProfile) => void;
  onClose: () => void;
}

export const ProfileModal: React.FC<ProfileModalProps> = ({
  open,
  profile,
  onSave,
  onClose,
}) => {
  const { t, formatNum } = useLanguage();
  const [name, setName] = useState(profile.name);
  const [avatarId, setAvatarId] = useState<AvatarId>(profile.avatarId);
  const [careerStats, setCareerStats] = useState<CareerStats>(() => loadCareerStats());

  useEffect(() => {
    if (open) {
      setName(profile.name);
      setAvatarId(profile.avatarId);
      setCareerStats(loadCareerStats());
    }
  }, [open, profile.name, profile.avatarId]);

  const winRate =
    careerStats.matchesPlayed > 0
      ? Math.min(
          100,
          Math.max(0, Math.round((careerStats.matchesWon * 100) / careerStats.matchesPlayed))
        )
      : 0;
  const avgTricksPerRound =
    careerStats.careerRoundsCompleted > 0
      ? (careerStats.careerTricksWon / careerStats.careerRoundsCompleted).toFixed(1)
      : '0.0';
  const favoritePartnerEntry = Object.entries(careerStats.partnerMatchCounts)
    .filter(([k, count]) => k.trim().length > 0 && count > 0)
    .sort((a, b) => (b[1] !== a[1] ? b[1] - a[1] : a[0].localeCompare(b[0])))[0];
  const favoritePartnerName = favoritePartnerEntry ? favoritePartnerEntry[0] : 'None yet';
  const favoritePartnerCount = favoritePartnerEntry ? favoritePartnerEntry[1] : 0;

  const handleSave = (e: React.FormEvent) => {
    e.preventDefault();
    const cleaned = sanitizeUsername(name);
    onSave({ name: cleaned, avatarId });
    onClose();
  };

  return (
    <AnimatePresence>
      {open && (
        <motion.div
          key="profile-backdrop"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.2, ease: 'easeOut' }}
          className="fixed inset-0 z-50 flex items-center justify-center p-2 sm:p-3 bg-black/75 backdrop-blur-xs will-change-[opacity]"
          role="dialog"
          aria-modal="true"
          aria-labelledby="dak-profile-title"
          onClick={onClose}
        >
          <motion.form
            onSubmit={handleSave}
            initial={{ opacity: 0, scale: 0.9, y: 12 }}
            animate={{
              opacity: 1,
              scale: 1,
              y: 0,
              transition: { duration: 0.24, ease: [0.34, 1.56, 0.64, 1] },
            }}
            exit={{
              opacity: 0,
              scale: 0.92,
              y: 8,
              transition: { duration: 0.16, ease: 'easeOut' },
            }}
            onClick={(e) => e.stopPropagation()}
            className="m-auto w-[min(92vw,420px)] max-h-[88dvh] flex flex-col rounded-2xl bg-[#072618] border border-[#E7BD4B]/40 shadow-2xl overflow-hidden will-change-[transform,opacity]"
          >
            <div className="shrink-0 flex items-center justify-between px-[16px] py-[8px] border-b border-[#D4AF37]/20 bg-[#051B11]">
              <h2 id="dak-profile-title" className="text-sm sm:text-base font-extrabold text-[#F6D365]">
                {t('খেলোয়াড়ের প্রোফাইল', 'Player Profile')}
              </h2>
              <button
                type="button"
                onClick={onClose}
                aria-label={t('বন্ধ করুন', 'Close')}
                className="w-8 h-8 rounded-lg flex items-center justify-center text-[#C4DDD0] hover:text-white hover:bg-white/10 cursor-pointer"
              >
                <X className="w-4.5 h-4.5" />
              </button>
            </div>

            <div className="flex-1 min-h-0 p-3 sm:p-4 overflow-y-auto space-y-3">
              <div className="flex items-center gap-3.5">
                <div className="w-14 h-14 rounded-full border-2 border-white overflow-hidden shadow-lg shrink-0">
                  <PlayerAvatarArt avatarId={avatarId} />
                </div>
                <div className="min-w-0 flex-1">
                  <div className="flex items-center justify-between mb-1">
                    <label
                      htmlFor="dak-player-name"
                      className="text-xs font-semibold text-[#9CC2AE]"
                    >
                      {t('আপনার নাম', 'Your Name')}
                    </label>
                    <span className="text-[10px] font-bold text-[#8DB5A0] tabular-nums">
                      {formatNum(name.length)}/{formatNum(MAX_USERNAME_LENGTH)}
                    </span>
                  </div>
                  <input
                    id="dak-player-name"
                    type="text"
                    value={name}
                    onChange={(e) => setName(e.target.value.slice(0, MAX_USERNAME_LENGTH))}
                    maxLength={MAX_USERNAME_LENGTH}
                    placeholder={t('আপনার নাম লিখুন', 'Enter your name')}
                    className="w-full h-9 px-3 rounded-lg bg-[#04170E] border border-[#D4AF37]/40 text-sm font-bold text-white focus:outline-none focus:border-[#F6D365]"
                    style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                  />
                </div>
              </div>

              <div>
                <span className="block text-xs font-semibold text-[#9CC2AE] mb-2">
                  {t('অ্যাভাটার বেছে নিন', 'Choose Avatar')}
                </span>
                <div className="grid grid-cols-6 gap-2">
                  {AVATAR_IDS.map((id) => {
                    const active = avatarId === id;
                    return (
                      <button
                        key={id}
                        type="button"
                        onClick={() => setAvatarId(id)}
                        aria-label={t(`অ্যাভাটার ${id + 1}`, `Avatar ${id + 1}`)}
                        aria-pressed={active}
                        className={`relative aspect-square rounded-full border-2 overflow-hidden transition-transform cursor-pointer ${
                          active
                            ? 'border-[#F6D365] scale-108 shadow-[0_0_12px_rgba(246,211,101,0.55)]'
                            : 'border-white/50 opacity-80 hover:opacity-100'
                        }`}
                      >
                        <PlayerAvatarArt avatarId={id} />
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* Career Statistics Section */}
              <div className="p-2.5 rounded-xl bg-[#051810] border border-[#D4AF37]/40 space-y-2">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-black text-[#FACC15] tracking-wide">
                    Career Statistics
                  </span>
                  <span className="text-[10px] font-bold text-[#9ED0B6] tabular-nums">
                    {careerStats.matchesPlayed} Matches • {careerStats.careerRoundsCompleted} Rnds
                  </span>
                </div>

                <div className="grid grid-cols-2 gap-2">
                  <div className="px-2.5 py-2 rounded-lg bg-[#082418] border border-[#D4AF37]/30 text-center">
                    <div className="text-sm font-black text-[#FACC15] tabular-nums leading-tight">
                      {winRate}%
                    </div>
                    <div className="text-[9px] font-bold text-[#9ED0B6] uppercase tracking-wider mt-0.5">
                      WIN RATE
                    </div>
                    <div className="text-[8.5px] font-semibold text-[#C7E0D2]/80 tabular-nums">
                      {careerStats.matchesWon} / {careerStats.matchesPlayed} Won
                    </div>
                  </div>

                  <div className="px-2.5 py-2 rounded-lg bg-[#082418] border border-[#D4AF37]/30 text-center">
                    <div className="text-sm font-black text-[#4ADE80] tabular-nums leading-tight">
                      {avgTricksPerRound}
                    </div>
                    <div className="text-[9px] font-bold text-[#9ED0B6] uppercase tracking-wider mt-0.5">
                      AVG TRICKS / RND
                    </div>
                    <div className="text-[8.5px] font-semibold text-[#C7E0D2]/80 tabular-nums">
                      Out of 13 Tricks
                    </div>
                  </div>
                </div>

                <div className="px-2.5 py-2 rounded-lg bg-[#082418] border border-[#D4AF37]/30 flex items-center justify-between gap-2">
                  <div className="min-w-0">
                    <div className="text-[8.5px] font-bold text-[#9ED0B6] uppercase tracking-wider">
                      FAVORITE TEAM PARTNER
                    </div>
                    <div className="text-xs font-black text-[#FFF6DC] truncate">
                      {favoritePartnerName}
                    </div>
                  </div>
                  <span className="shrink-0 px-2 py-1 rounded-md bg-[#0E3524] border border-[#D4AF37]/50 text-[9.5px] font-extrabold text-[#F6D365] tabular-nums">
                    {favoritePartnerCount > 0
                      ? `${favoritePartnerCount} ${favoritePartnerCount === 1 ? 'match' : 'matches'}`
                      : 'No history'}
                  </span>
                </div>
              </div>
            </div>

            <div className="shrink-0 px-[16px] py-[8px] border-t border-[#D4AF37]/20 bg-[#051B11] flex justify-end gap-2">
              <button
                type="button"
                onClick={onClose}
                className="h-8 px-4 rounded-lg text-xs font-semibold text-[#B9D5C6] hover:bg-white/8 cursor-pointer"
              >
                {t('বাতিল', 'Cancel')}
              </button>
              <button
                type="submit"
                className="dak-gold-button h-8 px-5 rounded-lg text-xs font-extrabold text-[#251403] cursor-pointer"
              >
                {t('সংরক্ষণ করুন', 'Save')}
              </button>
            </div>
          </motion.form>
        </motion.div>
      )}
    </AnimatePresence>
  );
};

/* ============================================================================
   2. SETTINGS MODAL (Sound, Vibration, Target Score, Offline Team Names, Reset)
============================================================================ */
interface SettingsModalProps {
  open: boolean;
  isMuted: boolean;
  settings: GameSettings;
  onToggleMute: () => void;
  onUpdateSettings: (next: GameSettings) => void;
  onResetProgress: () => void;
  onClose: () => void;
}

const TARGET_PRESET_OPTIONS: { value: MatchTargetScore; labelBn: string; labelEn: string }[] = [
  { value: 30, labelBn: '৩০', labelEn: '30' },
  { value: 50, labelBn: '৫০', labelEn: '50' },
  { value: 100, labelBn: '১০০', labelEn: '100' },
];

const isPresetTarget = (value: number): boolean =>
  (PRESET_MATCH_TARGETS as readonly number[]).includes(value);

export const SettingsModal: React.FC<SettingsModalProps> = ({
  open,
  isMuted,
  settings,
  onToggleMute,
  onUpdateSettings,
  onResetProgress,
  onClose,
}) => {
  const { t } = useLanguage();
  const [confirmReset, setConfirmReset] = useState(false);
  const [teamXDraft, setTeamXDraft] = useState(settings.offlineTeamNames.X);
  const [teamYDraft, setTeamYDraft] = useState(settings.offlineTeamNames.Y);
  const [customTargetMode, setCustomTargetMode] = useState<boolean>(
    () => !isPresetTarget(settings.matchTargetScore)
  );
  const [customTargetDraft, setCustomTargetDraft] = useState<string>(
    () => String(sanitizeMatchTargetScore(settings.matchTargetScore))
  );
  const activeTableTheme = getActiveTableTheme(settings);
  const [previewTheme, setPreviewTheme] = useState<TableThemeId>(activeTableTheme);
  const [unlockingThemeAd, setUnlockingThemeAd] = useState<TableThemeId | null>(null);

  useEffect(() => {
    if (open) {
      const normalizedTarget = sanitizeMatchTargetScore(settings.matchTargetScore);
      setTeamXDraft(settings.offlineTeamNames.X);
      setTeamYDraft(settings.offlineTeamNames.Y);
      setCustomTargetMode(!isPresetTarget(normalizedTarget));
      setCustomTargetDraft(String(normalizedTarget));
      setPreviewTheme(getActiveTableTheme(settings));
      setUnlockingThemeAd(null);
      setConfirmReset(false);
    }
  }, [open, settings.matchTargetScore, settings.offlineTeamNames.X, settings.offlineTeamNames.Y]);

  const handleUnlockThemeWithAd = (themeId: TableThemeId) => {
    if (unlockingThemeAd) return;
    setUnlockingThemeAd(themeId);
    window.setTimeout(() => {
      const expiresAt = Date.now() + 24 * 60 * 60 * 1000;
      onUpdateSettings({
        ...settings,
        selectedTableTheme: themeId,
        unlockedThemeExpiresAt: {
          ...(settings.unlockedThemeExpiresAt ?? {}),
          [themeId]: expiresAt,
        },
      });
      setPreviewTheme(themeId);
      setUnlockingThemeAd(null);
    }, 900);
  };

  const commitOfflineTeams = (nextX: string, nextY: string) => {
    onUpdateSettings({
      ...settings,
      offlineTeamNames: {
        X: sanitizeTeamName(nextX, DEFAULT_OFFLINE_TEAM_NAMES.X),
        Y: sanitizeTeamName(nextY, DEFAULT_OFFLINE_TEAM_NAMES.Y),
      },
    });
  };

  const handleClose = () => {
    commitOfflineTeams(teamXDraft, teamYDraft);
    onClose();
  };

  return (
    <AnimatePresence>
      {open && (
        <motion.div
          key="settings-backdrop"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.2, ease: 'easeOut' }}
          className="fixed inset-0 z-50 flex items-center justify-center p-2 sm:p-3 bg-black/75 backdrop-blur-xs will-change-[opacity]"
          role="dialog"
          aria-modal="true"
          aria-labelledby="dak-settings-title"
          onClick={handleClose}
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.9, y: 12 }}
            animate={{
              opacity: 1,
              scale: 1,
              y: 0,
              transition: { duration: 0.24, ease: [0.34, 1.56, 0.64, 1] },
            }}
            exit={{
              opacity: 0,
              scale: 0.92,
              y: 8,
              transition: { duration: 0.16, ease: 'easeOut' },
            }}
            onClick={(e) => e.stopPropagation()}
            className="m-auto w-[min(92vw,440px)] max-h-[88dvh] flex flex-col rounded-2xl bg-[#072618] border border-[#60A5FA]/35 shadow-2xl overflow-hidden will-change-[transform,opacity]"
          >
            <div className="shrink-0 flex items-center justify-between px-[16px] py-[8px] border-b border-white/12 bg-[#051B11]">
              <h2 id="dak-settings-title" className="text-sm sm:text-base font-extrabold text-[#F6D365]">
                Settings
              </h2>
              <button
                type="button"
                onClick={handleClose}
                aria-label="Close"
                className="w-8 h-8 rounded-lg flex items-center justify-center text-[#C4DDD0] hover:text-white hover:bg-white/10 cursor-pointer"
              >
                <X className="w-4.5 h-4.5" />
              </button>
            </div>

            <div className="flex-1 min-h-0 p-3 sm:p-3.5 overflow-y-auto space-y-2.5 text-sm">

              <div className="flex items-center justify-between px-3 py-2.5 rounded-xl bg-[#0A3120] border border-white/10">
                <div className="flex items-center gap-2.5">
                  {isMuted ? (
                    <VolumeX className="w-4.5 h-4.5 text-[#9CC2AE]" />
                  ) : (
                    <Volume2 className="w-4.5 h-4.5 text-[#F6D365]" />
                  )}
                  <span className="font-semibold text-[#F0F7F3]">
                    {t('শব্দ (Sound Effects)', 'Sound Effects')}
                  </span>
                </div>
                <button
                  type="button"
                  role="switch"
                  aria-checked={!isMuted}
                  onClick={onToggleMute}
                  className={`h-7 px-3 rounded-full text-xs font-extrabold transition-colors cursor-pointer ${
                    !isMuted ? 'bg-[#16A34A] text-white' : 'bg-[#1E293B] text-[#94A3B8]'
                  }`}
                >
                  {!isMuted ? t('চালু', 'On') : t('বন্ধ', 'Off')}
                </button>
              </div>

              <div className="flex items-center justify-between px-3 py-2.5 rounded-xl bg-[#0A3120] border border-white/10">
                <div className="flex items-center gap-2.5">
                  <Vibrate
                    className={`w-4.5 h-4.5 ${
                      settings.vibrationEnabled ? 'text-[#F6D365]' : 'text-[#9CC2AE]'
                    }`}
                  />
                  <span className="font-semibold text-[#F0F7F3]">
                    {t('ভাইব্রেশন (Vibration)', 'Vibration')}
                  </span>
                </div>
                <button
                  type="button"
                  role="switch"
                  aria-checked={settings.vibrationEnabled}
                  onClick={() =>
                    onUpdateSettings({
                      ...settings,
                      vibrationEnabled: !settings.vibrationEnabled,
                    })
                  }
                  className={`h-7 px-3 rounded-full text-xs font-extrabold transition-colors cursor-pointer ${
                    settings.vibrationEnabled
                      ? 'bg-[#16A34A] text-white'
                      : 'bg-[#1E293B] text-[#94A3B8]'
                  }`}
                >
                  {settings.vibrationEnabled ? t('চালু', 'On') : t('বন্ধ', 'Off')}
                </button>
              </div>

              <div className="px-3 py-2.5 rounded-xl bg-[#0A3120] border border-white/10 space-y-2">
                <div className="flex items-center justify-between">
                  <span className="block text-xs font-semibold text-[#A8CCB9]">
                    {t('ম্যাচ টার্গেট স্কোর', 'Match Target Score')}
                  </span>
                  <span className="text-[11px] font-extrabold text-[#F6D365] tabular-nums">
                    {sanitizeMatchTargetScore(settings.matchTargetScore)}
                  </span>
                </div>
                <div className="grid grid-cols-4 gap-1.5">
                  {TARGET_PRESET_OPTIONS.map((opt) => {
                    const active = !customTargetMode && settings.matchTargetScore === opt.value;
                    return (
                      <button
                        key={opt.value}
                        type="button"
                        onClick={() => {
                          setCustomTargetMode(false);
                          setCustomTargetDraft(String(opt.value));
                          onUpdateSettings({ ...settings, matchTargetScore: opt.value });
                        }}
                        className={`h-9 rounded-lg text-xs font-extrabold tabular-nums transition-colors cursor-pointer ${
                          active
                            ? 'dak-gold-button text-[#251403]'
                            : 'bg-[#051B11] text-[#C6DFD2] border border-white/10 hover:bg-[#0D2E1F]'
                        }`}
                      >
                        {t(opt.labelBn, opt.labelEn)}
                      </button>
                    );
                  })}
                  <button
                    type="button"
                    onClick={() => {
                      const nextCustom = isPresetTarget(settings.matchTargetScore)
                        ? 75
                        : sanitizeMatchTargetScore(settings.matchTargetScore);
                      setCustomTargetMode(true);
                      setCustomTargetDraft(String(nextCustom));
                      onUpdateSettings({ ...settings, matchTargetScore: nextCustom });
                    }}
                    className={`h-9 rounded-lg text-xs font-extrabold transition-colors cursor-pointer ${
                      customTargetMode
                        ? 'dak-gold-button text-[#251403]'
                        : 'bg-[#051B11] text-[#C6DFD2] border border-white/10 hover:bg-[#0D2E1F]'
                    }`}
                  >
                    {t('কাস্টম', 'Custom')}
                  </button>
                </div>

                {customTargetMode && (
                  <div className="flex items-center justify-between gap-2 pt-1">
                    <span className="text-[10.5px] font-semibold text-[#9CC2AE] whitespace-nowrap">
                      {t(`কাস্টম (${MIN_MATCH_TARGET_SCORE}-${MAX_MATCH_TARGET_SCORE})`, `Custom (${MIN_MATCH_TARGET_SCORE}-${MAX_MATCH_TARGET_SCORE})`)}
                    </span>
                    <div className="flex items-center gap-1.5">
                      <button
                        type="button"
                        aria-label="Decrease target score"
                        onClick={() => {
                          const next = sanitizeMatchTargetScore(
                            sanitizeMatchTargetScore(settings.matchTargetScore) - 5
                          );
                          setCustomTargetDraft(String(next));
                          onUpdateSettings({ ...settings, matchTargetScore: next });
                        }}
                        className="w-8 h-8 rounded-lg bg-[#051B11] hover:bg-[#0D2E1F] border border-white/15 text-sm font-black text-[#F6D365] cursor-pointer"
                      >
                        -
                      </button>
                      <input
                        type="number"
                        min={MIN_MATCH_TARGET_SCORE}
                        max={MAX_MATCH_TARGET_SCORE}
                        step={5}
                        value={customTargetDraft}
                        onChange={(e) => {
                          const raw = e.target.value;
                          setCustomTargetDraft(raw);
                          const parsed = Number(raw);
                          if (
                            Number.isFinite(parsed) &&
                            parsed >= MIN_MATCH_TARGET_SCORE &&
                            parsed <= MAX_MATCH_TARGET_SCORE
                          ) {
                            onUpdateSettings({
                              ...settings,
                              matchTargetScore: Math.round(parsed),
                            });
                          }
                        }}
                        onBlur={() => {
                          const normalized = sanitizeMatchTargetScore(
                            customTargetDraft.trim() === ''
                              ? DEFAULT_MATCH_TARGET_SCORE
                              : Number(customTargetDraft)
                          );
                          setCustomTargetDraft(String(normalized));
                          onUpdateSettings({ ...settings, matchTargetScore: normalized });
                        }}
                        aria-label={t('কাস্টম টার্গেট স্কোর', 'Custom target score')}
                        className="w-16 h-8 px-2 rounded-lg bg-[#051B11] border border-white/20 text-center text-xs font-extrabold text-white tabular-nums focus:outline-none focus:border-[#F6D365]"
                        style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                      />
                      <button
                        type="button"
                        aria-label="Increase target score"
                        onClick={() => {
                          const next = sanitizeMatchTargetScore(
                            sanitizeMatchTargetScore(settings.matchTargetScore) + 5
                          );
                          setCustomTargetDraft(String(next));
                          onUpdateSettings({ ...settings, matchTargetScore: next });
                        }}
                        className="w-8 h-8 rounded-lg bg-[#051B11] hover:bg-[#0D2E1F] border border-white/15 text-sm font-black text-[#F6D365] cursor-pointer"
                      >
                        +
                      </button>
                    </div>
                  </div>
                )}
              </div>

              {/* Editable Offline Team Names */}
              <div className="px-3 py-2.5 rounded-xl bg-[#0A3120] border border-white/10 space-y-2">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-semibold text-[#A8CCB9] inline-flex items-center gap-1.5">
                    <Pencil className="w-3.5 h-3.5 text-[#F6D365]" />
                    <span>
                      Offline Team Names (max {MAX_TEAM_NAME_LENGTH} chars)
                    </span>
                  </span>
                  <button
                    type="button"
                    onClick={() => {
                      setTeamXDraft(DEFAULT_OFFLINE_TEAM_NAMES.X);
                      setTeamYDraft(DEFAULT_OFFLINE_TEAM_NAMES.Y);
                      commitOfflineTeams(
                        DEFAULT_OFFLINE_TEAM_NAMES.X,
                        DEFAULT_OFFLINE_TEAM_NAMES.Y
                      );
                    }}
                    className="text-[10px] font-bold text-[#93C5FD] hover:text-white cursor-pointer"
                  >
                    {t('ডিফল্ট', 'Default')}
                  </button>
                </div>
                <div className="grid grid-cols-2 gap-2">
                  <div>
                    <label
                      htmlFor="dak-offline-team-x"
                      className="block text-[10px] font-bold text-[#F6D365] mb-0.5"
                    >
                      {t('আপনার টিম', 'Your Team')}
                    </label>
                    <input
                      id="dak-offline-team-x"
                      type="text"
                      value={teamXDraft}
                      onChange={(e) => {
                        const v = e.target.value.slice(0, MAX_TEAM_NAME_LENGTH);
                        setTeamXDraft(v);
                        commitOfflineTeams(v, teamYDraft);
                      }}
                      maxLength={MAX_TEAM_NAME_LENGTH}
                      placeholder="Team X"
                      className="w-full h-8 px-2.5 rounded-lg bg-[#051B11] border border-[#E7BD4B]/35 text-xs font-bold text-white focus:outline-none focus:border-[#F6D365]"
                      style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                    />
                  </div>
                  <div>
                    <label
                      htmlFor="dak-offline-team-y"
                      className="block text-[10px] font-bold text-[#CBD5E1] mb-0.5"
                    >
                      Opponent Team
                    </label>
                    <input
                      id="dak-offline-team-y"
                      type="text"
                      value={teamYDraft}
                      onChange={(e) => {
                        const v = e.target.value.slice(0, MAX_TEAM_NAME_LENGTH);
                        setTeamYDraft(v);
                        commitOfflineTeams(teamXDraft, v);
                      }}
                      maxLength={MAX_TEAM_NAME_LENGTH}
                      placeholder="Team Y"
                      className="w-full h-8 px-2.5 rounded-lg bg-[#051B11] border border-white/20 text-xs font-bold text-white focus:outline-none focus:border-[#93C5FD]"
                      style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                    />
                  </div>
                </div>
              </div>

              {/* Table Theme (24h VIP Unlock) + Interactive Live Preview */}
              {(() => {
                const nowMs = Date.now();
                const previewMeta = TABLE_THEMES[previewTheme];
                const previewExp = settings.unlockedThemeExpiresAt?.[previewTheme] ?? 0;
                const isPreviewUnlocked = !previewMeta.isPremium || previewExp > nowMs;
                const isPreviewActive = activeTableTheme === previewTheme && isPreviewUnlocked;
                const previewHoursLeft =
                  previewMeta.isPremium && previewExp > nowMs
                    ? Math.max(1, Math.ceil((previewExp - nowMs) / 3600000))
                    : 0;

                return (
                  <div className="px-3 py-2.5 rounded-xl bg-[#0A3120] border border-white/10 space-y-2.5">
                    <div className="flex items-center justify-between">
                      <span className="text-xs font-bold text-[#A8CCB9]">
                        Table Theme (24h VIP Unlock)
                      </span>
                      <span className="text-[10px] font-semibold text-[#F6D365]">
                        Tap any theme to preview
                      </span>
                    </div>

                    {/* Live Miniature Table Preview Card */}
                    <div
                      className="p-2.5 rounded-xl bg-[#061B12] border flex items-center gap-3"
                      style={{
                        borderColor: isPreviewActive
                          ? '#FACC15'
                          : `${previewMeta.trimColor}88`,
                      }}
                    >
                      {/* Miniature Sculpted Mahogany Rail + Themed Radial Felt + Center Cards */}
                      <div
                        className="relative w-[132px] h-[80px] shrink-0 rounded-[28px] p-[4px] shadow-lg flex"
                        style={{
                          background:
                            'linear-gradient(180deg, #5C2812 0%, #3E190A 55%, #240D04 100%)',
                          border: `1.2px solid ${previewMeta.trimColor}99`,
                        }}
                      >
                        <div
                          className="relative flex-1 rounded-[24px] flex items-center justify-center overflow-hidden"
                          style={{
                            background: `radial-gradient(circle at 50% 50%, ${previewMeta.feltColors[0]} 0%, ${previewMeta.feltColors[1]} 58%, ${previewMeta.feltColors[2]} 100%)`,
                            boxShadow: 'inset 0 0 10px rgba(0,0,0,0.45)',
                          }}
                        >
                          {/* Inner Golden Pinstripe Stitch */}
                          <div
                            className="pointer-events-none absolute inset-[3px] rounded-[21px]"
                            style={{
                              border: `1px solid ${previewMeta.trimColor}66`,
                            }}
                          />
                          {/* Mini Top-Left Hidden Trump Slot */}
                          <div className="absolute top-[6px] left-[13px] w-[11px] h-[15px] rounded-[2px] bg-[#7F1D1D] border border-[#FACC15]" />
                          {/* 4 Mini Center Trick Cards to showcase card contrast */}
                          <div className="relative w-[34px] h-[38px]">
                            <div className="absolute top-0 left-1/2 -translate-x-1/2 w-[12px] h-[16px] rounded-[2px] bg-[#FFFDF7] border border-black/25 flex items-center justify-center">
                              <span className="w-1.5 h-1.5 rounded-full bg-[#1E293B]" />
                            </div>
                            <div className="absolute bottom-0 left-1/2 -translate-x-1/2 w-[12px] h-[16px] rounded-[2px] bg-[#FFFDF7] border border-black/25 flex items-center justify-center">
                              <span className="w-1.5 h-1.5 rounded-full bg-[#1E293B]" />
                            </div>
                            <div className="absolute left-0 top-1/2 -translate-y-1/2 w-[12px] h-[16px] rounded-[2px] bg-[#FFFDF7] border border-black/25 flex items-center justify-center">
                              <span className="w-1.5 h-1.5 rounded-full bg-[#B91C1C]" />
                            </div>
                            <div className="absolute right-0 top-1/2 -translate-y-1/2 w-[12px] h-[16px] rounded-[2px] bg-[#FFFDF7] border border-black/25 flex items-center justify-center">
                              <span className="w-1.5 h-1.5 rounded-full bg-[#B91C1C]" />
                            </div>
                          </div>
                        </div>

                        <span
                          className={`absolute bottom-1 right-1.5 px-1.5 py-0.5 rounded text-[8px] font-black tracking-wide bg-black/75 border ${
                            isPreviewUnlocked
                              ? 'text-[#86EFAC] border-[#4ADE80]/70'
                              : 'text-[#FACC15] border-[#FACC15]/75'
                          }`}
                        >
                          {isPreviewActive
                            ? 'ACTIVE'
                            : isPreviewUnlocked
                              ? 'UNLOCKED'
                              : 'PREVIEW'}
                        </span>
                      </div>

                      {/* Preview Details + Unlock / Apply Action */}
                      <div className="min-w-0 flex-1 space-y-1.5">
                        <div className="flex items-center gap-1.5">
                          <span className="text-xs font-black text-[#FACC15] truncate">
                            {previewMeta.displayName}
                          </span>
                          {previewMeta.isPremium && (
                            <span className="px-1.5 py-0.5 rounded bg-[#422006] border border-[#D4AF37] text-[8.5px] font-black text-[#FACC15]">
                              VIP
                            </span>
                          )}
                        </div>
                        <p className="text-[10px] text-[#C7E0D2] leading-snug line-clamp-2">
                          {previewMeta.aestheticNote}
                        </p>

                        {isPreviewActive ? (
                          <div className="h-7 px-2.5 rounded-lg bg-[#0E3524] border border-[#4ADE80]/70 flex items-center justify-center text-[10px] font-extrabold text-[#86EFAC]">
                            {previewMeta.isPremium && previewHoursLeft > 0
                              ? `✓ Active Theme • ${previewHoursLeft}h remaining`
                              : '✓ Active Theme on Table'}
                          </div>
                        ) : isPreviewUnlocked ? (
                          <button
                            type="button"
                            onClick={() =>
                              onUpdateSettings({
                                ...settings,
                                selectedTableTheme: previewTheme,
                              })
                            }
                            className="w-full h-7 px-2.5 rounded-lg dak-gold-button text-[10.5px] font-black text-[#261403] cursor-pointer"
                          >
                            {previewMeta.isPremium && previewHoursLeft > 0
                              ? `Apply Theme (${previewHoursLeft}h left)`
                              : 'Apply Theme'}
                          </button>
                        ) : (
                          <button
                            type="button"
                            disabled={unlockingThemeAd !== null}
                            onClick={() => handleUnlockThemeWithAd(previewTheme)}
                            className="w-full h-7 px-2.5 rounded-lg bg-gradient-to-r from-[#92400E] to-[#D97706] border border-[#FACC15] text-[10.5px] font-black text-white shadow cursor-pointer hover:brightness-110 disabled:opacity-60"
                          >
                            {unlockingThemeAd === previewTheme
                              ? '🎬 Loading Rewarded Video Ad...'
                              : '🎬 Watch Ad to Unlock (24h)'}
                          </button>
                        )}
                      </div>
                    </div>

                    {/* 2x2 Theme Selector Grid */}
                    <div className="grid grid-cols-2 gap-2">
                      {(Object.keys(TABLE_THEMES) as TableThemeId[]).map((themeId) => {
                        const meta = TABLE_THEMES[themeId];
                        const exp = settings.unlockedThemeExpiresAt?.[themeId] ?? 0;
                        const unlocked = !meta.isPremium || exp > nowMs;
                        const selected = activeTableTheme === themeId && unlocked;
                        const previewing = previewTheme === themeId;
                        const hoursLeft =
                          meta.isPremium && exp > nowMs
                            ? Math.max(1, Math.ceil((exp - nowMs) / 3600000))
                            : 0;
                        const subText = !meta.isPremium
                          ? selected
                            ? 'Active • Default'
                            : previewing
                              ? 'Previewing • Default'
                              : 'Default'
                          : unlocked
                            ? selected
                              ? `Active • ${hoursLeft}h left`
                              : `Unlocked • ${hoursLeft}h`
                            : previewing
                              ? 'Previewing • Tap again for Ad'
                              : 'Tap to Preview • 🎬 24h';

                        return (
                          <button
                            key={themeId}
                            type="button"
                            onClick={() => {
                              if (previewTheme !== themeId) {
                                setPreviewTheme(themeId);
                                if (unlocked) {
                                  onUpdateSettings({
                                    ...settings,
                                    selectedTableTheme: themeId,
                                  });
                                }
                              } else if (unlocked) {
                                onUpdateSettings({
                                  ...settings,
                                  selectedTableTheme: themeId,
                                });
                              } else {
                                handleUnlockThemeWithAd(themeId);
                              }
                            }}
                            className={`px-2.5 py-2 rounded-xl border text-left flex items-center gap-2 transition-colors cursor-pointer ${
                              previewing
                                ? 'bg-[#123C29] border-[#FACC15]'
                                : selected
                                  ? 'bg-[#0E3524] border-[#D4AF37]'
                                  : 'bg-[#051B11] border-white/15 hover:bg-[#0B291B]'
                            }`}
                          >
                            <span
                              className="w-6 h-4.5 rounded-full shrink-0 border"
                              style={{
                                background: `radial-gradient(circle, ${meta.feltColors[0]} 0%, ${meta.feltColors[2]} 100%)`,
                                borderColor: meta.trimColor,
                              }}
                            />
                            <div className="min-w-0 flex-1">
                              <div
                                className={`text-[11px] font-bold truncate ${
                                  previewing || selected ? 'text-[#FACC15]' : 'text-white'
                                }`}
                              >
                                {meta.displayName}
                              </div>
                              <div
                                className={`text-[9px] font-semibold truncate ${
                                  unlocked ? 'text-[#A8CCB9]' : 'text-[#F6D365]'
                                }`}
                              >
                                {subText}
                              </div>
                            </div>
                          </button>
                        );
                      })}
                    </div>
                  </div>
                );
              })()}

              <div className="pt-1">
                {!confirmReset ? (
                  <button
                    type="button"
                    onClick={() => setConfirmReset(true)}
                    className="w-full h-10 px-4 rounded-xl bg-[#3B1317] hover:bg-[#521A20] border border-[#EF4444]/40 text-xs font-bold text-[#FCA5A5] inline-flex items-center justify-center gap-2 transition-colors cursor-pointer"
                  >
                    <RotateCcw className="w-4 h-4" />
                    <span>{t('সমস্ত স্কোর ও অগ্রগতি রিসেট করুন', 'Reset All Scores & Progress')}</span>
                  </button>
                ) : (
                  <div className="p-2.5 rounded-xl bg-[#3B1317] border border-[#EF4444]/60 flex items-center justify-between gap-2">
                    <span className="text-xs font-bold text-[#FECACA]">
                      {t('সব স্কোর মুছে ফেলবেন?', 'Erase all scores?')}
                    </span>
                    <div className="flex items-center gap-1.5">
                      <button
                        type="button"
                        onClick={() => setConfirmReset(false)}
                        className="h-8 px-2.5 rounded-lg bg-black/35 text-xs font-semibold text-white cursor-pointer"
                      >
                        {t('না', 'No')}
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          setConfirmReset(false);
                          onResetProgress();
                          onClose();
                        }}
                        className="h-8 px-3 rounded-lg bg-[#DC2626] text-xs font-extrabold text-white cursor-pointer"
                      >
                        {t('হ্যাঁ, রিসেট', 'Yes, Reset')}
                      </button>
                    </div>
                  </div>
                )}
              </div>
            </div>

            <div className="shrink-0 px-[16px] py-[8px] border-t border-white/12 bg-[#051B11] flex justify-end">
              <button
                type="button"
                onClick={handleClose}
                className="dak-gold-button h-8 px-6 rounded-lg text-xs font-extrabold text-[#251403] cursor-pointer"
              >
                {t('সম্পন্ন', 'Done')}
              </button>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};

/* ============================================================================
   3. STRICT PRIVATE MULTIPLAYER LOBBY MODAL (NetworkManager Synced)
   Connection options: Online Room Code (Firebase) / Bluetooth Nearby / Wi-Fi Hotspot
   2 Strict Formats:
     - 4_HUMANS: "৪ জন বন্ধু (৪টি মোবাইল — 2 vs 2 Humans)" -> strictly 4 humans, 0 bots
     - 2_HUMANS_2_BOTS: "২ জন বন্ধু + ২ বট (প্রতি টিমে ১ মানুষ ও ১ বট)" -> 2 humans + 2 locked bots
   Features editable & real-time synced Custom Team Names (max 14 chars) with Pencil (✎) icons
   and synced real Player Usernames across all 4 seats.
============================================================================ */
type LobbyRole = 'host' | 'join';

interface PrivateLobbyModalProps {
  open: boolean;
  profile: PlayerProfile;
  onClose: () => void;
  onStartPrivateMatch: (identity: MatchIdentityConfig) => void;
}

/**
 * Compact deterministic SVG QR pattern generated from roomCode + IP for the Wi-Fi Hotspot Host card.
 */
const HotspotQrSvg: React.FC<{ seed: string }> = ({ seed }) => {
  const cells: { x: number; y: number }[] = [];
  let hash = 2166136261;
  for (let i = 0; i < seed.length; i++) {
    hash ^= seed.charCodeAt(i);
    hash = Math.imul(hash, 16777619);
  }
  const isFinder = (x: number, y: number) =>
    (x < 4 && y < 4) || (x > 8 && y < 4) || (x < 4 && y > 8);

  for (let y = 0; y < 13; y++) {
    for (let x = 0; x < 13; x++) {
      if (isFinder(x, y)) continue;
      const bit = ((hash >>> ((x * 7 + y * 13) % 24)) ^ (x * 3 + y * 5)) & 1;
      if (bit === 1) {
        cells.push({ x, y });
      }
    }
  }

  return (
    <svg
      viewBox="0 0 15 15"
      className="w-16 h-16 sm:w-[68px] sm:h-[68px] rounded-lg bg-white p-1 shrink-0 shadow-md"
      aria-hidden="true"
    >
      {/* 3 QR finder squares */}
      {[
        [1, 1],
        [10, 1],
        [1, 10],
      ].map(([fx, fy]) => (
        <g key={`${fx}-${fy}`}>
          <rect x={fx} y={fy} width="4" height="4" rx="0.4" fill="#06281A" />
          <rect x={fx + 0.8} y={fy + 0.8} width="2.4" height="2.4" rx="0.2" fill="#FFFFFF" />
          <rect x={fx + 1.4} y={fy + 1.4} width="1.2" height="1.2" rx="0.15" fill="#06281A" />
        </g>
      ))}
      {cells.map(({ x, y }) => (
        <rect
          key={`${x}-${y}`}
          x={x + 1}
          y={y + 1}
          width="0.92"
          height="0.92"
          rx="0.12"
          fill="#06281A"
        />
      ))}
    </svg>
  );
};

export const PrivateLobbyModal: React.FC<PrivateLobbyModalProps> = ({
  open,
  profile,
  onClose,
  onStartPrivateMatch,
}) => {
  const { t, formatNum, localizeDefaultName } = useLanguage();
  const [role, setRole] = useState<LobbyRole>('host');
  const [channel, setChannel] = useState<NetworkChannel>('firebase');
  const [room, setRoom] = useState<PrivateRoomState | null>(() => networkManager.getRoomState());
  const [joinCode, setJoinCode] = useState('');
  const [joinStatus, setJoinStatus] = useState<string | null>(null);
  const [joinError, setJoinError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [copiedIp, setCopiedIp] = useState(false);
  const [isJoiningOnline, setIsJoiningOnline] = useState(false);
  const [lobbyToast, setLobbyToast] = useState<{ id: number; text: string; tone: 'gold' | 'error' } | null>(null);
  const lobbyToastTimerRef = useRef<number | null>(null);

  const firebaseReady = isFirebaseConfigured();

  const showLobbyToast = (text: string, tone: 'gold' | 'error' = 'gold') => {
    if (lobbyToastTimerRef.current !== null) {
      window.clearTimeout(lobbyToastTimerRef.current);
    }
    setLobbyToast({ id: Date.now(), text, tone });
    lobbyToastTimerRef.current = window.setTimeout(() => {
      setLobbyToast(null);
      lobbyToastTimerRef.current = null;
    }, 2200);
  };

  useEffect(() => {
    return () => {
      if (lobbyToastTimerRef.current !== null) {
        window.clearTimeout(lobbyToastTimerRef.current);
      }
    };
  }, []);

  // Hotspot Join UX state
  const [hotspotIpInput, setHotspotIpInput] = useState(HOTSPOT_DEFAULT_IP);
  const [isConnectingHotspot, setIsConnectingHotspot] = useState(false);

  // Bluetooth / Nearby UX state
  const [btPermissionGranted, setBtPermissionGranted] = useState(false);
  const [nearbyHosts, setNearbyHosts] = useState<NearbyHostInfo[]>([]);
  const [isScanningNearby, setIsScanningNearby] = useState(false);

  // Local editable drafts for Team X & Team Y inputs so typing feels instant
  const [teamXInput, setTeamXInput] = useState(DEFAULT_PRIVATE_TEAM_NAMES.X);
  const [teamYInput, setTeamYInput] = useState(DEFAULT_PRIVATE_TEAM_NAMES.Y);
  const teamXRef = useRef<HTMLInputElement | null>(null);
  const teamYRef = useRef<HTMLInputElement | null>(null);

  // Subscribe to real-time NetworkManager room updates (usernames, seats, team names, match start)
  useEffect(() => {
    const unsubscribe = networkManager.subscribe((nextRoom) => {
      setRoom(nextRoom);
      if (nextRoom) {
        setChannel(nextRoom.channel);
        setTeamXInput(nextRoom.teamNames.X);
        setTeamYInput(nextRoom.teamNames.Y);
      }
    });
    return unsubscribe;
  }, []);

  // Ensure a hosted room is initialized when opening the Private Lobby in Host role
  useEffect(() => {
    if (!open) return;
    if (role === 'host') {
      const existing = networkManager.getRoomState();
      if (!existing || existing.hostPlayerId !== networkManager.localPlayerId) {
        networkManager.createRoom({
          channel,
          matchFormat: '4_HUMANS',
          hostUsername: profile.name,
          hostAvatarId: profile.avatarId,
          teamNames: {
            X: sanitizeTeamName(teamXInput, DEFAULT_PRIVATE_TEAM_NAMES.X),
            Y: sanitizeTeamName(teamYInput, DEFAULT_PRIVATE_TEAM_NAMES.Y),
          },
        });
      } else {
        networkManager.updateLocalPlayer(profile.name, profile.avatarId);
      }
    }
  }, [open, role, profile.name, profile.avatarId]);

  // Discover nearby Bluetooth hosts when viewing Bluetooth -> Join
  useEffect(() => {
    if (!open || channel !== 'bluetooth' || role !== 'join') return;
    setIsScanningNearby(true);
    const timer = window.setTimeout(() => {
      setNearbyHosts(networkManager.discoverNearbyHosts());
      setIsScanningNearby(false);
    }, 520);
    return () => window.clearTimeout(timer);
  }, [open, channel, role]);

  // If a remote guest is in a room and Host starts the match, auto-enter with synced identities
  useEffect(() => {
    if (!open || !room || !room.matchStarted) return;
    if (room.hostPlayerId === networkManager.localPlayerId) return;
    const identity = networkManager.buildMatchIdentity(room);
    onClose();
    onStartPrivateMatch(identity);
  }, [open, room, onClose, onStartPrivateMatch]);

  const isLocalHost = Boolean(room && room.hostPlayerId === networkManager.localPlayerId);
  const isJoinedGuest = Boolean(room && room.hostPlayerId !== networkManager.localPlayerId);
  const matchFormat: PrivateMatchFormat = room?.matchFormat ?? '4_HUMANS';
  const roomCode = room?.roomCode ?? '';
  const hostEndpointLabel = `${room?.hostIp ?? HOTSPOT_DEFAULT_IP}:${HOTSPOT_DEFAULT_PORT}`;

  const counts = room
    ? networkManager.getHumanCounts(room)
    : { joinedHumans: 1, requiredHumans: matchFormat === '4_HUMANS' ? 4 : 2, isReady: false };

  const waitingStatusText = counts.isReady
    ? t(
        `সবাই প্রস্তুত: ${formatNum(counts.joinedHumans)}/${formatNum(counts.requiredHumans)} জন`,
        `All Ready: ${counts.joinedHumans}/${counts.requiredHumans} Players`
      )
    : t(
        `অপেক্ষা করা হচ্ছে: ${formatNum(counts.joinedHumans)}/${formatNum(counts.requiredHumans)} জন`,
        `Waiting: ${counts.joinedHumans}/${counts.requiredHumans} Players`
      );

  const handleSelectChannel = (nextChannel: NetworkChannel) => {
    setChannel(nextChannel);
    setJoinStatus(null);
    setJoinError(null);
    if (role === 'host' && isLocalHost) {
      networkManager.setChannel(nextChannel);
    }
  };

  const handleSelectFormat = (nextFormat: PrivateMatchFormat) => {
    if (!isLocalHost) return;
    networkManager.setMatchFormat(nextFormat);
  };

  const handleRegenerateCode = () => {
    if (!isLocalHost) return;
    networkManager.createRoom({
      roomCode: generatePrivateRoomCode(),
      channel,
      matchFormat,
      hostUsername: profile.name,
      hostAvatarId: profile.avatarId,
      teamNames: {
        X: sanitizeTeamName(teamXInput, DEFAULT_PRIVATE_TEAM_NAMES.X),
        Y: sanitizeTeamName(teamYInput, DEFAULT_PRIVATE_TEAM_NAMES.Y),
      },
    });
  };

  const handleTeamNameChange = (team: 'X' | 'Y', raw: string) => {
    const clipped = raw.slice(0, MAX_TEAM_NAME_LENGTH);
    if (team === 'X') {
      setTeamXInput(clipped);
    } else {
      setTeamYInput(clipped);
    }
    if (room) {
      networkManager.updateTeamNames({
        [team]: clipped || DEFAULT_PRIVATE_TEAM_NAMES[team],
      });
    }
  };

  const handleTeamNameBlur = (team: 'X' | 'Y') => {
    const current = team === 'X' ? teamXInput : teamYInput;
    const sanitized = sanitizeTeamName(current, DEFAULT_PRIVATE_TEAM_NAMES[team]);
    if (team === 'X') {
      setTeamXInput(sanitized);
    } else {
      setTeamYInput(sanitized);
    }
    if (room) {
      networkManager.updateTeamNames({ [team]: sanitized });
    }
  };

  const handleCopyCode = () => {
    if (!roomCode) return;
    if (typeof navigator !== 'undefined' && navigator.clipboard) {
      navigator.clipboard.writeText(roomCode).catch(() => {});
    }
    setCopied(true);
    showLobbyToast(t('রুম কোড কপি হয়েছে!', 'Room code copied!'), 'gold');
    window.setTimeout(() => setCopied(false), 1600);
  };

  const handleShareInvite = async () => {
    if (!roomCode) return;
    const inviteText = `Let's play DAK! My Private Room Code: ${roomCode}`;
    if (typeof navigator !== 'undefined' && typeof navigator.share === 'function') {
      try {
        await navigator.share({
          title: 'DAK',
          text: inviteText,
        });
        return;
      } catch {
        // User cancelled or share unsupported in iframe -> fall back to clipboard
      }
    }
    if (typeof navigator !== 'undefined' && navigator.clipboard) {
      navigator.clipboard.writeText(inviteText).catch(() => {});
    }
    showLobbyToast('Invite copied! Share with your friends.', 'gold');
  };

  const handleCopyHostIp = () => {
    if (typeof navigator !== 'undefined' && navigator.clipboard) {
      navigator.clipboard.writeText(hostEndpointLabel).catch(() => {});
    }
    setCopiedIp(true);
    showLobbyToast(t('হোস্ট IP কপি হয়েছে!', 'Host IP copied!'), 'gold');
    window.setTimeout(() => setCopiedIp(false), 1600);
  };

  const handleJoinOnlineAttempt = async () => {
    setJoinError(null);
    setJoinStatus(null);
    const cleaned = joinCode.replace(/\D/g, '').slice(0, 4);
    if (cleaned.length !== 4) {
      const msg = t('ভুল রুম কোড', 'Invalid Room Code');
      setJoinError(msg);
      showLobbyToast(msg, 'error');
      return;
    }

    setIsJoiningOnline(true);
    const res = await networkManager.joinOnlineRoom({
      roomCode: cleaned,
      username: profile.name,
      avatarId: profile.avatarId,
    });
    setIsJoiningOnline(false);

    if (res.ok && res.room) {
      setJoinStatus(
        res.rejoined
          ? t(`রুম ${cleaned}-এ পুনরায় যুক্ত হয়েছেন!`, `Rejoined room ${cleaned}!`)
          : t(`রুম ${cleaned}-এ সফলভাবে যুক্ত হয়েছেন!`, `Joined room ${cleaned} successfully!`)
      );
      showLobbyToast(
        res.rejoined
          ? t('পুনরায় যুক্ত হয়েছেন!', 'Rejoined your seat!')
          : t('রুমে যুক্ত হয়েছেন!', 'Joined room!'),
        'gold'
      );
      if (res.room.matchStarted) {
        const identity = networkManager.buildMatchIdentity(res.room);
        onClose();
        onStartPrivateMatch(identity);
      }
      return;
    }

    const localizedErr =
      res.errorCode === 'ROOM_FULL'
        ? t('রুমটি পূর্ণ হয়ে গেছে', 'Room is full')
        : res.errorCode === 'MATCH_ALREADY_STARTED'
          ? t('খেলা ইতিমধ্যে শুরু হয়ে গেছে', 'Match has already started')
          : t('ভুল রুম কোড', 'Invalid Room Code');
    setJoinError(localizedErr);
    showLobbyToast(localizedErr, 'error');
  };

  const handleHotspotConnect = async () => {
    setJoinError(null);
    setJoinStatus(null);
    setIsConnectingHotspot(true);
    const res = await networkManager.joinHotspotByIp({
      hostIp: hotspotIpInput,
      roomCode: joinCode,
      username: profile.name,
      avatarId: profile.avatarId,
    });
    setIsConnectingHotspot(false);
    if (res.ok) {
      setJoinStatus(
        t(
          `হটস্পট হোস্ট (${hotspotIpInput}:${HOTSPOT_DEFAULT_PORT})-এ কানেক্ট হয়েছে!`,
          `Connected to Hotspot host (${hotspotIpInput}:${HOTSPOT_DEFAULT_PORT})!`
        )
      );
    } else {
      setJoinError(
        t(
          res.errorBn ?? 'হোস্ট সার্ভার পাওয়া যায়নি। হোস্টের Hotspot চালু আছে কি না যাচাই করুন।',
          `Host server (${hotspotIpInput}:${HOTSPOT_DEFAULT_PORT}) unreachable. Ensure Host Hotspot is active.`
        )
      );
    }
  };

  const handleRescanNearby = () => {
    setIsScanningNearby(true);
    window.setTimeout(() => {
      setNearbyHosts(networkManager.discoverNearbyHosts());
      setIsScanningNearby(false);
    }, 520);
  };

  const handleJoinNearbyHost = (host: NearbyHostInfo) => {
    setJoinError(null);
    networkManager.joinNearbyHost(host, profile.name, profile.avatarId);
    setRole('host');
    setJoinStatus(
      t(
        `${host.hostName}-এর রুমে কানেক্ট হয়েছে!`,
        `Connected to ${host.hostName}'s room!`
      )
    );
  };

  const handleStartMatch = () => {
    if (!room || !counts.isReady) return;
    const identity = networkManager.startRoomMatch();
    if (!identity) return;
    onClose();
    onStartPrivateMatch(identity);
  };

  const seats = room?.seats;
  const showSeatRoster = role === 'host' || isJoinedGuest;

  return (
    <AnimatePresence>
      {open && (
        <motion.div
          key="private-lobby-backdrop"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.2, ease: 'easeOut' }}
          className="fixed inset-0 z-50 flex items-center justify-center p-2 sm:p-3 bg-black/75 backdrop-blur-xs will-change-[opacity]"
          role="dialog"
          aria-modal="true"
          aria-labelledby="dak-private-title"
          onClick={onClose}
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.9, y: 12 }}
            animate={{
              opacity: 1,
              scale: 1,
              y: 0,
              transition: { duration: 0.24, ease: [0.34, 1.56, 0.64, 1] },
            }}
            exit={{
              opacity: 0,
              scale: 0.92,
              y: 8,
              transition: { duration: 0.16, ease: 'easeOut' },
            }}
            onClick={(e) => e.stopPropagation()}
            className="m-auto w-[min(94vw,620px)] max-h-[90dvh] flex flex-col rounded-2xl bg-[#072417] border border-[#22C55E]/50 shadow-2xl overflow-hidden will-change-[transform,opacity]"
          >
            {/* Header */}
            <div className="shrink-0 flex items-center justify-between px-[16px] py-[8px] bg-gradient-to-r from-[#15803D] to-[#14532D] border-b border-white/15">
              <div className="flex items-center gap-2 min-w-0">
                <Shield className="w-4 h-4 text-[#FDE68A] shrink-0" />
                <h2
                  id="dak-private-title"
                  className="text-sm sm:text-base font-extrabold text-white truncate"
                >
                  {t('PRIVATE লবি · বন্ধুদের সাথে খেলুন', 'PRIVATE Lobby · Play with Friends')}
                </h2>
              </div>
              <button
                type="button"
                onClick={onClose}
                aria-label={t('বন্ধ করুন', 'Close')}
                className="w-8 h-8 rounded-lg flex items-center justify-center text-white/85 hover:text-white hover:bg-black/25 cursor-pointer shrink-0"
              >
                <X className="w-4.5 h-4.5" />
              </button>
            </div>

            {/* Scrollable Body */}
            <div className="relative flex-1 min-h-0 p-3 sm:p-3.5 overflow-y-auto space-y-2.5">
              {/* Floating Lobby Feedback Toast (Copy, Share, Validation Errors) */}
              <AnimatePresence>
                {lobbyToast && (
                  <motion.div
                    key={lobbyToast.id}
                    initial={{ opacity: 0, y: -8, scale: 0.94 }}
                    animate={{ opacity: 1, y: 0, scale: 1 }}
                    exit={{ opacity: 0, y: -6, scale: 0.94 }}
                    transition={{ duration: 0.16 }}
                    className={`sticky top-0 z-30 mx-auto w-max max-w-full px-3.5 py-1.5 rounded-full text-xs font-extrabold shadow-xl border flex items-center gap-1.5 ${
                      lobbyToast.tone === 'error'
                        ? 'bg-[#450A0A]/96 border-[#F87171] text-[#FEE2E2]'
                        : 'bg-[#052416]/96 border-[#EAB308] text-[#FEF08A]'
                    }`}
                    role="status"
                  >
                    {lobbyToast.tone === 'error' ? (
                      <AlertCircle className="w-3.5 h-3.5 text-[#F87171] shrink-0" />
                    ) : (
                      <Check className="w-3.5 h-3.5 text-[#4ADE80] shrink-0" />
                    )}
                    <span className="truncate">{lobbyToast.text}</span>
                  </motion.div>
                )}
              </AnimatePresence>

              {/* Row 1: 3 Clean Segmented Connection Tabs (Online Room Default, Hotspot LAN, Bluetooth Nearby) */}
              <div className="grid grid-cols-3 gap-1.5 p-1 rounded-xl bg-[#04180F] border border-white/10">
                <button
                  type="button"
                  onClick={() => handleSelectChannel('firebase')}
                  className={`py-1.5 px-2 rounded-lg flex flex-col items-center justify-center text-center transition-all cursor-pointer ${
                    channel === 'firebase'
                      ? 'bg-[#15803D] text-white shadow ring-1 ring-[#4ADE80]/45'
                      : 'text-[#A3C7B4] hover:text-white hover:bg-white/5'
                  }`}
                >
                  <span className="text-[11px] sm:text-xs font-extrabold inline-flex items-center gap-1 leading-tight">
                    <span aria-hidden="true">🌐</span>
                    <span>{t('অনলাইন রুম', 'Online Room')}</span>
                  </span>
                  <span
                    className={`text-[9.5px] leading-tight mt-0.5 truncate max-w-full ${
                      channel === 'firebase' ? 'text-[#DCFCE7]' : 'text-[#7DA58F]'
                    }`}
                  >
                    {t('দূরের বন্ধুদের সাথে ইন্টারনেটে', 'Internet · Remote Friends')}
                  </span>
                </button>

                <button
                  type="button"
                  onClick={() => handleSelectChannel('hotspot')}
                  className={`py-1.5 px-2 rounded-lg flex flex-col items-center justify-center text-center transition-all cursor-pointer ${
                    channel === 'hotspot'
                      ? 'bg-[#0F766E] text-white shadow ring-1 ring-[#2DD4BF]/45'
                      : 'text-[#A3C7B4] hover:text-white hover:bg-white/5'
                  }`}
                >
                  <span className="text-[11px] sm:text-xs font-extrabold inline-flex items-center gap-1 leading-tight">
                    <span aria-hidden="true">📶</span>
                    <span>{t('হটস্পট (LAN)', 'Hotspot (LAN)')}</span>
                  </span>
                  <span
                    className={`text-[9.5px] leading-tight mt-0.5 truncate max-w-full ${
                      channel === 'hotspot' ? 'text-[#CCFBF1]' : 'text-[#7DA58F]'
                    }`}
                  >
                    {t('ডাটা ছাড়া কাছাকাছি', 'Nearby · No Data')}
                  </span>
                </button>

                <button
                  type="button"
                  onClick={() => handleSelectChannel('bluetooth')}
                  className={`py-1.5 px-2 rounded-lg flex flex-col items-center justify-center text-center transition-all cursor-pointer ${
                    channel === 'bluetooth'
                      ? 'bg-[#1D4ED8] text-white shadow ring-1 ring-[#60A5FA]/45'
                      : 'text-[#A3C7B4] hover:text-white hover:bg-white/5'
                  }`}
                >
                  <span className="text-[11px] sm:text-xs font-extrabold inline-flex items-center gap-1 leading-tight">
                    <span aria-hidden="true">🔵</span>
                    <span>{t('ব্লুটুথ (Nearby)', 'Bluetooth (Nearby)')}</span>
                  </span>
                  <span
                    className={`text-[9.5px] leading-tight mt-0.5 truncate max-w-full ${
                      channel === 'bluetooth' ? 'text-[#DBEAFE]' : 'text-[#7DA58F]'
                    }`}
                  >
                    {t('১-ট্যাপে কাছাকাছি', '1-Tap Nearby')}
                  </span>
                </button>
              </div>

              {/* Channel-Specific Notice / Guide Banner */}
              {channel === 'firebase' && !firebaseReady && (
                <div className="px-3 py-1.5 rounded-xl bg-[#271F07]/90 border border-[#EAB308]/45 flex flex-wrap sm:flex-nowrap items-center justify-between gap-2 text-[10.5px] sm:text-[11px]">
                  <div className="flex items-center gap-2 min-w-0 text-[#FEF3C7] font-semibold">
                    <Globe className="w-3.5 h-3.5 text-[#FACC15] shrink-0" />
                    <span>
                      {t(
                        'অনলাইন রুম চালু করতে আপনার ফ্রি Firebase Config যুক্ত করুন',
                        'Add your free Firebase Config to enable live Online Rooms'
                      )}
                    </span>
                  </div>
                </div>
              )}

              {channel === 'hotspot' && (
                <div className="px-3 py-1.5 rounded-xl bg-[#082F2C]/90 border border-[#2DD4BF]/35 flex items-center gap-2 text-[10.5px] sm:text-[11px] font-semibold text-[#CCFBF1] leading-snug">
                  <Wifi className="w-3.5 h-3.5 text-[#5EEAD4] shrink-0" />
                  <span>
                    {t(
                      '১. হোস্ট ফোনের Hotspot অন করুন (ডাটা অফ) → ২. বন্ধুরা সেই Wi-Fi-তে কানেক্ট হয়ে জয়েন করুন',
                      '1. Turn ON Host phone Hotspot (mobile data OFF) → 2. Friends connect to that Wi-Fi & join'
                    )}
                  </span>
                </div>
              )}

              {channel === 'bluetooth' && (
                <div className="px-3 py-1.5 rounded-xl bg-[#0B234A]/85 border border-[#60A5FA]/35 flex items-center justify-between gap-2 text-[10.5px] sm:text-[11px]">
                  <div className="flex items-center gap-2 min-w-0 text-[#DBEAFE] font-semibold">
                    <ShieldCheck
                      className={`w-4 h-4 shrink-0 ${
                        btPermissionGranted ? 'text-[#4ADE80]' : 'text-[#93C5FD]'
                      }`}
                    />
                    <span className="truncate">
                      {btPermissionGranted
                        ? t(
                            'Android Bluetooth ও Nearby Devices পারমিশন সক্রিয় আছে',
                            'Android Bluetooth & Nearby Devices permissions ready'
                          )
                        : t(
                            'শুরু করার আগে Bluetooth ও Nearby Devices পারমিশন অনুমতি দিন',
                            'Allow Android Bluetooth & Nearby Devices permissions before starting'
                          )}
                    </span>
                  </div>
                  <button
                    type="button"
                    onClick={() => setBtPermissionGranted(true)}
                    className={`px-2.5 py-1 rounded-lg text-[10px] font-extrabold whitespace-nowrap cursor-pointer shrink-0 transition-colors ${
                      btPermissionGranted
                        ? 'bg-[#14532D] text-[#86EFAC] border border-[#4ADE80]/40'
                        : 'bg-[#2563EB] hover:bg-[#1D4ED8] text-white'
                    }`}
                  >
                    {btPermissionGranted ? t('সক্রিয় ✓', 'Ready ✓') : t('অনুমতি দিন', 'Allow')}
                  </button>
                </div>
              )}

              {/* Row 2: Create Room (Host) vs Join Room Switch */}
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="inline-flex p-0.5 rounded-lg bg-[#04180F] border border-white/10">
                  <button
                    type="button"
                    onClick={() => {
                      setRole('host');
                      setJoinStatus(null);
                      setJoinError(null);
                    }}
                    className={`px-3 py-1 rounded-md text-xs font-bold transition-colors cursor-pointer ${
                      role === 'host'
                        ? 'bg-[#14532D] text-[#FDE68A]'
                        : 'text-[#9CC2AE] hover:text-white'
                    }`}
                  >
                    {t('রুম তৈরি করুন', 'Create Room')}
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      setRole('join');
                      setJoinStatus(null);
                      setJoinError(null);
                    }}
                    className={`px-3 py-1 rounded-md text-xs font-bold transition-colors cursor-pointer ${
                      role === 'join'
                        ? 'bg-[#14532D] text-[#FDE68A]'
                        : 'text-[#9CC2AE] hover:text-white'
                    }`}
                  >
                    {t('রুমে জয়েন করুন', 'Join Room')}
                  </button>
                </div>

                {showSeatRoster && channel !== 'firebase' && roomCode && (
                  <div className="flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-[#051B11] border border-[#E7BD4B]/35">
                    <span className="text-[10px] text-[#9CC2AE]">{t('রুম কোড:', 'Room Code:')}</span>
                    <span className="text-xs sm:text-sm font-black tracking-widest text-[#F6D365] tabular-nums">
                      {roomCode}
                    </span>
                    <button
                      type="button"
                      onClick={handleCopyCode}
                      aria-label={t('রুম কোড কপি করুন', 'Copy room code')}
                      className="p-1 rounded bg-[#14532D] text-white hover:bg-[#166534] cursor-pointer"
                    >
                      {copied ? <Check className="w-3 h-3" /> : <Copy className="w-3 h-3" />}
                    </button>
                    {isLocalHost && (
                      <button
                        type="button"
                        onClick={handleRegenerateCode}
                        aria-label={t('নতুন কোড তৈরি করুন', 'Generate new room code')}
                        className="p-1 rounded bg-white/8 text-[#C5DFD0] hover:bg-white/15 cursor-pointer"
                      >
                        <RotateCcw className="w-3 h-3" />
                      </button>
                    )}
                  </div>
                )}
              </div>

              {/* ONLINE ROOM HERO CODE + COPY & SHARE CARD (Host View) */}
              {showSeatRoster && channel === 'firebase' && roomCode && (
                <div className="rounded-xl bg-gradient-to-r from-[#062417] via-[#0A3422] to-[#062417] border-[1.5px] border-[#EAB308]/60 p-2.5 sm:p-3 flex flex-wrap sm:flex-nowrap items-center justify-between gap-2.5 shadow-[0_6px_18px_rgba(0,0,0,0.45)]">
                  <div className="flex items-center gap-2.5">
                    <div>
                      <span className="block text-[10px] font-bold text-[#9ED0B6] uppercase tracking-wide">
                        {t('আপনার ৪-সংখ্যার রুম কোড', 'Your 4-Digit Room Code')}
                      </span>
                      <div className="flex items-center gap-1.5">
                        <span className="text-2xl sm:text-3xl font-black tracking-[0.26em] text-[#FDE047] tabular-nums drop-shadow-[0_2px_6px_rgba(250,204,21,0.3)]">
                          {roomCode}
                        </span>
                        {isLocalHost && (
                          <button
                            type="button"
                            onClick={handleRegenerateCode}
                            title={t('নতুন কোড তৈরি করুন', 'New code')}
                            aria-label={t('নতুন কোড তৈরি করুন', 'Generate new room code')}
                            className="p-1.5 rounded-lg bg-white/8 hover:bg-white/15 text-[#C5DFD0] cursor-pointer"
                          >
                            <RotateCcw className="w-3.5 h-3.5" />
                          </button>
                        )}
                      </div>
                    </div>
                  </div>

                  <div className="flex items-center gap-1.5 flex-wrap">
                    <button
                      type="button"
                      onClick={handleCopyCode}
                      className="h-8.5 px-3 rounded-lg bg-[#14532D] hover:bg-[#166534] border border-[#4ADE80]/45 text-[11px] font-extrabold text-white inline-flex items-center gap-1.5 cursor-pointer whitespace-nowrap active:scale-97 transition-all"
                    >
                      {copied ? <Check className="w-3.5 h-3.5 text-[#4ADE80]" /> : <Copy className="w-3.5 h-3.5" />}
                      <span>{copied ? t('কপি হয়েছে!', 'Copied!') : t('📋 কোড কপি', '📋 Copy Code')}</span>
                    </button>

                    <button
                      type="button"
                      onClick={handleShareInvite}
                      className="dak-gold-button h-8.5 px-3 rounded-lg text-[11px] font-extrabold text-[#251403] inline-flex items-center gap-1.5 cursor-pointer whitespace-nowrap hover:brightness-105 active:scale-97 transition-all"
                    >
                      <Share2 className="w-3.5 h-3.5" />
                      <span>{t('📤 শেয়ার করুন', '📤 Share')}</span>
                    </button>
                  </div>
                </div>
              )}

              {/* HOST CONNECTION CARD FOR HOTSPOT OR BLUETOOTH */}
              {showSeatRoster && channel === 'hotspot' && (
                <div className="rounded-xl bg-[#051F19] border border-[#2DD4BF]/35 p-2.5 flex items-center justify-between gap-3">
                  <div className="min-w-0 flex-1 space-y-1.5">
                    <div className="flex items-center gap-1.5 flex-wrap">
                      <span className="text-[10px] font-bold text-[#99F6E4] uppercase tracking-wide">
                        {t('হোস্ট লোকাল IP', 'Host Local IP')}
                      </span>
                      <span className="px-2 py-0.5 rounded-full bg-[#134E4A] border border-[#2DD4BF]/40 text-[10px] font-extrabold text-[#CCFBF1] tabular-nums">
                        {t(
                          `${formatNum(counts.joinedHumans)}/${formatNum(counts.requiredHumans)} জন কানেক্টেড`,
                          `${counts.joinedHumans}/${counts.requiredHumans} Connected`
                        )}
                      </span>
                    </div>

                    <div className="flex items-center gap-2 flex-wrap">
                      <span className="text-sm sm:text-base font-black tracking-wide text-[#FDE047] tabular-nums">
                        {hostEndpointLabel}
                      </span>
                      <button
                        type="button"
                        onClick={handleCopyHostIp}
                        className="px-2 py-0.5 rounded-md bg-[#0F766E] hover:bg-[#115E59] text-white text-[10.5px] font-bold inline-flex items-center gap-1 cursor-pointer"
                      >
                        {copiedIp ? <Check className="w-3 h-3" /> : <Copy className="w-3 h-3" />}
                        <span>{copiedIp ? t('কপি হয়েছে', 'Copied') : t('কপি', 'Copy')}</span>
                      </button>
                    </div>
                  </div>
                  <HotspotQrSvg seed={`${hostEndpointLabel}-${roomCode}`} />
                </div>
              )}

              {showSeatRoster && channel === 'bluetooth' && (
                <div className="rounded-xl bg-[#071F17] border border-[#34D399]/35 p-2.5 flex items-center justify-between gap-3">
                  <div className="flex items-center gap-2.5 min-w-0">
                    <div className="relative w-10 h-10 flex items-center justify-center shrink-0">
                      <span className="absolute inset-0 rounded-full bg-[#22C55E]/25 animate-ping" />
                      <span className="relative w-8 h-8 rounded-full bg-[#0F3D27] border border-[#4ADE80]/70 flex items-center justify-center text-[#4ADE80]">
                        <Radio className="w-4 h-4" />
                      </span>
                    </div>
                    <div className="min-w-0">
                      <span className="block text-xs font-extrabold text-[#ECFDF5] truncate">
                        {t('কাছাকাছি বন্ধুদের খোঁজা হচ্ছে...', 'Searching for nearby friends...')}
                      </span>
                      <span className="block text-[10.5px] text-[#86EFAC] truncate">
                        {t(
                          `ইনকামিং রিকোয়েস্ট অটো-অ্যাক্সেপ্ট চালু · ${formatNum(counts.joinedHumans)}/${formatNum(counts.requiredHumans)} জন কানেক্টেড`,
                          `Auto-accept ON · ${counts.joinedHumans}/${counts.requiredHumans} Connected`
                        )}
                      </span>
                    </div>
                  </div>
                </div>
              )}

              {showSeatRoster ? (
                <>
                  {/* STRICT 2-FORMAT SELECTOR */}
                  <div>
                    <span className="block text-[11px] font-bold text-[#A5C9B6] mb-1.5">
                      {t('ম্যাচ ফরম্যাট নির্বাচন করুন (Strict Mode)', 'Select Match Format (Strict Mode)')}
                    </span>
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                      {/* Format 1: 4 Humans (No Bots) */}
                      <button
                        type="button"
                        disabled={!isLocalHost}
                        onClick={() => handleSelectFormat('4_HUMANS')}
                        aria-pressed={matchFormat === '4_HUMANS'}
                        className={`p-2.5 rounded-xl border text-left transition-all ${
                          isLocalHost ? 'cursor-pointer' : 'cursor-default opacity-90'
                        } ${
                          matchFormat === '4_HUMANS'
                            ? 'bg-[#103B26] border-[#4ADE80] shadow-[0_0_12px_rgba(74,222,128,0.2)]'
                            : 'bg-[#051B11] border-white/12 hover:bg-[#0A2B1C]'
                        }`}
                      >
                        <div className="flex items-center justify-between gap-1.5">
                          <span className="text-xs sm:text-sm font-extrabold text-white">
                            {t('৪ জন বন্ধু (৪টি মোবাইল)', '4 Friends (4 Devices)')}
                          </span>
                          <Users className="w-4 h-4 text-[#4ADE80] shrink-0" />
                        </div>
                        <span className="mt-0.5 block text-[11px] text-[#A8CCB9]">
                          {t(
                            '২ বনাম ২ মানুষ · কোনো বট থাকবে না (৪/৪ জন আবশ্যক)',
                            '2v2 Humans · No bots (4/4 players required)'
                          )}
                        </span>
                      </button>

                      {/* Format 2: 2 Humans + 2 Locked Bots */}
                      <button
                        type="button"
                        disabled={!isLocalHost}
                        onClick={() => handleSelectFormat('2_HUMANS_2_BOTS')}
                        aria-pressed={matchFormat === '2_HUMANS_2_BOTS'}
                        className={`p-2.5 rounded-xl border text-left transition-all ${
                          isLocalHost ? 'cursor-pointer' : 'cursor-default opacity-90'
                        } ${
                          matchFormat === '2_HUMANS_2_BOTS'
                            ? 'bg-[#103B26] border-[#F6D365] shadow-[0_0_12px_rgba(246,211,101,0.2)]'
                            : 'bg-[#051B11] border-white/12 hover:bg-[#0A2B1C]'
                        }`}
                      >
                        <div className="flex items-center justify-between gap-1.5">
                          <span className="text-xs sm:text-sm font-extrabold text-white">
                            {t('২ জন বন্ধু + ২ বট', '2 Friends + 2 Bots')}
                          </span>
                          <span className="text-[11px] font-extrabold text-[#F6D365] whitespace-nowrap">
                            {t('🤖 বট পার্টনার', '🤖 Bot Partner')}
                          </span>
                        </div>
                        <span className="mt-0.5 block text-[11px] text-[#A8CCB9]">
                          {t(
                            'প্রতি টিমে ১ মানুষ ও ১ লক করা বট (২/২ জন আবশ্যক)',
                            '1 Human + 1 locked Bot per team (2/2 required)'
                          )}
                        </span>
                      </button>
                    </div>
                  </div>

                  {/* LIVE 2-TEAM SEAT ROSTER WITH EDITABLE & SYNCED CUSTOM TEAM NAMES */}
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                    {/* TEAM X COLUMN (Seats 1 & 3) */}
                    <div className="rounded-xl bg-[#051B11] border border-[#E7BD4B]/38 p-2.5 space-y-2">
                      <div className="flex items-center gap-1.5 border-b border-white/10 pb-1.5">
                        <input
                          ref={teamXRef}
                          type="text"
                          value={teamXInput}
                          onChange={(e) => handleTeamNameChange('X', e.target.value)}
                          onBlur={() => handleTeamNameBlur('X')}
                          maxLength={MAX_TEAM_NAME_LENGTH}
                          placeholder={t(DEFAULT_PRIVATE_TEAM_NAMES.X, 'Team 1')}
                          aria-label={t('টিম X-এর নাম সম্পাদনা করুন', 'Edit Team X name')}
                          className="min-w-0 flex-1 bg-[#0A2C1C] hover:bg-[#0E3925] focus:bg-[#04140C] px-2 py-1 rounded-md border border-[#E7BD4B]/35 focus:border-[#F6D365] text-xs font-extrabold text-[#F6D365] placeholder:text-[#F6D365]/45 focus:outline-none transition-colors"
                          style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                        />
                        <button
                          type="button"
                          onClick={() => teamXRef.current?.focus()}
                          aria-label={t('টিম X-এর নাম পরিবর্তন করুন', 'Rename Team X')}
                          title={t('টিমের নাম সম্পাদনা করুন', 'Edit team name')}
                          className="w-6.5 h-6.5 rounded-md bg-[#123B26] hover:bg-[#194F33] border border-[#E7BD4B]/35 flex items-center justify-center text-[#F6D365] shrink-0 cursor-pointer"
                        >
                          <Pencil className="w-3 h-3" />
                        </button>
                      </div>

                      {/* Seat 1: Host Human */}
                      <div className="flex items-center justify-between gap-2 px-2 py-1.5 rounded-lg bg-[#0F3925] border border-[#4ADE80]/45">
                        <div className="flex items-center gap-2 min-w-0">
                          <div className="w-7 h-7 rounded-full border border-white/80 overflow-hidden shrink-0">
                            <PlayerAvatarArt avatarId={seats?.south.avatarId ?? profile.avatarId} />
                          </div>
                          <div className="min-w-0">
                            <span className="block text-xs font-extrabold text-white truncate">
                              {localizeDefaultName(seats?.south.username || profile.name)}
                            </span>
                            <span className="block text-[10px] text-[#86EFAC]">
                              {t('আসন ১ · হোস্ট', 'Seat 1 · Host')}
                            </span>
                          </div>
                        </div>
                        <Check className="w-3.5 h-3.5 text-[#4ADE80] shrink-0" />
                      </div>

                      {/* Seat 3: Human Partner (4_HUMANS) OR Locked AI Bot (2_HUMANS_2_BOTS) */}
                      {seats?.north.isBot ? (
                        <div className="flex items-center justify-between gap-1.5 px-2 py-1.5 rounded-lg bg-[#0C2B1E] border border-[#38BDF8]/35">
                          <div className="min-w-0">
                            <span className="block text-xs font-bold text-[#E0F2FE] truncate">
                              {localizeDefaultName(seats.north.username || 'পার্টনার (বট)')}
                            </span>
                            <span className="block text-[10px] text-[#7DD3FC]">
                              {t('আসন ৩ · লক করা', 'Seat 3 · Locked')}
                            </span>
                          </div>
                          <span className="px-1.5 py-0.5 rounded bg-[#082F49] border border-[#38BDF8]/50 text-[10px] font-extrabold text-[#BAE6FD] whitespace-nowrap inline-flex items-center gap-1">
                            <span>{t('🤖 বট', '🤖 Bot')}</span>
                            <Lock className="w-2.5 h-2.5" />
                          </span>
                        </div>
                      ) : seats?.north.connected ? (
                        <div className="flex items-center justify-between gap-2 px-2 py-1.5 rounded-lg bg-[#0F3925] border border-[#4ADE80]/45">
                          <div className="flex items-center gap-2 min-w-0">
                            <div className="w-7 h-7 rounded-full border border-white/80 overflow-hidden shrink-0">
                              <PlayerAvatarArt avatarId={seats.north.avatarId} />
                            </div>
                            <div className="min-w-0">
                              <span className="block text-xs font-extrabold text-white truncate">
                                {localizeDefaultName(seats.north.username)}
                              </span>
                              <span className="block text-[10px] text-[#86EFAC]">
                                {t('আসন ৩ · যুক্ত', 'Seat 3 · Joined')}
                              </span>
                            </div>
                          </div>
                          <Check className="w-3.5 h-3.5 text-[#4ADE80] shrink-0" />
                        </div>
                      ) : (
                        <div className="flex items-center justify-between gap-1.5 px-2 py-1.5 rounded-lg bg-[#072115] border border-dashed border-white/20">
                          <div className="min-w-0">
                            <span className="block text-xs font-semibold text-[#9EC2B0] truncate">
                              {t('বন্ধু (আসন ৩)', 'Friend (Seat 3)')}
                            </span>
                            <span className="block text-[10px] text-[#789F8B]">
                              {t('খালি · অপেক্ষমাণ', 'Empty · Waiting')}
                            </span>
                          </div>
                          <UserPlus className="w-3.5 h-3.5 text-[#789F8B] shrink-0" />
                        </div>
                      )}
                    </div>

                    {/* TEAM Y COLUMN (Seats 2 & 4) */}
                    <div className="rounded-xl bg-[#051B11] border border-white/18 p-2.5 space-y-2">
                      <div className="flex items-center gap-1.5 border-b border-white/10 pb-1.5">
                        <input
                          ref={teamYRef}
                          type="text"
                          value={teamYInput}
                          onChange={(e) => handleTeamNameChange('Y', e.target.value)}
                          onBlur={() => handleTeamNameBlur('Y')}
                          maxLength={MAX_TEAM_NAME_LENGTH}
                          placeholder={t(DEFAULT_PRIVATE_TEAM_NAMES.Y, 'Team 2')}
                          aria-label={t('টিম Y-এর নাম সম্পাদনা করুন', 'Edit Team Y name')}
                          className="min-w-0 flex-1 bg-[#0A2C1C] hover:bg-[#0E3925] focus:bg-[#04140C] px-2 py-1 rounded-md border border-white/22 focus:border-[#93C5FD] text-xs font-extrabold text-[#F1F5F9] placeholder:text-white/40 focus:outline-none transition-colors"
                          style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                        />
                        <button
                          type="button"
                          onClick={() => teamYRef.current?.focus()}
                          aria-label={t('টিম Y-এর নাম পরিবর্তন করুন', 'Rename Team Y')}
                          title={t('টিমের নাম সম্পাদনা করুন', 'Edit team name')}
                          className="w-6.5 h-6.5 rounded-md bg-[#123B26] hover:bg-[#194F33] border border-white/25 flex items-center justify-center text-[#E2E8F0] shrink-0 cursor-pointer"
                        >
                          <Pencil className="w-3 h-3" />
                        </button>
                      </div>

                      {/* Seat 2: Always Human Opponent */}
                      {seats?.west.connected ? (
                        <div className="flex items-center justify-between gap-2 px-2 py-1.5 rounded-lg bg-[#0F3925] border border-[#4ADE80]/45">
                          <div className="flex items-center gap-2 min-w-0">
                            <div className="w-7 h-7 rounded-full border border-white/80 overflow-hidden shrink-0">
                              <PlayerAvatarArt avatarId={seats.west.avatarId} />
                            </div>
                            <div className="min-w-0">
                              <span className="block text-xs font-extrabold text-white truncate">
                                {localizeDefaultName(seats.west.username)}
                              </span>
                              <span className="block text-[10px] text-[#86EFAC]">
                                {t('আসন ২ · যুক্ত', 'Seat 2 · Joined')}
                              </span>
                            </div>
                          </div>
                          <Check className="w-3.5 h-3.5 text-[#4ADE80] shrink-0" />
                        </div>
                      ) : (
                        <div className="flex items-center justify-between gap-1.5 px-2 py-1.5 rounded-lg bg-[#072115] border border-dashed border-white/20">
                          <div className="min-w-0">
                            <span className="block text-xs font-semibold text-[#9EC2B0] truncate">
                              {t('বন্ধু (আসন ২)', 'Friend (Seat 2)')}
                            </span>
                            <span className="block text-[10px] text-[#789F8B]">
                              {t('খালি · অপেক্ষমাণ', 'Empty · Waiting')}
                            </span>
                          </div>
                          <UserPlus className="w-3.5 h-3.5 text-[#789F8B] shrink-0" />
                        </div>
                      )}

                      {/* Seat 4: Human Opponent (4_HUMANS) OR Locked AI Bot (2_HUMANS_2_BOTS) */}
                      {seats?.east.isBot ? (
                        <div className="flex items-center justify-between gap-1.5 px-2 py-1.5 rounded-lg bg-[#0C2B1E] border border-[#38BDF8]/35">
                          <div className="min-w-0">
                            <span className="block text-xs font-bold text-[#E0F2FE] truncate">
                              {localizeDefaultName(seats.east.username || 'বট ২')}
                            </span>
                            <span className="block text-[10px] text-[#7DD3FC]">
                              {t('আসন ৪ · লক করা', 'Seat 4 · Locked')}
                            </span>
                          </div>
                          <span className="px-1.5 py-0.5 rounded bg-[#082F49] border border-[#38BDF8]/50 text-[10px] font-extrabold text-[#BAE6FD] whitespace-nowrap inline-flex items-center gap-1">
                            <span>{t('🤖 বট', '🤖 Bot')}</span>
                            <Lock className="w-2.5 h-2.5" />
                          </span>
                        </div>
                      ) : seats?.east.connected ? (
                        <div className="flex items-center justify-between gap-2 px-2 py-1.5 rounded-lg bg-[#0F3925] border border-[#4ADE80]/45">
                          <div className="flex items-center gap-2 min-w-0">
                            <div className="w-7 h-7 rounded-full border border-white/80 overflow-hidden shrink-0">
                              <PlayerAvatarArt avatarId={seats.east.avatarId} />
                            </div>
                            <div className="min-w-0">
                              <span className="block text-xs font-extrabold text-white truncate">
                                {localizeDefaultName(seats.east.username)}
                              </span>
                              <span className="block text-[10px] text-[#86EFAC]">
                                {t('আসন ৪ · যুক্ত', 'Seat 4 · Joined')}
                              </span>
                            </div>
                          </div>
                          <Check className="w-3.5 h-3.5 text-[#4ADE80] shrink-0" />
                        </div>
                      ) : (
                        <div className="flex items-center justify-between gap-1.5 px-2 py-1.5 rounded-lg bg-[#072115] border border-dashed border-white/20">
                          <div className="min-w-0">
                            <span className="block text-xs font-semibold text-[#9EC2B0] truncate">
                              {t('বন্ধু (আসন ৪)', 'Friend (Seat 4)')}
                            </span>
                            <span className="block text-[10px] text-[#789F8B]">
                              {t('খালি · অপেক্ষমাণ', 'Empty · Waiting')}
                            </span>
                          </div>
                          <UserPlus className="w-3.5 h-3.5 text-[#789F8B] shrink-0" />
                        </div>
                      )}
                    </div>
                  </div>
                </>
              ) : channel === 'hotspot' ? (
                /* HOTSPOT JOIN VIEW: Pre-filled editable Host IP + 1-tap Connect spinner + clear error banner */
                <div className="rounded-xl bg-[#051B11] border border-[#2DD4BF]/30 p-3.5 space-y-3">
                  <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
                    <div className="sm:col-span-2">
                      <label className="block text-[10.5px] font-bold text-[#99F6E4] mb-1">
                        {t('হোস্টের লোকাল IP ঠিকানা', 'Host Local IP Address')}
                      </label>
                      <input
                        type="text"
                        value={hotspotIpInput}
                        onChange={(e) => {
                          setHotspotIpInput(e.target.value);
                          setJoinError(null);
                          setJoinStatus(null);
                        }}
                        placeholder={HOTSPOT_DEFAULT_IP}
                        className="w-full h-10 px-3 rounded-lg bg-[#04140D] border border-white/20 text-sm font-extrabold text-white tabular-nums focus:outline-none focus:border-[#2DD4BF]"
                        style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                      />
                    </div>
                    <div>
                      <label className="block text-[10.5px] font-bold text-[#9CC2AE] mb-1">
                        {t('রুম কোড (ঐচ্ছিক)', 'Room Code (Opt.)')}
                      </label>
                      <input
                        type="text"
                        inputMode="numeric"
                        pattern="[0-9]*"
                        maxLength={4}
                        value={joinCode}
                        onChange={(e) => {
                          setJoinCode(e.target.value.replace(/\D/g, '').slice(0, 4));
                          setJoinError(null);
                        }}
                        placeholder="4829"
                        className="w-full h-10 px-3 rounded-lg bg-[#04140D] border border-white/20 text-sm font-black tracking-[0.2em] text-white tabular-nums focus:outline-none focus:border-[#4ADE80]"
                        style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                      />
                    </div>
                  </div>

                  <div className="flex flex-wrap items-center gap-2">
                    <button
                      type="button"
                      disabled={isConnectingHotspot}
                      onClick={handleHotspotConnect}
                      className="h-9 px-4 rounded-lg bg-[#0F766E] hover:bg-[#115E59] disabled:opacity-65 text-xs font-extrabold text-white inline-flex items-center gap-1.5 cursor-pointer"
                    >
                      {isConnectingHotspot ? (
                        <Loader2 className="w-3.5 h-3.5 animate-spin" />
                      ) : (
                        <Wifi className="w-3.5 h-3.5" />
                      )}
                      <span>
                        {isConnectingHotspot
                          ? t('কানেক্ট হচ্ছে...', 'Connecting...')
                          : t('কানেক্ট করুন', 'Connect')}
                      </span>
                    </button>

                    <span className="text-[10.5px] text-[#8BB3A0] tabular-nums">
                      {HOTSPOT_WS_ENDPOINT}
                    </span>
                  </div>

                  {joinError && (
                    <div className="px-3 py-2 rounded-lg bg-[#3B1016]/90 border border-[#F87171]/45 text-xs font-semibold text-[#FECACA] flex items-start gap-2">
                      <AlertCircle className="w-4 h-4 text-[#F87171] shrink-0 mt-0.5" />
                      <span>{joinError}</span>
                    </div>
                  )}

                  {joinStatus && (
                    <div className="px-3 py-2 rounded-lg bg-[#0B2D1E] border border-[#4ADE80]/35 text-xs font-semibold text-[#DCFCE7]">
                      {joinStatus}
                    </div>
                  )}
                </div>
              ) : channel === 'bluetooth' ? (
                /* BLUETOOTH / NEARBY JOIN VIEW: Animated scanning radar + discovered nearby Host cards */
                <div className="rounded-xl bg-[#051B11] border border-[#60A5FA]/30 p-3.5 space-y-3">
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2.5 min-w-0">
                      <div className="relative w-9 h-9 flex items-center justify-center shrink-0">
                        <span className="absolute inset-0 rounded-full bg-[#3B82F6]/30 animate-ping" />
                        <span className="relative w-7 h-7 rounded-full bg-[#1E3A8A] border border-[#60A5FA]/70 flex items-center justify-center text-[#93C5FD]">
                          <Bluetooth className="w-3.5 h-3.5" />
                        </span>
                      </div>
                      <div className="min-w-0">
                        <span className="block text-xs font-extrabold text-white truncate">
                          {isScanningNearby
                            ? t('কাছাকাছি হোস্ট খোঁজা হচ্ছে...', 'Scanning for nearby hosts...')
                            : t('কাছাকাছি পাওয়া হোস্ট রুম', 'Discovered Nearby Hosts')}
                        </span>
                        <span className="block text-[10px] text-[#93C5FD]">
                          {t(`Nearby (${NEARBY_STRATEGY}) সক্রিয়`, `Nearby (${NEARBY_STRATEGY}) active`)}
                        </span>
                      </div>
                    </div>

                    <button
                      type="button"
                      onClick={handleRescanNearby}
                      className="px-2.5 py-1 rounded-lg bg-[#1E3A8A]/70 hover:bg-[#1D4ED8] border border-[#60A5FA]/40 text-[10.5px] font-bold text-[#DBEAFE] inline-flex items-center gap-1 cursor-pointer shrink-0"
                    >
                      <RefreshCw className={`w-3 h-3 ${isScanningNearby ? 'animate-spin' : ''}`} />
                      <span>{t('রিস্ক্যান', 'Rescan')}</span>
                    </button>
                  </div>

                  <div className="space-y-2">
                    {nearbyHosts.length === 0 ? (
                      <div className="px-3 py-4 rounded-xl bg-[#072115] border border-dashed border-white/15 text-center">
                        <span className="block text-xs font-bold text-[#9EC2B0]">
                          {t('কাছাকাছি কোনো হোস্ট পাওয়া যায়নি', 'No nearby hosts found yet')}
                        </span>
                        <span className="block text-[10.5px] text-[#789F8B] mt-0.5">
                          {t(
                            'বন্ধুকে রুম তৈরি করতে বলুন এবং রিস্ক্যান চাপুন',
                            'Ask a friend to create a room and tap Rescan'
                          )}
                        </span>
                      </div>
                    ) : (
                      nearbyHosts.map((host) => (
                        <button
                          key={host.id}
                          type="button"
                          onClick={() => handleJoinNearbyHost(host)}
                          className="w-full px-3 py-2 rounded-xl bg-[#09291B] hover:bg-[#103D29] border border-[#34D399]/35 hover:border-[#FACC15]/70 flex items-center justify-between gap-2 text-left transition-all cursor-pointer group"
                        >
                          <div className="min-w-0">
                            <span className="block text-xs font-extrabold text-[#F8FAFC] truncate">
                              {t(`${host.hostName}-এর রুম`, `${host.hostName}'s Room`)}
                            </span>
                            <span className="block text-[10px] text-[#9ED0B6] tabular-nums">
                              {t(
                                `কোড: ${host.roomCode} · ${formatNum(host.playerCount)}/${formatNum(host.maxPlayers)} জন`,
                                `Code: ${host.roomCode} · ${host.playerCount}/${host.maxPlayers} players`
                              )}
                            </span>
                          </div>
                          <span className="px-2.5 py-1 rounded-full bg-[#15803D] group-hover:bg-[#16A34A] text-[10.5px] font-extrabold text-white whitespace-nowrap shrink-0">
                            {t('কানেক্ট করুন', 'Connect')}
                          </span>
                        </button>
                      ))
                    )}
                  </div>
                </div>
              ) : (
                /* ONLINE FIREBASE JOIN ROOM VIEW (Large 4-Digit Input + Validated জয়েন করুন Button) */
                <div className="rounded-xl bg-[#051B11] border border-[#EAB308]/35 p-3.5 space-y-3">
                  <p className="text-xs text-[#C7DDD0] leading-relaxed">
                    {t(
                      `দূরের বন্ধুর শেয়ার করা ৪-সংখ্যার রুম কোড লিখে "${profile.name}" নামে অনলাইন টেবিলে জয়েন করুন।`,
                      `Enter your friend's 4-digit room code to join the online table as "${localizeDefaultName(profile.name)}".`
                    )}
                  </p>
                  <div className="flex items-center gap-2">
                    <input
                      type="text"
                      inputMode="numeric"
                      pattern="[0-9]*"
                      maxLength={4}
                      value={joinCode}
                      onChange={(e) => {
                        setJoinCode(e.target.value.replace(/\D/g, '').slice(0, 4));
                        setJoinStatus(null);
                        setJoinError(null);
                      }}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter') {
                          handleJoinOnlineAttempt();
                        }
                      }}
                      placeholder="4829"
                      aria-label={t('৪-সংখ্যার রুম কোড', '4-digit room code')}
                      className="flex-1 h-12 px-4 rounded-xl bg-[#04140D] border-[1.5px] border-white/25 text-xl sm:text-2xl font-black tracking-[0.35em] text-center text-[#FDE047] placeholder:text-white/25 tabular-nums focus:outline-none focus:border-[#EAB308]"
                      style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                    />
                    <button
                      type="button"
                      disabled={isJoiningOnline}
                      onClick={handleJoinOnlineAttempt}
                      className="h-12 px-5 rounded-xl bg-[#16A34A] hover:bg-[#15803D] disabled:opacity-65 text-xs sm:text-sm font-extrabold text-white inline-flex items-center gap-1.5 cursor-pointer whitespace-nowrap shadow-lg"
                    >
                      {isJoiningOnline && <Loader2 className="w-4 h-4 animate-spin" />}
                      <span>{isJoiningOnline ? t('যাচাই হচ্ছে...', 'Joining...') : t('জয়েন করুন', 'Join')}</span>
                    </button>
                  </div>

                  {joinError && (
                    <div className="px-3 py-2 rounded-lg bg-[#3B1016]/90 border border-[#F87171]/45 text-xs font-semibold text-[#FECACA] flex items-center gap-2">
                      <AlertCircle className="w-4 h-4 text-[#F87171] shrink-0" />
                      <span>{joinError}</span>
                    </div>
                  )}

                  {joinStatus && (
                    <div className="px-3 py-2 rounded-lg bg-[#0B2D1E] border border-[#4ADE80]/35 text-xs font-semibold text-[#DCFCE7]">
                      {joinStatus}
                    </div>
                  )}
                </div>
              )}
            </div>

            {/* Footer: Strict Waiting Status & Disabled Start Game Button until required humans join */}
            <div className="shrink-0 px-[16px] py-[8px] bg-[#051B11] border-t border-white/12 flex flex-wrap sm:flex-nowrap items-center justify-between gap-2">
              <div className="flex items-center gap-1.5 text-xs font-bold text-[#F6D365] tabular-nums">
                <Clock className="w-3.5 h-3.5 shrink-0" />
                <span>{waitingStatusText}</span>
              </div>

              <button
                type="button"
                disabled={!counts.isReady || !isLocalHost}
                onClick={handleStartMatch}
                className={`h-8 sm:h-9 px-4 rounded-lg text-xs sm:text-sm font-extrabold inline-flex items-center gap-1.5 whitespace-nowrap transition-all ${
                  counts.isReady && isLocalHost
                    ? 'dak-gold-button text-[#251403] cursor-pointer hover:brightness-105'
                    : 'bg-[#0F2B1E] text-[#6A907D] border border-white/10 cursor-not-allowed'
                }`}
              >
                <Play className="w-3.5 h-3.5 fill-current" />
                <span>{t('খেলা শুরু করুন', 'Start Game')}</span>
              </button>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};
