import React from 'react';
import { ChevronLeft, HelpCircle, Settings, Volume2, VolumeX } from 'lucide-react';
import { SUIT_INFO } from '../engine/deck';
import { DakGameState, RoundTargets } from '../engine/types';

interface TopHudProps {
  state: DakGameState;
  roundTargets: RoundTargets;
  isMuted: boolean;
  onBack: () => void;
  onToggleMute: () => void;
  onOpenRules: () => void;
  onOpenSettings: () => void;
}

export const TopHud: React.FC<TopHudProps> = ({
  state,
  roundTargets,
  isMuted,
  onBack,
  onToggleMute,
  onOpenRules,
  onOpenSettings,
}) => {
  const { trump, roundNumber, roundTricksWon, teamNames } = state;

  const teamXTarget =
    roundTargets.callingTeam === 'X'
      ? roundTargets.callingTarget
      : roundTargets.oppositeTeam === 'X'
        ? roundTargets.oppositeTarget
        : null;

  const teamYTarget =
    roundTargets.callingTeam === 'Y'
      ? roundTargets.callingTarget
      : roundTargets.oppositeTeam === 'Y'
        ? roundTargets.oppositeTarget
        : null;

  const trumpInfo = trump.isRevealed && trump.suit ? SUIT_INFO[trump.suit] : null;

  return (
    <header className="pointer-events-none fixed top-0 inset-x-0 z-40 safe-top safe-x">
      <div className="w-full px-2.5 sm:px-4 pt-2 sm:pt-3 flex items-start justify-between gap-2">
        {/* Top-Left: Circular Golden-Bordered Back (<) Button + Compact Trump & Round Pill */}
        <div className="pointer-events-auto flex items-center gap-1.5 sm:gap-2 min-w-0">
          <button
            type="button"
            onClick={onBack}
            aria-label="মূল পর্দায় ফিরুন"
            title="মূল পর্দায় ফিরুন"
            className="dak-hud-circle w-10 h-10 sm:w-11 sm:h-11 rounded-full flex items-center justify-center text-[#F6D365] hover:brightness-115 transition-all cursor-pointer shrink-0 focus-visible:outline-2 focus-visible:outline-[#FFF0B8]"
          >
            <ChevronLeft className="w-5.5 h-5.5 -ml-0.5" />
          </button>

          {/* Compact Live Round, Custom Team Targets & Trump Readout */}
          <div className="px-2.5 sm:px-3 py-1 rounded-full bg-[#180C06]/85 border border-[#E4BA4E]/38 shadow-lg flex items-center gap-1.5 sm:gap-2 text-[11px] sm:text-xs font-bold tabular-nums max-w-[calc(100vw-180px)] sm:max-w-[66vw] overflow-hidden">
            <span className="hidden sm:inline text-[#E6C98F] whitespace-nowrap">
              রাউন্ড {roundNumber}
            </span>
            <span className="hidden sm:inline text-white/25" aria-hidden="true">
              |
            </span>
            <span className="inline-flex items-center gap-1.5 min-w-0">
              <span className="inline-flex items-center gap-1 text-[#F6D365] min-w-0">
                <span className="max-w-[78px] sm:max-w-[110px] truncate">{teamNames.X}:</span>
                <span className="shrink-0">
                  {roundTricksWon.X}/{teamXTarget ?? '—'}
                </span>
              </span>
              <span className="text-white/30 shrink-0" aria-hidden="true">
                |
              </span>
              <span className="inline-flex items-center gap-1 text-[#E2E8F0] min-w-0">
                <span className="max-w-[78px] sm:max-w-[110px] truncate">{teamNames.Y}:</span>
                <span className="shrink-0">
                  {roundTricksWon.Y}/{teamYTarget ?? '—'}
                </span>
              </span>
            </span>
            <span className="hidden md:inline text-white/25 shrink-0" aria-hidden="true">
              |
            </span>
            <span className="hidden md:inline-flex items-center gap-1 whitespace-nowrap shrink-0">
              <span className="text-[#A8C7B6] font-medium">তুরুপ:</span>
              {trumpInfo ? (
                <span className={trumpInfo.isRed ? 'text-[#F87171]' : 'text-white'}>
                  {trumpInfo.symbol} {trumpInfo.nameBn}
                </span>
              ) : (
                <span className="text-[#F6D365]">
                  {trump.hiddenCard ? 'লুকানো' : '—'}
                </span>
              )}
            </span>
          </div>
        </div>

        {/* Top-Right: Sound Mute + Rules (?) + Circular Golden-Bordered Settings (⚙) Button */}
        <div className="pointer-events-auto flex items-center gap-1.5 sm:gap-2">
          <button
            type="button"
            onClick={onToggleMute}
            aria-label={isMuted ? 'শব্দ চালু করুন' : 'শব্দ বন্ধ করুন'}
            title={isMuted ? 'শব্দ চালু করুন' : 'শব্দ বন্ধ করুন'}
            className="dak-hud-circle w-9 h-9 sm:w-10 sm:h-10 rounded-full flex items-center justify-center text-[#EAD39C] hover:text-[#FFF2C6] transition-all cursor-pointer focus-visible:outline-2 focus-visible:outline-[#FFF0B8]"
          >
            {isMuted ? <VolumeX className="w-4 h-4" /> : <Volume2 className="w-4 h-4" />}
          </button>

          <button
            type="button"
            onClick={onOpenRules}
            aria-label="খেলার নিয়মাবলী"
            title="খেলার নিয়মাবলী"
            className="dak-hud-circle w-9 h-9 sm:w-10 sm:h-10 rounded-full flex items-center justify-center text-[#EAD39C] hover:text-[#FFF2C6] transition-all cursor-pointer focus-visible:outline-2 focus-visible:outline-[#FFF0B8]"
          >
            <HelpCircle className="w-4 h-4" />
          </button>

          <button
            type="button"
            onClick={onOpenSettings}
            aria-label="সেটিংস ও মেনু"
            title="সেটিংস ও মেনু"
            className="dak-hud-circle w-10 h-10 sm:w-11 sm:h-11 rounded-full flex items-center justify-center text-[#F6D365] hover:brightness-115 transition-all cursor-pointer focus-visible:outline-2 focus-visible:outline-[#FFF0B8]"
          >
            <Settings className="w-5 h-5" />
          </button>
        </div>
      </div>
    </header>
  );
};
