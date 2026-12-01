import { getOppositeTeam } from './deck';
import { RoundScoreResult, TeamId } from './types';

export const OPPOSITE_TEAM_FIXED_TARGET = 5;

/**
 * Exact Bangladeshi Dak team scoring ("ডাক বনাম ৫"):
 * Let B = Calling Team's Bid (7..13). Opposite Team's fixed target = 5 tricks.
 * - Case 1 (Calling fails: C < B): Calling gets -B, Opposite gets +5.
 * - Case 2 (Calling succeeds: C >= B AND Opposite fails: O < 5): Calling gets +B, Opposite gets -5.
 * - Case 3 (Both succeed: C >= B AND O >= 5): Calling gets +B, Opposite gets +5.
 */
export function calculateRoundScore(params: {
  callingTeam: TeamId;
  bid: number;
  roundTricksWon: Record<TeamId, number>;
  teamNames?: Record<TeamId, string>;
}): RoundScoreResult {
  const { callingTeam, bid, roundTricksWon, teamNames } = params;
  const oppositeTeam = getOppositeTeam(callingTeam);
  const callingTricks = roundTricksWon[callingTeam];
  const oppositeTricks = roundTricksWon[oppositeTeam];

  const callingName = teamNames?.[callingTeam] || `টিম ${callingTeam}`;
  const oppositeName = teamNames?.[oppositeTeam] || `টিম ${oppositeTeam}`;

  let callingDelta: number;
  let oppositeDelta: number;
  let outcomeCase: RoundScoreResult['outcomeCase'];
  let headlineBn: string;
  let detailBn: string;

  if (callingTricks < bid) {
    // Case 1: Calling Team fails
    callingDelta = -bid;
    oppositeDelta = OPPOSITE_TEAM_FIXED_TARGET;
    outcomeCase = 'CALLING_FAILED';
    headlineBn = `${callingName}-এর ডাক ভেঙে গেছে!`;
    detailBn = `${callingName} ${bid} লক্ষ্য পূরণ করতে পারেনি (${callingTricks}/${bid}) — তাই -${bid} ও ${oppositeName} +5 পেল।`;
  } else if (oppositeTricks < OPPOSITE_TEAM_FIXED_TARGET) {
    // Case 2: Calling succeeds AND Opposite fails (< 5)
    callingDelta = bid;
    oppositeDelta = -OPPOSITE_TEAM_FIXED_TARGET;
    outcomeCase = 'OPPOSITE_FAILED';
    headlineBn = `${callingName} ডাক জিতেছে!`;
    detailBn = `${callingName} ${callingTricks}/${bid} হাত জিতে +${bid} পেল এবং ${oppositeName} ৫ হাত তুলতে না পারায় (${oppositeTricks}/5) -5 পেল।`;
  } else {
    // Case 3: Both meet targets (Calling >= B AND Opposite >= 5)
    callingDelta = bid;
    oppositeDelta = OPPOSITE_TEAM_FIXED_TARGET;
    outcomeCase = 'BOTH_SUCCEEDED';
    headlineBn = 'উভয় দলই লক্ষ্য পূরণ করেছে!';
    detailBn = `${callingName} ${callingTricks}/${bid} জিতে +${bid} এবং ${oppositeName} ${oppositeTricks}/5 জিতে +5 পেল।`;
  }

  const teamXDelta = callingTeam === 'X' ? callingDelta : oppositeDelta;
  const teamYDelta = callingTeam === 'Y' ? callingDelta : oppositeDelta;

  return {
    callingTeam,
    oppositeTeam,
    bid,
    callingTricks,
    oppositeTricks,
    teamXDelta,
    teamYDelta,
    outcomeCase,
    headlineBn,
    detailBn,
  };
}
