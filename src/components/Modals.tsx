import React from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { History, Home, RefreshCw, RotateCcw, X } from 'lucide-react';
import { useLanguage } from '../engine/i18n';

interface RulesModalProps {
  open: boolean;
  onClose: () => void;
}

export const RulesModal: React.FC<RulesModalProps> = ({ open, onClose }) => {
  return (
    <AnimatePresence>
      {open && (
        <motion.div
          key="rules-modal-backdrop"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.2, ease: 'easeOut' }}
          className="fixed inset-0 z-50 flex items-center justify-center p-2 sm:p-3 bg-black/75 backdrop-blur-xs will-change-[opacity]"
          role="dialog"
          aria-modal="true"
          aria-labelledby="dak-rules-title"
          onClick={onClose}
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.9, y: 12 }}
            animate={{
              opacity: 1,
              scale: 1,
              y: 0,
              transition: { duration: 0.24, ease: [0.34, 1.56, 0.64, 1] },
            }}
            exit={{
              opacity: 0,
              scale: 0.92,
              y: 8,
              transition: { duration: 0.16, ease: 'easeOut' },
            }}
            onClick={(e) => e.stopPropagation()}
            className="m-auto w-[min(92vw,580px)] max-h-[88dvh] flex flex-col rounded-2xl bg-[#072618] border border-[#D4AF37]/38 shadow-2xl overflow-hidden will-change-[transform,opacity]"
          >
            <div className="shrink-0 flex items-center justify-between px-[16px] py-[8px] border-b border-[#D4AF37]/20 bg-[#051B11]">
              <h2 id="dak-rules-title" className="text-sm sm:text-base font-extrabold text-[#F3CE67]">
                DAK — Rules
              </h2>
              <button
                type="button"
                onClick={onClose}
                aria-label="Close"
                className="w-8 h-8 rounded-lg flex items-center justify-center text-[#C4DDD0] hover:text-white hover:bg-white/10 transition-colors cursor-pointer"
              >
                <X className="w-4.5 h-4.5" />
              </button>
            </div>

            <div className="flex-1 min-h-0 p-3.5 sm:p-4 overflow-y-auto space-y-3 text-xs sm:text-sm text-[#DFECE4] leading-relaxed">
              <div>
                <h3 className="font-bold text-[#F3CE67] mb-0.5">1. 2v2 Teams &amp; 5-4-4 Deal</h3>
                <p className="text-[#C7DDD0]">
                  <strong className="text-white">Team X:</strong> You &amp; Partner.{' '}
                  <strong className="text-white">Team Y:</strong> Bot 1 &amp; Bot 2.
                  The golden <strong className="text-[#F6D365]">D</strong> Dealer badge rotates every round.
                  Players receive 5 cards for bidding and hiding Trump, followed by 4 + 4 cards (13 each).
                </p>
              </div>

              <div>
                <h3 className="font-bold text-[#F3CE67] mb-0.5">2. Bidding (7–13) &amp; Auto-7</h3>
                <p className="text-[#C7DDD0]">
                  Bidding moves right-to-left starting from the Dealer&apos;s right and ends with the Dealer.
                  Minimum bid is <strong className="text-white">7</strong>, maximum is <strong className="text-white">13</strong>.
                  If the first 3 players pass, the Dealer gets <strong className="text-[#F3CE67]">Auto-7</strong>.
                </p>
              </div>

              <div>
                <h3 className="font-bold text-[#F3CE67] mb-0.5">3. Hidden Trump &amp; Show</h3>
                <p className="text-[#C7DDD0]">
                  The highest bidder hides 1 card face-down in the top-left{' '}
                  <strong className="text-[#F3CE67]">Trump</strong> slot.
                  When unable to follow the lead suit, tap{' '}
                  <strong className="text-white">Show</strong> under the locked card to reveal Trump and return it to the bidder&apos;s hand.
                </p>
              </div>

              <div>
                <h3 className="font-bold text-[#F3CE67] mb-0.5">4. Bid-vs-5 Scoring</h3>
                <p className="text-[#C7DDD0] mb-1">
                  After 13 tricks, Calling Team targets their Bid (<strong className="text-white">B</strong>) and Defenders target <strong className="text-white">5</strong> tricks:
                </p>
                <ul className="space-y-0.5 text-xs text-[#C7DDD0] list-disc pl-4">
                  <li>
                    Calling fails (&lt; B): Calling <strong className="text-[#F87171]">-B</strong>, Defenders <strong className="text-[#4ADE80]">+5</strong>.
                  </li>
                  <li>
                    Calling succeeds (&ge; B) &amp; Defenders fail (&lt; 5): Calling <strong className="text-[#4ADE80]">+B</strong>, Defenders <strong className="text-[#F87171]">-5</strong>.
                  </li>
                  <li>
                    Both succeed (&ge; B and &ge; 5): Calling <strong className="text-[#4ADE80]">+B</strong>, Defenders <strong className="text-[#4ADE80]">+5</strong>.
                  </li>
                </ul>
              </div>
            </div>

            <div className="shrink-0 px-[16px] py-[8px] border-t border-[#D4AF37]/20 bg-[#051B11] flex justify-end">
              <button
                type="button"
                onClick={onClose}
                className="dak-gold-button h-8 sm:h-9 px-5 rounded-lg text-xs sm:text-sm font-bold text-[#251503] cursor-pointer"
              >
                Got It
              </button>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};

interface GameMenuModalProps {
  open: boolean;
  roundNumber: number;
  dealerName: string;
  hasHistory: boolean;
  onClose: () => void;
  onOpenHistory: () => void;
  onNextRound: () => void;
  onResetMatch: () => void;
  onReturnTitle: () => void;
}

export const GameMenuModal: React.FC<GameMenuModalProps> = ({
  open,
  roundNumber,
  dealerName,
  hasHistory,
  onClose,
  onOpenHistory,
  onNextRound,
  onResetMatch,
  onReturnTitle,
}) => {
  const { localizeDefaultName } = useLanguage();

  return (
    <AnimatePresence>
      {open && (
        <motion.div
          key="game-menu-backdrop"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.2, ease: 'easeOut' }}
          className="fixed inset-0 z-50 flex items-center justify-center p-2 sm:p-3 bg-black/75 backdrop-blur-xs will-change-[opacity]"
          role="dialog"
          aria-modal="true"
          aria-labelledby="dak-menu-title"
          onClick={onClose}
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.9, y: 12 }}
            animate={{
              opacity: 1,
              scale: 1,
              y: 0,
              transition: { duration: 0.24, ease: [0.34, 1.56, 0.64, 1] },
            }}
            exit={{
              opacity: 0,
              scale: 0.92,
              y: 8,
              transition: { duration: 0.16, ease: 'easeOut' },
            }}
            onClick={(e) => e.stopPropagation()}
            className="m-auto w-[min(92vw,340px)] max-h-[88dvh] flex flex-col rounded-2xl bg-[#072618] border border-[#D4AF37]/38 shadow-2xl overflow-hidden will-change-[transform,opacity]"
          >
            <div className="shrink-0 flex items-center justify-between px-[16px] py-[8px] border-b border-[#D4AF37]/20 bg-[#051B11]">
              <div>
                <h2 id="dak-menu-title" className="text-sm sm:text-base font-extrabold text-[#F3CE67]">
                  Menu
                </h2>
                <p className="text-[11px] text-[#9CC2AE] tabular-nums">
                  Round {roundNumber} · Dealer: {localizeDefaultName(dealerName)}
                </p>
              </div>
              <button
                type="button"
                onClick={onClose}
                aria-label="Close"
                className="w-8 h-8 rounded-lg flex items-center justify-center text-[#C4DDD0] hover:text-white hover:bg-white/10 transition-colors cursor-pointer"
              >
                <X className="w-4.5 h-4.5" />
              </button>
            </div>

            <div className="flex-1 min-h-0 overflow-y-auto p-3 flex flex-col gap-2">
              <button
                type="button"
                onClick={onClose}
                className="dak-gold-button h-9 sm:h-10 rounded-xl font-bold text-xs sm:text-sm text-[#251503] cursor-pointer"
              >
                Resume
              </button>

              {hasHistory && (
                <button
                  type="button"
                  onClick={() => {
                    onClose();
                    onOpenHistory();
                  }}
                  className="h-9 sm:h-10 px-4 rounded-xl bg-[#103827] hover:bg-[#164933] border border-[#D4AF37]/30 text-xs sm:text-sm font-semibold text-[#F5F2E9] inline-flex items-center justify-center gap-2 transition-colors cursor-pointer"
                >
                  <History className="w-4 h-4 text-[#F3CE67]" />
                  <span>Scoreboard</span>
                </button>
              )}

              <button
                type="button"
                onClick={() => {
                  onClose();
                  onNextRound();
                }}
                className="h-9 sm:h-10 px-4 rounded-xl bg-[#0F3424] hover:bg-[#164933] border border-white/14 text-xs sm:text-sm font-semibold text-[#F5F2E9] inline-flex items-center justify-center gap-2 transition-colors cursor-pointer"
              >
                <RefreshCw className="w-4 h-4 text-[#F3CE67]" />
                <span>Next Deal</span>
              </button>

              <button
                type="button"
                onClick={() => {
                  onClose();
                  onResetMatch();
                }}
                className="h-9 sm:h-10 px-4 rounded-xl bg-[#0D2F20] hover:bg-[#14402D] border border-white/12 text-xs sm:text-sm font-semibold text-[#DCEAE2] inline-flex items-center justify-center gap-2 transition-colors cursor-pointer"
              >
                <RotateCcw className="w-4 h-4" />
                <span>Reset Match</span>
              </button>

              <button
                type="button"
                onClick={() => {
                  onClose();
                  onReturnTitle();
                }}
                className="h-9 sm:h-10 px-4 rounded-xl bg-transparent hover:bg-white/6 border border-white/10 text-xs sm:text-sm font-medium text-[#A8C9B7] inline-flex items-center justify-center gap-2 transition-colors cursor-pointer"
              >
                <Home className="w-4 h-4" />
                <span>Home</span>
              </button>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};
