import React, { useEffect, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Eye, EyeOff } from 'lucide-react';
import { SUIT_INFO } from '../engine/deck';
import { useLanguage } from '../engine/i18n';
import { determineTrickWinner } from '../engine/playAi';
import { DakGameState, SeatId } from '../engine/types';
import { PlayingCard } from './PlayingCard';

interface TableCenterProps {
  state: DakGameState;
  isHumanHideTrumpTurn: boolean;
  canShowTrump?: boolean;
  onShowTrump?: () => void;
}

/**
 * Rapid flying deal target coordinates (GPU translate3d from center deck to each seat edge).
 */
const DEAL_FLIGHT_TARGET: Record<SeatId, { x: number; y: number }> = {
  north: { x: 0, y: -95 },
  south: { x: 0, y: 110 },
  west: { x: -165, y: 0 },
  east: { x: 165, y: 0 },
};

/**
 * Origin pixel coordinates for cards gliding smoothly from each player's seat into the center cross-cluster.
 */
const PLAY_START_OFFSET: Record<SeatId, { x: number; y: number; rotate: number }> = {
  north: { x: 0, y: -96, rotate: -10 },
  south: { x: 0, y: 110, rotate: 8 },
  west: { x: -165, y: 0, rotate: -14 },
  east: { x: 165, y: 0, rotate: 14 },
};

/**
 * Pixel origin offsets used for trump hide glide animations.
 */
const HIDE_ORIGIN_PX: Record<SeatId, { x: number; y: number }> = {
  north: { x: 0, y: -92 },
  south: { x: 0, y: 112 },
  west: { x: -150, y: 0 },
  east: { x: 150, y: 0 },
};

/**
 * Clean, non-overlapping 4-card Cross/Plus formation using exact fixed pixel offsets from dead center
 * on 54px x 76px cards (anchored via left-1/2 top-1/2 -ml-[27px] -mt-[38px] === translate(-50%, -50%)).
 */
const CROSS_CLUSTER_POS: Record<
  SeatId,
  { x: number; y: number; rotate: number; zIndex: number }
> = {
  north: { x: 0, y: -34, rotate: -2, zIndex: 1 },
  west: { x: -58, y: 0, rotate: -5, zIndex: 2 },
  east: { x: 58, y: 0, rotate: 5, zIndex: 3 },
  south: { x: 0, y: 34, rotate: 2, zIndex: 4 },
};

/**
 * Pixel sweep destinations for collapsed 4-card trick wins toward the winning player's avatar.
 */
const SWEEP_CARD_TO_WINNER: Record<SeatId, { x: number; y: number }> = {
  north: { x: 0, y: -110 },
  south: { x: 0, y: 120 },
  west: { x: -185, y: 0 },
  east: { x: 185, y: 0 },
};

/**
 * Pixel target coordinates for returning the revealed hidden trump card to the bidder's hand.
 */
const SWEEP_TO_WINNER: Record<SeatId, { x: number; y: number }> = {
  north: { x: 0, y: -98 },
  south: { x: 0, y: 115 },
  west: { x: -165, y: 0 },
  east: { x: 165, y: 0 },
};

/**
 * Subtle low-opacity "Q K A" playing cards watermark embedded in the center of the emerald felt.
 */
const FeltQkaWatermark: React.FC = () => (
  <svg
    viewBox="0 0 210 132"
    className="pointer-events-none select-none w-36 sm:w-48 h-auto opacity-[0.095]"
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

export const TableCenter: React.FC<TableCenterProps> = ({ state }) => {
  const { localizeDefaultName } = useLanguage();
  const {
    trump,
    currentTrickPlays,
    remainingDeck,
    dealFlights,
    phase,
    trickResolution,
  } = state;

  const isDealing =
    phase === 'DEALING_WAVE_1' ||
    phase === 'DEALING_WAVE_2' ||
    phase === 'DEALING_PAUSE' ||
    phase === 'DEALING_WAVE_3';

  const hideOriginOffset = trump.hiddenBy
    ? HIDE_ORIGIN_PX[trump.hiddenBy]
    : { x: 0, y: 60 };

  const isCenterTrumpRevealing =
    trump.isRevealed &&
    trump.hiddenCard !== null &&
    (trump.revealStage === 'flipping' || trump.revealStage === 'gliding_back');

  const centerRevealGlideTarget =
    trump.revealStage === 'gliding_back' && trump.hiddenBy
      ? SWEEP_TO_WINNER[trump.hiddenBy]
      : null;

  const activeTrumpSuit = trump.isRevealed ? trump.suit : null;
  const liveWinningPlay =
    currentTrickPlays.length > 0
      ? determineTrickWinner(currentTrickPlays, activeTrumpSuit)
      : null;
  const activeWinningCardId =
    trickResolution?.winningCardId ?? liveWinningPlay?.card.id ?? null;

  return (
    <div className="relative flex items-center justify-center w-full h-full min-h-0">
      {/* Subtle Low-Opacity Q K A Playing Cards Watermark in Dead Center */}
      <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
        <FeltQkaWatermark />
      </div>

      {/* Central Dealing Deck Stack & Rapid Spinning Flying Deal Cards (5 -> 4 -> 4) */}
      <div className="pointer-events-none absolute inset-0 z-20 flex items-center justify-center">
        <AnimatePresence>
          {isDealing && remainingDeck.length > 0 && (
            <motion.div
              key="central-deal-stack"
              initial={{ opacity: 0, scale: 0.88 }}
              animate={{ opacity: 1, scale: 1 }}
              exit={{ opacity: 0, scale: 0.85 }}
              transition={{ duration: 0.18 }}
              className="relative flex flex-col items-center justify-center"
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
                      className="pointer-events-none absolute inset-0 z-30 will-change-[transform,opacity]"
                    >
                      <PlayingCard faceDown compact />
                    </motion.div>
                  );
                })}
              </div>
            </motion.div>
          )}
        </AnimatePresence>
      </div>

      {/* Center 4-Card Non-Overlapping Spaced Cross / Plus Cluster (54px x 76px) with Live Winning Card Highlight */}
      <div className="pointer-events-none absolute inset-0 z-20">
        <AnimatePresence>
          {currentTrickPlays.map((play) => {
            const start = PLAY_START_OFFSET[play.seat];
            const cluster = CROSS_CLUSTER_POS[play.seat];
            const isSweeping = Boolean(trickResolution?.sweeping);
            const isWinning = !isSweeping && activeWinningCardId === play.card.id;
            const sweepDest =
              isSweeping && trickResolution
                ? SWEEP_CARD_TO_WINNER[trickResolution.winnerSeat]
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
                        scale: isWinning ? 1.06 : 1,
                        opacity: 1,
                      }
                }
                exit={{ opacity: 0, scale: 0.5 }}
                transition={{
                  duration: sweepDest ? 0.38 : 0.24,
                  ease: [0.16, 1, 0.3, 1],
                }}
                style={{ zIndex: isWinning ? 8 : cluster.zIndex }}
                className="absolute left-1/2 top-1/2 -ml-[27px] -mt-[38px] w-[54px] h-[76px] will-change-[transform,opacity]"
              >
                {/* Floating Golden Crown Badge on top edge of currently winning card */}
                <AnimatePresence>
                  {isWinning && (
                    <motion.span
                      key={`live-crown-${play.card.id}`}
                      initial={{ opacity: 0, scale: 0.4, y: 4 }}
                      animate={{ opacity: 1, scale: 1, y: 0 }}
                      exit={{ opacity: 0, scale: 0.4, y: 2 }}
                      transition={{ type: 'spring', stiffness: 520, damping: 24 }}
                      className="pointer-events-none absolute -top-3 left-1/2 -translate-x-1/2 z-30 inline-flex items-center justify-center w-[19px] h-[19px] rounded-full bg-[#1C1202]/95 border border-[#FACC15] shadow-[0_2px_10px_rgba(250,204,21,0.85)] text-[10px] leading-none"
                      aria-hidden="true"
                    >
                      👑
                    </motion.span>
                  )}
                </AnimatePresence>

                <div
                  className={`w-full h-full rounded-[9px] transition-all duration-200 ${
                    isWinning
                      ? 'border-[2.5px] border-[#FACC15] shadow-[0_0_16px_rgba(250,204,21,0.85),0_6px_14px_rgba(0,0,0,0.45)]'
                      : ''
                  }`}
                >
                  <PlayingCard
                    card={play.card}
                    selected={isWinning}
                    highlightGold={isWinning}
                    compact
                    className="w-full h-full"
                  />
                </div>
              </motion.div>
            );
          })}
        </AnimatePresence>

        {/* Crisp White/Emerald "+1 [Winning Team Name]" Floating Pill Badge dead-center over 4 cards for 600ms BEFORE sweep */}
        <div className="pointer-events-none absolute inset-0 z-40 flex items-center justify-center">
          <AnimatePresence>
            {trickResolution && !trickResolution.sweeping && (
              <motion.div
                key={`score-pop-${trickResolution.winningCardId}`}
                initial={{ opacity: 0, scale: 0.6 }}
                animate={{ opacity: 1, scale: 1 }}
                exit={{ opacity: 0, scale: 0.85, y: -12 }}
                transition={{ type: 'spring', stiffness: 460, damping: 24 }}
                className="px-3.5 py-1 rounded-full font-black text-xs sm:text-sm whitespace-nowrap max-w-[220px] truncate tabular-nums bg-gradient-to-b from-[#FFFFFF] to-[#ECFDF5] text-[#064E3B] border-2 border-[#10B981] shadow-[0_10px_28px_rgba(0,0,0,0.6),0_0_16px_rgba(16,185,129,0.45)]"
              >
                +1 {localizeDefaultName(state.teamNames[trickResolution.winningTeam])}
              </motion.div>
            )}
          </AnimatePresence>
        </div>

        {/* Center 3D Trump Reveal Card Flip & Return-to-Bidder Animation (decoupled from persistent Top-Left Badge) */}
        <div className="pointer-events-none absolute inset-0 z-45 flex items-center justify-center">
          <AnimatePresence>
            {isCenterTrumpRevealing && trump.hiddenCard && (
              <motion.div
                key={`center-trump-reveal-${trump.hiddenCard.id}`}
                initial={{ x: -160, y: -90, scale: 0.72, opacity: 0 }}
                animate={
                  centerRevealGlideTarget
                    ? {
                        x: centerRevealGlideTarget.x,
                        y: centerRevealGlideTarget.y,
                        scale: 0.56,
                        opacity: 0,
                      }
                    : {
                        x: 0,
                        y: 0,
                        scale: 1.12,
                        opacity: 1,
                      }
                }
                exit={{ opacity: 0, scale: 0.5 }}
                transition={{ duration: 0.34, ease: [0.16, 1, 0.3, 1] }}
                className="relative dak-flip-perspective w-[54px] h-[76px] will-change-[transform,opacity]"
              >
                <motion.div
                  initial={{ opacity: 0.4, scale: 0.85 }}
                  animate={{ opacity: [0.5, 1, 0.55], scale: [0.95, 1.38, 1.15] }}
                  transition={{ duration: 0.62, ease: 'easeOut' }}
                  className="pointer-events-none absolute -inset-3 rounded-2xl bg-[#F6D365]/45 blur-md will-change-[transform,opacity]"
                  aria-hidden="true"
                />
                <div className="relative w-full h-full dak-flip-inner dak-flip-reveal-animate">
                  <div className="pointer-events-none absolute inset-0 dak-flip-face dak-flip-front">
                    <PlayingCard faceDown blueLocked highlightGold compact className="w-full h-full" />
                  </div>
                  <div className="pointer-events-none absolute inset-0 dak-flip-face dak-flip-back">
                    <PlayingCard card={trump.hiddenCard} highlightGold selected compact className="w-full h-full" />
                  </div>
                </div>
              </motion.div>
            )}
          </AnimatePresence>
        </div>

        {/* Gliding Blue Locked Card-Back Animation traveling from Bidder up toward Top-Left Hidden Trump Box */}
        <div className="pointer-events-none absolute inset-0 z-45 flex items-center justify-center">
          <AnimatePresence>
            {phase === 'HIDE_TRUMP' && trump.hiddenCard && trump.hiddenBy && (
              <motion.div
                key={`trump-hud-glide-${trump.hiddenCard.id}`}
                initial={{
                  x: hideOriginOffset.x * 0.7,
                  y: hideOriginOffset.y * 0.7,
                  scale: 0.95,
                  rotate: -6,
                  opacity: 1,
                }}
                animate={{
                  x: -180,
                  y: -125,
                  scale: 0.42,
                  rotate: 0,
                  opacity: 0,
                }}
                transition={{ duration: 0.56, ease: [0.16, 1, 0.3, 1] }}
                className="w-11 h-[62px] will-change-[transform,opacity]"
              >
                <PlayingCard faceDown blueLocked highlightGold compact className="w-full h-full" />
              </motion.div>
            )}
          </AnimatePresence>
        </div>
      </div>
    </div>
  );
};

/**
 * Persistent Top-Left Trump Slot rendered INSIDE the top-left inner curve of the green felt table
 * (mirroring the top-right Last-Trick & Scoreboard group, clear of `<` Back, mahogany rim, and Bot 1).
 * - While hidden: displays the locked blue card-back (`🔒`) + `👁 Show` button (when legal) or Peek for bidder.
 * - The moment trump is revealed (by any player or bot): renders a crisp face-up mini replica of the exact
 *   card that was hidden as trump (e.g., A♣, K♥, 7♠) + golden "TRUMP" micro-tag permanently until round ends.
 */
export const HiddenTrumpSlot: React.FC<TableCenterProps> = ({
  state,
  isHumanHideTrumpTurn,
  canShowTrump = false,
  onShowTrump,
}) => {
  const { formatCard } = useLanguage();
  const { trump } = state;
  const [peekingOwnTrump, setPeekingOwnTrump] = useState(false);
  const [seenHiddenCardId, setSeenHiddenCardId] = useState<string | null>(() =>
    trump.hiddenCard && !trump.isRevealed ? trump.hiddenCard.id : null
  );

  useEffect(() => {
    setPeekingOwnTrump(false);
  }, [trump.hiddenCard?.id, trump.isRevealed]);

  useEffect(() => {
    if (trump.hiddenCard && !trump.isRevealed) {
      setSeenHiddenCardId(trump.hiddenCard.id);
    } else if (!trump.hiddenCard) {
      setSeenHiddenCardId(null);
    }
  }, [trump.hiddenCard, trump.isRevealed]);

  const resolvedSuit = trump.suit ?? trump.hiddenCard?.suit ?? null;
  const revealedSuitMeta = resolvedSuit ? SUIT_INFO[resolvedSuit] : null;

  const canHumanPeek =
    !trump.isRevealed &&
    trump.hiddenCard !== null &&
    trump.hiddenBy === 'south' &&
    trump.cardInCenterSlot;

  const showCardFlipSlot = Boolean(
    trump.hiddenCard && (trump.isRevealed || trump.cardInCenterSlot)
  );
  const isFlipped = Boolean(trump.isRevealed || (canHumanPeek && peekingOwnTrump));
  const animateRevealOnMount = Boolean(
    trump.isRevealed &&
      trump.hiddenCard &&
      seenHiddenCardId !== trump.hiddenCard.id
  );

  const isVisible = Boolean(
    (trump.isRevealed && (trump.hiddenCard || revealedSuitMeta)) ||
      (trump.hiddenCard && trump.cardInCenterSlot) ||
      isHumanHideTrumpTurn
  );

  return (
    <div
      className={`absolute top-[12px] left-[54px] sm:top-[14px] sm:left-[68px] md:left-[88px] z-30 flex flex-col items-center transition-opacity duration-200 ${
        isVisible ? 'opacity-100' : 'pointer-events-none opacity-0'
      }`}
    >
      {showCardFlipSlot && trump.hiddenCard ? (
        /* Persistent 3D CSS-Transform Flip Card (Hidden Blue Lock <-> Exact Revealed Trump Card) */
        <div
          key={`trump-slot-${trump.hiddenCard.id}`}
          className="flex flex-col items-center select-none"
          title={
            trump.isRevealed
              ? `Trump: ${formatCard(trump.hiddenCard)}`
              : canHumanPeek
                ? 'Peek Hidden Trump'
                : 'Hidden Trump'
          }
          aria-label={
            trump.isRevealed
              ? `Revealed Trump Card: ${formatCard(trump.hiddenCard)}`
              : canHumanPeek
                ? 'Peek Hidden Trump'
                : 'Hidden Trump'
          }
        >
          <div className="relative dak-flip-perspective w-[40px] h-[56px] sm:w-[44px] sm:h-[62px]">
            <div
              className={`relative w-full h-full dak-flip-inner ${
                animateRevealOnMount
                  ? 'dak-flip-reveal-animate'
                  : isFlipped
                    ? 'dak-flip-flipped'
                    : ''
              }`}
            >
              {/* Front Face (0deg): Locked Blue Card Back */}
              <div
                className={`absolute inset-0 dak-flip-face dak-flip-front ${
                  isFlipped ? 'pointer-events-none' : ''
                }`}
              >
                <PlayingCard
                  faceDown
                  blueLocked
                  highlightGold
                  compact
                  className="w-full h-full"
                  onClick={
                    canHumanPeek ? () => setPeekingOwnTrump((p) => !p) : undefined
                  }
                  ariaLabel={canHumanPeek ? 'Peek Hidden Trump' : 'Hidden Trump'}
                />
              </div>

              {/* Back Face (180deg): Revealed Face-Up Trump Card */}
              <div
                className={`absolute inset-0 dak-flip-face dak-flip-back rounded-[8px] transition-shadow duration-300 ${
                  trump.isRevealed
                    ? 'border-[1.5px] border-[#FACC15]/90 shadow-[0_6px_16px_rgba(0,0,0,0.55),0_0_14px_rgba(250,204,21,0.45)] overflow-hidden'
                    : ''
                } ${!isFlipped ? 'pointer-events-none' : ''}`}
              >
                <PlayingCard
                  card={trump.hiddenCard}
                  highlightGold
                  selected
                  compact
                  className="w-full h-full"
                  onClick={
                    canHumanPeek ? () => setPeekingOwnTrump((p) => !p) : undefined
                  }
                  ariaLabel={`Trump: ${formatCard(trump.hiddenCard)}`}
                />
              </div>
            </div>
          </div>

          {trump.isRevealed && (
            <span className="mt-1 px-1.5 py-[1px] rounded-full bg-[#062114]/95 border border-[#FACC15]/80 text-[7.5px] font-black text-[#FDE047] uppercase tracking-[0.1em] leading-tight shadow-[0_2px_8px_rgba(0,0,0,0.5)]">
              TRUMP
            </span>
          )}
        </div>
      ) : trump.isRevealed && revealedSuitMeta ? (
        /* Fallback Suit Badge if card reference is absent */
        <motion.div
          key={`revealed-trump-${resolvedSuit}`}
          initial={{ opacity: 0, scale: 0.78 }}
          animate={{ opacity: 1, scale: 1 }}
          transition={{ type: 'spring', stiffness: 420, damping: 22 }}
          className="w-[44px] h-[52px] rounded-xl bg-[#062114]/95 border-[1.5px] border-[#FACC15]/85 shadow-[0_6px_18px_rgba(0,0,0,0.58),0_0_16px_rgba(250,204,21,0.36)] flex flex-col items-center justify-center leading-none select-none"
          title={`Trump: ${revealedSuitMeta.nameBn} (${revealedSuitMeta.symbol})`}
          aria-label={`Trump suit: ${revealedSuitMeta.nameBn}`}
        >
          <span
            className={`text-[22px] leading-none drop-shadow-[0_2px_4px_rgba(0,0,0,0.45)] ${
              revealedSuitMeta.isRed ? 'text-[#FF4D5E]' : 'text-[#FFFFFF]'
            }`}
            aria-hidden="true"
          >
            {revealedSuitMeta.symbol}
          </span>
          <span className="mt-1 text-[7.5px] font-black text-[#FDE047] uppercase tracking-[0.09em]">
            TRUMP
          </span>
        </motion.div>
      ) : isHumanHideTrumpTurn ? (
        /* Dashed Drop Target when user is actively picking Hidden Trump */
        <div className="w-[40px] h-[56px] sm:w-[44px] sm:h-[62px] rounded-lg flex flex-col items-center justify-center text-center transition-all duration-200 border-2 border-dashed border-[#F8D66D] bg-[#071D12]/80 shadow-[0_0_18px_rgba(248,214,109,0.34)]">
          <span className="text-[11px] leading-none" aria-hidden="true">
            🔒
          </span>
          <span className="mt-0.5 text-[7.5px] font-extrabold text-[#F2D172] uppercase leading-tight">
            TRUMP
          </span>
        </div>
      ) : null}

      {/* Compact Show Trump button (when legal) or Peek toggle for human bidder — no Bot owner label */}
      {!trump.isRevealed && trump.hiddenCard && trump.hiddenBy && (canShowTrump || canHumanPeek) && (
        <div className="mt-1 flex flex-col items-center">
          {canShowTrump && onShowTrump ? (
            <motion.button
              type="button"
              initial={{ opacity: 0, scale: 0.86, y: -2 }}
              animate={{ opacity: 1, scale: 1, y: 0 }}
              transition={{ duration: 0.16, ease: [0.16, 1, 0.3, 1] }}
              onClick={onShowTrump}
              className="dak-gold-button h-6 px-2 rounded-full inline-flex items-center gap-1 text-[9.5px] font-black text-[#261403] shadow-lg cursor-pointer hover:brightness-105 active:scale-95 whitespace-nowrap"
            >
              <Eye className="w-3 h-3" />
              <span>Show</span>
            </motion.button>
          ) : canHumanPeek ? (
            <button
              type="button"
              onClick={() => setPeekingOwnTrump((p) => !p)}
              className="px-1.5 py-0.5 rounded-full bg-[#061A11]/88 border border-[#E7BD4B]/50 inline-flex items-center gap-1 text-[8px] font-bold text-[#F8D66D] cursor-pointer shadow"
            >
              {peekingOwnTrump ? (
                <>
                  <EyeOff className="w-2.5 h-2.5" />
                  <span>Hide</span>
                </>
              ) : (
                <>
                  <Eye className="w-2.5 h-2.5" />
                  <span>Peek</span>
                </>
              )}
            </button>
          ) : null}
        </div>
      )}
    </div>
  );
};
