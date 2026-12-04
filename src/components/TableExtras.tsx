import React, { useEffect, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { History, MessageCircle, X } from 'lucide-react';
import { formatRank, SUIT_INFO } from '../engine/deck';
import { useLanguage } from '../engine/i18n';
import { LastTrickSnapshot, SeatId } from '../engine/types';

export const QUICK_CHAT_REACTIONS: { id: string; text: string; legacyBn?: string }[] = [
  { id: 'nice', text: 'Nice! 👏', legacyBn: 'ভালো চাল! 👏' },
  { id: 'hurry', text: 'Hurry! ⏳', legacyBn: 'তাড়াতাড়ি! ⏳' },
  { id: 'trump', text: 'Trump? 🃏', legacyBn: 'তুরুপ কই? 🃏' },
  { id: 'laugh', text: '😂' },
  { id: 'fire', text: '🔥' },
  { id: 'cool', text: '😎' },
];

/**
 * Floating 2.5s speech bubble next to a player's avatar when they send a quick reaction.
 */
export const ChatReactionBubble: React.FC<{
  reaction?: { id: number; text: string } | null;
  positionClass?: string;
}> = ({ reaction, positionClass = '' }) => {
  const displayText = reaction
    ? QUICK_CHAT_REACTIONS.find((r) => r.legacyBn === reaction.text)?.text ?? reaction.text
    : '';

  return (
    <AnimatePresence>
      {reaction && (
        <motion.div
          key={`react-${reaction.id}`}
          initial={{ opacity: 0, scale: 0.65, y: 6 }}
          animate={{ opacity: 1, scale: 1, y: 0 }}
          exit={{ opacity: 0, scale: 0.78, y: -4 }}
          transition={{ type: 'spring', stiffness: 460, damping: 24 }}
          className={`pointer-events-none z-50 px-2.5 py-1 rounded-2xl bg-[#072618]/96 border border-[#FACC15]/80 text-[#FEF9C3] text-[10.5px] font-extrabold whitespace-nowrap shadow-[0_8px_20px_rgba(0,0,0,0.58),0_0_10px_rgba(250,204,21,0.25)] will-change-[transform,opacity] ${positionClass}`}
        >
          {displayText}
        </motion.div>
      )}
    </AnimatePresence>
  );
};

interface LastTrickPopoverProps {
  lastTrick: LastTrickSnapshot | null;
  playerNames: Record<SeatId, string>;
}

/**
 * Compact circular History button placed beside the top-right Notepad scoreboard icon.
 * Disabled on Trick 1 (until at least 1 trick finishes). Tapping opens a compact floating card
 * displaying the 4 cards played in the previous trick with player names and golden winner highlight.
 */
export const LastTrickPopover: React.FC<LastTrickPopoverProps> = ({
  lastTrick,
  playerNames,
}) => {
  const { localizeDefaultName } = useLanguage();
  const [open, setOpen] = useState(false);
  const containerRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (!lastTrick && open) {
      setOpen(false);
    }
  }, [lastTrick, open]);

  useEffect(() => {
    if (!open) return;
    const onPointerDown = (ev: MouseEvent | TouchEvent) => {
      if (containerRef.current && !containerRef.current.contains(ev.target as Node)) {
        setOpen(false);
      }
    };
    document.addEventListener('mousedown', onPointerDown);
    document.addEventListener('touchstart', onPointerDown, { passive: true });
    return () => {
      document.removeEventListener('mousedown', onPointerDown);
      document.removeEventListener('touchstart', onPointerDown);
    };
  }, [open]);

  const disabled = !lastTrick;

  return (
    <div ref={containerRef} className="relative">
      <button
        type="button"
        disabled={disabled}
        onClick={() => setOpen((v) => !v)}
        aria-label="Last Trick"
        title={disabled ? 'Available after Trick 1' : 'Last Trick'}
        className={`w-7 h-7 sm:w-8 sm:h-8 rounded-full inline-flex items-center justify-center border shadow-lg transition-all ${
          disabled
            ? 'bg-black/38 border-white/25 text-white opacity-35 cursor-not-allowed'
            : open
              ? 'bg-[#14532D]/95 border-[#FACC15] text-[#FEF08A] shadow-[0_0_12px_rgba(250,204,21,0.38)] cursor-pointer'
              : 'bg-black/38 hover:bg-black/52 border-white/25 text-white opacity-90 hover:opacity-100 cursor-pointer active:scale-95'
        }`}
      >
        <History className="w-3.5 h-3.5 sm:w-4 sm:h-4" />
      </button>

      <AnimatePresence>
        {open && lastTrick && (
          <motion.div
            key={`last-trick-${lastTrick.trickNumber}`}
            initial={{ opacity: 0, scale: 0.9, y: -6 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.92, y: -6 }}
            transition={{ type: 'spring', stiffness: 460, damping: 28 }}
            className="absolute top-full right-0 mt-1.5 z-50 w-[224px] sm:w-[248px] rounded-2xl bg-[#052014]/96 border-[1.5px] border-[#EAB308]/80 shadow-[0_14px_34px_rgba(0,0,0,0.72)] p-2.5 backdrop-blur-sm"
          >
            <div className="flex items-center justify-between gap-2 pb-1.5 mb-2 border-b border-white/12">
              <div className="flex items-center gap-1.5 min-w-0">
                <History className="w-3.5 h-3.5 text-[#FACC15] shrink-0" />
                <span className="text-[11px] font-extrabold text-[#FEF08A] truncate">
                  Last Trick #{lastTrick.trickNumber}
                </span>
              </div>
              <button
                type="button"
                onClick={() => setOpen(false)}
                aria-label="Close"
                className="w-5 h-5 rounded-md flex items-center justify-center text-white/70 hover:text-white hover:bg-white/10 cursor-pointer"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            </div>

            <div className="grid grid-cols-4 gap-1.5">
              {lastTrick.plays.map(({ seat, card }) => {
                const suit = SUIT_INFO[card.suit];
                const isWinner = card.id === lastTrick.winningCardId;
                return (
                  <div
                    key={card.id}
                    className={`flex flex-col items-center gap-1 p-1 rounded-xl border ${
                      isWinner
                        ? 'bg-[#123D28]/90 border-[#FACC15] shadow-[0_0_10px_rgba(250,204,21,0.28)]'
                        : 'bg-[#071A11]/85 border-white/10'
                    }`}
                  >
                    <div className="w-9 h-12 rounded-md bg-white border border-slate-300 shadow-sm flex flex-col items-center justify-center leading-none">
                      <span
                        className={`text-[11px] font-black ${
                          suit.isRed ? 'text-[#DC2626]' : 'text-[#0F172A]'
                        }`}
                      >
                        {formatRank(card.rank)}
                      </span>
                      <span
                        className={`text-sm leading-none mt-0.5 ${
                          suit.isRed ? 'text-[#DC2626]' : 'text-[#0F172A]'
                        }`}
                      >
                        {suit.symbol}
                      </span>
                    </div>
                    <span
                      className={`text-[9px] font-bold max-w-full truncate text-center ${
                        isWinner ? 'text-[#FDE047]' : 'text-[#CDE4D7]'
                      }`}
                    >
                      {localizeDefaultName(playerNames[seat])}
                    </span>
                  </div>
                );
              })}
            </div>
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
};

interface QuickChatWidgetProps {
  onSendReaction: (text: string) => void;
}

/**
 * Compact circular Chat Bubble icon anchored in the bottom-right edge (clear of fanned hand).
 * Tapping opens an upward floating popover with 6 one-tap reactions.
 */
export const QuickChatWidget: React.FC<QuickChatWidgetProps> = ({ onSendReaction }) => {
  const [open, setOpen] = useState(false);
  const containerRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (!open) return;
    const onPointerDown = (ev: MouseEvent | TouchEvent) => {
      if (containerRef.current && !containerRef.current.contains(ev.target as Node)) {
        setOpen(false);
      }
    };
    document.addEventListener('mousedown', onPointerDown);
    document.addEventListener('touchstart', onPointerDown, { passive: true });
    return () => {
      document.removeEventListener('mousedown', onPointerDown);
      document.removeEventListener('touchstart', onPointerDown);
    };
  }, [open]);

  const handlePick = (text: string) => {
    onSendReaction(text);
    setOpen(false);
  };

  return (
    <div ref={containerRef} className="relative">
      <AnimatePresence>
        {open && (
          <motion.div
            key="quick-chat-popover"
            initial={{ opacity: 0, scale: 0.88, y: 8 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.9, y: 8 }}
            transition={{ type: 'spring', stiffness: 460, damping: 28 }}
            className="absolute bottom-full right-0 mb-2 z-50 w-[196px] rounded-2xl bg-[#052014]/96 border-[1.5px] border-[#EAB308]/75 shadow-[0_14px_34px_rgba(0,0,0,0.72)] p-2 backdrop-blur-sm"
          >
            <div className="flex items-center justify-between px-1 pb-1.5 mb-1.5 border-b border-white/10">
              <span className="text-[10.5px] font-extrabold text-[#FEF08A]">
                Quick Chat
              </span>
              <button
                type="button"
                onClick={() => setOpen(false)}
                aria-label="Close"
                className="w-5 h-5 rounded-md flex items-center justify-center text-white/70 hover:text-white hover:bg-white/10 cursor-pointer"
              >
                <X className="w-3 h-3" />
              </button>
            </div>

            <div className="grid grid-cols-1 gap-1 mb-1.5">
              {QUICK_CHAT_REACTIONS.slice(0, 3).map((item) => (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => handlePick(item.text)}
                  className="w-full px-2.5 py-1.5 rounded-xl bg-[#0B3220] hover:bg-[#134D32] border border-white/12 hover:border-[#FACC15]/60 text-left text-[11px] font-bold text-[#F3FAF6] transition-all active:scale-97 cursor-pointer"
                >
                  {item.text}
                </button>
              ))}
            </div>

            <div className="grid grid-cols-3 gap-1">
              {QUICK_CHAT_REACTIONS.slice(3).map((item) => (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => handlePick(item.text)}
                  className="h-8 rounded-xl bg-[#0B3220] hover:bg-[#134D32] border border-white/12 hover:border-[#FACC15]/60 text-base flex items-center justify-center transition-all active:scale-95 cursor-pointer"
                >
                  {item.text}
                </button>
              ))}
            </div>
          </motion.div>
        )}
      </AnimatePresence>

      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        aria-label="Quick Chat"
        title="Quick Chat"
        className={`w-9 h-9 rounded-full inline-flex items-center justify-center border-[1.5px] shadow-[0_6px_16px_rgba(0,0,0,0.52)] transition-all active:scale-95 cursor-pointer ${
          open
            ? 'bg-[#14532D] border-[#FACC15] text-[#FEF08A] shadow-[0_0_12px_rgba(250,204,21,0.4)]'
            : 'bg-[#091D14]/94 hover:bg-[#0F3122] border-[#D4AF37]/50 text-[#FEF3C7]'
        }`}
      >
        <MessageCircle className="w-4 h-4" />
      </button>
    </div>
  );
};
