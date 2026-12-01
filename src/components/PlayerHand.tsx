import React from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Eye, Send } from 'lucide-react';
import { formatCardLabelBn, SUIT_INFO } from '../engine/deck';
import { PlayerProfile } from '../engine/profileStorage';
import { BidEntry, Card, Suit } from '../engine/types';
import { AvatarPortrait, BidSpeechBubble, DealerBadge } from './PlayerSeat';
import { PlayingCard } from './PlayingCard';

interface PlayerHandProps {
  profile: PlayerProfile;
  playerName: string;
  teamName: string;
  cards: Card[];
  selectedCardId: string | null;
  hasHiddenTrumpInSlot: boolean;
  isDealer: boolean;
  isActiveTurn: boolean;
  isHumanHideTrumpTurn: boolean;
  isHumanTrickTurn: boolean;
  legalCardIds: Set<string>;
  canShowTrump: boolean;
  leadSuit: Suit | null;
  isHighestBidder: boolean;
  teamTricksWon: number;
  teamTarget: number | null;
  scorePulseId: number | null;
  bidEntry?: BidEntry;
  showBidBubble: boolean;
  onCardClick: (card: Card) => void;
  onConfirmHideTrump: (cardId: string) => void;
  onConfirmPlaySelected: (cardId: string) => void;
  onShowTrump: () => void;
}

export const PlayerHand: React.FC<PlayerHandProps> = ({
  profile,
  playerName,
  teamName,
  cards,
  selectedCardId,
  hasHiddenTrumpInSlot,
  isDealer,
  isActiveTurn,
  isHumanHideTrumpTurn,
  isHumanTrickTurn,
  legalCardIds,
  canShowTrump,
  leadSuit,
  teamTricksWon,
  teamTarget,
  scorePulseId,
  bidEntry,
  showBidBubble,
  onCardClick,
  onConfirmHideTrump,
  onConfirmPlaySelected,
  onShowTrump,
}) => {
  const count = cards.length;
  const cardsDealt = count > 0;
  const selectedCard = cards.find((c) => c.id === selectedCardId) ?? null;
  const selectedIsLegalForTrick =
    isHumanTrickTurn && selectedCard !== null && legalCardIds.has(selectedCard.id);

  // Horizontal overlapping margins optimized for full-width landscape & portrait bottom edge
  const overlapClass =
    count <= 5
      ? '-ml-1.5 sm:-ml-1'
      : count <= 9
        ? '-ml-5 sm:-ml-3'
        : '-ml-[30px] sm:-ml-[20px] md:-ml-[14px] lg:-ml-[10px]';

  const cardSizeClass =
    count <= 5
      ? 'w-[64px] h-[90px] sm:w-[76px] sm:h-[108px]'
      : 'w-[58px] h-[82px] sm:w-[72px] sm:h-[102px] md:w-[78px] md:h-[110px]';

  const progressText =
    teamTarget !== null
      ? `${teamName}: ${teamTricksWon}/${teamTarget}`
      : hasHiddenTrumpInSlot
        ? `${count}+১ তাস`
        : `${count} তাস`;

  return (
    <section
      className="relative z-30 w-full flex flex-col items-center safe-bottom px-2 sm:px-4 pb-1.5 sm:pb-2.5"
      aria-label="আপনার হাতের তাস"
    >
      {/* Top Action Strip above Hand: Left "আপনার পালা" Pill + Right "তুরুপ দেখান" / Dealer Pill */}
      <div className="relative w-full max-w-3xl flex items-center justify-between gap-2 min-h-[34px] mb-1 px-1">
        {/* Left Cluster: Sleek Dark "আপনার পালা" Pill + Minimized Dealer/Progress Tag */}
        <div className="flex items-center gap-1.5 sm:gap-2 flex-wrap">
          <AnimatePresence>
            {isHumanTrickTurn && (
              <motion.div
                key="your-turn-pill"
                initial={{ opacity: 0, scale: 0.84, x: -8 }}
                animate={{ opacity: 1, scale: 1, x: 0 }}
                exit={{ opacity: 0, scale: 0.88, x: -6 }}
                transition={{ duration: 0.18, ease: [0.16, 1, 0.3, 1] }}
                className="px-3 py-1 rounded-full bg-[#071911]/92 border border-[#F6D365]/75 text-xs sm:text-sm font-extrabold text-[#FFF6D6] shadow-lg inline-flex items-center gap-1.5 whitespace-nowrap"
              >
                <span>আপনার পালা</span>
                {leadSuit && (
                  <span
                    className={`text-xs font-black ${
                      SUIT_INFO[leadSuit].isRed ? 'text-[#F87171]' : 'text-[#E2EFE8]'
                    }`}
                  >
                    · {SUIT_INFO[leadSuit].symbol}
                  </span>
                )}
              </motion.div>
            )}
          </AnimatePresence>

          {/* Quick-launch pill once a legal card is lifted (or tap card again to launch!) */}
          <AnimatePresence>
            {selectedIsLegalForTrick && selectedCard && (
              <motion.button
                key="confirm-play-pill"
                type="button"
                initial={{ opacity: 0, scale: 0.88 }}
                animate={{ opacity: 1, scale: 1 }}
                exit={{ opacity: 0, scale: 0.88 }}
                transition={{ duration: 0.14 }}
                onClick={() => onConfirmPlaySelected(selectedCard.id)}
                className="dak-gold-button h-8 px-3 rounded-full text-xs font-extrabold text-[#251403] inline-flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
              >
                <Send className="w-3.5 h-3.5" />
                <span>চাল দিন</span>
              </motion.button>
            )}
          </AnimatePresence>

          {/* Compact Bottom Avatar + Sleek Dark Username Pill & Custom Team Progress once Cards Arrive */}
          {cardsDealt && (
            <motion.div
              key={scorePulseId ? `south-pulse-${scorePulseId}` : 'south-idle'}
              initial={scorePulseId ? { scale: 1.2 } : false}
              animate={{ scale: 1 }}
              transition={{ duration: 0.34 }}
              className="inline-flex items-center gap-1.5 pl-1 pr-2.5 py-0.5 rounded-full bg-[#120A06]/90 border border-[#D4AF37]/42 text-[11px] font-bold text-[#FFF6DC] tabular-nums shadow-md max-w-[235px] sm:max-w-[300px]"
            >
              <AvatarPortrait
                seat="south"
                isActiveTurn={isActiveTurn}
                sizeClass="w-6 h-6"
                playerAvatarId={profile.avatarId}
              />
              {isDealer && <DealerBadge className="w-4.5 h-4.5 text-[9px]" />}
              <span className="font-extrabold text-[#FFF6DC] truncate max-w-[82px] sm:max-w-[110px]">
                {playerName}
              </span>
              <span className="text-white/30" aria-hidden="true">
                ·
              </span>
              <span className="text-[#E6F3EC] truncate">{progressText}</span>
            </motion.div>
          )}
        </div>

        {/* Center/Floating Bid Speech Bubble for South during Bidding */}
        {showBidBubble && (
          <BidSpeechBubble
            playerName={playerName}
            bidEntry={bidEntry}
            isThinking={false}
            positionClass="absolute left-1/2 -translate-x-1/2 -top-2"
          />
        )}

        {/* Right Cluster: Prominent "তুরুপ দেখান" (Show Trump) Button */}
        <div className="flex items-center justify-end">
          <AnimatePresence>
            {canShowTrump && (
              <motion.button
                key="show-trump-btn"
                type="button"
                initial={{ opacity: 0, scale: 0.88, y: 6 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                exit={{ opacity: 0, scale: 0.9 }}
                transition={{ duration: 0.18, ease: [0.16, 1, 0.3, 1] }}
                onClick={onShowTrump}
                className="dak-gold-button h-9 sm:h-10 px-4 rounded-full inline-flex items-center gap-1.5 text-xs sm:text-sm font-extrabold text-[#261403] shadow-xl cursor-pointer hover:brightness-105 whitespace-nowrap"
              >
                <Eye className="w-4 h-4" />
                <span>তুরুপ দেখান</span>
              </motion.button>
            )}
          </AnimatePresence>
        </div>
      </div>

      {/* Phase 3 Hide Trump Confirmation Bar */}
      <AnimatePresence>
        {isHumanHideTrumpTurn && (
          <motion.div
            key="hide-trump-confirm"
            initial={{ opacity: 0, y: 8 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: 6 }}
            className="mb-1.5 w-full max-w-md px-3 py-1.5 rounded-xl bg-[#071C12]/95 border border-[#F6D365]/65 shadow-xl flex items-center justify-between gap-2.5"
          >
            <div className="min-w-0">
              <span className="block text-[10px] text-[#9CC2AE] font-semibold">
                লুকানো তুরুপ নির্বাচন
              </span>
              <span className="block text-xs sm:text-sm font-bold text-[#FFF6DC] truncate">
                {selectedCard
                  ? formatCardLabelBn(selectedCard)
                  : '১টি তাস বেছে তুরুপ হিসেবে লুকান'}
              </span>
            </div>
            <button
              type="button"
              disabled={!selectedCard}
              onClick={() => selectedCard && onConfirmHideTrump(selectedCard.id)}
              className={`h-9 px-4 rounded-lg text-xs sm:text-sm font-extrabold whitespace-nowrap shrink-0 transition-all ${
                selectedCard
                  ? 'dak-gold-button text-[#251503] cursor-pointer hover:brightness-105'
                  : 'bg-[#0E3122] text-[#5B816F] border border-white/10 cursor-not-allowed'
              }`}
            >
              তুরুপ লুকান
            </button>
          </motion.div>
        )}
      </AnimatePresence>

      {/* Bottom Avatar (Visible before deal; smoothly hides/minimizes once cards arrive for max hand width!) */}
      <AnimatePresence>
        {!cardsDealt && (
          <motion.div
            key="south-rim-avatar"
            initial={{ opacity: 0, scale: 0.85 }}
            animate={{ opacity: 1, scale: 1 }}
            exit={{ opacity: 0, scale: 0.6, y: 18 }}
            transition={{ duration: 0.22 }}
            className="flex flex-col items-center my-1"
          >
            <div className="relative">
              <AvatarPortrait
                seat="south"
                isActiveTurn={isActiveTurn}
                playerAvatarId={profile.avatarId}
              />
              {isDealer && <DealerBadge className="absolute -right-2.5 -top-1 z-20" />}
            </div>
            <span className="-mt-2 z-10 px-2.5 py-0.5 rounded-full bg-[#120A06]/94 border border-[#D4AF37]/50 text-[10px] sm:text-[11px] font-extrabold text-[#FFF6DC] max-w-[200px] truncate">
              {playerName} · {progressText}
            </span>
          </motion.div>
        )}
      </AnimatePresence>

      {/* Full-Width Horizontally Fanned Hand with Smart Dimming (brightness 0.45) & Tap-Lift (-18px scale 1.04) */}
      {cardsDealt && (
        <div className="w-full flex items-end justify-center pt-5 pb-0.5 overflow-visible">
          <div className="flex items-end justify-center max-w-full px-1">
            {cards.map((card, idx) => {
              const isSelected = card.id === selectedCardId;
              const isLegal = !isHumanTrickTurn || legalCardIds.has(card.id);
              const isPlayableNow = isHumanTrickTurn && isLegal;
              const isIllegalDimmed = isHumanTrickTurn && !isLegal;

              const mid = (count - 1) / 2;
              const offset = idx - mid;
              const spreadAngle = count <= 5 ? 2.6 : 1.35;
              const angle = offset * spreadAngle;
              const archY = Math.abs(offset) * (count <= 5 ? 1.8 : 0.85);

              return (
                <motion.div
                  key={card.id}
                  layout="position"
                  initial={{ opacity: 0, y: -32, scale: 0.78 }}
                  animate={{
                    opacity: 1,
                    y: isSelected ? -18 : isIllegalDimmed ? archY + 6 : archY,
                    scale: isSelected ? 1.04 : 1,
                    rotate: isSelected ? 0 : angle,
                  }}
                  whileHover={
                    isPlayableNow && !isSelected
                      ? { y: -18, scale: 1.04, rotate: 0 }
                      : undefined
                  }
                  transition={{ duration: 0.16, ease: [0.16, 1, 0.3, 1] }}
                  className={`relative first:ml-0 ${overlapClass} will-change-transform`}
                  style={{ zIndex: isSelected ? 45 : idx + 1 }}
                >
                  <PlayingCard
                    card={card}
                    selected={isSelected}
                    dimmed={isIllegalDimmed}
                    disabled={isIllegalDimmed}
                    highlightGold={isSelected || (isHumanHideTrumpTurn && isSelected)}
                    className={cardSizeClass}
                    onClick={isIllegalDimmed ? undefined : () => onCardClick(card)}
                    ariaLabel={formatCardLabelBn(card)}
                  />
                </motion.div>
              );
            })}
          </div>
        </div>
      )}
    </section>
  );
};
