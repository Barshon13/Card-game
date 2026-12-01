import React, { useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Eye, EyeOff } from 'lucide-react';
import { formatCardLabelBn, SUIT_INFO } from '../engine/deck';
import { DakGameState, SeatId, TeamId } from '../engine/types';
import { PlayingCard } from './PlayingCard';

interface TableCenterProps {
  state: DakGameState;
  isHumanHideTrumpTurn: boolean;
}

/**
 * Rapid flying deal target coordinates (GPU translate3d from center deck to each seat edge).
 */
const DEAL_FLIGHT_TARGET: Record<SeatId, { x: number; y: number }> = {
  north: { x: 0, y: -125 },
  south: { x: 0, y: 140 },
  west: { x: -180, y: 0 },
  east: { x: 180, y: 0 },
};

/**
 * Origin coordinates for cards gliding smoothly from each player's rim into the center cross-cluster.
 */
const PLAY_START_OFFSET: Record<SeatId, { x: number; y: number; rotate: number }> = {
  north: { x: 0, y: -120, rotate: -14 },
  south: { x: 0, y: 145, rotate: 10 },
  west: { x: -165, y: 0, rotate: -18 },
  east: { x: 165, y: 0, rotate: 18 },
};

/**
 * Tight, neatly overlapping 4-card cross/plus formation in the dead center of the felt.
 */
const CROSS_CLUSTER_POS: Record<SeatId, { x: number; y: number; rotate: number }> = {
  north: { x: 0, y: -24, rotate: -3 },
  west: { x: -35, y: 2, rotate: -7 },
  east: { x: 35, y: 2, rotate: 7 },
  south: { x: 0, y: 26, rotate: 2 },
};

/**
 * Target coordinates when sweeping collapsed 4 cards toward the winning player's avatar.
 */
const SWEEP_TO_WINNER: Record<SeatId, { x: number; y: number }> = {
  north: { x: 0, y: -130 },
  south: { x: 0, y: 145 },
  west: { x: -180, y: 0 },
  east: { x: 180, y: 0 },
};

/**
 * Subtle low-opacity "Q K A" playing cards watermark embedded in the center of the emerald felt.
 */
const FeltQkaWatermark: React.FC = () => (
  <svg
    viewBox="0 0 210 132"
    className="pointer-events-none select-none w-44 sm:w-56 h-auto opacity-[0.095]"
    aria-hidden="true"
  >
    {/* Left Card: Q */}
    <g transform="translate(60, 72) rotate(-17)">
      <rect
        x="-28"
        y="-42"
        width="56"
        height="84"
        rx="6"
        fill="#E9FFF3"
        fillOpacity="0.18"
        stroke="#E9FFF3"
        strokeWidth="2"
      />
      <text
        x="-14"
        y="-20"
        fontSize="19"
        fontWeight="900"
        fill="#E9FFF3"
        fontFamily="ui-sans-serif, system-ui, sans-serif"
      >
        Q
      </text>
      <text x="0" y="16" textAnchor="middle" fontSize="28" fill="#E9FFF3">
        ♥
      </text>
    </g>

    {/* Center Card: K */}
    <g transform="translate(105, 62)">
      <rect
        x="-28"
        y="-42"
        width="56"
        height="84"
        rx="6"
        fill="#E9FFF3"
        fillOpacity="0.22"
        stroke="#E9FFF3"
        strokeWidth="2"
      />
      <text
        x="-14"
        y="-20"
        fontSize="19"
        fontWeight="900"
        fill="#E9FFF3"
        fontFamily="ui-sans-serif, system-ui, sans-serif"
      >
        K
      </text>
      <text x="0" y="16" textAnchor="middle" fontSize="28" fill="#E9FFF3">
        ♠
      </text>
    </g>

    {/* Right Card: A */}
    <g transform="translate(150, 72) rotate(17)">
      <rect
        x="-28"
        y="-42"
        width="56"
        height="84"
        rx="6"
        fill="#E9FFF3"
        fillOpacity="0.18"
        stroke="#E9FFF3"
        strokeWidth="2"
      />
      <text
        x="-14"
        y="-20"
        fontSize="19"
        fontWeight="900"
        fill="#E9FFF3"
        fontFamily="ui-sans-serif, system-ui, sans-serif"
      >
        A
      </text>
      <text x="0" y="16" textAnchor="middle" fontSize="28" fill="#E9FFF3">
        ♦
      </text>
    </g>
  </svg>
);

export const TableCenter: React.FC<TableCenterProps> = ({ state, isHumanHideTrumpTurn }) => {
  const {
    trump,
    currentTrickPlays,
    remainingDeck,
    dealFlights,
    phase,
    trickResolution,
  } = state;
  const [peekingOwnTrump, setPeekingOwnTrump] = useState(false);

  const isDealing =
    phase === 'DEALING_WAVE_1' ||
    phase === 'DEALING_WAVE_2' ||
    phase === 'DEALING_PAUSE' ||
    phase === 'DEALING_WAVE_3';

  const canHumanPeek =
    trump.hiddenCard !== null &&
    trump.hiddenBy === 'south' &&
    !trump.isRevealed &&
    trump.cardInCenterSlot;

  const isCardFlippedFaceUp =
    trump.hiddenCard !== null &&
    trump.cardInCenterSlot &&
    (trump.revealStage === 'flipping' ||
      trump.revealStage === 'gliding_back' ||
      (canHumanPeek && peekingOwnTrump));

  const revealedSuitMeta = trump.suit ? SUIT_INFO[trump.suit] : null;
  const glideBackTarget =
    trump.revealStage === 'gliding_back' && trump.hiddenBy
      ? SWEEP_TO_WINNER[trump.hiddenBy]
      : null;

  const hideOriginOffset = trump.hiddenBy
    ? PLAY_START_OFFSET[trump.hiddenBy]
    : { x: 0, y: 60, rotate: 0 };

  return (
    <div className="relative flex items-center justify-center w-full h-full min-h-[155px] sm:min-h-[195px]">
      {/* Subtle Low-Opacity Q K A Playing Cards Watermark in Dead Center */}
      <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
        <FeltQkaWatermark />
      </div>

      {/* Central Dealing Deck Stack & Rapid Spinning Flying Deal Cards (5 -> 4 -> 4) */}
      <AnimatePresence>
        {isDealing && remainingDeck.length > 0 && (
          <motion.div
            key="central-deal-stack"
            initial={{ opacity: 0, scale: 0.88 }}
            animate={{ opacity: 1, scale: 1 }}
            exit={{ opacity: 0, scale: 0.85 }}
            transition={{ duration: 0.18 }}
            className="relative z-20 flex flex-col items-center justify-center"
          >
            <div className="relative w-12 h-[68px] sm:w-14 sm:h-20">
              <div className="absolute inset-0 translate-x-[3px] translate-y-[3px] opacity-50">
                <PlayingCard faceDown compact />
              </div>
              <div className="absolute inset-0 translate-x-[1.5px] translate-y-[1.5px] opacity-75">
                <PlayingCard faceDown compact />
              </div>
              <PlayingCard faceDown compact highlightGold />

              {/* Concurrent Flying Cards with 15deg -> -15deg Spin */}
              {dealFlights.map((flight) => {
                const dest = DEAL_FLIGHT_TARGET[flight.toSeat];
                return (
                  <motion.div
                    key={flight.id}
                    initial={{
                      x: 0,
                      y: 0,
                      scale: 0.96,
                      rotate: flight.spinDeg,
                      opacity: 1,
                    }}
                    animate={{
                      x: dest.x,
                      y: dest.y,
                      scale: 0.7,
                      rotate: -flight.spinDeg,
                      opacity: 0.12,
                    }}
                    transition={{ duration: 0.28, ease: [0.16, 1, 0.3, 1] }}
                    className="pointer-events-none absolute inset-0 z-30 will-change-transform"
                  >
                    <PlayingCard faceDown compact />
                  </motion.div>
                );
              })}
            </div>
            <span className="mt-1.5 px-2 py-0.5 rounded-full bg-black/45 text-[10px] font-bold text-[#E6F3EC] tabular-nums">
              বাকি {remainingDeck.length}
            </span>
          </motion.div>
        )}
      </AnimatePresence>

      {/* Center 4-Card Overlapping Cross / Plus Cluster */}
      <div className="relative z-20 flex items-center justify-center">
        <AnimatePresence>
          {currentTrickPlays.map((play, idx) => {
            const start = PLAY_START_OFFSET[play.seat];
            const cluster = CROSS_CLUSTER_POS[play.seat];
            const isWinning =
              trickResolution !== null && trickResolution.winningCardId === play.card.id;
            const isSweeping = Boolean(trickResolution?.sweeping);
            const sweepDest =
              isSweeping && trickResolution
                ? SWEEP_TO_WINNER[trickResolution.winnerSeat]
                : null;

            return (
              <motion.div
                key={play.card.id}
                initial={{
                  x: start.x,
                  y: start.y,
                  rotate: start.rotate,
                  scale: 0.86,
                  opacity: 0,
                }}
                animate={
                  sweepDest
                    ? {
                        x: sweepDest.x,
                        y: sweepDest.y,
                        rotate: 0,
                        scale: 0.5,
                        opacity: 0,
                      }
                    : {
                        x: cluster.x,
                        y: cluster.y,
                        rotate: cluster.rotate,
                        scale: isWinning ? 1.07 : 1,
                        opacity: 1,
                      }
                }
                exit={{ opacity: 0, scale: 0.5 }}
                transition={{
                  duration: sweepDest ? 0.38 : 0.24,
                  ease: [0.16, 1, 0.3, 1],
                }}
                style={{ zIndex: isWinning ? 30 : 12 + idx }}
                className="absolute w-14 h-20 sm:w-16 sm:h-[90px] will-change-transform"
              >
                <PlayingCard
                  card={play.card}
                  selected={isWinning}
                  highlightGold={isWinning}
                  compact
                  className="w-full h-full"
                />
              </motion.div>
            );
          })}
        </AnimatePresence>

        {/* Floating "+1 [Team Name]" Pop Badge on Sweep */}
        <AnimatePresence>
          {trickResolution?.sweeping && (
            <motion.div
              key={`score-pop-${trickResolution.winningCardId}`}
              initial={{ opacity: 0, scale: 0.7, y: 6 }}
              animate={{ opacity: 1, scale: 1.08, y: -14 }}
              exit={{ opacity: 0, scale: 0.9, y: -28 }}
              transition={{ duration: 0.32, ease: [0.16, 1, 0.3, 1] }}
              className={`pointer-events-none absolute z-40 px-3.5 py-1.5 rounded-full font-black text-xs sm:text-sm shadow-2xl border-2 whitespace-nowrap max-w-[210px] truncate tabular-nums ${
                trickResolution.winningTeam === ('X' as TeamId)
                  ? 'bg-[#FFF5D0] text-[#2B1703] border-[#E7BD4B]'
                  : 'bg-[#0C261B] text-[#F5F2E9] border-[#78A68E]'
              }`}
            >
              +1 {state.teamNames[trickResolution.winningTeam]}
            </motion.div>
          )}
        </AnimatePresence>
      </div>

      {/* Dedicated "লুকানো তুরুপ" Slot (neatly offset so it never blocks the center cross-cluster) */}
      <div
        className={`absolute z-25 flex flex-col items-center transition-all duration-200 ${
          trump.revealStage === 'flipping'
            ? 'left-1/2 top-1/2 -translate-x-1/2 -translate-y-1/2 z-40'
            : 'right-2 sm:right-6 top-1/2 -translate-y-1/2'
        }`}
      >
        {trump.hiddenCard && trump.cardInCenterSlot ? (
          <motion.div
            key={trump.hiddenCard.id}
            initial={{
              x: hideOriginOffset.x * 0.6,
              y: hideOriginOffset.y * 0.6,
              scale: 0.9,
              opacity: 0,
            }}
            animate={
              glideBackTarget
                ? {
                    x: glideBackTarget.x,
                    y: glideBackTarget.y,
                    scale: 0.62,
                    opacity: 0,
                  }
                : {
                    x: 0,
                    y: 0,
                    scale: trump.revealStage === 'flipping' ? 1.24 : 1,
                    opacity: 1,
                  }
            }
            transition={{ duration: 0.36, ease: [0.16, 1, 0.3, 1] }}
            className="relative dak-flip-perspective w-11 h-[62px] sm:w-13 sm:h-[74px] will-change-transform"
          >
            {/* Golden Pulse Glow during 3D Show Trump Flip */}
            {trump.revealStage === 'flipping' && (
              <motion.div
                initial={{ opacity: 0.4, scale: 0.85 }}
                animate={{ opacity: [0.5, 1, 0.6], scale: [0.95, 1.38, 1.18] }}
                transition={{ duration: 0.62, ease: 'easeOut' }}
                className="pointer-events-none absolute -inset-3 rounded-2xl bg-[#F6D365]/45 blur-md"
                aria-hidden="true"
              />
            )}

            {/* 3D Y-Axis Flipping Card Container (rotateY 0 -> 180deg) */}
            <motion.div
              animate={{ rotateY: isCardFlippedFaceUp ? 180 : 0 }}
              transition={{ duration: 0.42, ease: [0.16, 1, 0.3, 1] }}
              className="relative w-full h-full dak-flip-inner"
            >
              {/* Front side in 3D space: Face-Down Ornate Back */}
              <div className="absolute inset-0 dak-flip-face">
                <PlayingCard
                  faceDown
                  highlightGold
                  compact
                  className="w-full h-full"
                  onClick={
                    canHumanPeek ? () => setPeekingOwnTrump((p) => !p) : undefined
                  }
                  ariaLabel={canHumanPeek ? 'আপনার লুকানো তুরুপ দেখুন' : 'লুকানো তুরুপ'}
                />
              </div>

              {/* Back side in 3D space (rotated 180deg): Revealed Card Face */}
              <div className="absolute inset-0 dak-flip-face dak-flip-back">
                <PlayingCard
                  card={trump.hiddenCard}
                  highlightGold
                  selected
                  compact
                  className="w-full h-full"
                  onClick={
                    canHumanPeek ? () => setPeekingOwnTrump((p) => !p) : undefined
                  }
                  ariaLabel={`তুরুপ: ${formatCardLabelBn(trump.hiddenCard)}`}
                />
              </div>
            </motion.div>
          </motion.div>
        ) : trump.isRevealed && revealedSuitMeta ? (
          /* Compact Active Trump Emblem once card glides back to bidder */
          <motion.div
            initial={{ opacity: 0, scale: 0.82 }}
            animate={{ opacity: 1, scale: 1 }}
            className="w-11 h-12 sm:w-12 sm:h-13 rounded-xl bg-[#071D12]/88 border border-[#E7BD4B]/55 shadow-lg flex flex-col items-center justify-center leading-none"
            title={`তুরুপ: ${revealedSuitMeta.nameBn}`}
          >
            <span
              className={`text-xl sm:text-2xl leading-none ${
                revealedSuitMeta.isRed ? 'text-[#F87171]' : 'text-[#FFFFFF]'
              }`}
            >
              {revealedSuitMeta.symbol}
            </span>
            <span className="mt-0.5 text-[8px] font-bold text-[#F3CE67]">তুরুপ</span>
          </motion.div>
        ) : (
          /* Dashed Empty Slot before Phase 3 */
          <div
            className={`w-11 h-[62px] sm:w-13 sm:h-[74px] rounded-lg flex flex-col items-center justify-center text-center transition-all duration-200 ${
              isHumanHideTrumpTurn
                ? 'border-2 border-dashed border-[#F8D66D] bg-[#F8D66D]/16 shadow-[0_0_20px_rgba(248,214,109,0.34)]'
                : 'border border-dashed border-[#E7BD4B]/32 bg-black/20'
            }`}
          >
            <span className="text-[9px] font-bold text-[#F2D172] leading-tight">লুকানো</span>
            <span className="text-[9px] font-bold text-[#F2D172] leading-tight">তুরুপ</span>
          </div>
        )}

        {/* Caption / Private Bidder Peek Toggle */}
        {!trump.isRevealed && trump.hiddenCard && trump.hiddenBy && (
          <div className="mt-1">
            {canHumanPeek ? (
              <button
                type="button"
                onClick={() => setPeekingOwnTrump((p) => !p)}
                className="px-2 py-0.5 rounded-full bg-black/55 border border-[#E7BD4B]/45 inline-flex items-center gap-1 text-[10px] font-bold text-[#F8D66D] cursor-pointer"
              >
                {peekingOwnTrump ? (
                  <>
                    <EyeOff className="w-2.5 h-2.5" />
                    <span>লুকান</span>
                  </>
                ) : (
                  <>
                    <Eye className="w-2.5 h-2.5" />
                    <span>দেখুন</span>
                  </>
                )}
              </button>
            ) : (
              <span className="px-2 py-0.5 rounded-full bg-black/55 border border-white/10 text-[9px] sm:text-[10px] font-semibold text-[#F2D172] whitespace-nowrap max-w-[116px] truncate block">
                {state.playerNames[trump.hiddenBy]} · তুরুপ
              </span>
            )}
          </div>
        )}
      </div>
    </div>
  );
};
