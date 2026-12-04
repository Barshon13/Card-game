import React, { useEffect, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { useLanguage } from '../engine/i18n';
import { PeerConnectionStatus } from '../engine/networkManager';
import { AvatarId } from '../engine/profileStorage';
import { BidEntry, SeatId } from '../engine/types';
import { PlayerAvatarArt } from './LobbyModals';
import { ChatReactionBubble } from './TableExtras';

export interface SeatTurnTimerProps {
  secondsLeft: number;
  totalSeconds: number;
  startedAt?: number;
  turnKey?: string;
}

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
  turnTimer?: SeatTurnTimerProps | null;
  connectionStatus?: PeerConnectionStatus | null;
  reaction?: { id: number; text: string } | null;
}

const BN_DIGITS = ['০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯'] as const;

export function toBengaliDigits(value: number | string): string {
  return String(value).replace(/\d/g, (d) => BN_DIGITS[Number(d)] ?? d);
}

/**
 * Golden circular "D" Dealer badge that rotates clockwise each round.
 */
export const DealerBadge: React.FC<{ className?: string }> = ({ className = '' }) => {
  return (
    <span
      title="Dealer"
      aria-label="Dealer"
      className={`dak-dealer-gold inline-flex items-center justify-center w-5 h-5 rounded-full text-[10px] font-black text-[#2C1602] leading-none shrink-0 border-2 border-[#FFF8D6] ${className}`}
    >
      D
    </span>
  );
};

/**
 * Smooth 60fps GPU-friendly SVG circular countdown progress ring wrapped around active player's avatar.
 * - Sweeps smoothly clockwise from 12 o'clock using rAF-updated stroke-dashoffset.
 * - Color transitions: Bright emerald (> 50%) -> Golden amber (25%-50%) -> Pulsing crimson red (< 25%).
 */
const TurnTimerRing: React.FC<{ turnTimer: SeatTurnTimerProps }> = ({ turnTimer }) => {
  const circleRef = useRef<SVGCircleElement | null>(null);
  const ringRadius = 21.5;
  const ringCircumference = 2 * Math.PI * ringRadius;
  const totalMs = Math.max(1000, turnTimer.totalSeconds * 1000);

  const initialRatio = Math.max(
    0,
    Math.min(1, turnTimer.secondsLeft / Math.max(1, turnTimer.totalSeconds))
  );

  const getBand = (ratio: number): 'green' | 'amber' | 'red' =>
    ratio > 0.5 ? 'green' : ratio >= 0.25 ? 'amber' : 'red';

  const [band, setBand] = useState<'green' | 'amber' | 'red'>(() => getBand(initialRatio));

  useEffect(() => {
    const startTs =
      typeof turnTimer.startedAt === 'number'
        ? turnTimer.startedAt
        : Date.now() - (turnTimer.totalSeconds - turnTimer.secondsLeft) * 1000;

    let rafId = 0;

    const tick = () => {
      const elapsed = Math.max(0, Date.now() - startTs);
      const remainingRatio = Math.max(0, Math.min(1, 1 - elapsed / totalMs));
      const offset = ringCircumference * (1 - remainingRatio);

      if (circleRef.current) {
        circleRef.current.style.strokeDashoffset = `${offset}`;
      }

      const nextBand = getBand(remainingRatio);
      setBand((prev) => (prev === nextBand ? prev : nextBand));

      if (remainingRatio > 0) {
        rafId = window.requestAnimationFrame(tick);
      }
    };

    rafId = window.requestAnimationFrame(tick);
    return () => {
      window.cancelAnimationFrame(rafId);
    };
  }, [turnTimer.turnKey, turnTimer.startedAt, totalMs, ringCircumference]);

  const strokeColor =
    band === 'green' ? '#22C55E' : band === 'amber' ? '#F59E0B' : '#EF4444';
  const glowFilter =
    band === 'green'
      ? 'drop-shadow(0 0 4px rgba(34, 197, 94, 0.85))'
      : band === 'amber'
        ? 'drop-shadow(0 0 5px rgba(245, 158, 11, 0.9))'
        : 'drop-shadow(0 0 6px rgba(239, 68, 68, 0.95))';

  return (
    <svg
      viewBox="0 0 48 48"
      className={`pointer-events-none absolute -inset-[4px] w-[calc(100%+8px)] h-[calc(100%+8px)] -rotate-90 z-10 overflow-visible will-change-[transform,opacity] ${
        band === 'red' ? 'animate-pulse' : ''
      }`}
      style={{ filter: glowFilter }}
      aria-hidden="true"
    >
      <circle
        cx="24"
        cy="24"
        r={ringRadius}
        fill="none"
        stroke="rgba(0,0,0,0.48)"
        strokeWidth="3.4"
      />
      <circle
        ref={circleRef}
        cx="24"
        cy="24"
        r={ringRadius}
        fill="none"
        stroke={strokeColor}
        strokeWidth="3.4"
        strokeLinecap="round"
        strokeDasharray={ringCircumference}
        strokeDashoffset={ringCircumference * (1 - initialRatio)}
        style={{ transition: 'stroke 0.28s ease' }}
      />
    </svg>
  );
};

/**
 * Bespoke inline SVG circular avatar portraits with crisp white borders, smooth 20s Turn Timer
 * countdown ring (emerald -> amber -> pulsing red), and optional Private connection status dot.
 */
export const AvatarPortrait: React.FC<{
  seat: SeatId;
  isActiveTurn?: boolean;
  sizeClass?: string;
  playerAvatarId?: AvatarId;
  turnTimer?: SeatTurnTimerProps | null;
  connectionStatus?: PeerConnectionStatus | null;
}> = ({
  seat,
  isActiveTurn = false,
  sizeClass = 'w-9 h-9',
  playerAvatarId = 0,
  turnTimer = null,
  connectionStatus = null,
}) => {
  const renderOverlayChrome = () => (
    <>
      {turnTimer && <TurnTimerRing turnTimer={turnTimer} />}
      {connectionStatus && (
        <span
          title={connectionStatus === 'connected' ? 'Connected' : 'Reconnecting'}
          className={`pointer-events-none absolute -right-0.5 -bottom-0.5 z-20 w-2.5 h-2.5 rounded-full border-[1.5px] border-[#071D13] ${
            connectionStatus === 'connected'
              ? 'bg-[#22C55E] shadow-[0_0_6px_rgba(34,197,94,0.85)]'
              : 'bg-[#EF4444] animate-pulse shadow-[0_0_6px_rgba(239,68,68,0.9)]'
          }`}
        />
      )}
    </>
  );

  if (seat === 'south') {
    return (
      <div className={`relative shrink-0 ${sizeClass}`}>
        <div
          className={`w-full h-full rounded-full border-2 overflow-hidden transition-all duration-200 ${
            isActiveTurn
              ? 'border-[#FACC15] shadow-[0_0_0_2px_rgba(250,204,21,0.42),0_4px_10px_rgba(0,0,0,0.55)]'
              : 'border-white/95 shadow-[0_4px_10px_rgba(0,0,0,0.55)]'
          }`}
        >
          <PlayerAvatarArt avatarId={playerAvatarId} />
        </div>
        {renderOverlayChrome()}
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
    <div className={`relative shrink-0 ${sizeClass}`}>
      <div
        className={`w-full h-full rounded-full border-2 overflow-hidden transition-all duration-200 ${
          isActiveTurn
            ? 'border-[#FACC15] shadow-[0_0_0_2px_rgba(250,204,21,0.42),0_4px_10px_rgba(0,0,0,0.55)]'
            : 'border-white/95 shadow-[0_4px_10px_rgba(0,0,0,0.55)]'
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
          <path d="M10 64 C12 48 22 43 32 43 C42 43 52 48 54 64 Z" fill={p.shirt} />
          <path d="M25 44 L32 53 L39 44" fill="none" stroke={p.accent} strokeWidth="2.2" />
          <rect x="27.5" y="36" width="9" height="9" rx="4" fill={p.skin} />
          <ellipse cx="32" cy="27" rx="12" ry="13.5" fill={p.skin} />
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
      {renderOverlayChrome()}
    </div>
  );
};

/**
 * Compact animated bid/pass pill popping directly next to the player card with spring pop (scale 0.6 -> 1).
 * - Pass: compact dark muted pill ("পাস")
 * - Bid: compact golden-bordered pill ("ডাক: ৭", "ডাক: ৮", ...)
 */
export const BidSpeechBubble: React.FC<{
  bidEntry?: BidEntry;
  isThinking: boolean;
  positionClass?: string;
}> = ({ bidEntry, positionClass = '' }) => {
  const visible = Boolean(bidEntry);

  const label =
    bidEntry?.action === 'pass'
      ? 'Pass'
      : bidEntry?.action === 'bid' && bidEntry.amount
        ? bidEntry.isAutoSeven
          ? `Bid: ${bidEntry.amount} (Auto)`
          : `Bid: ${bidEntry.amount}`
        : '';

  const isPass = bidEntry?.action === 'pass';
  const isBid = bidEntry?.action === 'bid';

  return (
    <AnimatePresence mode="popLayout">
      {visible && label && (
        <motion.div
          key={label}
          initial={{ opacity: 0, scale: 0.6 }}
          animate={{ opacity: 1, scale: 1 }}
          exit={{ opacity: 0, scale: 0.72 }}
          transition={{ type: 'spring', stiffness: 460, damping: 24 }}
          className={`pointer-events-none z-40 px-2.5 py-0.5 rounded-full text-[11px] font-extrabold whitespace-nowrap border tabular-nums will-change-[transform,opacity] ${
            isBid
              ? 'bg-[#062417]/96 text-[#FDE047] border-[1.5px] border-[#EAB308] shadow-[0_6px_16px_rgba(0,0,0,0.52),0_0_10px_rgba(250,204,21,0.3)]'
              : isPass
                ? 'bg-[#091D14]/92 text-[#93B3A3] border-white/18 shadow-[0_4px_12px_rgba(0,0,0,0.45)]'
                : 'bg-[#0C3020]/95 text-[#F6D365] border-[#D4AF37]/65 shadow-[0_6px_14px_rgba(0,0,0,0.48)]'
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
  isDealer,
  isActiveTurn,
  isThinking,
  isHighestBidder,
  teamTricksWon,
  teamTarget,
  scorePulseId,
  bidEntry,
  showBidBubble,
  turnTimer = null,
  connectionStatus = null,
  reaction = null,
}) => {
  const { localizeDefaultName } = useLanguage();
  const isTop = seat === 'north';
  const isLeft = seat === 'west';
  const displayName = localizeDefaultName(playerName);

  const renderProgressPill = (compact = false) => {
    if (teamTarget === null) return null;
    return (
      <motion.span
        key={scorePulseId ? `pulse-${scorePulseId}` : 'idle'}
        initial={scorePulseId ? { scale: 1.24 } : false}
        animate={{ scale: 1 }}
        transition={{ duration: 0.32, ease: [0.16, 1, 0.3, 1] }}
        className={`inline-flex items-center justify-center rounded-full font-extrabold whitespace-nowrap tabular-nums border shadow-sm ${
          compact ? 'px-1.5 py-[1px] text-[10px] leading-tight' : 'px-2 py-[1px] text-[10px] leading-tight'
        } ${
          scorePulseId
            ? 'bg-[#123D28]/95 border-[#F6D365] text-[#FFF4CC]'
            : isHighestBidder
              ? 'bg-[#071E14]/92 border-[#D4AF37]/70 text-[#F6D365]'
              : 'bg-[#071811]/90 border-white/20 text-[#E8F3EC]'
        }`}
      >
        {`${teamTricksWon}/${teamTarget}`}
      </motion.span>
    );
  };

  // TOP PLAYER (Partner): Compact 32px avatar + horizontal name & trick pill inside top inner edge of felt
  if (isTop) {
    return (
      <div className="relative flex items-center justify-center z-30">
        <div
          className={`flex items-center gap-1.5 pl-1 pr-2.5 py-0.5 rounded-full bg-[#091D14]/92 border-[1.5px] shadow-[0_6px_16px_rgba(0,0,0,0.52)] backdrop-blur-xs transition-all duration-200 ${
            isActiveTurn ? 'dak-active-turn-glow' : 'border-[#D4AF37]/42'
          }`}
        >
          <div className="relative shrink-0">
            <AvatarPortrait
              seat="north"
              isActiveTurn={isActiveTurn}
              sizeClass="w-8 h-8"
              turnTimer={turnTimer}
              connectionStatus={connectionStatus}
            />
            {isDealer && <DealerBadge className="absolute -right-1.5 -top-1 z-20" />}
          </div>
          <span className="text-[11px] font-extrabold text-[#FFF6DC] leading-tight whitespace-nowrap max-w-[88px] sm:max-w-[116px] truncate">
            {displayName}
          </span>
          {renderProgressPill(true)}
        </div>

        {showBidBubble && (
          <BidSpeechBubble
            bidEntry={bidEntry}
            isThinking={isThinking}
            positionClass="absolute top-full mt-1 left-1/2 -translate-x-1/2"
          />
        )}

        <ChatReactionBubble
          reaction={reaction}
          positionClass="absolute right-full mr-2 top-1/2 -translate-y-1/2"
        />
      </div>
    );
  }

  // LEFT (West) & RIGHT (East) PLAYERS: Compact golden-glowing vertical card inside inner left/right felt edge
  return (
    <div className="relative flex flex-col items-center w-[66px] sm:w-[70px] z-30">
      <div
        className={`flex flex-col items-center w-full px-1 py-1.5 rounded-2xl bg-[#091D14]/86 border-[1.5px] backdrop-blur-xs transition-all duration-200 ${
          isActiveTurn
            ? 'dak-active-turn-glow'
            : 'border-white/15 shadow-[0_6px_14px_rgba(0,0,0,0.48)]'
        }`}
      >
        <div className="relative flex items-center justify-center">
          <AvatarPortrait
            seat={seat}
            isActiveTurn={isActiveTurn}
            sizeClass="w-8 h-8 sm:w-9 sm:h-9"
            turnTimer={turnTimer}
            connectionStatus={connectionStatus}
          />
          {isDealer && (
            <DealerBadge
              className={`absolute -top-1 z-20 ${isLeft ? '-right-1.5' : '-left-1.5'}`}
            />
          )}
        </div>

        <div className="-mt-1 z-10 flex flex-col items-center gap-0.5 w-full">
          <span className="px-1.5 py-[1px] rounded-full bg-[#120A06]/94 border border-white/25 text-[10px] font-extrabold text-[#F5F2E9] leading-tight whitespace-nowrap max-w-[62px] truncate shadow text-center">
            {displayName}
          </span>
          {renderProgressPill(true)}
        </div>
      </div>

      {showBidBubble && (
        <BidSpeechBubble
          bidEntry={bidEntry}
          isThinking={isThinking}
          positionClass={`absolute top-1/2 -translate-y-1/2 ${
            isLeft ? 'left-full ml-1.5' : 'right-full mr-1.5'
          }`}
        />
      )}

      <ChatReactionBubble
        reaction={reaction}
        positionClass={`absolute -top-8 ${isLeft ? 'left-0' : 'right-0'}`}
      />
    </div>
  );
};
