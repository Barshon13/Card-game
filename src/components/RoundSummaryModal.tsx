import React from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { ArrowRight, Crown, RotateCcw, Trophy, X } from 'lucide-react';
import { SUIT_INFO } from '../engine/deck';
import { MatchTargetScore } from '../engine/profileStorage';
import { OPPOSITE_TEAM_FIXED_TARGET } from '../engine/scoring';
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
  onNextRound: () => void;
  onResetMatch: () => void;
  onClose?: () => void;
}

const BENGALI_DIGITS = ['০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯'] as const;

function toBengaliNumber(num: number): string {
  return String(num).replace(/\d/g, (d) => BENGALI_DIGITS[Number(d)] ?? d);
}

function formatSigned(value: number): string {
  return value > 0 ? `+${value}` : `${value}`;
}

export const RoundSummaryModal: React.FC<RoundSummaryModalProps> = ({
  open,
  roundNumber,
  dealerSeat,
  playerNames,
  teamNames,
  matchTargetScore,
  scoreResult,
  cumulativePoints,
  roundHistory,
  historyOnlyMode = false,
  onNextRound,
  onResetMatch,
  onClose,
}) => {
  const teamXTricks =
    scoreResult?.callingTeam === 'X'
      ? scoreResult.callingTricks
      : scoreResult?.oppositeTricks ?? 0;
  const teamYTricks =
    scoreResult?.callingTeam === 'Y'
      ? scoreResult.callingTricks
      : scoreResult?.oppositeTricks ?? 0;

  const teamXTarget =
    scoreResult?.callingTeam === 'X' ? scoreResult.bid : OPPOSITE_TEAM_FIXED_TARGET;
  const teamYTarget =
    scoreResult?.callingTeam === 'Y' ? scoreResult.bid : OPPOSITE_TEAM_FIXED_TARGET;

  const targetStripLabel =
    matchTargetScore > 0
      ? `ম্যাচ টার্গেট : ${toBengaliNumber(matchTargetScore)}`
      : 'ম্যাচ টার্গেট : অসীম';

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
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-3 sm:p-4 bg-black/78"
          role="dialog"
          aria-modal="true"
          aria-labelledby="dak-round-summary-title"
          onClick={historyOnlyMode ? onClose : undefined}
        >
          <motion.div
            initial={{ opacity: 0, scale: 0.94, y: 12 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.96, y: 8 }}
            transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
            onClick={(e) => e.stopPropagation()}
            className="relative w-full max-w-xl max-h-[90dvh] flex rounded-[22px] bg-gradient-to-b from-[#1A43A8] via-[#133282] to-[#0C215A] border-2 border-[#7CC0FF]/55 shadow-[0_24px_60px_rgba(0,0,0,0.75)] overflow-hidden"
          >
            {/* Dark-Navy Left Vertical Strip ("ম্যাচ টার্গেট : ৫০") */}
            <aside
              className="w-9 sm:w-11 bg-gradient-to-b from-[#071534] via-[#051029] to-[#040B1F] border-r border-[#60A5FA]/30 flex flex-col items-center justify-center py-4 shrink-0 select-none"
              aria-label={targetStripLabel}
            >
              <span className="dak-vertical-strip-text text-[11px] sm:text-xs font-extrabold tracking-widest text-[#FDE047] whitespace-nowrap">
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
                <span className="text-[190px] sm:text-[230px] leading-none text-white/[0.06]">
                  ♠
                </span>
              </div>

              {/* Royal-Blue Header + Coral-Red ✕ Close Button */}
              <div className="relative z-10 flex items-start justify-between gap-3 px-4 sm:px-5 py-3 border-b border-[#93C5FD]/25 bg-gradient-to-r from-[#1D4ED8]/95 via-[#1E40AF]/95 to-[#172554]/95">
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    <Trophy className="w-4.5 h-4.5 text-[#FDE047] shrink-0" />
                    <h2
                      id="dak-round-summary-title"
                      className="text-base sm:text-lg font-extrabold text-[#FFF7CC] truncate"
                    >
                      {historyOnlyMode
                        ? 'স্কোরবোর্ড (Scoreboard)'
                        : `রাউন্ড ${roundNumber} ফলাফল`}
                    </h2>
                  </div>
                  {!historyOnlyMode && scoreResult && (
                    <p className="mt-0.5 text-xs sm:text-sm font-semibold text-[#DBEAFE]">
                      {scoreResult.headlineBn}
                    </p>
                  )}
                </div>

                {/* Coral-Red ✕ Close Button */}
                {onClose && historyOnlyMode && (
                  <button
                    type="button"
                    onClick={onClose}
                    aria-label="স্কোরবোর্ড বন্ধ করুন"
                    className="w-9 h-9 rounded-full bg-gradient-to-b from-[#FF6B6B] to-[#E11D48] hover:brightness-110 active:scale-95 border-2 border-white/90 shadow-lg flex items-center justify-center text-white transition-all cursor-pointer shrink-0"
                  >
                    <X className="w-5 h-5 stroke-[2.8]" />
                  </button>
                )}
              </div>

              {/* Scrollable Content */}
              <div className="relative z-10 p-3.5 sm:p-4 overflow-y-auto space-y-3.5">
                {/* Celebratory Match Winner Banner */}
                {matchWinnerTeam && (
                  <div className="rounded-xl px-3.5 py-2.5 bg-gradient-to-r from-[#B45309]/55 via-[#F59E0B]/35 to-[#B45309]/55 border-2 border-[#FACC15] shadow-lg flex items-center justify-between gap-3">
                    <div className="flex items-center gap-2.5 min-w-0">
                      <div className="w-8 h-8 rounded-full bg-[#FACC15] text-[#451A03] flex items-center justify-center shrink-0 shadow">
                        <Crown className="w-4.5 h-4.5" />
                      </div>
                      <div className="min-w-0">
                        <span className="block text-[10px] font-bold uppercase tracking-wider text-[#FEF08A]">
                          ম্যাচ বিজয়ী ({targetStripLabel})
                        </span>
                        <span className="block text-sm sm:text-base font-black text-white truncate">
                          {matchWinnerTeam === 'TIE'
                            ? `${teamNames.X} ও ${teamNames.Y} সমতায়!`
                            : `🏆 ${teamNames[matchWinnerTeam]} ম্যাচ জিতেছে!`}
                        </span>
                      </div>
                    </div>
                    <span className="text-sm font-black text-[#FDE047] tabular-nums shrink-0">
                      {cumulativePoints.X} : {cumulativePoints.Y}
                    </span>
                  </div>
                )}

                {/* Round Breakdown Cards when shown at end of Trick 13 */}
                {!historyOnlyMode && scoreResult && (
                  <>
                    <p className="text-xs sm:text-sm text-[#DBEAFE] leading-relaxed">
                      {scoreResult.detailBn}
                    </p>

                    <div className="grid grid-cols-2 gap-2.5">
                      <div className="rounded-xl bg-[#0B2259]/88 border border-[#FACC15]/45 p-2.5 sm:p-3">
                        <div className="flex items-center justify-between gap-1 text-xs text-[#BFDBFE]">
                          <span className="font-extrabold text-[#FDE047] truncate">
                            {teamNames.X}
                          </span>
                          <span className="shrink-0 text-[10px]">
                            {scoreResult.callingTeam === 'X' ? 'ডাক টিম' : 'বিপক্ষ'}
                          </span>
                        </div>
                        <div className="mt-1.5 flex items-baseline justify-between tabular-nums text-xs">
                          <span className="text-[#BFDBFE]">হাত</span>
                          <span className="text-sm sm:text-base font-extrabold text-white">
                            {teamXTricks}/{teamXTarget}
                          </span>
                        </div>
                        <div className="mt-0.5 flex items-baseline justify-between tabular-nums text-xs">
                          <span className="text-[#BFDBFE]">রাউন্ড</span>
                          <span
                            className={`text-sm sm:text-base font-extrabold ${
                              scoreResult.teamXDelta >= 0
                                ? 'text-[#4ADE80]'
                                : 'text-[#FCA5A5]'
                            }`}
                          >
                            {formatSigned(scoreResult.teamXDelta)}
                          </span>
                        </div>
                      </div>

                      <div className="rounded-xl bg-[#0B2259]/88 border border-[#93C5FD]/30 p-2.5 sm:p-3">
                        <div className="flex items-center justify-between gap-1 text-xs text-[#BFDBFE]">
                          <span className="font-extrabold text-white truncate">
                            {teamNames.Y}
                          </span>
                          <span className="shrink-0 text-[10px]">
                            {scoreResult.callingTeam === 'Y' ? 'ডাক টিম' : 'বিপক্ষ'}
                          </span>
                        </div>
                        <div className="mt-1.5 flex items-baseline justify-between tabular-nums text-xs">
                          <span className="text-[#BFDBFE]">হাত</span>
                          <span className="text-sm sm:text-base font-extrabold text-white">
                            {teamYTricks}/{teamYTarget}
                          </span>
                        </div>
                        <div className="mt-0.5 flex items-baseline justify-between tabular-nums text-xs">
                          <span className="text-[#BFDBFE]">রাউন্ড</span>
                          <span
                            className={`text-sm sm:text-base font-extrabold ${
                              scoreResult.teamYDelta >= 0
                                ? 'text-[#4ADE80]'
                                : 'text-[#FCA5A5]'
                            }`}
                          >
                            {formatSigned(scoreResult.teamYDelta)}
                          </span>
                        </div>
                      </div>
                    </div>
                  </>
                )}

                {/* Royal-Blue 4-Column Scoreboard Table: রাউন্ড | ডাক | [Team 1] | [Team 2] + Sticky মোট Footer */}
                <div className="rounded-xl border border-[#7CC0FF]/38 bg-[#0A1F52]/78 overflow-hidden shadow-inner">
                  <div className="max-h-56 overflow-y-auto">
                    <table className="w-full text-left border-collapse text-xs tabular-nums">
                      <thead className="sticky top-0 z-10 bg-[#1E40AF] text-[#EFF6FF] border-b border-[#93C5FD]/35">
                        <tr>
                          <th className="py-2.5 px-2.5 font-extrabold">রাউন্ড</th>
                          <th className="py-2.5 px-2 font-extrabold">ডাক</th>
                          <th className="py-2.5 px-2 font-extrabold text-[#FDE047] text-right max-w-[104px] truncate">
                            {teamNames.X}
                          </th>
                          <th className="py-2.5 px-2.5 font-extrabold text-white text-right max-w-[104px] truncate">
                            {teamNames.Y}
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
                              এখনও কোনো রাউন্ড সম্পন্ন হয়নি।
                            </td>
                          </tr>
                        ) : (
                          [...roundHistory].reverse().map((entry) => {
                            const suitInfo = entry.trumpSuit
                              ? SUIT_INFO[entry.trumpSuit]
                              : null;
                            const callingTeamLabel = teamNames[entry.callingTeam];
                            return (
                              <tr
                                key={entry.roundNumber}
                                className="text-[#EFF6FF] hover:bg-white/[0.04]"
                              >
                                <td className="py-2 px-2.5 font-bold text-[#BFDBFE]">
                                  #{entry.roundNumber}
                                </td>
                                <td className="py-2 px-2">
                                  <div className="inline-flex items-center gap-1 max-w-[125px]">
                                    <span className="truncate font-semibold">
                                      {callingTeamLabel} ({entry.bid})
                                    </span>
                                    {suitInfo && (
                                      <span
                                        className={`shrink-0 font-black ${
                                          suitInfo.isRed ? 'text-[#F87171]' : 'text-white'
                                        }`}
                                      >
                                        {suitInfo.symbol}
                                      </span>
                                    )}
                                  </div>
                                </td>
                                <td className="py-2 px-2 text-right font-bold">
                                  <span
                                    className={
                                      entry.teamXDelta >= 0
                                        ? 'text-[#4ADE80]'
                                        : 'text-[#FCA5A5]'
                                    }
                                  >
                                    {formatSigned(entry.teamXDelta)}
                                  </span>
                                  <span className="ml-1 text-[10px] text-[#93C5FD]">
                                    ({entry.teamXTricks})
                                  </span>
                                </td>
                                <td className="py-2 px-2.5 text-right font-bold">
                                  <span
                                    className={
                                      entry.teamYDelta >= 0
                                        ? 'text-[#4ADE80]'
                                        : 'text-[#FCA5A5]'
                                    }
                                  >
                                    {formatSigned(entry.teamYDelta)}
                                  </span>
                                  <span className="ml-1 text-[10px] text-[#93C5FD]">
                                    ({entry.teamYTricks})
                                  </span>
                                </td>
                              </tr>
                            );
                          })
                        )}
                      </tbody>
                      <tfoot className="sticky bottom-0 z-10 bg-[#0D2B73] border-t-2 border-[#7CC0FF]/50 text-white shadow-[0_-4px_12px_rgba(0,0,0,0.3)]">
                        <tr>
                          <td colSpan={2} className="py-2.5 px-2.5 font-black text-[#FDE047]">
                            মোট (Total)
                          </td>
                          <td className="py-2.5 px-2 text-right text-sm sm:text-base font-black text-[#FDE047]">
                            {cumulativePoints.X}
                          </td>
                          <td className="py-2.5 px-2.5 text-right text-sm sm:text-base font-black text-white">
                            {cumulativePoints.Y}
                          </td>
                        </tr>
                      </tfoot>
                    </table>
                  </div>
                </div>
              </div>

              {/* Footer Actions */}
              <div className="relative z-10 px-4 sm:px-5 py-3 border-t border-[#60A5FA]/25 bg-[#081A45]/95 flex items-center justify-between gap-2.5">
                <button
                  type="button"
                  onClick={onResetMatch}
                  className="h-10 px-3.5 rounded-xl bg-[#132E6B] hover:bg-[#1B3E8C] border border-[#60A5FA]/35 text-xs sm:text-sm font-semibold text-[#DBEAFE] inline-flex items-center gap-1.5 transition-colors cursor-pointer whitespace-nowrap"
                >
                  <RotateCcw className="w-4 h-4" />
                  <span>{matchWinnerTeam ? 'নতুন ম্যাচ' : 'ম্যাচ রিসেট'}</span>
                </button>

                {historyOnlyMode ? (
                  <button
                    type="button"
                    onClick={onClose}
                    className="dak-gold-button h-10 px-5 rounded-xl text-xs sm:text-sm font-extrabold text-[#251503] cursor-pointer whitespace-nowrap"
                  >
                    খেলায় ফিরুন
                  </button>
                ) : (
                  <button
                    type="button"
                    onClick={onNextRound}
                    className="dak-gold-button h-10 px-5 rounded-xl text-xs sm:text-sm font-extrabold text-[#251503] inline-flex items-center gap-1.5 cursor-pointer hover:brightness-105 whitespace-nowrap"
                  >
                    <span>পরবর্তী রাউন্ড</span>
                    <ArrowRight className="w-4 h-4" />
                  </button>
                )}
              </div>

              {!historyOnlyMode && (
                <div className="relative z-10 px-4 pb-2.5 bg-[#081A45]/95 text-center text-[11px] text-[#93C5FD]">
                  পরবর্তী রাউন্ডে সোনালি D ডিলার ঘড়ির কাঁটার দিকে ঘুরবে (বর্তমান:{' '}
                  {playerNames[dealerSeat]})
                </div>
              )}
            </div>
          </motion.div>
        </div>
      )}
    </AnimatePresence>
  );
};
