import React, { useEffect, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  Bluetooth,
  Check,
  Clock,
  Copy,
  Globe,
  Lock,
  Pencil,
  Play,
  RotateCcw,
  Shield,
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
  HOTSPOT_WS_ENDPOINT,
  NEARBY_STRATEGY,
  NetworkChannel,
  networkManager,
  PrivateMatchFormat,
  PrivateRoomState,
} from '../engine/networkManager';
import {
  AvatarId,
  DEFAULT_OFFLINE_TEAM_NAMES,
  DEFAULT_PRIVATE_TEAM_NAMES,
  GameSettings,
  MatchTargetScore,
  MAX_TEAM_NAME_LENGTH,
  MAX_USERNAME_LENGTH,
  PlayerProfile,
  sanitizeTeamName,
  sanitizeUsername,
} from '../engine/profileStorage';
import { MatchIdentityConfig } from '../engine/types';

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
  const [name, setName] = useState('');
  const [avatarId, setAvatarId] = useState<AvatarId>(initialAvatarId);
  const [errorBn, setErrorBn] = useState<string | null>(null);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = name.trim().slice(0, MAX_USERNAME_LENGTH);
    if (!trimmed) {
      setErrorBn('অনুগ্রহ করে আপনার নাম লিখুন।');
      return;
    }
    onComplete({ name: trimmed, avatarId });
  };

  return (
    <AnimatePresence>
      {open && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-3 bg-black/82 backdrop-blur-xs"
          role="dialog"
          aria-modal="true"
          aria-labelledby="dak-onboarding-title"
        >
          <motion.form
            onSubmit={handleSubmit}
            initial={{ opacity: 0, scale: 0.92, y: 14 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.95, y: 8 }}
            transition={{ duration: 0.2 }}
            className="w-full max-w-sm max-h-[92dvh] flex flex-col rounded-2xl bg-[#072618] border-2 border-[#E7BD4B]/55 shadow-2xl overflow-hidden"
          >
            <div className="px-4 py-3.5 border-b border-[#D4AF37]/25 bg-gradient-to-r from-[#0A3320] via-[#072416] to-[#0A3320] flex items-center gap-2">
              <Sparkles className="w-4.5 h-4.5 text-[#F6D365] shrink-0" />
              <div>
                <h2 id="dak-onboarding-title" className="text-base font-extrabold text-[#F6D365]">
                  ডাক (Dak)-এ স্বাগতম!
                </h2>
                <p className="text-[11px] text-[#B3D4C2]">
                  খেলার টেবিলে দেখানোর জন্য আপনার নাম সেট করুন
                </p>
              </div>
            </div>

            <div className="p-4 overflow-y-auto space-y-4">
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
                      আপনার নাম লিখুন
                    </label>
                    <span className="text-[10px] font-bold text-[#8DB5A0] tabular-nums">
                      {name.length}/{MAX_USERNAME_LENGTH}
                    </span>
                  </div>
                  <input
                    id="dak-first-username"
                    type="text"
                    autoFocus
                    value={name}
                    onChange={(e) => {
                      setName(e.target.value.slice(0, MAX_USERNAME_LENGTH));
                      setErrorBn(null);
                    }}
                    maxLength={MAX_USERNAME_LENGTH}
                    placeholder="যেমন: রহিম, তানভীর..."
                    className="w-full h-10 px-3 rounded-lg bg-[#04170E] border border-[#D4AF37]/50 text-sm font-bold text-white focus:outline-none focus:border-[#F6D365]"
                    style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                  />
                  {errorBn && (
                    <span className="mt-1 block text-[11px] font-semibold text-[#FCA5A5]">
                      {errorBn}
                    </span>
                  )}
                </div>
              </div>

              <div>
                <span className="block text-xs font-semibold text-[#9CC2AE] mb-2">
                  অ্যাভাটার বেছে নিন
                </span>
                <div className="grid grid-cols-6 gap-2">
                  {AVATAR_IDS.map((id) => {
                    const active = avatarId === id;
                    return (
                      <button
                        key={id}
                        type="button"
                        onClick={() => setAvatarId(id)}
                        aria-label={`অ্যাভাটার ${id + 1}`}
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

            <div className="px-4 py-3 border-t border-[#D4AF37]/20 bg-[#051B11] flex items-center justify-between gap-2">
              <button
                type="button"
                onClick={() => onComplete({ name: 'আপনি', avatarId })}
                className="h-9 px-3 rounded-lg text-xs font-semibold text-[#9AC2AD] hover:text-white hover:bg-white/8 cursor-pointer"
              >
                পরে সেট করব
              </button>
              <button
                type="submit"
                className="dak-gold-button h-10 px-5 rounded-xl text-xs sm:text-sm font-extrabold text-[#251403] cursor-pointer hover:brightness-105"
              >
                শুরু করুন
              </button>
            </div>
          </motion.form>
        </div>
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
  savedPoints,
  roundsPlayed,
  onSave,
  onClose,
}) => {
  const [name, setName] = useState(profile.name);
  const [avatarId, setAvatarId] = useState<AvatarId>(profile.avatarId);

  useEffect(() => {
    if (open) {
      setName(profile.name);
      setAvatarId(profile.avatarId);
    }
  }, [open, profile.name, profile.avatarId]);

  const handleSave = (e: React.FormEvent) => {
    e.preventDefault();
    const cleaned = sanitizeUsername(name);
    onSave({ name: cleaned, avatarId });
    onClose();
  };

  return (
    <AnimatePresence>
      {open && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-3 bg-black/75"
          role="dialog"
          aria-modal="true"
          aria-labelledby="dak-profile-title"
          onClick={onClose}
        >
          <motion.form
            onSubmit={handleSave}
            initial={{ opacity: 0, scale: 0.94, y: 10 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.96, y: 6 }}
            transition={{ duration: 0.18 }}
            onClick={(e) => e.stopPropagation()}
            className="w-full max-w-sm max-h-[90dvh] flex flex-col rounded-2xl bg-[#072618] border border-[#E7BD4B]/40 shadow-2xl overflow-hidden"
          >
            <div className="flex items-center justify-between px-4 py-3 border-b border-[#D4AF37]/20 bg-[#051B11]">
              <h2 id="dak-profile-title" className="text-base font-extrabold text-[#F6D365]">
                খেলোয়াড়ের প্রোফাইল
              </h2>
              <button
                type="button"
                onClick={onClose}
                aria-label="বন্ধ করুন"
                className="w-8 h-8 rounded-lg flex items-center justify-center text-[#C4DDD0] hover:text-white hover:bg-white/10 cursor-pointer"
              >
                <X className="w-4.5 h-4.5" />
              </button>
            </div>

            <div className="p-4 overflow-y-auto space-y-4">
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
                      আপনার নাম
                    </label>
                    <span className="text-[10px] font-bold text-[#8DB5A0] tabular-nums">
                      {name.length}/{MAX_USERNAME_LENGTH}
                    </span>
                  </div>
                  <input
                    id="dak-player-name"
                    type="text"
                    value={name}
                    onChange={(e) => setName(e.target.value.slice(0, MAX_USERNAME_LENGTH))}
                    maxLength={MAX_USERNAME_LENGTH}
                    placeholder="আপনার নাম লিখুন"
                    className="w-full h-9 px-3 rounded-lg bg-[#04170E] border border-[#D4AF37]/40 text-sm font-bold text-white focus:outline-none focus:border-[#F6D365]"
                    style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                  />
                </div>
              </div>

              <div className="flex items-center justify-between px-3 py-2 rounded-xl bg-[#051C12] border border-white/10 text-xs tabular-nums">
                <span className="text-[#9CC2AE]">মোট অর্জিত স্কোর</span>
                <span className="font-black text-[#F6D365] text-sm">
                  {savedPoints} · ({roundsPlayed} রাউন্ড)
                </span>
              </div>

              <div>
                <span className="block text-xs font-semibold text-[#9CC2AE] mb-2">
                  অ্যাভাটার বেছে নিন
                </span>
                <div className="grid grid-cols-6 gap-2">
                  {AVATAR_IDS.map((id) => {
                    const active = avatarId === id;
                    return (
                      <button
                        key={id}
                        type="button"
                        onClick={() => setAvatarId(id)}
                        aria-label={`অ্যাভাটার ${id + 1}`}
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
            </div>

            <div className="px-4 py-3 border-t border-[#D4AF37]/20 bg-[#051B11] flex justify-end gap-2">
              <button
                type="button"
                onClick={onClose}
                className="h-9 px-4 rounded-lg text-xs font-semibold text-[#B9D5C6] hover:bg-white/8 cursor-pointer"
              >
                বাতিল
              </button>
              <button
                type="submit"
                className="dak-gold-button h-9 px-5 rounded-lg text-xs font-extrabold text-[#251403] cursor-pointer"
              >
                সংরক্ষণ করুন
              </button>
            </div>
          </motion.form>
        </div>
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

const TARGET_OPTIONS: { value: MatchTargetScore; label: string }[] = [
  { value: 50, label: '50' },
  { value: 100, label: '100' },
  { value: 150, label: '150' },
  { value: 0, label: 'অসীম' },
];

export const SettingsModal: React.FC<SettingsModalProps> = ({
  open,
  isMuted,
  settings,
  onToggleMute,
  onUpdateSettings,
  onResetProgress,
  onClose,
}) => {
  const [confirmReset, setConfirmReset] = useState(false);
  const [teamXDraft, setTeamXDraft] = useState(settings.offlineTeamNames.X);
  const [teamYDraft, setTeamYDraft] = useState(settings.offlineTeamNames.Y);

  useEffect(() => {
    if (open) {
      setTeamXDraft(settings.offlineTeamNames.X);
      setTeamYDraft(settings.offlineTeamNames.Y);
      setConfirmReset(false);
    }
  }, [open, settings.offlineTeamNames.X, settings.offlineTeamNames.Y]);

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
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-3 bg-black/75"
          role="dialog"
          aria-modal="true"
          aria-labelledby="dak-settings-title"
          onClick={handleClose}
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.94, y: 10 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.96, y: 6 }}
            transition={{ duration: 0.18 }}
            onClick={(e) => e.stopPropagation()}
            className="w-full max-w-sm max-h-[90dvh] flex flex-col rounded-2xl bg-[#072618] border border-[#60A5FA]/35 shadow-2xl overflow-hidden"
          >
            <div className="flex items-center justify-between px-4 py-3 border-b border-white/12 bg-[#051B11]">
              <h2 id="dak-settings-title" className="text-base font-extrabold text-[#F6D365]">
                সেটিংস (Settings)
              </h2>
              <button
                type="button"
                onClick={handleClose}
                aria-label="বন্ধ করুন"
                className="w-8 h-8 rounded-lg flex items-center justify-center text-[#C4DDD0] hover:text-white hover:bg-white/10 cursor-pointer"
              >
                <X className="w-4.5 h-4.5" />
              </button>
            </div>

            <div className="p-4 overflow-y-auto space-y-3.5 text-sm">
              <div className="flex items-center justify-between px-3 py-2.5 rounded-xl bg-[#0A3120] border border-white/10">
                <div className="flex items-center gap-2.5">
                  {isMuted ? (
                    <VolumeX className="w-4.5 h-4.5 text-[#9CC2AE]" />
                  ) : (
                    <Volume2 className="w-4.5 h-4.5 text-[#F6D365]" />
                  )}
                  <span className="font-semibold text-[#F0F7F3]">শব্দ (Sound Effects)</span>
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
                  {!isMuted ? 'চালু' : 'বন্ধ'}
                </button>
              </div>

              <div className="flex items-center justify-between px-3 py-2.5 rounded-xl bg-[#0A3120] border border-white/10">
                <div className="flex items-center gap-2.5">
                  <Vibrate
                    className={`w-4.5 h-4.5 ${
                      settings.vibrationEnabled ? 'text-[#F6D365]' : 'text-[#9CC2AE]'
                    }`}
                  />
                  <span className="font-semibold text-[#F0F7F3]">ভাইব্রেশন (Vibration)</span>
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
                  {settings.vibrationEnabled ? 'চালু' : 'বন্ধ'}
                </button>
              </div>

              <div className="px-3 py-2.5 rounded-xl bg-[#0A3120] border border-white/10">
                <span className="block text-xs font-semibold text-[#A8CCB9] mb-2">
                  ম্যাচ টার্গেট স্কোর (Target Score)
                </span>
                <div className="grid grid-cols-4 gap-1.5">
                  {TARGET_OPTIONS.map((opt) => {
                    const active = settings.matchTargetScore === opt.value;
                    return (
                      <button
                        key={opt.value}
                        type="button"
                        onClick={() =>
                          onUpdateSettings({ ...settings, matchTargetScore: opt.value })
                        }
                        className={`h-9 rounded-lg text-xs font-extrabold tabular-nums transition-colors cursor-pointer ${
                          active
                            ? 'dak-gold-button text-[#251403]'
                            : 'bg-[#051B11] text-[#C6DFD2] border border-white/10 hover:bg-[#0D2E1F]'
                        }`}
                      >
                        {opt.label}
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* Editable Offline Team Names */}
              <div className="px-3 py-2.5 rounded-xl bg-[#0A3120] border border-white/10 space-y-2">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-semibold text-[#A8CCB9] inline-flex items-center gap-1.5">
                    <Pencil className="w-3.5 h-3.5 text-[#F6D365]" />
                    <span>অফলাইন টিমের নাম (সর্বোচ্চ {MAX_TEAM_NAME_LENGTH} অক্ষর)</span>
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
                    ডিফল্ট
                  </button>
                </div>
                <div className="grid grid-cols-2 gap-2">
                  <div>
                    <label
                      htmlFor="dak-offline-team-x"
                      className="block text-[10px] font-bold text-[#F6D365] mb-0.5"
                    >
                      আপনার টিম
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
                      placeholder={DEFAULT_OFFLINE_TEAM_NAMES.X}
                      className="w-full h-8 px-2.5 rounded-lg bg-[#051B11] border border-[#E7BD4B]/35 text-xs font-bold text-white focus:outline-none focus:border-[#F6D365]"
                      style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                    />
                  </div>
                  <div>
                    <label
                      htmlFor="dak-offline-team-y"
                      className="block text-[10px] font-bold text-[#CBD5E1] mb-0.5"
                    >
                      বিপক্ষ টিম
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
                      placeholder={DEFAULT_OFFLINE_TEAM_NAMES.Y}
                      className="w-full h-8 px-2.5 rounded-lg bg-[#051B11] border border-white/20 text-xs font-bold text-white focus:outline-none focus:border-[#93C5FD]"
                      style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                    />
                  </div>
                </div>
              </div>

              <div className="pt-1">
                {!confirmReset ? (
                  <button
                    type="button"
                    onClick={() => setConfirmReset(true)}
                    className="w-full h-10 px-4 rounded-xl bg-[#3B1317] hover:bg-[#521A20] border border-[#EF4444]/40 text-xs font-bold text-[#FCA5A5] inline-flex items-center justify-center gap-2 transition-colors cursor-pointer"
                  >
                    <RotateCcw className="w-4 h-4" />
                    <span>সমস্ত স্কোর ও অগ্রগতি রিসেট করুন</span>
                  </button>
                ) : (
                  <div className="p-2.5 rounded-xl bg-[#3B1317] border border-[#EF4444]/60 flex items-center justify-between gap-2">
                    <span className="text-xs font-bold text-[#FECACA]">সব স্কোর মুছে ফেলবেন?</span>
                    <div className="flex items-center gap-1.5">
                      <button
                        type="button"
                        onClick={() => setConfirmReset(false)}
                        className="h-8 px-2.5 rounded-lg bg-black/35 text-xs font-semibold text-white cursor-pointer"
                      >
                        না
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
                        হ্যাঁ, রিসেট
                      </button>
                    </div>
                  </div>
                )}
              </div>
            </div>

            <div className="px-4 py-2.5 border-t border-white/12 bg-[#051B11] flex justify-end">
              <button
                type="button"
                onClick={handleClose}
                className="dak-gold-button h-9 px-6 rounded-lg text-xs font-extrabold text-[#251403] cursor-pointer"
              >
                সম্পন্ন
              </button>
            </div>
          </motion.div>
        </div>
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

export const PrivateLobbyModal: React.FC<PrivateLobbyModalProps> = ({
  open,
  profile,
  onClose,
  onStartPrivateMatch,
}) => {
  const [role, setRole] = useState<LobbyRole>('host');
  const [channel, setChannel] = useState<NetworkChannel>('firebase');
  const [room, setRoom] = useState<PrivateRoomState | null>(() => networkManager.getRoomState());
  const [joinCode, setJoinCode] = useState('');
  const [joinStatusBn, setJoinStatusBn] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);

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

  const counts = room
    ? networkManager.getHumanCounts(room)
    : { joinedHumans: 1, requiredHumans: matchFormat === '4_HUMANS' ? 4 : 2, isReady: false };

  const waitingStatusBn = counts.isReady
    ? `সবাই প্রস্তুত: ${counts.joinedHumans}/${counts.requiredHumans} জন`
    : `অপেক্ষা করা হচ্ছে: ${counts.joinedHumans}/${counts.requiredHumans} জন`;

  const handleSelectChannel = (nextChannel: NetworkChannel) => {
    setChannel(nextChannel);
    setJoinStatusBn(null);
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
    window.setTimeout(() => setCopied(false), 1600);
  };

  const handleJoinAttempt = () => {
    const cleaned = joinCode.replace(/\D/g, '').slice(0, 4);
    if (cleaned.length < 4) {
      setJoinStatusBn('সঠিক ৪-সংখ্যার রুম কোড লিখুন (যেমন: 4829)।');
      return;
    }

    const res = networkManager.joinRoom({
      roomCode: cleaned,
      channel,
      username: profile.name,
      avatarId: profile.avatarId,
    });

    if (res.foundLocalSnapshot) {
      setJoinStatusBn(`রুম ${cleaned}-এ যুক্ত হওয়া হচ্ছে (${profile.name})...`);
    } else {
      setJoinStatusBn(
        channel === 'firebase'
          ? `অনলাইন রুম ${cleaned} খোঁজা হচ্ছে... হোস্ট প্রস্তুত হলে "${profile.name}" যুক্ত হবে।`
          : channel === 'bluetooth'
            ? `ব্লুটুথ Nearby (${NEARBY_STRATEGY}) রুম ${cleaned} খোঁজা হচ্ছে...`
            : `Wi-Fi হটস্পট (${HOTSPOT_WS_ENDPOINT}) রুম ${cleaned} খোঁজা হচ্ছে...`
      );
    }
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
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-2.5 sm:p-4 bg-black/78"
          role="dialog"
          aria-modal="true"
          aria-labelledby="dak-private-title"
          onClick={onClose}
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.94, y: 10 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.96, y: 6 }}
            transition={{ duration: 0.18 }}
            onClick={(e) => e.stopPropagation()}
            className="w-full max-w-xl max-h-[92dvh] flex flex-col rounded-2xl bg-[#072417] border border-[#22C55E]/50 shadow-2xl overflow-hidden"
          >
            {/* Header */}
            <div className="flex items-center justify-between px-4 py-2.5 sm:py-3 bg-gradient-to-r from-[#15803D] to-[#14532D] border-b border-white/15 shrink-0">
              <div className="flex items-center gap-2 min-w-0">
                <Shield className="w-4.5 h-4.5 text-[#FDE68A] shrink-0" />
                <h2
                  id="dak-private-title"
                  className="text-sm sm:text-base font-extrabold text-white truncate"
                >
                  PRIVATE লবি · বন্ধুদের সাথে খেলুন
                </h2>
              </div>
              <button
                type="button"
                onClick={onClose}
                aria-label="বন্ধ করুন"
                className="w-8 h-8 rounded-lg flex items-center justify-center text-white/85 hover:text-white hover:bg-black/25 cursor-pointer shrink-0"
              >
                <X className="w-4.5 h-4.5" />
              </button>
            </div>

            {/* Scrollable Body */}
            <div className="p-3.5 sm:p-4 overflow-y-auto space-y-3">
              {/* Row 1: Connection Channels (Firebase Online Room Code / Bluetooth Nearby / Hotspot) */}
              <div className="grid grid-cols-3 gap-1.5 p-1 rounded-xl bg-[#04180F] border border-white/10">
                <button
                  type="button"
                  onClick={() => handleSelectChannel('firebase')}
                  className={`py-1.5 px-2 rounded-lg text-[11px] font-bold flex items-center justify-center gap-1.5 transition-colors cursor-pointer whitespace-nowrap ${
                    channel === 'firebase'
                      ? 'bg-[#15803D] text-white shadow'
                      : 'text-[#A3C7B4] hover:text-white'
                  }`}
                >
                  <Globe className="w-3.5 h-3.5 shrink-0" />
                  <span>অনলাইন রুম কোড</span>
                </button>

                <button
                  type="button"
                  onClick={() => handleSelectChannel('bluetooth')}
                  className={`py-1.5 px-2 rounded-lg text-[11px] font-bold flex items-center justify-center gap-1.5 transition-colors cursor-pointer whitespace-nowrap ${
                    channel === 'bluetooth'
                      ? 'bg-[#1D4ED8] text-white shadow'
                      : 'text-[#A3C7B4] hover:text-white'
                  }`}
                >
                  <Bluetooth className="w-3.5 h-3.5 shrink-0" />
                  <span>ব্লুটুথ (Nearby)</span>
                </button>

                <button
                  type="button"
                  onClick={() => handleSelectChannel('hotspot')}
                  className={`py-1.5 px-2 rounded-lg text-[11px] font-bold flex items-center justify-center gap-1.5 transition-colors cursor-pointer whitespace-nowrap ${
                    channel === 'hotspot'
                      ? 'bg-[#0F766E] text-white shadow'
                      : 'text-[#A3C7B4] hover:text-white'
                  }`}
                >
                  <Wifi className="w-3.5 h-3.5 shrink-0" />
                  <span>হটস্পট (Wi-Fi)</span>
                </button>
              </div>

              {/* Row 2: Host Room vs Join Room Switch + Active Room Code Chip */}
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="inline-flex p-0.5 rounded-lg bg-[#04180F] border border-white/10">
                  <button
                    type="button"
                    onClick={() => {
                      setRole('host');
                      setJoinStatusBn(null);
                    }}
                    className={`px-3 py-1 rounded-md text-xs font-bold transition-colors cursor-pointer ${
                      role === 'host'
                        ? 'bg-[#14532D] text-[#FDE68A]'
                        : 'text-[#9CC2AE] hover:text-white'
                    }`}
                  >
                    রুম তৈরি (Host)
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      setRole('join');
                      setJoinStatusBn(null);
                    }}
                    className={`px-3 py-1 rounded-md text-xs font-bold transition-colors cursor-pointer ${
                      role === 'join'
                        ? 'bg-[#14532D] text-[#FDE68A]'
                        : 'text-[#9CC2AE] hover:text-white'
                    }`}
                  >
                    রুমে যোগ দিন (Join)
                  </button>
                </div>

                {showSeatRoster && roomCode && (
                  <div className="flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-[#051B11] border border-[#E7BD4B]/35">
                    <span className="text-[10px] text-[#9CC2AE]">রুম কোড:</span>
                    <span className="text-xs sm:text-sm font-black tracking-widest text-[#F6D365] tabular-nums">
                      {roomCode}
                    </span>
                    <button
                      type="button"
                      onClick={handleCopyCode}
                      aria-label="রুম কোড কপি করুন"
                      className="p-1 rounded bg-[#14532D] text-white hover:bg-[#166534] cursor-pointer"
                    >
                      {copied ? <Check className="w-3 h-3" /> : <Copy className="w-3 h-3" />}
                    </button>
                    {isLocalHost && (
                      <button
                        type="button"
                        onClick={handleRegenerateCode}
                        aria-label="নতুন কোড তৈরি করুন"
                        className="p-1 rounded bg-white/8 text-[#C5DFD0] hover:bg-white/15 cursor-pointer"
                      >
                        <RotateCcw className="w-3 h-3" />
                      </button>
                    )}
                  </div>
                )}
              </div>

              {showSeatRoster ? (
                <>
                  {/* STRICT 2-FORMAT SELECTOR */}
                  <div>
                    <span className="block text-[11px] font-bold text-[#A5C9B6] mb-1.5">
                      ম্যাচ ফরম্যাট নির্বাচন করুন (Strict Mode)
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
                            ৪ জন বন্ধু (৪টি মোবাইল)
                          </span>
                          <Users className="w-4 h-4 text-[#4ADE80] shrink-0" />
                        </div>
                        <span className="mt-0.5 block text-[11px] text-[#A8CCB9]">
                          ২ বনাম ২ মানুষ · কোনো বট থাকবে না (৪/৪ জন আবশ্যক)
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
                            ২ জন বন্ধু + ২ বট
                          </span>
                          <span className="text-[11px] font-extrabold text-[#F6D365] whitespace-nowrap">
                            🤖 বট পার্টনার
                          </span>
                        </div>
                        <span className="mt-0.5 block text-[11px] text-[#A8CCB9]">
                          প্রতি টিমে ১ মানুষ ও ১ লক করা বট (২/২ জন আবশ্যক)
                        </span>
                      </button>
                    </div>
                  </div>

                  {/* LIVE 2-TEAM SEAT ROSTER WITH EDITABLE & SYNCED CUSTOM TEAM NAMES */}
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                    {/* TEAM X COLUMN (Seats 1 & 3) */}
                    <div className="rounded-xl bg-[#051B11] border border-[#E7BD4B]/38 p-2.5 space-y-2">
                      {/* Editable Team X Header with Pencil Icon */}
                      <div className="flex items-center gap-1.5 border-b border-white/10 pb-1.5">
                        <input
                          ref={teamXRef}
                          type="text"
                          value={teamXInput}
                          onChange={(e) => handleTeamNameChange('X', e.target.value)}
                          onBlur={() => handleTeamNameBlur('X')}
                          maxLength={MAX_TEAM_NAME_LENGTH}
                          placeholder={DEFAULT_PRIVATE_TEAM_NAMES.X}
                          aria-label="টিম X-এর নাম সম্পাদনা করুন"
                          className="min-w-0 flex-1 bg-[#0A2C1C] hover:bg-[#0E3925] focus:bg-[#04140C] px-2 py-1 rounded-md border border-[#E7BD4B]/35 focus:border-[#F6D365] text-xs font-extrabold text-[#F6D365] placeholder:text-[#F6D365]/45 focus:outline-none transition-colors"
                          style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                        />
                        <button
                          type="button"
                          onClick={() => teamXRef.current?.focus()}
                          aria-label="টিম X-এর নাম পরিবর্তন করুন"
                          title="টিমের নাম সম্পাদনা করুন"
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
                              {seats?.south.username || profile.name}
                            </span>
                            <span className="block text-[10px] text-[#86EFAC]">
                              আসন ১ · হোস্ট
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
                              {seats.north.username || 'পার্টনার (বট)'}
                            </span>
                            <span className="block text-[10px] text-[#7DD3FC]">
                              আসন ৩ · লক করা
                            </span>
                          </div>
                          <span className="px-1.5 py-0.5 rounded bg-[#082F49] border border-[#38BDF8]/50 text-[10px] font-extrabold text-[#BAE6FD] whitespace-nowrap inline-flex items-center gap-1">
                            <span>🤖 বট</span>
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
                                {seats.north.username}
                              </span>
                              <span className="block text-[10px] text-[#86EFAC]">
                                আসন ৩ · যুক্ত
                              </span>
                            </div>
                          </div>
                          <Check className="w-3.5 h-3.5 text-[#4ADE80] shrink-0" />
                        </div>
                      ) : (
                        <div className="flex items-center justify-between gap-1.5 px-2 py-1.5 rounded-lg bg-[#072115] border border-dashed border-white/20">
                          <div className="min-w-0">
                            <span className="block text-xs font-semibold text-[#9EC2B0] truncate">
                              বন্ধু (আসন ৩)
                            </span>
                            <span className="block text-[10px] text-[#789F8B]">
                              খালি · অপেক্ষমাণ
                            </span>
                          </div>
                          <UserPlus className="w-3.5 h-3.5 text-[#789F8B] shrink-0" />
                        </div>
                      )}
                    </div>

                    {/* TEAM Y COLUMN (Seats 2 & 4) */}
                    <div className="rounded-xl bg-[#051B11] border border-white/18 p-2.5 space-y-2">
                      {/* Editable Team Y Header with Pencil Icon */}
                      <div className="flex items-center gap-1.5 border-b border-white/10 pb-1.5">
                        <input
                          ref={teamYRef}
                          type="text"
                          value={teamYInput}
                          onChange={(e) => handleTeamNameChange('Y', e.target.value)}
                          onBlur={() => handleTeamNameBlur('Y')}
                          maxLength={MAX_TEAM_NAME_LENGTH}
                          placeholder={DEFAULT_PRIVATE_TEAM_NAMES.Y}
                          aria-label="টিম Y-এর নাম সম্পাদনা করুন"
                          className="min-w-0 flex-1 bg-[#0A2C1C] hover:bg-[#0E3925] focus:bg-[#04140C] px-2 py-1 rounded-md border border-white/22 focus:border-[#93C5FD] text-xs font-extrabold text-[#F1F5F9] placeholder:text-white/40 focus:outline-none transition-colors"
                          style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                        />
                        <button
                          type="button"
                          onClick={() => teamYRef.current?.focus()}
                          aria-label="টিম Y-এর নাম পরিবর্তন করুন"
                          title="টিমের নাম সম্পাদনা করুন"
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
                                {seats.west.username}
                              </span>
                              <span className="block text-[10px] text-[#86EFAC]">
                                আসন ২ · যুক্ত
                              </span>
                            </div>
                          </div>
                          <Check className="w-3.5 h-3.5 text-[#4ADE80] shrink-0" />
                        </div>
                      ) : (
                        <div className="flex items-center justify-between gap-1.5 px-2 py-1.5 rounded-lg bg-[#072115] border border-dashed border-white/20">
                          <div className="min-w-0">
                            <span className="block text-xs font-semibold text-[#9EC2B0] truncate">
                              বন্ধু (আসন ২)
                            </span>
                            <span className="block text-[10px] text-[#789F8B]">
                              খালি · অপেক্ষমাণ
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
                              {seats.east.username || 'বট ২'}
                            </span>
                            <span className="block text-[10px] text-[#7DD3FC]">
                              আসন ৪ · লক করা
                            </span>
                          </div>
                          <span className="px-1.5 py-0.5 rounded bg-[#082F49] border border-[#38BDF8]/50 text-[10px] font-extrabold text-[#BAE6FD] whitespace-nowrap inline-flex items-center gap-1">
                            <span>🤖 বট</span>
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
                                {seats.east.username}
                              </span>
                              <span className="block text-[10px] text-[#86EFAC]">
                                আসন ৪ · যুক্ত
                              </span>
                            </div>
                          </div>
                          <Check className="w-3.5 h-3.5 text-[#4ADE80] shrink-0" />
                        </div>
                      ) : (
                        <div className="flex items-center justify-between gap-1.5 px-2 py-1.5 rounded-lg bg-[#072115] border border-dashed border-white/20">
                          <div className="min-w-0">
                            <span className="block text-xs font-semibold text-[#9EC2B0] truncate">
                              বন্ধু (আসন ৪)
                            </span>
                            <span className="block text-[10px] text-[#789F8B]">
                              খালি · অপেক্ষমাণ
                            </span>
                          </div>
                          <UserPlus className="w-3.5 h-3.5 text-[#789F8B] shrink-0" />
                        </div>
                      )}
                    </div>
                  </div>
                </>
              ) : (
                /* JOIN ROOM VIEW (4-Digit Room Code) */
                <div className="rounded-xl bg-[#051B11] border border-white/12 p-3.5 space-y-3">
                  <p className="text-xs text-[#C7DDD0] leading-relaxed">
                    {channel === 'firebase'
                      ? `বন্ধুর তৈরি করা ৪-সংখ্যার রুম কোড লিখে "${profile.name}" নামে প্রাইভেট টেবিলে যোগ দিন।`
                      : channel === 'bluetooth'
                        ? `ব্লুটুথ Nearby (${NEARBY_STRATEGY}) হোস্টের ৪-সংখ্যার রুম কোড দিয়ে "${profile.name}" নামে যুক্ত হোন।`
                        : `হোস্টের Wi-Fi হটস্পট (${HOTSPOT_WS_ENDPOINT})-এ যুক্ত হয়ে ৪-সংখ্যার রুম কোড দিয়ে "${profile.name}" নামে টেবিলে যোগ দিন।`}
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
                        setJoinStatusBn(null);
                      }}
                      placeholder="৪-সংখ্যার কোড (যেমন: 4829)"
                      className="flex-1 h-10 px-3 rounded-lg bg-[#04140D] border border-white/20 text-sm font-black tracking-[0.25em] text-white tabular-nums focus:outline-none focus:border-[#4ADE80]"
                      style={{ userSelect: 'text', WebkitUserSelect: 'text' }}
                    />
                    <button
                      type="button"
                      onClick={handleJoinAttempt}
                      className="h-10 px-4 rounded-lg bg-[#16A34A] hover:bg-[#15803D] text-xs font-extrabold text-white cursor-pointer whitespace-nowrap"
                    >
                      খুঁজুন ও যোগ দিন
                    </button>
                  </div>

                  {joinStatusBn && (
                    <div className="px-3 py-2 rounded-lg bg-[#0B2D1E] border border-[#4ADE80]/35 text-xs font-semibold text-[#DCFCE7]">
                      {joinStatusBn}
                    </div>
                  )}
                </div>
              )}
            </div>

            {/* Footer: Strict Waiting Status & Disabled Start Game Button until required humans join */}
            <div className="px-4 py-3 bg-[#051B11] border-t border-white/12 flex flex-wrap sm:flex-nowrap items-center justify-between gap-2 shrink-0">
              <div className="flex items-center gap-1.5 text-xs font-bold text-[#F6D365] tabular-nums">
                <Clock className="w-4 h-4 shrink-0" />
                <span>{waitingStatusBn}</span>
              </div>

              <button
                type="button"
                disabled={!counts.isReady || !isLocalHost}
                onClick={handleStartMatch}
                className={`h-10 px-5 rounded-xl text-xs sm:text-sm font-extrabold inline-flex items-center gap-1.5 whitespace-nowrap transition-all ${
                  counts.isReady && isLocalHost
                    ? 'dak-gold-button text-[#251403] cursor-pointer hover:brightness-105'
                    : 'bg-[#0F2B1E] text-[#6A907D] border border-white/10 cursor-not-allowed'
                }`}
              >
                <Play className="w-4 h-4 fill-current" />
                <span>খেলা শুরু করুন</span>
              </button>
            </div>
          </motion.div>
        </div>
      )}
    </AnimatePresence>
  );
};
