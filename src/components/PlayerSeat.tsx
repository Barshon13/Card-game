import React from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { AvatarId } from '../engine/profileStorage';
import { BidEntry, SeatId } from '../engine/types';
import { PlayerAvatarArt } from './LobbyModals';
import { PlayingCard } from './PlayingCard';

interface PlayerSeatProps {
  seat: Exclude<SeatId, 'south'>;
  playerName: string;
  teamName: string;
  cardCount: number;
  hasHiddenTrump: boolean;
  isDealer: boolean;
  isActiveTurn: boolean;
  isThinking: boolean;
  isHighestBidder: boolean;
  teamTricksWon: number;
  teamTarget: number | null;
  scorePulseId: number | null;
  bidEntry?: BidEntry;
  showBidBubble: boolean;
}

/**
 * Clean green circular "D" Dealer badge placed near the current dealer's rim.
 */
export const DealerBadge: React.FC<{ className?: string }> = ({ className = '' }) => (
  <span
    title="ডিলার"
    aria-label="ডিলার"
    className={`dak-dealer-green inline-flex items-center justify-center w-6 h-6 rounded-full text-[11px] font-black text-white leading-none shrink-0 border-2 border-white ${className}`}
  >
    D
  </span>
);

/**
 * Bespoke inline SVG circular avatar portraits with crisp white borders for all 4 players.
 */
export const AvatarPortrait: React.FC<{
  seat: SeatId;
  isActiveTurn?: boolean;
  sizeClass?: string;
  playerAvatarId?: AvatarId;
}> = ({ seat, isActiveTurn = false, sizeClass = 'w-11 h-11 sm:w-13 sm:h-13', playerAvatarId = 0 }) => {
  if (seat === 'south') {
    return (
      <div
        className={`relative rounded-full border-2 overflow-hidden shrink-0 transition-all duration-200 ${sizeClass} ${
          isActiveTurn
            ? 'border-[#F8D66D] shadow-[0_0_0_3px_rgba(248,214,109,0.38),0_6px_14px_rgba(0,0,0,0.55)]'
            : 'border-white/95 shadow-[0_6px_14px_rgba(0,0,0,0.55)]'
        }`}
      >
        <PlayerAvatarArt avatarId={playerAvatarId} />
      </div>
    );
  }

  const palette: Record<
    Exclude<SeatId, 'south'>,
    { bg1: string; bg2: string; shirt: string; accent: string; skin: string; hair: string }
  > = {
    north: {
      bg1: '#1E5B70',
      bg2: '#0E2E3B',
      shirt: '#E2B443',
      accent: '#ECFDF5',
      skin: '#D69E73',
      hair: '#221C19',
    },
    west: {
      bg1: '#6E2634',
      bg2: '#3B1019',
      shirt: '#334155',
      accent: '#F87171',
      skin: '#DBA67C',
      hair: '#171717',
    },
    east: {
      bg1: '#4C3375',
      bg2: '#23143D',
      shirt: '#475569',
      accent: '#FBBF24',
      skin: '#CF976C',
      hair: '#1F1A17',
    },
  };

  const p = palette[seat];

  return (
    <div
      className={`relative rounded-full border-2 overflow-hidden shrink-0 transition-all duration-200 ${sizeClass} ${
        isActiveTurn
          ? 'border-[#F8D66D] shadow-[0_0_0_3px_rgba(248,214,109,0.38),0_6px_14px_rgba(0,0,0,0.55)]'
          : 'border-white/95 shadow-[0_6px_14px_rgba(0,0,0,0.55)]'
      }`}
    >
      <svg viewBox="0 0 64 64" className="w-full h-full block" aria-hidden="true">
        <defs>
          <radialGradient id={`av-bg-${seat}`} cx="35%" cy="28%" r="72%">
            <stop offset="0%" stopColor={p.bg1} />
            <stop offset="100%" stopColor={p.bg2} />
          </radialGradient>
        </defs>
        <rect width="64" height="64" fill={`url(#av-bg-${seat})`} />
        {/* Shoulders / Collar */}
        <path d="M10 64 C12 48 22 43 32 43 C42 43 52 48 54 64 Z" fill={p.shirt} />
        <path d="M25 44 L32 53 L39 44" fill="none" stroke={p.accent} strokeWidth="2.2" />
        {/* Neck */}
        <rect x="27.5" y="36" width="9" height="9" rx="4" fill={p.skin} />
        {/* Head */}
        <ellipse cx="32" cy="27" rx="12" ry="13.5" fill={p.skin} />
        {/* Hair */}
        {seat === 'north' || seat === 'east' ? (
          <path
            d="M19.5 26 C19.5 16 25 11.5 32 11.5 C39 11.5 44.5 16 44.5 26 C42 20 38 18 32 18 C26 18 22 20 19.5 26 Z"
            fill={p.hair}
          />
        ) : (
          <path
            d="M20 25 C20 15 26 11 33 11.5 C40 12 44 17 44 25 C41 20 36 18.5 30 19 C25 19.5 22 21 20 25 Z"
            fill={p.hair}
          />
        )}
        {/* Eyes & Friendly Expression */}
        <circle cx="27.5" cy="27" r="1.5" fill="#1C1917" />
        <circle cx="36.5" cy="27" r="1.5" fill="#1C1917" />
        <path
          d="M28 33 Q32 36 36 33"
          fill="none"
          stroke="#7C3F23"
          strokeWidth="1.5"
          strokeLinecap="round"
        />
      </svg>
    </div>
  );
};

export const BidSpeechBubble: React.FC<{
  playerName?: string;
  bidEntry?: BidEntry;
  isThinking: boolean;
  positionClass?: string;
}> = ({ playerName, bidEntry, isThinking, positionClass = '' }) => {
  const visible = isThinking || Boolean(bidEntry);
  const prefix = playerName ? `${playerName} ` : '';

  const label = isThinking
    ? `${prefix}ভাবছে...`
    : bidEntry?.action === 'pass'
      ? `${prefix}পাস করেছে`
      : bidEntry?.isAutoSeven
        ? `${prefix}${bidEntry.amount} ডাক (অটো)`
        : bidEntry?.action === 'bid'
          ? `${prefix}${bidEntry.amount} ডাক দিয়েছে`
          : '';

  const isPass = !isThinking && bidEntry?.action === 'pass';
  const isBid = !isThinking && bidEntry?.action === 'bid';

  return (
    <AnimatePresence>
      {visible && (
        <motion.div
          key={label}
          initial={{ opacity: 0, scale: 0.82, y: 4 }}
          animate={{ opacity: 1, scale: 1, y: 0 }}
          exit={{ opacity: 0, scale: 0.84 }}
          transition={{ duration: 0.16, ease: [0.16, 1, 0.3, 1] }}
          className={`pointer-events-none z-30 px-2.5 py-0.5 rounded-full text-[10px] sm:text-xs font-extrabold whitespace-nowrap max-w-[175px] sm:max-w-[220px] truncate shadow-lg border tabular-nums ${
            isBid
              ? 'bg-[#FFF6D6] text-[#2B1703] border-[#E0AD2B]'
              : isPass
                ? 'bg-[#082016]/92 text-[#B2CEC0] border-white/20'
                : 'bg-[#0C3020]/95 text-[#F6D365] border-[#D4AF37]/60'
          } ${positionClass}`}
        >
          {label}
        </motion.div>
      )}
    </AnimatePresence>
  );
};

export const PlayerSeat: React.FC<PlayerSeatProps> = ({
  seat,
  playerName,
  teamName,
  cardCount,
  hasHiddenTrump,
  isDealer,
  isActiveTurn,
  isThinking,
  isHighestBidder,
  teamTricksWon,
  teamTarget,
  scorePulseId,
  bidEntry,
  showBidBubble,
}) => {
  const isTop = seat === 'north';
  const isLeft = seat === 'west';
  const visibleBackCount = Math.min(cardCount, isTop ? 7 : 5);

  const progressText =
    teamTarget !== null
      ? `${teamName}: ${teamTricksWon}/${teamTarget}`
      : hasHiddenTrump
        ? `${cardCount}+১ তাস`
        : `${cardCount} তাস`;

  const renderProgressPill = () => (
    <motion.div
      key={scorePulseId ? `pulse-${scorePulseId}` : 'idle'}
      initial={scorePulseId ? { scale: 1.24 } : false}
      animate={{ scale: 1 }}
      transition={{ duration: 0.36, ease: [0.16, 1, 0.3, 1] }}
      className={`px-2.5 py-0.5 rounded-full text-[10px] sm:text-[11px] font-bold whitespace-nowrap max-w-[120px] sm:max-w-[148px] truncate tabular-nums border shadow-md backdrop-blur-xs ${
        scorePulseId
          ? 'bg-[#123D28]/95 border-[#F6D365] text-[#FFF4CC]'
          : isHighestBidder
            ? 'bg-[#071E14]/90 border-[#D4AF37]/65 text-[#F6D365]'
            : 'bg-[#071811]/88 border-white/18 text-[#E8F3EC]'
      }`}
    >
      {progressText}
    </motion.div>
  );

  if (isTop) {
    return (
      <div className="relative flex items-center justify-center gap-2 sm:gap-3 z-20">
        {/* Compact Fanned Back Cards beside North Avatar */}
        {visibleBackCount > 0 && (
          <div className="hidden sm:flex items-center mr-1">
            {Array.from({ length: visibleBackCount }).map((_, idx) => {
              const offset = idx - (visibleBackCount - 1) / 2;
              return (
                <div
                  key={idx}
                  className="w-6 h-8.5 -ml-3.5 first:ml-0"
                  style={{ transform: `rotate(${offset * 4}deg)` }}
                >
                  <PlayingCard faceDown compact />
                </div>
              );
            })}
          </div>
        )}

        {/* Avatar + Name + Progress Pill */}
        <div className="relative flex flex-col items-center">
          <div className="relative flex items-center justify-center">
            <AvatarPortrait seat="north" isActiveTurn={isActiveTurn} />
            {isDealer && (
              <DealerBadge className="absolute -right-2.5 -top-1 z-20" />
            )}
          </div>

          <div className="-mt-2 z-10 flex flex-col items-center gap-0.5">
            <span className="px-2.5 py-[1.5px] rounded-full bg-[#120A06]/94 border border-[#D4AF37]/48 text-[10px] sm:text-[11px] font-extrabold text-[#FFF6DC] leading-tight whitespace-nowrap max-w-[118px] truncate shadow">
              {playerName}
            </span>
            {renderProgressPill()}
          </div>

          {showBidBubble && (
            <BidSpeechBubble
              playerName={playerName}
              bidEntry={bidEntry}
              isThinking={isThinking}
              positionClass="absolute -bottom-7 left-1/2 -translate-x-1/2"
            />
          )}
        </div>
      </div>
    );
  }

  // West (Left) and East (Right) Rim Seats
  return (
    <div
      className={`relative flex items-center gap-1.5 sm:gap-2 z-20 ${
        isLeft ? 'flex-row' : 'flex-row-reverse'
      }`}
    >
      <div className="relative flex flex-col items-center">
        <div className="relative flex items-center justify-center">
          <AvatarPortrait seat={seat} isActiveTurn={isActiveTurn} />
          {isDealer && (
            <DealerBadge
              className={`absolute -top-1 z-20 ${isLeft ? '-right-2.5' : '-left-2.5'}`}
            />
          )}
        </div>

        <div className="-mt-2 z-10 flex flex-col items-center gap-0.5">
          <span className="px-2.5 py-[1.5px] rounded-full bg-[#120A06]/94 border border-white/28 text-[10px] sm:text-[11px] font-extrabold text-[#F5F2E9] leading-tight whitespace-nowrap max-w-[112px] truncate shadow">
            {playerName}
          </span>
          {renderProgressPill()}
        </div>

        {showBidBubble && (
          <BidSpeechBubble
            playerName={playerName}
            bidEntry={bidEntry}
            isThinking={isThinking}
            positionClass={`absolute top-1/2 -translate-y-1/2 ${
              isLeft ? 'left-full ml-2' : 'right-full mr-2'
            }`}
          />
        )}
      </div>

      {/* Tiny side card fan indicating remaining cards */}
      {visibleBackCount > 0 && (
        <div className="hidden sm:flex flex-col items-center">
          {Array.from({ length: visibleBackCount }).map((_, idx) => {
            const offset = idx - (visibleBackCount - 1) / 2;
            return (
              <div
                key={idx}
                className="w-5.5 h-8 -mt-5.5 first:mt-0"
                style={{
                  transform: `rotate(${(isLeft ? 84 : -84) + offset * 4}deg)`,
                }}
              >
                <PlayingCard faceDown compact />
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
};
