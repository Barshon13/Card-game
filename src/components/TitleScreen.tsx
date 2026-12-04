import React from 'react';
import { motion } from 'motion/react';
import { Info, Settings } from 'lucide-react';
import { useLanguage } from '../engine/i18n';
import { PlayerProfile } from '../engine/profileStorage';
import { PlayerAvatarArt } from './LobbyModals';

interface TitleScreenProps {
  profile: PlayerProfile;
  savedScore: number;
  onOpenProfile: () => void;
  onOpenRules: () => void;
  onOpenSettings: () => void;
  onSelectPrivate: () => void;
  onSelectOffline: () => void;
}

/**
 * Subtle blurred casino poker chips resting along the left and right foreground table edges.
 */
const EdgeBlurredChips: React.FC = () => (
  <>
    {/* Bottom-Left Blurred Chip Stack */}
    <svg
      viewBox="0 0 120 90"
      className="pointer-events-none select-none absolute -left-5 bottom-2 sm:left-2 sm:bottom-4 w-24 sm:w-32 h-auto opacity-55 blur-[2px]"
      aria-hidden="true"
    >
      <g transform="translate(38, 56)">
        <ellipse cx="0" cy="14" rx="28" ry="12" fill="#000" fillOpacity="0.45" />
        <ellipse cx="0" cy="8" rx="26" ry="11" fill="#991B1B" stroke="#FCA5A5" strokeWidth="2" strokeDasharray="7 6" />
        <ellipse cx="0" cy="2" rx="26" ry="11" fill="#DC2626" stroke="#FFFFFF" strokeWidth="2.2" strokeDasharray="7 6" />
        <ellipse cx="0" cy="2" rx="15" ry="6" fill="none" stroke="#FDE68A" strokeWidth="1.2" />
      </g>
      <g transform="translate(74, 68)">
        <ellipse cx="0" cy="11" rx="22" ry="9" fill="#000" fillOpacity="0.4" />
        <ellipse cx="0" cy="4" rx="21" ry="9" fill="#B45309" stroke="#FEF08A" strokeWidth="2" strokeDasharray="6 5" />
        <ellipse cx="0" cy="0" rx="21" ry="9" fill="#F59E0B" stroke="#FFFFFF" strokeWidth="1.8" strokeDasharray="6 5" />
      </g>
    </svg>

    {/* Bottom-Right Blurred Chip Stack */}
    <svg
      viewBox="0 0 120 90"
      className="pointer-events-none select-none absolute -right-5 bottom-2 sm:right-2 sm:bottom-4 w-24 sm:w-32 h-auto opacity-55 blur-[2px]"
      aria-hidden="true"
    >
      <g transform="translate(80, 56)">
        <ellipse cx="0" cy="14" rx="28" ry="12" fill="#000" fillOpacity="0.45" />
        <ellipse cx="0" cy="8" rx="26" ry="11" fill="#1E3A8A" stroke="#93C5FD" strokeWidth="2" strokeDasharray="7 6" />
        <ellipse cx="0" cy="2" rx="26" ry="11" fill="#2563EB" stroke="#FFFFFF" strokeWidth="2.2" strokeDasharray="7 6" />
        <ellipse cx="0" cy="2" rx="15" ry="6" fill="none" stroke="#E0F2FE" strokeWidth="1.2" />
      </g>
      <g transform="translate(42, 68)">
        <ellipse cx="0" cy="11" rx="22" ry="9" fill="#000" fillOpacity="0.4" />
        <ellipse cx="0" cy="4" rx="21" ry="9" fill="#065F46" stroke="#6EE7B7" strokeWidth="2" strokeDasharray="6 5" />
        <ellipse cx="0" cy="0" rx="21" ry="9" fill="#10B981" stroke="#FFFFFF" strokeWidth="1.8" strokeDasharray="6 5" />
      </g>
    </svg>
  </>
);

/**
 * Center Logo: Bold golden-orange gradient "ডাক (DAK)" with stylized Spade ♠
 * topped on the upper-right with a sleek silver-white fanned 3-card graphic (Q, K, A of Spades).
 */
const DakCenterLogo: React.FC = () => (
  <svg
    viewBox="0 0 340 112"
    className="w-[230px] sm:w-[295px] md:w-[340px] h-auto drop-shadow-[0_10px_20px_rgba(0,0,0,0.65)]"
    role="img"
    aria-label="DAK"
  >
    <defs>
      <linearGradient id="dakLogoGoldOrange" x1="0" y1="0" x2="0" y2="1">
        <stop offset="0%" stopColor="#FFF7CC" />
        <stop offset="32%" stopColor="#FACC15" />
        <stop offset="72%" stopColor="#F97316" />
        <stop offset="100%" stopColor="#B45309" />
      </linearGradient>
      <linearGradient id="dakSilverCard" x1="0" y1="0" x2="1" y2="1">
        <stop offset="0%" stopColor="#FFFFFF" />
        <stop offset="65%" stopColor="#E2E8F0" />
        <stop offset="100%" stopColor="#CBD5E1" />
      </linearGradient>
      <linearGradient id="dakSubGold" x1="0" y1="0" x2="1" y2="0">
        <stop offset="0%" stopColor="#FDE68A" />
        <stop offset="50%" stopColor="#F59E0B" />
        <stop offset="100%" stopColor="#FDE68A" />
      </linearGradient>
    </defs>

    {/* Upper-Right Silver-White Fanned 3-Card Graphic (Q, K, A of Spades) */}
    <g transform="translate(268, 34)">
      <g transform="translate(-14, 4) rotate(-20)">
        <rect x="-15" y="-22" width="30" height="44" rx="4" fill="url(#dakSilverCard)" stroke="#94A3B8" strokeWidth="1.2" />
        <text x="-9" y="-9" fontSize="11" fontWeight="900" fill="#0F172A" fontFamily="ui-sans-serif, system-ui, sans-serif">
          Q
        </text>
        <text x="0" y="10" textAnchor="middle" fontSize="15" fill="#0F172A">
          ♠
        </text>
      </g>
      <g transform="translate(2, -2) rotate(-2)">
        <rect x="-15" y="-22" width="30" height="44" rx="4" fill="url(#dakSilverCard)" stroke="#94A3B8" strokeWidth="1.2" />
        <text x="-9" y="-9" fontSize="11" fontWeight="900" fill="#0F172A" fontFamily="ui-sans-serif, system-ui, sans-serif">
          K
        </text>
        <text x="0" y="10" textAnchor="middle" fontSize="15" fill="#0F172A">
          ♠
        </text>
      </g>
      <g transform="translate(18, 4) rotate(18)">
        <rect x="-15" y="-22" width="30" height="44" rx="4" fill="url(#dakSilverCard)" stroke="#F8FAFC" strokeWidth="1.4" />
        <text x="-9" y="-9" fontSize="11" fontWeight="900" fill="#0F172A" fontFamily="ui-sans-serif, system-ui, sans-serif">
          A
        </text>
        <text x="0" y="11" textAnchor="middle" fontSize="17" fill="#0F172A">
          ♠
        </text>
      </g>
    </g>

    {/* Stylized Golden Spade Emblem integrated on Left of Title */}
    <g transform="translate(76, 58)">
      <path
        d="M0 -24 C-9 -12 -21 -2 -21 9 C-21 16 -14.5 21 -8.5 21 C-5 21 -2.5 19 -1.2 16.5 L-6 25 L6 25 L1.2 16.5 C2.5 19 5 21 8.5 21 C14.5 21 21 16 21 9 C21 -2 9 -12 0 -24 Z"
        fill="url(#dakLogoGoldOrange)"
        stroke="#451A03"
        strokeWidth="2.4"
      />
      <path
        d="M0 -17 C-6 -8 -14 -1 -14 7 C-14 11 -10 14 -6.5 14"
        fill="none"
        stroke="#FFFBEB"
        strokeOpacity="0.6"
        strokeWidth="1.5"
        strokeLinecap="round"
      />
    </g>

    {/* Clean Bold Golden-Orange English Wordmark "DAK" */}
    <text
      x="178"
      y="79"
      textAnchor="middle"
      fontSize="64"
      fontWeight="900"
      letterSpacing="5"
      fontFamily="ui-sans-serif, system-ui, sans-serif"
      fill="url(#dakLogoGoldOrange)"
      stroke="#451A03"
      strokeWidth="3.8"
      paintOrder="stroke"
    >
      DAK
    </text>

    <line x1="72" y1="96" x2="268" y2="96" stroke="url(#dakSubGold)" strokeOpacity="0.6" strokeWidth="1.8" strokeLinecap="round" />
  </svg>
);

/**
 * PRIVATE Card Artwork: Royal VIP emerald-gold fanned 4 Aces & Crowned Shield Crest (zero ellipses).
 */
const PrivateCardArtwork: React.FC = () => {
  const fourAces = [
    { suit: '♥', color: '#DC2626', x: 64, y: 76, rot: -26 },
    { suit: '♠', color: '#0F172A', x: 100, y: 66, rot: -9 },
    { suit: '♦', color: '#DC2626', x: 140, y: 66, rot: 9 },
    { suit: '♣', color: '#0F172A', x: 176, y: 76, rot: 26 },
  ];

  return (
    <svg viewBox="0 0 240 138" className="w-full h-full block" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
      <defs>
        <radialGradient id="privRoyalBg" cx="50%" cy="44%" r="74%">
          <stop offset="0%" stopColor="#16A34A" />
          <stop offset="52%" stopColor="#0E5A32" />
          <stop offset="100%" stopColor="#052414" />
        </radialGradient>
        <linearGradient id="privGoldCrest" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stopColor="#FEF08A" />
          <stop offset="48%" stopColor="#F59E0B" />
          <stop offset="100%" stopColor="#B45309" />
        </linearGradient>
        <linearGradient id="privCardFace" x1="0" y1="0" x2="0.8" y2="1">
          <stop offset="0%" stopColor="#FFFFFF" />
          <stop offset="100%" stopColor="#E2E8F0" />
        </linearGradient>
        <linearGradient id="privShieldInner" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stopColor="#0D4B2B" />
          <stop offset="100%" stopColor="#041F11" />
        </linearGradient>
      </defs>

      {/* Rich Emerald Velvet Backdrop */}
      <rect width="240" height="138" fill="url(#privRoyalBg)" />

      {/* Subtle Golden Geometric Diamond Framing */}
      <polygon
        points="120,10 226,69 120,128 14,69"
        fill="#4ADE80"
        fillOpacity="0.08"
        stroke="#FDE047"
        strokeOpacity="0.28"
        strokeWidth="1.2"
      />
      <polygon
        points="120,20 212,69 120,118 28,69"
        fill="none"
        stroke="#86EFAC"
        strokeOpacity="0.16"
        strokeWidth="1"
        strokeDasharray="4 4"
      />

      {/* Glowing Multiplayer Signal Waves on Left & Right */}
      <g fill="none" stroke="#86EFAC" strokeLinecap="round" strokeOpacity="0.45">
        <path d="M26 52 Q18 69 26 86" strokeWidth="2" />
        <path d="M35 58 Q29 69 35 80" strokeWidth="1.8" strokeOpacity="0.7" />
        <path d="M214 52 Q222 69 214 86" strokeWidth="2" />
        <path d="M205 58 Q211 69 205 80" strokeWidth="1.8" strokeOpacity="0.7" />
      </g>

      {/* Fanned Four Royal Aces (♥ ♠ ♦ ♣) */}
      {fourAces.map((c) => (
        <g key={c.suit} transform={`translate(${c.x}, ${c.y}) rotate(${c.rot})`}>
          <rect
            x="-20"
            y="-31"
            width="40"
            height="62"
            rx="5"
            fill="#000000"
            fillOpacity="0.32"
            transform="translate(2, 4)"
          />
          <rect
            x="-20"
            y="-31"
            width="40"
            height="62"
            rx="5"
            fill="url(#privCardFace)"
            stroke="#FDE68A"
            strokeWidth="1.2"
          />
          <text
            x="-13"
            y="-15"
            fontSize="13.5"
            fontWeight="900"
            fill={c.color}
            fontFamily="ui-sans-serif, system-ui, sans-serif"
          >
            A
          </text>
          <text x="-11.5" y="-4" fontSize="10.5" fill={c.color}>
            {c.suit}
          </text>
          <text x="1" y="18" textAnchor="middle" fontSize="22" fill={c.color}>
            {c.suit}
          </text>
        </g>
      ))}

      {/* Centerpiece: Glossy Golden Crowned VIP Shield Medallion */}
      <g transform="translate(120, 94)">
        {/* Drop shadow */}
        <path
          d="M0 -30 L30 -20 L26 8 L0 25 L-26 8 L-30 -20 Z"
          fill="#000000"
          fillOpacity="0.45"
          transform="translate(0, 3)"
        />
        {/* Outer Gold Rim */}
        <path
          d="M0 -30 L30 -20 L26 8 L0 25 L-26 8 L-30 -20 Z"
          fill="url(#privGoldCrest)"
          stroke="#FFFBEB"
          strokeWidth="1.3"
        />
        {/* Inner Emerald Shield */}
        <path
          d="M0 -25 L25 -16 L21.5 6 L0 20 L-21.5 6 L-25 -16 Z"
          fill="url(#privShieldInner)"
        />
        {/* Golden Crown Icon inside Shield */}
        <path
          d="M-11 -6 L-13 -15 L-5 -10 L0 -18 L5 -10 L13 -15 L11 -6 Z"
          fill="url(#privGoldCrest)"
          stroke="#FFFBEB"
          strokeWidth="0.85"
          strokeLinejoin="round"
        />
        <rect x="-11" y="-4.5" width="22" height="2.6" rx="1.3" fill="#FDE047" />
        {/* Crisp "2v2 VIP" Room Tag centered inside wide mid-section of shield */}
        <text
          x="0"
          y="7"
          textAnchor="middle"
          fontSize="7.2"
          fontWeight="900"
          letterSpacing="0.35"
          fill="#FEF9C3"
          fontFamily="ui-sans-serif, system-ui, sans-serif"
        >
          2v2 VIP
        </text>
      </g>

      {/* Crisp Four-Point Golden Sparkles */}
      <g fill="#FEF08A">
        <path d="M44 26 L46 31 L51 33 L46 35 L44 40 L42 35 L37 33 L42 31 Z" opacity="0.88" />
        <path d="M196 24 L197.5 28 L201.5 29.5 L197.5 31 L196 35 L194.5 31 L190.5 29.5 L194.5 28 Z" opacity="0.82" />
        <path d="M120 14 L121.2 17 L124.2 18.2 L121.2 19.4 L120 22.4 L118.8 19.4 L115.8 18.2 L118.8 17 Z" opacity="0.92" />
      </g>
    </svg>
  );
};

/**
 * OFFLINE Card Artwork: Teal-blue card table featuring crisp fanned hand of 10, J, Q, K, A of Spades.
 */
const OfflineCardArtwork: React.FC = () => {
  const royalFlush = [
    { rank: '10', x: 58, y: 84, rot: -26 },
    { rank: 'J', x: 89, y: 74, rot: -13 },
    { rank: 'Q', x: 120, y: 69, rot: 0 },
    { rank: 'K', x: 151, y: 74, rot: 13 },
    { rank: 'A', x: 182, y: 84, rot: 26 },
  ];

  return (
    <svg viewBox="0 0 240 138" className="w-full h-full block" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
      <defs>
        <radialGradient id="offlineTealBg" cx="50%" cy="48%" r="72%">
          <stop offset="0%" stopColor="#14B8A6" />
          <stop offset="52%" stopColor="#0F766E" />
          <stop offset="100%" stopColor="#082F36" />
        </radialGradient>
      </defs>

      <rect width="240" height="138" fill="url(#offlineTealBg)" />
      <ellipse cx="120" cy="76" rx="92" ry="48" fill="#5EEAD4" fillOpacity="0.14" stroke="#99F6E4" strokeOpacity="0.24" strokeWidth="1.2" />

      {royalFlush.map((c) => (
        <g key={c.rank} transform={`translate(${c.x}, ${c.y}) rotate(${c.rot})`}>
          <rect
            x="-22"
            y="-34"
            width="44"
            height="68"
            rx="5.5"
            fill="#000000"
            fillOpacity="0.28"
            transform="translate(2, 4)"
          />
          <rect
            x="-22"
            y="-34"
            width="44"
            height="68"
            rx="5.5"
            fill="#FFFFFF"
            stroke="#CBD5E1"
            strokeWidth="1.3"
          />
          <text
            x="-14"
            y="-17"
            fontSize={c.rank === '10' ? '13' : '14.5'}
            fontWeight="900"
            letterSpacing={c.rank === '10' ? '-1' : '0'}
            fill="#0F172A"
            fontFamily="ui-sans-serif, system-ui, sans-serif"
          >
            {c.rank}
          </text>
          <text x="-12" y="-5" fontSize="11.5" fill="#0F172A">
            ♠
          </text>
          <text x="2" y="19" textAnchor="middle" fontSize="25" fill="#0F172A">
            ♠
          </text>
        </g>
      ))}
    </svg>
  );
};

export const TitleScreen: React.FC<TitleScreenProps> = ({
  profile,
  savedScore,
  onOpenProfile,
  onOpenRules,
  onOpenSettings,
  onSelectPrivate,
  onSelectOffline,
}) => {
  const { localizeDefaultName } = useLanguage();

  return (
    <div
      className="relative h-[100dvh] w-full dak-lobby-bg flex flex-col justify-between overflow-hidden"
      style={{
        paddingTop: 'max(10px, env(safe-area-inset-top, 0px))',
        paddingBottom: 'max(10px, env(safe-area-inset-bottom, 0px))',
        paddingLeft: 'max(20px, env(safe-area-inset-left, 0px))',
        paddingRight: 'max(20px, env(safe-area-inset-right, 0px))',
      }}
    >
      {/* Softly Blurred Casino Bokeh Orbs along the dark upper backdrop */}
      <div className="pointer-events-none absolute inset-0 overflow-hidden" aria-hidden="true">
        <div className="absolute -top-6 left-[12%] w-28 h-28 rounded-full bg-[#F59E0B]/16 blur-2xl" />
        <div className="absolute top-6 left-[34%] w-20 h-20 rounded-full bg-[#34D399]/14 blur-2xl" />
        <div className="absolute -top-4 right-[28%] w-24 h-24 rounded-full bg-[#FDE047]/14 blur-2xl" />
        <div className="absolute top-8 right-[10%] w-28 h-28 rounded-full bg-[#38BDF8]/14 blur-2xl" />
        <div className="absolute -bottom-24 left-1/2 -translate-x-1/2 w-[130%] h-44 rounded-[100%] border-t border-[#34D399]/22 bg-[#0B5A34]/35" />
      </div>

      {/* Subtle Blurred Poker Chips resting on the left and right table edges */}
      <EdgeBlurredChips />

      {/* TOP BAR: Player Avatar (Top-Left) & Utility Buttons (Top-Right) */}
      <header className="relative z-20 w-full flex items-center justify-between gap-2 shrink-0">
        <button
          type="button"
          onClick={onOpenProfile}
          aria-label="Edit Profile"
          className="group flex items-center gap-2 pr-3 py-0.5 rounded-full bg-[#061810]/78 hover:bg-[#0A2619]/90 border border-white/20 shadow-lg transition-all cursor-pointer focus-visible:outline-2 focus-visible:outline-[#F6D365]"
        >
          <div className="w-9 h-9 sm:w-10 sm:h-10 rounded-full border-2 border-white overflow-hidden shadow-[0_4px_12px_rgba(0,0,0,0.55)] shrink-0 group-hover:scale-105 transition-transform">
            <PlayerAvatarArt avatarId={profile.avatarId} />
          </div>
          <div className="flex flex-col items-start justify-center leading-tight">
            <span className="text-xs sm:text-sm font-bold text-[#FFF4CC] max-w-[110px] truncate">
              {localizeDefaultName(profile.name)}
            </span>
          </div>
        </button>

        {/* Top-Right: Glossy Steel-Blue Utility Buttons (i & ⚙) */}
        <div className="flex items-center gap-2 shrink-0">
          <button
            type="button"
            onClick={onOpenRules}
            aria-label="Rules"
            title="Rules"
            className="dak-steel-circle w-9 h-9 sm:w-10 sm:h-10 rounded-full flex items-center justify-center text-white hover:brightness-110 transition-all cursor-pointer focus-visible:outline-2 focus-visible:outline-white"
          >
            <Info className="w-4.5 h-4.5 stroke-[2.6]" />
          </button>

          <button
            type="button"
            onClick={onOpenSettings}
            aria-label="Settings"
            title="Settings"
            className="dak-steel-circle w-9 h-9 sm:w-10 sm:h-10 rounded-full flex items-center justify-center text-white hover:brightness-110 transition-all cursor-pointer focus-visible:outline-2 focus-visible:outline-white"
          >
            <Settings className="w-4.5 h-4.5 stroke-[2.3]" />
          </button>
        </div>
      </header>

      {/* CENTER STAGE: Compact Logo (max-h: 22vh) + Two Centered Glossy Mode Cards (max-h: 48vh) */}
      <main className="relative z-10 flex-1 min-h-0 w-full flex flex-col items-center justify-center gap-2 sm:gap-3.5 py-1">
        {/* Bold Golden-Orange Logo scaled cleanly to max 22vh so it never pushes cards off-screen */}
        <motion.div
          initial={{ opacity: 0, y: -6, scale: 0.96 }}
          animate={{ opacity: 1, y: 0, scale: 1 }}
          transition={{ duration: 0.25, ease: [0.16, 1, 0.3, 1] }}
          className="flex items-center justify-center shrink-0 max-h-[22vh]"
        >
          <div className="h-[20vh] max-h-[96px] min-h-[58px] flex items-center justify-center [&>svg]:h-full [&>svg]:w-auto">
            <DakCenterLogo />
          </div>
        </motion.div>

        {/* Centered 2-Card Horizontal Row: PRIVATE (Green) & OFFLINE (Blue) */}
        <div className="flex items-stretch justify-center gap-4 sm:gap-7 w-full max-w-[620px] shrink-0">
          {/* 1. PRIVATE — Green Header Card */}
          <motion.button
            type="button"
            onClick={onSelectPrivate}
            whileHover={{ scale: 1.03, y: -3 }}
            whileTap={{ scale: 0.96 }}
            transition={{ duration: 0.16, ease: [0.16, 1, 0.3, 1] }}
            className="dak-mode-card group relative w-[min(38vw,280px)] h-[min(48vh,200px)] min-h-[124px] rounded-[16px] overflow-hidden border-2 border-[#86EFAC]/75 bg-[#052414] flex flex-col text-left cursor-pointer focus-visible:outline-2 focus-visible:outline-[#FDE047] focus-visible:outline-offset-2"
          >
            <div className="relative px-2.5 py-1.5 sm:py-2 bg-gradient-to-b from-[#4ADE80] via-[#16A34A] to-[#14532D] border-b border-black/25 text-center shrink-0">
              <div className="pointer-events-none absolute inset-x-3 top-0.5 h-1/2 rounded-full bg-white/22" />
              <span className="relative block text-sm sm:text-lg font-black uppercase tracking-wider text-white drop-shadow-[0_2px_3px_rgba(0,0,0,0.45)] whitespace-nowrap leading-tight">
                PRIVATE
              </span>
              <span className="relative block text-[9.5px] sm:text-[11px] font-bold text-[#DCFCE7] leading-tight">
                Play with Friends
              </span>
            </div>

            <div className="relative flex-1 min-h-0 w-full overflow-hidden">
              <PrivateCardArtwork />
              <div className="pointer-events-none absolute inset-0 bg-gradient-to-t from-black/25 via-transparent to-white/10" />
            </div>
          </motion.button>

          {/* 2. OFFLINE — Blue Header Card */}
          <motion.button
            type="button"
            onClick={onSelectOffline}
            whileHover={{ scale: 1.03, y: -3 }}
            whileTap={{ scale: 0.96 }}
            transition={{ duration: 0.16, ease: [0.16, 1, 0.3, 1] }}
            className="dak-mode-card group relative w-[min(38vw,280px)] h-[min(48vh,200px)] min-h-[124px] rounded-[16px] overflow-hidden border-2 border-[#7DD3FC]/75 bg-[#082F36] flex flex-col text-left cursor-pointer focus-visible:outline-2 focus-visible:outline-[#FDE047] focus-visible:outline-offset-2"
          >
            <div className="relative px-2.5 py-1.5 sm:py-2 bg-gradient-to-b from-[#38BDF8] via-[#0284C7] to-[#075985] border-b border-black/25 text-center shrink-0">
              <div className="pointer-events-none absolute inset-x-3 top-0.5 h-1/2 rounded-full bg-white/24" />
              <span className="relative block text-sm sm:text-lg font-black uppercase tracking-wider text-white drop-shadow-[0_2px_3px_rgba(0,0,0,0.45)] whitespace-nowrap leading-tight">
                OFFLINE
              </span>
              <span className="relative block text-[9.5px] sm:text-[11px] font-bold text-[#E0F2FE] leading-tight">
                Solo vs 3 AI Bots
              </span>
            </div>

            <div className="relative flex-1 min-h-0 w-full overflow-hidden">
              <OfflineCardArtwork />
              <div className="pointer-events-none absolute inset-0 bg-gradient-to-t from-black/30 via-transparent to-white/10" />
            </div>
          </motion.button>
        </div>
      </main>

      {/* Bottom breathing spacer ensures balanced vertical framing on short screens */}
      <div className="h-0.5 shrink-0" aria-hidden="true" />
    </div>
  );
};
