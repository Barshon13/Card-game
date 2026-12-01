import React from 'react';
import { motion } from 'motion/react';
import { Info, Settings } from 'lucide-react';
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
    viewBox="0 0 360 112"
    className="w-[240px] sm:w-[310px] md:w-[360px] h-auto drop-shadow-[0_10px_20px_rgba(0,0,0,0.65)]"
    role="img"
    aria-label="ডাক (DAK)"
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
    <g transform="translate(274, 34)">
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
    <g transform="translate(64, 58)">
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

    {/* Main Bold Golden-Orange Bengali Wordmark "ডাক" */}
    <text
      x="156"
      y="76"
      textAnchor="middle"
      fontSize="60"
      fontWeight="900"
      fill="url(#dakLogoGoldOrange)"
      stroke="#451A03"
      strokeWidth="3.5"
      paintOrder="stroke"
    >
      ডাক
    </text>

    {/* Clean Golden English Lockup "DAK" */}
    <text
      x="246"
      y="75"
      textAnchor="middle"
      fontSize="28"
      fontWeight="900"
      letterSpacing="2.5"
      fontFamily="ui-sans-serif, system-ui, sans-serif"
      fill="url(#dakSubGold)"
      stroke="#451A03"
      strokeWidth="2.2"
      paintOrder="stroke"
    >
      DAK
    </text>

    <line x1="68" y1="95" x2="290" y2="95" stroke="url(#dakSubGold)" strokeOpacity="0.6" strokeWidth="1.8" strokeLinecap="round" />
  </svg>
);

/**
 * PRIVATE Card Artwork: Stylized blue/wood casino table corner with stacked chips graphic.
 */
const PrivateCardArtwork: React.FC = () => (
  <svg viewBox="0 0 240 138" className="w-full h-full block" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
    <defs>
      <linearGradient id="privBg" x1="0" y1="0" x2="1" y2="1">
        <stop offset="0%" stopColor="#1E3A5F" />
        <stop offset="100%" stopColor="#0B192C" />
      </linearGradient>
      <linearGradient id="privFelt" x1="0" y1="0" x2="1" y2="1">
        <stop offset="0%" stopColor="#1D4ED8" />
        <stop offset="55%" stopColor="#1E40AF" />
        <stop offset="100%" stopColor="#172554" />
      </linearGradient>
      <linearGradient id="woodRim" x1="0" y1="0" x2="1" y2="1">
        <stop offset="0%" stopColor="#7C3F1C" />
        <stop offset="50%" stopColor="#4A210D" />
        <stop offset="100%" stopColor="#2B1206" />
      </linearGradient>
    </defs>

    <rect width="240" height="138" fill="url(#privBg)" />

    {/* Curved Mahogany Table Corner */}
    <path d="M-10 38 Q98 6 250 36 L250 148 L-10 148 Z" fill="url(#woodRim)" />
    <path d="M-10 53 Q100 24 250 50 L250 148 L-10 148 Z" fill="url(#privFelt)" stroke="#E5B94C" strokeOpacity="0.48" strokeWidth="1.8" />

    {/* Tall Stacked Casino Chips — Red Stack */}
    <g transform="translate(82, 92)">
      <ellipse cx="0" cy="14" rx="24" ry="10" fill="#000" fillOpacity="0.42" />
      {[10, 4, -2, -8, -14].map((cy, i) => (
        <g key={i} transform={`translate(0, ${cy})`}>
          <ellipse cx="0" cy="3" rx="22" ry="8.8" fill="#7F1D1D" />
          <ellipse cx="0" cy="0" rx="22" ry="8.8" fill="#DC2626" stroke="#FFFFFF" strokeWidth="1.8" strokeDasharray="6 5" />
        </g>
      ))}
      <ellipse cx="0" cy="-14" rx="12" ry="4.8" fill="none" stroke="#FDE68A" strokeWidth="1.2" />
    </g>

    {/* Medium Stacked Chips — Emerald Stack */}
    <g transform="translate(136, 98)">
      <ellipse cx="0" cy="14" rx="24" ry="10" fill="#000" fillOpacity="0.42" />
      {[8, 2, -4, -10].map((cy, i) => (
        <g key={i} transform={`translate(0, ${cy})`}>
          <ellipse cx="0" cy="3" rx="22" ry="8.8" fill="#064E3B" />
          <ellipse cx="0" cy="0" rx="22" ry="8.8" fill="#10B981" stroke="#FFFFFF" strokeWidth="1.8" strokeDasharray="6 5" />
        </g>
      ))}
      <ellipse cx="0" cy="-10" rx="12" ry="4.8" fill="none" stroke="#FEF08A" strokeWidth="1.2" />
    </g>

    {/* Front Accent Gold Chip Stack */}
    <g transform="translate(174, 105)">
      <ellipse cx="0" cy="12" rx="20" ry="8.4" fill="#000" fillOpacity="0.45" />
      {[6, 0, -6].map((cy, i) => (
        <g key={i} transform={`translate(0, ${cy})`}>
          <ellipse cx="0" cy="3" rx="19" ry="7.6" fill="#92400E" />
          <ellipse cx="0" cy="0" rx="19" ry="7.6" fill="#F59E0B" stroke="#FFFBEB" strokeWidth="1.7" strokeDasharray="5 5" />
        </g>
      ))}
    </g>
  </svg>
);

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
  return (
    <div className="relative h-[100dvh] w-full dak-lobby-bg flex flex-col justify-between overflow-hidden safe-top safe-bottom safe-x">
      {/* Softly Blurred Casino Bokeh Orbs along the dark upper backdrop */}
      <div className="pointer-events-none absolute inset-0 overflow-hidden" aria-hidden="true">
        <div className="absolute -top-6 left-[12%] w-28 h-28 rounded-full bg-[#F59E0B]/16 blur-2xl" />
        <div className="absolute top-6 left-[34%] w-20 h-20 rounded-full bg-[#34D399]/14 blur-2xl" />
        <div className="absolute -top-4 right-[28%] w-24 h-24 rounded-full bg-[#FDE047]/14 blur-2xl" />
        <div className="absolute top-8 right-[10%] w-28 h-28 rounded-full bg-[#38BDF8]/14 blur-2xl" />
        <div className="absolute -bottom-24 left-1/2 -translate-x-1/2 w-[130%] h-52 rounded-[100%] border-t border-[#34D399]/22 bg-[#0B5A34]/35" />
      </div>

      {/* Subtle Blurred Poker Chips resting on the left and right table edges */}
      <EdgeBlurredChips />

      {/* TOP BAR: Player Avatar + Score (Top-Left) & Two Glossy Steel-Blue Buttons (Top-Right) */}
      <header className="relative z-20 w-full px-3 sm:px-6 pt-2.5 sm:pt-4 flex items-center justify-between gap-2">
        <button
          type="button"
          onClick={onOpenProfile}
          aria-label="প্রোফাইল সম্পাদনা করুন"
          className="group flex items-center gap-2 sm:gap-2.5 pr-3.5 py-0.5 rounded-full bg-[#061810]/78 hover:bg-[#0A2619]/90 border border-white/20 shadow-lg transition-all cursor-pointer focus-visible:outline-2 focus-visible:outline-[#F6D365]"
        >
          <div className="w-10 h-10 sm:w-12 sm:h-12 rounded-full border-2 border-white overflow-hidden shadow-[0_4px_12px_rgba(0,0,0,0.55)] shrink-0 group-hover:scale-105 transition-transform">
            <PlayerAvatarArt avatarId={profile.avatarId} />
          </div>
          <div className="flex flex-col items-start leading-tight">
            <span className="text-[10px] sm:text-[11px] font-semibold text-[#B4D5C3] max-w-[96px] truncate">
              {profile.name}
            </span>
            <div className="flex items-center gap-1.5 tabular-nums">
              <svg viewBox="0 0 20 20" className="w-4 h-4 shrink-0" aria-hidden="true">
                <circle cx="10" cy="10" r="9" fill="#F59E0B" stroke="#FEF08A" strokeWidth="1.6" />
                <circle cx="10" cy="10" r="6" fill="none" stroke="#92400E" strokeWidth="1" />
                <text x="10" y="13.5" textAnchor="middle" fontSize="9" fontWeight="900" fill="#451A03">
                  ♠
                </text>
              </svg>
              <span className="text-sm sm:text-base font-black text-[#FFF4CC]">
                {savedScore}
              </span>
            </div>
          </div>
        </button>

        {/* Top-Right: Two Circular Glossy Steel-Blue Utility Buttons (i & ⚙) */}
        <div className="flex items-center gap-2 sm:gap-2.5 shrink-0">
          <button
            type="button"
            onClick={onOpenRules}
            aria-label="খেলার নিয়মাবলী (Info)"
            title="খেলার নিয়মাবলী"
            className="dak-steel-circle w-10 h-10 sm:w-11 sm:h-11 rounded-full flex items-center justify-center text-white hover:brightness-110 transition-all cursor-pointer focus-visible:outline-2 focus-visible:outline-white"
          >
            <Info className="w-5 h-5 stroke-[2.6]" />
          </button>

          <button
            type="button"
            onClick={onOpenSettings}
            aria-label="সেটিংস (Settings)"
            title="সেটিংস"
            className="dak-steel-circle w-10 h-10 sm:w-11 sm:h-11 rounded-full flex items-center justify-center text-white hover:brightness-110 transition-all cursor-pointer focus-visible:outline-2 focus-visible:outline-white"
          >
            <Settings className="w-5 h-5 stroke-[2.3]" />
          </button>
        </div>
      </header>

      {/* CENTER STAGE: Prominent Logo + Two Centered Large Glossy Mode Cards (PRIVATE & OFFLINE) */}
      <main className="relative z-10 flex-1 min-h-0 w-full max-w-3xl mx-auto px-4 sm:px-8 pb-4 sm:pb-7 flex flex-col items-center justify-evenly gap-2 sm:gap-5">
        {/* Bold Golden-Orange Logo with Fanned Q, K, A of Spades */}
        <motion.div
          initial={{ opacity: 0, y: -8, scale: 0.96 }}
          animate={{ opacity: 1, y: 0, scale: 1 }}
          transition={{ duration: 0.28, ease: [0.16, 1, 0.3, 1] }}
          className="flex items-center justify-center shrink-0"
        >
          <DakCenterLogo />
        </motion.div>

        {/* Centered 2-Card Horizontal Row: PRIVATE (Green) & OFFLINE (Blue) */}
        <div className="w-full max-w-[580px] grid grid-cols-2 gap-3.5 sm:gap-7 items-stretch">
          {/* 1. PRIVATE — Green Header Card */}
          <motion.button
            type="button"
            onClick={onSelectPrivate}
            whileHover={{ scale: 1.035, y: -4 }}
            whileTap={{ scale: 0.96 }}
            transition={{ duration: 0.16, ease: [0.16, 1, 0.3, 1] }}
            className="dak-mode-card group relative rounded-[16px] overflow-hidden border-2 border-[#86EFAC]/70 bg-[#0F243D] flex flex-col text-left cursor-pointer focus-visible:outline-2 focus-visible:outline-[#FDE047] focus-visible:outline-offset-2"
          >
            <div className="relative px-3 py-2 sm:py-3 bg-gradient-to-b from-[#4ADE80] via-[#16A34A] to-[#14532D] border-b border-black/25 text-center shrink-0">
              <div className="pointer-events-none absolute inset-x-3 top-0.5 h-1/2 rounded-full bg-white/22" />
              <span className="relative block text-sm sm:text-xl font-black uppercase tracking-wider text-white drop-shadow-[0_2px_3px_rgba(0,0,0,0.45)] whitespace-nowrap">
                PRIVATE
              </span>
              <span className="relative block text-[10px] sm:text-xs font-bold text-[#DCFCE7] leading-none mt-0.5">
                প্রাইভেট · বন্ধুদের সাথে
              </span>
            </div>

            <div className="relative w-full aspect-[16/10] sm:aspect-[16/10.5] overflow-hidden">
              <PrivateCardArtwork />
              <div className="pointer-events-none absolute inset-0 bg-gradient-to-t from-black/30 via-transparent to-white/10" />
            </div>
          </motion.button>

          {/* 2. OFFLINE — Blue Header Card */}
          <motion.button
            type="button"
            onClick={onSelectOffline}
            whileHover={{ scale: 1.035, y: -4 }}
            whileTap={{ scale: 0.96 }}
            transition={{ duration: 0.16, ease: [0.16, 1, 0.3, 1] }}
            className="dak-mode-card group relative rounded-[16px] overflow-hidden border-2 border-[#7DD3FC]/75 bg-[#082F36] flex flex-col text-left cursor-pointer focus-visible:outline-2 focus-visible:outline-[#FDE047] focus-visible:outline-offset-2"
          >
            <div className="relative px-3 py-2 sm:py-3 bg-gradient-to-b from-[#38BDF8] via-[#0284C7] to-[#075985] border-b border-black/25 text-center shrink-0">
              <div className="pointer-events-none absolute inset-x-3 top-0.5 h-1/2 rounded-full bg-white/24" />
              <span className="relative block text-sm sm:text-xl font-black uppercase tracking-wider text-white drop-shadow-[0_2px_3px_rgba(0,0,0,0.45)] whitespace-nowrap">
                OFFLINE
              </span>
              <span className="relative block text-[10px] sm:text-xs font-bold text-[#E0F2FE] leading-none mt-0.5">
                অফলাইন · ১ বনাম ৩ বট
              </span>
            </div>

            <div className="relative w-full aspect-[16/10] sm:aspect-[16/10.5] overflow-hidden">
              <OfflineCardArtwork />
              <div className="pointer-events-none absolute inset-0 bg-gradient-to-t from-black/30 via-transparent to-white/10" />
            </div>
          </motion.button>
        </div>
      </main>
    </div>
  );
};
