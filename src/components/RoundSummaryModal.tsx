import React from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { ArrowRight, Crown, RotateCcw, X } from 'lucide-react';
import { SUIT_INFO } from '../engine/deck';
import { useLanguage } from '../engine/i18n';
import { MatchTargetScore } from '../engine/profileStorage';
import { RoundHistoryEntry, RoundScoreResult, SeatId, TeamId } from '../engine/types';

interface RoundSummaryModalProps {
  open: boolean;
  roundNumber: number;
  dealerSeat: SeatId;
  playerNames: Record<SeatId, string>;
  teamNames: Record<TeamId, string>;
  matchTargetScore: MatchTargetScore;
  scoreResult: RoundScoreResult | null;
  cumulativePoints: Record<TeamId, number>;
  roundHistory: RoundHistoryEntry[];
  /** True when opened mid-game from top-right white Notepad icon or menu */
  historyOnlyMode?: boolean;
  /** True only when the match ended with a clear winner (phase 'MATCH_END'). A tie at/above target is NOT match-over. */
  isMatchOver?: boolean;
  onNextRound: () => void;
  onResetMatch?: () => void;
  onNewMatch?: () => void;
  onRematch?: () => void;
  onClose?: () => void;
}

function formatSigned(value: number): string {
  return value > 0 ? `+${value}` : `${value}`;
}

export const RoundSummaryModal: React.FC<RoundSummaryModalProps> = ({
  open,
  teamNames,
  matchTargetScore,
  cumulativePoints,
  roundHistory,
  historyOnlyMode = false,
  isMatchOver = false,
  onNextRound,
  onNewMatch,
  onRematch,
  onClose,
}) => {
  const { localizeDefaultName } = useLanguage();
  const teamXName = localizeDefaultName(teamNames.X);
  const teamYName = localizeDefaultName(teamNames.Y);

  const targetStripLabel =
    matchTargetScore > 0 ? `TARGET: ${matchTargetScore}` : 'TARGET: ∞';

  const matchWinnerTeam: TeamId | 'TIE' | null =
    matchTargetScore > 0 &&
    (cumulativePoints.X >= matchTargetScore || cumulativePoints.Y >= matchTargetScore)
      ? cumulativePoints.X > cumulativePoints.Y
        ? 'X'
        : cumulativePoints.Y > cumulativePoints.X
          ? 'Y'
          : 'TIE'
      : null;

  return (
    <AnimatePresence>
      {open && (
        <motion.div
          key="round-summary-backdrop"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.2, ease: 'easeOut' }}
          className="fixed inset-0 z-50 flex items-center justify-center p-2 sm:p-3 bg-black/75 backdrop-blur-xs will-change-[opacity]"
          role="dialog"
          aria-modal="true"
          aria-label="SCORE"
          onClick={historyOnlyMode ? onClose : undefined}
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
            className="relative m-auto w-[min(92vw,560px)] max-h-[88dvh] flex flex-row rounded-[18px] sm:rounded-[20px] bg-gradient-to-b from-[#1A43A8] via-[#133282] to-[#0C215A] border-2 border-[#7CC0FF]/55 shadow-[0_20px_54px_rgba(0,0,0,0.75)] overflow-hidden will-change-[transform,opacity]"
          >
            {/* Dark-Navy Left Vertical Strip */}
            <aside
              className="w-8 sm:w-10 bg-gradient-to-b from-[#071534] via-[#051029] to-[#040B1F] border-r border-[#60A5FA]/30 flex flex-col items-center justify-center py-2 shrink-0 select-none"
              aria-label={targetStripLabel}
            >
              <span className="dak-vertical-strip-text text-[10px] sm:text-xs font-extrabold tracking-widest text-[#FDE047] whitespace-nowrap">
                {targetStripLabel}
              </span>
            </aside>

            {/* Right Main Royal-Blue Scoreboard Panel */}
            <div className="relative flex-1 min-w-0 flex flex-col overflow-hidden">
              {/* Subtle Center Spade ♠ Watermark embedded in Royal-Blue Panel */}
              <div
                className="pointer-events-none select-none absolute inset-0 flex items-center justify-center overflow-hidden"
                aria-hidden="true"
              >
                <span className="text-[160px] sm:text-[210px] leading-none text-white/[0.06]">
                  ♠
                </span>
              </div>

              {/* Compact Centered Header + Top-Right Close Button (when opened mid-game) */}
              <div className="relative z-10 shrink-0 flex items-center justify-center px-10 py-2 sm:py-2.5 border-b border-[#60A5FA]/25 bg-[#0A1E4E]/65">
                <h2 className="text-sm sm:text-base font-black tracking-widest text-[#FDE047] drop-shadow text-center">
                  SCORE
                </h2>
                {onClose && historyOnlyMode && (
                  <button
                    type="button"
                    onClick={onClose}
                    aria-label="Close Scoreboard"
                    className="absolute right-2.5 top-1/2 -translate-y-1/2 w-7 h-7 sm:w-8 sm:h-8 rounded-full bg-gradient-to-b from-[#FF6B6B] to-[#E11D48] hover:brightness-110 active:scale-95 border-2 border-white/90 shadow-lg flex items-center justify-center text-white transition-all cursor-pointer shrink-0"
                  >
                    <X className="w-4 h-4 stroke-[2.8]" />
                  </button>
                )}
              </div>

              {/* Clean Scrollable Middle Area */}
              <div className="relative z-10 flex-1 min-h-0 flex flex-col px-3 py-2.5 gap-2 overflow-hidden">
                {/* Celebratory Match Winner Banner (only when target score reached) */}
                {matchWinnerTeam && (
                  <div className="shrink-0 rounded-xl px-3 py-1.5 bg-gradient-to-r from-[#B45309]/55 via-[#F59E0B]/35 to-[#B45309]/55 border-2 border-[#FACC15] shadow flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2 min-w-0">
                      <div className="w-6 h-6 rounded-full bg-[#FACC15] text-[#451A03] flex items-center justify-center shrink-0">
                        <Crown className="w-3.5 h-3.5" />
                      </div>
                      <span className="text-xs sm:text-sm font-black text-white truncate">
                        {matchWinnerTeam === 'TIE'
                          ? `${teamXName} & ${teamYName} Tied!`
                          : `🏆 ${localizeDefaultName(teamNames[matchWinnerTeam])} Wins!`}
                      </span>
                    </div>
                    <span className="text-xs sm:text-sm font-black text-[#FDE047] tabular-nums shrink-0">
                      {cumulativePoints.X} : {cumulativePoints.Y}
                    </span>
                  </div>
                )}

                {/* Minimal 4-Column Score Table with Scrollable Rows & Sticky Total Footer */}
                <div className="flex-1 min-h-0 overflow-y-auto rounded-xl border border-[#7CC0FF]/38 bg-[#0A1F52]/80 shadow-inner">
                  <table className="w-full text-left border-collapse text-xs sm:text-[13px] tabular-nums">
                    <thead className="sticky top-0 z-10 bg-[#1E40AF] text-[#EFF6FF] border-b border-[#93C5FD]/35">
                      <tr>
                        <th className="py-2 px-2.5 font-extrabold">Rnd</th>
                        <th className="py-2 px-2.5 font-extrabold">Bid</th>
                        <th className="py-2 px-2.5 font-extrabold text-[#FDE047] text-right max-w-[116px] truncate">
                          {teamXName}
                        </th>
                        <th className="py-2 px-2.5 font-extrabold text-white text-right max-w-[116px] truncate">
                          {teamYName}
                        </th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-[#60A5FA]/18">
                      {roundHistory.length === 0 ? (
                        <tr>
                          <td
                            colSpan={4}
                            className="py-6 px-3 text-center text-xs text-[#BFDBFE]"
                          >
                            No rounds yet.
                          </td>
                        </tr>
                      ) : (
                        [...roundHistory].reverse().map((entry) => {
                          const suitInfo = entry.trumpSuit
                            ? SUIT_INFO[entry.trumpSuit]
                            : null;
                          return (
                            <tr
                              key={entry.roundNumber}
                              className="text-[#EFF6FF] hover:bg-white/[0.04]"
                            >
                              <td className="py-2 px-2.5 font-bold text-[#BFDBFE]">
                                #{entry.roundNumber}
                              </td>
                              <td className="py-2 px-2.5 font-extrabold">
                                <span className="inline-flex items-center gap-1 whitespace-nowrap">
                                  <span>{entry.bid}</span>
                                  {suitInfo && (
                                    <span
                                      className={`font-black ${
                                        suitInfo.isRed ? 'text-[#F87171]' : 'text-white'
                                      }`}
                                    >
                                      {suitInfo.symbol}
                                    </span>
                                  )}
                                </span>
                              </td>
                              <td className="py-2 px-2.5 text-right font-black">
                                <span
                                  className={
                                    entry.teamXDelta >= 0
                                      ? 'text-[#4ADE80]'
                                      : 'text-[#FCA5A5]'
                                  }
                                >
                                  {formatSigned(entry.teamXDelta)}
                                </span>
                              </td>
                              <td className="py-2 px-2.5 text-right font-black">
                                <span
                                  className={
                                    entry.teamYDelta >= 0
                                      ? 'text-[#4ADE80]'
                                      : 'text-[#FCA5A5]'
                                  }
                                >
                                  {formatSigned(entry.teamYDelta)}
                                </span>
                              </td>
                            </tr>
                          );
                        })
                      )}
                    </tbody>
                    <tfoot className="sticky bottom-0 z-10 bg-[#0D2B73] border-t-2 border-[#7CC0FF]/50 text-white">
                      <tr>
                        <td colSpan={2} className="py-2 px-2.5 font-black text-[#FDE047] tracking-wide">
                          TOTAL
                        </td>
                        <td className="py-2 px-2.5 text-right text-sm font-black text-[#FDE047]">
                          {cumulativePoints.X}
                        </td>
                        <td className="py-2 px-2.5 text-right text-sm font-black text-white">
                          {cumulativePoints.Y}
                        </td>
                      </tr>
                    </tfoot>
                  </table>
                </div>
              </div>

              {/* Bottom Footer: "Next Round" after a normal round; "New Match" + "Rematch" when the match has ended — never "Next Round" then. */}
              {!historyOnlyMode && !isMatchOver && (
                <div className="relative z-10 shrink-0 px-4 py-2 border-t border-[#60A5FA]/25 bg-[#081A45]/95 flex items-center justify-center">
                  <button
                    type="button"
                    onClick={onNextRound}
                    className="dak-gold-button h-8 sm:h-9 px-6 rounded-lg text-xs sm:text-sm font-extrabold text-[#251503] inline-flex items-center gap-1.5 cursor-pointer hover:brightness-105 active:scale-[0.98] transition-all whitespace-nowrap shadow-lg"
                  >
                    <span>Next Round</span>
                    <ArrowRight className="w-3.5 h-3.5" />
                  </button>
                </div>
              )}
              {!historyOnlyMode && isMatchOver && (
                <div className="relative z-10 shrink-0 px-4 py-2 border-t border-[#60A5FA]/25 bg-[#081A45]/95 flex items-center justify-center gap-2">
                  <button
                    type="button"
                    onClick={onNewMatch}
                    className="h-8 sm:h-9 px-5 rounded-lg text-xs sm:text-sm font-extrabold text-white bg-white/10 border border-white/25 inline-flex items-center gap-1.5 cursor-pointer hover:bg-white/20 active:scale-[0.98] transition-all whitespace-nowrap"
                  >
                    <span>New Match</span>
                  </button>
                  <button
                    type="button"
                    onClick={onRematch}
                    className="dak-gold-button h-8 sm:h-9 px-6 rounded-lg text-xs sm:text-sm font-extrabold text-[#251503] inline-flex items-center gap-1.5 cursor-pointer hover:brightness-105 active:scale-[0.98] transition-all whitespace-nowrap shadow-lg"
                  >
                    <span>Rematch</span>
                    <RotateCcw className="w-3.5 h-3.5" />
                  </button>
                </div>
              )}
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
};
