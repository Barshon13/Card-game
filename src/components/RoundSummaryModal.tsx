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
  /** True when opened mid-game from scoreboard icon or menu just to inspect history */
  historyOnlyMode?: boolean;
  onNextRound: () => void;
  onResetMatch: () => void;
  onClose?: () => void;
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

  // Match Winner evaluation against configured Match Target Score (50 / 100 / 150)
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
            className="w-full max-w-lg max-h-[90dvh] flex flex-col rounded-2xl bg-gradient-to-b from-[#0E275E] via-[#0A1E4A] to-[#071638] border-2 border-[#60A5FA]/45 shadow-2xl overflow-hidden"
          >
            {/* Royal-Blue Header */}
            <div className="flex items-start justify-between gap-3 px-4 sm:px-5 py-3.5 border-b border-[#93C5FD]/22 bg-gradient-to-r from-[#1D4ED8] via-[#1E40AF] to-[#172554]">
              <div className="min-w-0">
                <div className="flex items-center gap-2">
                  <Trophy className="w-4.5 h-4.5 text-[#FDE047] shrink-0" />
                  <h2
                    id="dak-round-summary-title"
                    className="text-base sm:text-lg font-extrabold text-[#FFF7CC] truncate"
                  >
                    {historyOnlyMode
                      ? 'স্কোরবোর্ড ও রাউন্ড ইতিহাস'
                      : `রাউন্ড ${roundNumber} ফলাফল`}
                  </h2>
                </div>
                {!historyOnlyMode && scoreResult && (
                  <p className="mt-0.5 text-xs sm:text-sm font-semibold text-[#DBEAFE]">
                    {scoreResult.headlineBn}
                  </p>
                )}
              </div>

              {historyOnlyMode && onClose && (
                <button
                  type="button"
                  onClick={onClose}
                  aria-label="বন্ধ করুন"
                  className="w-9 h-9 rounded-lg flex items-center justify-center text-[#DBEAFE] hover:text-white hover:bg-white/15 transition-colors cursor-pointer shrink-0"
                >
                  <X className="w-5 h-5" />
                </button>
              )}
            </div>

            {/* Scrollable Body */}
            <div className="p-4 sm:p-5 overflow-y-auto space-y-4">
              {/* Celebratory Match Winner Banner when Target Score is reached */}
              {matchWinnerTeam && (
                <div className="rounded-xl px-4 py-3 bg-gradient-to-r from-[#B45309]/45 via-[#F59E0B]/30 to-[#B45309]/45 border-2 border-[#FACC15] shadow-lg flex items-center justify-between gap-3">
                  <div className="flex items-center gap-2.5 min-w-0">
                    <div className="w-9 h-9 rounded-full bg-[#FACC15] text-[#451A03] flex items-center justify-center shrink-0 shadow">
                      <Crown className="w-5 h-5" />
                    </div>
                    <div className="min-w-0">
                      <span className="block text-[11px] font-bold uppercase tracking-wider text-[#FEF08A]">
                        ম্যাচ বিজয়ী (টার্গেট {matchTargetScore})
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

              {/* Current Round Breakdown */}
              {!historyOnlyMode && scoreResult && (
                <>
                  <p className="text-xs sm:text-sm text-[#DBEAFE] leading-relaxed">
                    {scoreResult.detailBn}
                  </p>

                  <div className="grid grid-cols-2 gap-3">
                    {/* Team X Summary */}
                    <div className="rounded-xl bg-[#112E6E]/90 border border-[#FACC15]/45 p-3">
                      <div className="flex items-center justify-between gap-1 text-xs text-[#BFDBFE]">
                        <span className="font-extrabold text-[#FDE047] truncate">
                          {teamNames.X}
                        </span>
                        <span className="shrink-0 text-[10px]">
                          {scoreResult.callingTeam === 'X' ? 'ডাক টিম' : 'বিপক্ষ টিম'}
                        </span>
                      </div>
                      <div className="mt-2 flex items-baseline justify-between tabular-nums">
                        <span className="text-xs text-[#BFDBFE]">হাত জিতেছে</span>
                        <span className="text-base font-extrabold text-white">
                          {teamXTricks}/{teamXTarget}
                        </span>
                      </div>
                      <div className="mt-1 flex items-baseline justify-between tabular-nums">
                        <span className="text-xs text-[#BFDBFE]">এই রাউন্ড</span>
                        <span
                          className={`text-base font-extrabold ${
                            scoreResult.teamXDelta >= 0
                              ? 'text-[#4ADE80]'
                              : 'text-[#F87171]'
                          }`}
                        >
                          {formatSigned(scoreResult.teamXDelta)}
                        </span>
                      </div>
                      <div className="mt-2 pt-2 border-t border-white/15 flex items-baseline justify-between tabular-nums">
                        <span className="text-xs font-medium text-[#93C5FD]">মোট পয়েন্ট</span>
                        <span className="text-lg font-black text-[#FDE047]">
                          {cumulativePoints.X}
                        </span>
                      </div>
                    </div>

                    {/* Team Y Summary */}
                    <div className="rounded-xl bg-[#112E6E]/90 border border-[#93C5FD]/28 p-3">
                      <div className="flex items-center justify-between gap-1 text-xs text-[#BFDBFE]">
                        <span className="font-extrabold text-white truncate">
                          {teamNames.Y}
                        </span>
                        <span className="shrink-0 text-[10px]">
                          {scoreResult.callingTeam === 'Y' ? 'ডাক টিম' : 'বিপক্ষ টিম'}
                        </span>
                      </div>
                      <div className="mt-2 flex items-baseline justify-between tabular-nums">
                        <span className="text-xs text-[#BFDBFE]">হাত জিতেছে</span>
                        <span className="text-base font-extrabold text-white">
                          {teamYTricks}/{teamYTarget}
                        </span>
                      </div>
                      <div className="mt-1 flex items-baseline justify-between tabular-nums">
                        <span className="text-xs text-[#BFDBFE]">এই রাউন্ড</span>
                        <span
                          className={`text-base font-extrabold ${
                            scoreResult.teamYDelta >= 0
                              ? 'text-[#4ADE80]'
                              : 'text-[#F87171]'
                          }`}
                        >
                          {formatSigned(scoreResult.teamYDelta)}
                        </span>
                      </div>
                      <div className="mt-2 pt-2 border-t border-white/15 flex items-baseline justify-between tabular-nums">
                        <span className="text-xs font-medium text-[#93C5FD]">মোট পয়েন্ট</span>
                        <span className="text-lg font-black text-white">
                          {cumulativePoints.Y}
                        </span>
                      </div>
                    </div>
                  </div>
                </>
              )}

              {/* Totals strip when viewing history-only */}
              {historyOnlyMode && (
                <div className="flex items-center justify-around rounded-xl bg-[#123174] border border-[#60A5FA]/35 py-3 px-4 tabular-nums">
                  <div className="text-center min-w-0 max-w-[44%]">
                    <span className="block text-xs font-bold text-[#FDE047] truncate">
                      {teamNames.X}
                    </span>
                    <span className="text-2xl font-black text-white">
                      {cumulativePoints.X}
                    </span>
                  </div>
                  <div className="h-8 w-px bg-[#93C5FD]/25" aria-hidden="true" />
                  <div className="text-center min-w-0 max-w-[44%]">
                    <span className="block text-xs font-bold text-[#BFDBFE] truncate">
                      {teamNames.Y}
                    </span>
                    <span className="text-2xl font-black text-white">
                      {cumulativePoints.Y}
                    </span>
                  </div>
                </div>
              )}

              {/* Royal-Blue Scoreboard Table with Dynamic Custom Team Column Headers & Total Row */}
              <div>
                <div className="flex items-center justify-between mb-2">
                  <h3 className="text-xs sm:text-sm font-bold text-[#FDE047]">
                    স্কোরবোর্ড ({roundHistory.length} রাউন্ড)
                  </h3>
                  <span className="text-[11px] text-[#93C5FD]">
                    {matchTargetScore > 0 ? `টার্গেট: ${matchTargetScore}` : 'অসীম ম্যাচ'}
                  </span>
                </div>

                {roundHistory.length === 0 ? (
                  <p className="text-xs text-[#BFDBFE] py-4 text-center border border-[#60A5FA]/25 rounded-xl bg-[#0D2457]/60">
                    এখনও কোনো রাউন্ড সম্পন্ন হয়নি।
                  </p>
                ) : (
                  <div className="rounded-xl border border-[#60A5FA]/35 overflow-hidden shadow-inner">
                    <div className="max-h-48 overflow-y-auto">
                      <table className="w-full text-left border-collapse text-xs tabular-nums">
                        <thead className="sticky top-0 z-10 bg-[#1E40AF] text-[#EFF6FF] border-b border-[#93C5FD]/30">
                          <tr>
                            <th className="py-2 px-2.5 font-bold">রাউন্ড</th>
                            <th className="py-2 px-2 font-bold">ডাক</th>
                            <th className="py-2 px-1.5 font-bold text-center">তুরুপ</th>
                            <th className="py-2 px-2 font-extrabold text-[#FDE047] text-right max-w-[96px] truncate">
                              {teamNames.X}
                            </th>
                            <th className="py-2 px-2.5 font-extrabold text-white text-right max-w-[96px] truncate">
                              {teamNames.Y}
                            </th>
                          </tr>
                        </thead>
                        <tbody className="divide-y divide-[#60A5FA]/15 bg-[#0C2152]/90">
                          {[...roundHistory].reverse().map((entry) => {
                            const suitInfo = entry.trumpSuit
                              ? SUIT_INFO[entry.trumpSuit]
                              : null;
                            const callingTeamLabel = teamNames[entry.callingTeam];
                            return (
                              <tr key={entry.roundNumber} className="text-[#EFF6FF]">
                                <td className="py-2 px-2.5 font-bold text-[#BFDBFE]">
                                  #{entry.roundNumber}
                                </td>
                                <td className="py-2 px-2 max-w-[115px] truncate">
                                  {callingTeamLabel} ({entry.bid})
                                </td>
                                <td
                                  className={`py-2 px-1.5 font-bold text-center ${
                                    suitInfo?.isRed ? 'text-[#F87171]' : 'text-white'
                                  }`}
                                >
                                  {suitInfo ? suitInfo.symbol : '—'}
                                </td>
                                <td className="py-2 px-2 text-right font-bold">
                                  <span
                                    className={
                                      entry.teamXDelta >= 0
                                        ? 'text-[#4ADE80]'
                                        : 'text-[#F87171]'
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
                                        : 'text-[#F87171]'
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
                          })}
                        </tbody>
                        <tfoot className="sticky bottom-0 bg-[#17357D] border-t-2 border-[#60A5FA]/45 text-white">
                          <tr>
                            <td colSpan={3} className="py-2.5 px-2.5 font-black text-[#FDE047]">
                              মোট ({teamNames.X} বনাম {teamNames.Y})
                            </td>
                            <td className="py-2.5 px-2 text-right text-sm font-black text-[#FDE047]">
                              {cumulativePoints.X}
                            </td>
                            <td className="py-2.5 px-2.5 text-right text-sm font-black text-white">
                              {cumulativePoints.Y}
                            </td>
                          </tr>
                        </tfoot>
                      </table>
                    </div>
                  </div>
                )}
              </div>
            </div>

            {/* Footer Actions */}
            <div className="px-4 sm:px-5 py-3.5 border-t border-[#60A5FA]/25 bg-[#081940] flex items-center justify-between gap-2.5">
              <button
                type="button"
                onClick={onResetMatch}
                className="h-11 px-3.5 rounded-xl bg-[#132E6B] hover:bg-[#1B3E8C] border border-[#60A5FA]/30 text-xs sm:text-sm font-semibold text-[#DBEAFE] inline-flex items-center gap-1.5 transition-colors cursor-pointer whitespace-nowrap"
              >
                <RotateCcw className="w-4 h-4" />
                <span>{matchWinnerTeam ? 'নতুন ম্যাচ' : 'ম্যাচ রিসেট'}</span>
              </button>

              {historyOnlyMode ? (
                <button
                  type="button"
                  onClick={onClose}
                  className="dak-gold-button h-11 px-6 rounded-xl text-sm font-extrabold text-[#251503] cursor-pointer whitespace-nowrap"
                >
                  খেলায় ফিরুন
                </button>
              ) : (
                <button
                  type="button"
                  onClick={onNextRound}
                  className="dak-gold-button h-11 px-5 sm:px-6 rounded-xl text-sm font-extrabold text-[#251503] inline-flex items-center gap-2 cursor-pointer hover:brightness-105 whitespace-nowrap"
                >
                  <span>পরবর্তী রাউন্ড</span>
                  <ArrowRight className="w-4 h-4" />
                </button>
              )}
            </div>

            {!historyOnlyMode && (
              <div className="px-4 pb-2.5 bg-[#081940] text-center text-[11px] text-[#93C5FD]">
                পরবর্তী রাউন্ডে ডিলার ঘড়ির কাঁটার দিকে ঘুরবে (বর্তমান: {playerNames[dealerSeat]})
              </div>
            )}
          </motion.div>
        </div>
      )}
    </AnimatePresence>
  );
};
