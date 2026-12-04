import React, { useRef } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Send } from 'lucide-react';
import { useLanguage } from '../engine/i18n';
import { PeerConnectionStatus } from '../engine/networkManager';
import { PlayerProfile } from '../engine/profileStorage';
import { BidEntry, Card } from '../engine/types';
import { AvatarPortrait, BidSpeechBubble, DealerBadge, SeatTurnTimerProps } from './PlayerSeat';
import { PlayingCard } from './PlayingCard';
import { ChatReactionBubble, QuickChatWidget } from './TableExtras';

interface PlayerHandProps {
  profile: PlayerProfile;
  playerName: string;
  cards: Card[];
  selectedCardId: string | null;
  hasHiddenTrumpInSlot: boolean;
  isDealer: boolean;
  isActiveTurn: boolean;
  isHumanHideTrumpTurn: boolean;
  isHumanTrickTurn: boolean;
  legalCardIds: Set<string>;
  isHighestBidder: boolean;
  teamTricksWon: number;
  teamTarget: number | null;
  scorePulseId: number | null;
  bidEntry?: BidEntry;
  showBidBubble: boolean;
  turnTimer?: SeatTurnTimerProps | null;
  connectionStatus?: PeerConnectionStatus | null;
  reaction?: { id: number; text: string } | null;
  onCardClick: (card: Card) => void;
  onSwipePlayCard: (card: Card) => void;
  onConfirmPlaySelected: (cardId: string) => void;
  onSendReaction: (text: string) => void;
}

export const PlayerHand: React.FC<PlayerHandProps> = ({
  profile,
  playerName,
  cards,
  selectedCardId,
  isDealer,
  isActiveTurn,
  isHumanHideTrumpTurn,
  isHumanTrickTurn,
  legalCardIds,
  isHighestBidder,
  teamTricksWon,
  teamTarget,
  scorePulseId,
  bidEntry,
  showBidBubble,
  turnTimer = null,
  connectionStatus = null,
  reaction = null,
  onCardClick,
  onSwipePlayCard,
  onConfirmPlaySelected,
  onSendReaction,
}) => {
  const { formatCard, localizeDefaultName } = useLanguage();
  const lastDragEndAtRef = useRef<number>(0);

  const count = cards.length;
  const cardsDealt = count > 0;
  const selectedCard = cards.find((c) => c.id === selectedCardId) ?? null;
  const selectedIsLegalForTrick =
    isHumanTrickTurn && selectedCard !== null && legalCardIds.has(selectedCard.id);

  // Adaptive horizontal overlap so 5-card and 13-card hands stay clear of the bottom-left user pill
  const overlapClass =
    count <= 5
      ? '-ml-1 sm:-ml-0.5'
      : count <= 9
        ? '-ml-[18px] sm:-ml-[14px]'
        : '-ml-[26px] sm:-ml-[20px] md:-ml-[14px] lg:-ml-[10px]';

  const showYourTurnPill = isActiveTurn && !isHumanHideTrumpTurn && !showBidBubble;

  return (
    <section
      className="pointer-events-none fixed inset-x-0 bottom-0 z-30 safe-x"
      aria-label="Your Hand"
    >
      {/* Bottom-Left: Compact User Pill + minimal YOUR TURN indicator when active */}
      <div
        className="pointer-events-auto fixed z-40 flex flex-col items-start"
        style={{
          left: 'max(8px, env(safe-area-inset-left))',
          bottom: 'max(14px, calc(env(safe-area-inset-bottom) + 8px))',
        }}
      >
        <ChatReactionBubble reaction={reaction} positionClass="mb-1.5 ml-0.5" />

        {showBidBubble && (
          <BidSpeechBubble
            bidEntry={bidEntry}
            isThinking={false}
            positionClass="mb-1.5 ml-0.5"
          />
        )}

        <AnimatePresence>
          {showYourTurnPill && (
            <motion.span
              key="your-turn-pill"
              initial={{ opacity: 0, y: 4, scale: 0.9 }}
              animate={{ opacity: 1, y: 0, scale: 1 }}
              exit={{ opacity: 0, y: 3, scale: 0.9 }}
              transition={{ duration: 0.16, ease: [0.16, 1, 0.3, 1] }}
              className="mb-1 ml-1 px-2 py-[2px] rounded-full bg-[#FACC15] text-[#261403] text-[8.5px] font-black uppercase tracking-wider shadow-[0_4px_12px_rgba(250,204,21,0.45)] whitespace-nowrap"
            >
              YOUR TURN
            </motion.span>
          )}
        </AnimatePresence>

        <motion.div
          key={scorePulseId ? `south-pulse-${scorePulseId}` : 'south-idle'}
          initial={scorePulseId ? { scale: 1.16 } : false}
          animate={{ scale: 1 }}
          transition={{ duration: 0.28 }}
          className={`inline-flex items-center justify-start gap-1.5 pl-1 pr-2.5 py-1 rounded-full bg-[#091D14]/94 border-[1.5px] shadow-[0_6px_14px_rgba(0,0,0,0.55)] backdrop-blur-xs tabular-nums max-w-[126px] sm:max-w-[148px] transition-all duration-200 ${
            isActiveTurn
              ? 'dak-active-turn-glow'
              : isHighestBidder
                ? 'border-[#D4AF37]/65'
                : 'border-[#D4AF37]/42'
          }`}
        >
          <div className="relative shrink-0 flex items-center justify-center">
            <AvatarPortrait
              seat="south"
              isActiveTurn={isActiveTurn}
              sizeClass="w-8 h-8"
              playerAvatarId={profile.avatarId}
              turnTimer={turnTimer}
              connectionStatus={connectionStatus}
            />
            {isDealer && <DealerBadge className="absolute -right-1.5 -top-1 z-20 w-4 h-4 text-[9px]" />}
          </div>
          <div className="flex flex-col justify-center leading-tight min-w-0">
            <span className="text-[10.5px] font-extrabold text-[#FFF6DC] truncate">
              {localizeDefaultName(playerName)}
            </span>
            {teamTarget !== null && (
              <span className="text-[9.5px] font-bold text-[#9ED0B6] truncate">
                {`${teamTricksWon}/${teamTarget}`}
              </span>
            )}
          </div>
        </motion.div>
      </div>

      {/* Bottom-Right: Play confirmation button (when lifted) + compact Quick Chat bubble */}
      <div
        className="pointer-events-auto fixed z-40 flex flex-col items-end gap-1.5"
        style={{
          right: 'max(10px, env(safe-area-inset-right))',
          bottom: 'max(14px, calc(env(safe-area-inset-bottom) + 8px))',
        }}
      >
        <AnimatePresence>
          {selectedIsLegalForTrick && selectedCard && (
            <motion.button
              key="confirm-play-pill"
              type="button"
              initial={{ opacity: 0, scale: 0.86, y: 4 }}
              animate={{ opacity: 1, scale: 1, y: 0 }}
              exit={{ opacity: 0, scale: 0.86 }}
              transition={{ duration: 0.14 }}
              onClick={() => onConfirmPlaySelected(selectedCard.id)}
              className="dak-gold-button h-8 px-3 rounded-full text-[11px] font-extrabold text-[#251403] inline-flex items-center gap-1 cursor-pointer whitespace-nowrap shadow-lg will-change-[transform,opacity]"
            >
              <Send className="w-3 h-3" />
              <span>Play</span>
            </motion.button>
          )}
        </AnimatePresence>

        <QuickChatWidget onSendReaction={onSendReaction} />
      </div>

      {/* Centered Fanned Hand raised cleanly above bottom edge with zero clipped corners & Swipe-Up to Play */}
      {cardsDealt && (
        <div
          className="w-full flex items-end justify-center pt-4 overflow-visible px-[136px] sm:px-[156px]"
          style={{ paddingBottom: 'max(16px, calc(env(safe-area-inset-bottom) + 10px))' }}
        >
          <div className="pointer-events-auto flex items-end justify-center max-w-full">
            {cards.map((card, idx) => {
              const isSelected = card.id === selectedCardId;
              const isLegal = !isHumanTrickTurn || legalCardIds.has(card.id);
              const isPlayableNow = (isHumanTrickTurn && isLegal) || isHumanHideTrumpTurn;
              const isIllegalDimmed = isHumanTrickTurn && !isLegal;

              const mid = (count - 1) / 2;
              const offset = idx - mid;
              const spreadAngle = count <= 5 ? 2.4 : 1.15;
              const angle = offset * spreadAngle;
              const archY = Math.abs(offset) * (count <= 5 ? 1.5 : 0.7);

              return (
                <motion.div
                  key={card.id}
                  layout="position"
                  drag={isPlayableNow ? 'y' : false}
                  dragConstraints={{ top: -88, bottom: 0 }}
                  dragElastic={0.14}
                  dragSnapToOrigin
                  whileDrag={{ scale: 1.07, rotate: 0, zIndex: 60 }}
                  onDragEnd={(_, info) => {
                    if (Math.abs(info.offset.y) > 8) {
                      lastDragEndAtRef.current = Date.now();
                    }
                    if (isPlayableNow && (info.offset.y < -36 || info.velocity.y < -320)) {
                      onSwipePlayCard(card);
                    }
                  }}
                  initial={{ opacity: 0, y: -28, scale: 0.8 }}
                  animate={{
                    opacity: 1,
                    y: isSelected ? -14 : isIllegalDimmed ? archY + 4 : archY,
                    scale: isSelected ? 1.04 : 1,
                    rotate: isSelected ? 0 : angle,
                  }}
                  whileHover={
                    isPlayableNow && !isSelected
                      ? { y: -12, scale: 1.04, rotate: 0 }
                      : undefined
                  }
                  transition={{ duration: 0.16, ease: [0.16, 1, 0.3, 1] }}
                  className={`relative first:ml-0 ${overlapClass} will-change-[transform,opacity] ${
                    isPlayableNow ? 'touch-none' : ''
                  }`}
                  style={{ zIndex: isSelected ? 45 : idx + 1 }}
                >
                  <PlayingCard
                    card={card}
                    selected={isSelected}
                    dimmed={isIllegalDimmed}
                    disabled={isIllegalDimmed}
                    highlightGold={isSelected || isHumanHideTrumpTurn}
                    className="h-[clamp(72px,21vh,102px)] aspect-[5/7] w-auto"
                    onClick={
                      isIllegalDimmed
                        ? undefined
                        : () => {
                            if (Date.now() - lastDragEndAtRef.current < 220) return;
                            onCardClick(card);
                          }
                    }
                    ariaLabel={formatCard(card)}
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
