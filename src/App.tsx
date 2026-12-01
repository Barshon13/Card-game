import { useEffect, useMemo, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { BiddingDock } from './components/BiddingDock';
import {
  FirstTimeUsernameModal,
  PrivateLobbyModal,
  ProfileModal,
  SettingsModal,
} from './components/LobbyModals';
import { GameMenuModal, RulesModal } from './components/Modals';
import { PlayerHand } from './components/PlayerHand';
import { PlayerSeat } from './components/PlayerSeat';
import { RoundSummaryModal } from './components/RoundSummaryModal';
import { TableCenter } from './components/TableCenter';
import { TitleScreen } from './components/TitleScreen';
import { TopHud } from './components/TopHud';
import { createOfflinePlayerNames } from './engine/deck';
import { networkManager } from './engine/networkManager';
import {
  GameSettings,
  hasSavedPlayerProfile,
  loadGameSettings,
  loadPlayerProfile,
  PlayerProfile,
  saveGameSettings,
  savePlayerProfile,
  triggerHaptic,
} from './engine/profileStorage';
import { Card, MatchIdentityConfig } from './engine/types';
import { useDakGame } from './engine/useDakGame';

export default function App() {
  const [profile, setProfile] = useState<PlayerProfile>(() => loadPlayerProfile());
  const [settings, setSettings] = useState<GameSettings>(() => loadGameSettings());
  const [firstLaunchOpen, setFirstLaunchOpen] = useState<boolean>(
    () => !hasSavedPlayerProfile()
  );

  const offlineIdentity: MatchIdentityConfig = useMemo(
    () => ({
      mode: 'OFFLINE',
      playerNames: createOfflinePlayerNames(profile.name),
      teamNames: settings.offlineTeamNames,
    }),
    [profile.name, settings.offlineTeamNames]
  );

  const {
    state,
    roundTargets,
    isMuted,
    hasSavedProgress,
    isHumanBiddingTurn,
    isHumanHideTrumpTurn,
    isHumanTrickTurn,
    humanLegalCardIds,
    canHumanShowTrump,
    toggleMute,
    syncOfflineIdentity,
    startOrContinueMatch,
    startPrivateMatch,
    resetMatch,
    resetSavedProgressOnly,
    startNextRound,
    returnToTitle,
    submitBidAction,
    selectCardInHand,
    commitHiddenTrump,
    playCard,
    triggerShowTrump,
  } = useDakGame(offlineIdentity);

  useEffect(() => {
    syncOfflineIdentity(offlineIdentity);
  }, [offlineIdentity, syncOfflineIdentity]);

  const [rulesOpen, setRulesOpen] = useState(false);
  const [menuOpen, setMenuOpen] = useState(false);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [profileOpen, setProfileOpen] = useState(false);
  const [privateLobbyOpen, setPrivateLobbyOpen] = useState(false);
  const [historyOpen, setHistoryOpen] = useState(false);

  const handleSaveProfile = (next: PlayerProfile) => {
    setProfile(next);
    savePlayerProfile(next);
    networkManager.updateLocalPlayer(next.name, next.avatarId);
    triggerHaptic(settings.vibrationEnabled, 12);
  };

  const handleCompleteFirstLaunch = (next: PlayerProfile) => {
    handleSaveProfile(next);
    setFirstLaunchOpen(false);
  };

  const handleUpdateSettings = (next: GameSettings) => {
    setSettings(next);
    saveGameSettings(next);
    triggerHaptic(next.vibrationEnabled, 10);
  };

  const handleCardClick = (card: Card) => {
    triggerHaptic(settings.vibrationEnabled, 10);

    if (isHumanHideTrumpTurn) {
      if (state.selectedCardId === card.id) {
        commitHiddenTrump('south', card.id);
      } else {
        selectCardInHand(card.id);
      }
      return;
    }

    if (isHumanTrickTurn) {
      if (!humanLegalCardIds.has(card.id)) return;
      // Tap-Lift Preview: 1st tap lifts card (-18px, scale 1.04); 2nd tap launches to center!
      if (state.selectedCardId === card.id) {
        playCard('south', card.id);
      } else {
        selectCardInHand(card.id);
      }
      return;
    }

    selectCardInHand(card.id);
  };

  const showBidBubbles =
    state.phase === 'BIDDING' || state.phase === 'HIDE_TRUMP';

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

  const teamXPulseId =
    state.lastScoredTeam?.team === 'X' ? state.lastScoredTeam.pulseId : null;
  const teamYPulseId =
    state.lastScoredTeam?.team === 'Y' ? state.lastScoredTeam.pulseId : null;

  const handleLaunchOfflineMatch = () => {
    triggerHaptic(settings.vibrationEnabled, 16);
    startOrContinueMatch(offlineIdentity);
  };

  const handleLaunchPrivateMatch = (privateIdentity: MatchIdentityConfig) => {
    triggerHaptic(settings.vibrationEnabled, 16);
    startPrivateMatch(privateIdentity);
  };

  const handleReturnToTitle = () => {
    returnToTitle(offlineIdentity);
  };

  const handleResetProgressFromLobby = () => {
    resetSavedProgressOnly();
  };

  return (
    <>
      <AnimatePresence mode="wait">
        {state.phase === 'TITLE' ? (
          <motion.div
            key="lobby-view"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0, scale: 0.98 }}
            transition={{ duration: 0.22 }}
            className="w-full h-[100dvh]"
          >
            <TitleScreen
              profile={profile}
              savedScore={state.cumulativePoints.X}
              onOpenProfile={() => setProfileOpen(true)}
              onOpenRules={() => setRulesOpen(true)}
              onOpenSettings={() => setSettingsOpen(true)}
              onSelectPrivate={() => {
                triggerHaptic(settings.vibrationEnabled, 12);
                setPrivateLobbyOpen(true);
              }}
              onSelectOffline={handleLaunchOfflineMatch}
            />
          </motion.div>
        ) : (
          <motion.div
            key="table-view"
            initial={{ opacity: 0, scale: 1.01 }}
            animate={{ opacity: 1, scale: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.22 }}
            className="relative h-[100dvh] w-full dak-wood-ambient flex flex-col justify-between overflow-hidden safe-x"
          >
            {/* Corner Golden Circular HUD Controls (Back < & Settings ⚙) */}
            <TopHud
              state={state}
              roundTargets={roundTargets}
              isMuted={isMuted}
              onBack={handleReturnToTitle}
              onToggleMute={toggleMute}
              onOpenRules={() => setRulesOpen(true)}
              onOpenSettings={() => setMenuOpen(true)}
            />

            {/* Floating Bengali Toast Notification (Show Trump / Auto-Reveal) */}
            <AnimatePresence>
              {state.toast && (
                <motion.div
                  key={state.toast.id}
                  initial={{ opacity: 0, y: -14, scale: 0.94 }}
                  animate={{ opacity: 1, y: 0, scale: 1 }}
                  exit={{ opacity: 0, y: -10, scale: 0.96 }}
                  transition={{ duration: 0.2, ease: [0.16, 1, 0.3, 1] }}
                  className="pointer-events-none fixed top-14 sm:top-16 left-1/2 -translate-x-1/2 z-50 px-4 py-1.5 rounded-full bg-[#FFF6D6] text-[#281503] border-2 border-[#E0AD2B] shadow-2xl text-xs sm:text-sm font-extrabold whitespace-nowrap max-w-[92vw] truncate"
                  role="status"
                  aria-live="polite"
                >
                  {state.toast.textBn}
                </motion.div>
              )}
            </AnimatePresence>

            {/* Landscape-First Oval Casino Table Container */}
            <main className="relative flex-1 min-h-0 w-full flex flex-col items-center justify-between pt-11 sm:pt-12">
              {/* Oval Mahogany/Leather Rim + Rich Emerald Stadium Felt */}
              <div className="relative flex-1 min-h-0 w-full max-w-[1060px] px-3 sm:px-8 pt-4 sm:pt-5 pb-1 flex items-center justify-center">
                <div className="relative w-full h-full max-h-[440px] sm:max-h-[490px] dak-leather-rim rounded-[96px] sm:rounded-[175px] md:rounded-[230px] p-2.5 sm:p-3.5 md:p-4 flex">
                  {/* Inner Rich Emerald Oval Felt */}
                  <div className="relative flex-1 dak-oval-felt rounded-[84px] sm:rounded-[160px] md:rounded-[214px] flex items-center justify-center overflow-visible">
                    {/* Crisp White Notepad Icon on Top-Right Felt -> Opens Royal-Blue Scoreboard */}
                    <button
                      type="button"
                      onClick={() => setHistoryOpen(true)}
                      aria-label="স্কোরবোর্ড খুলুন"
                      title="স্কোরবোর্ড (Scoreboard)"
                      className="group absolute top-2.5 right-6 sm:top-3.5 sm:right-12 z-30 flex items-center gap-1.5 px-2 py-1 rounded-xl bg-black/28 hover:bg-black/45 border border-white/25 shadow-lg transition-all active:scale-95 cursor-pointer tabular-nums"
                    >
                      <svg
                        viewBox="0 0 28 32"
                        className="w-6 h-7 sm:w-7 sm:h-8 drop-shadow-[0_2px_4px_rgba(0,0,0,0.45)] shrink-0 group-hover:scale-105 transition-transform"
                        aria-hidden="true"
                      >
                        <rect
                          x="2.5"
                          y="4.5"
                          width="23"
                          height="25.5"
                          rx="3.5"
                          fill="#FFFFFF"
                          stroke="#CBD5E1"
                          strokeWidth="1.2"
                        />
                        <rect x="6.5" y="1.5" width="3" height="5.5" rx="1.4" fill="#E2E8F0" stroke="#64748B" strokeWidth="0.8" />
                        <rect x="12.5" y="1.5" width="3" height="5.5" rx="1.4" fill="#E2E8F0" stroke="#64748B" strokeWidth="0.8" />
                        <rect x="18.5" y="1.5" width="3" height="5.5" rx="1.4" fill="#E2E8F0" stroke="#64748B" strokeWidth="0.8" />
                        <line x1="6.5" y1="12" x2="21.5" y2="12" stroke="#1E40AF" strokeWidth="1.8" strokeLinecap="round" />
                        <line x1="6.5" y1="17" x2="21.5" y2="17" stroke="#64748B" strokeWidth="1.4" strokeLinecap="round" />
                        <line x1="6.5" y1="22" x2="18.5" y2="22" stroke="#64748B" strokeWidth="1.4" strokeLinecap="round" />
                        <line x1="14" y1="10.5" x2="14" y2="25.5" stroke="#CBD5E1" strokeWidth="1" />
                      </svg>
                      <span className="text-[11px] font-black text-white drop-shadow">
                        {state.cumulativePoints.X}:{state.cumulativePoints.Y}
                      </span>
                    </button>

                    {/* Subtle Status Caption on Top-Left Inner Felt */}
                    <div className="pointer-events-none absolute top-3 left-6 sm:top-4 sm:left-12 z-20 max-w-[44%] hidden sm:block">
                      <div className="px-2.5 py-0.5 rounded-full bg-[#062013]/65 border border-white/10 text-[11px] font-semibold text-[#D6ECE0] truncate">
                        {state.statusBannerBn}
                      </div>
                    </div>

                    {/* Center Cross-Cluster, Q-K-A Felt Watermark, Deal Deck & Hidden Trump Slot */}
                    <div className="w-full h-full px-12 sm:px-20 py-4 flex items-center justify-center">
                      <TableCenter
                        state={state}
                        isHumanHideTrumpTurn={isHumanHideTrumpTurn}
                      />
                    </div>
                  </div>

                  {/* North Avatar & Pill anchored cleanly on the Top Rim */}
                  <div className="absolute -top-5 sm:-top-6 left-1/2 -translate-x-1/2 z-30">
                    <PlayerSeat
                      seat="north"
                      playerName={state.playerNames.north}
                      teamName={state.teamNames.X}
                      cardCount={state.hands.north.length}
                      hasHiddenTrump={
                        state.trump.hiddenBy === 'north' && state.trump.cardInCenterSlot
                      }
                      isDealer={state.dealerSeat === 'north'}
                      isActiveTurn={state.activeTurnSeat === 'north'}
                      isThinking={state.isAiThinking && state.activeTurnSeat === 'north'}
                      isHighestBidder={state.highestBidder === 'north'}
                      teamTricksWon={state.roundTricksWon.X}
                      teamTarget={teamXTarget}
                      scorePulseId={teamXPulseId}
                      bidEntry={state.bids.north}
                      showBidBubble={showBidBubbles}
                    />
                  </div>

                  {/* West Avatar & Pill anchored cleanly on the Left Rim */}
                  <div className="absolute left-0 sm:-left-3 top-1/2 -translate-y-1/2 z-30">
                    <PlayerSeat
                      seat="west"
                      playerName={state.playerNames.west}
                      teamName={state.teamNames.Y}
                      cardCount={state.hands.west.length}
                      hasHiddenTrump={
                        state.trump.hiddenBy === 'west' && state.trump.cardInCenterSlot
                      }
                      isDealer={state.dealerSeat === 'west'}
                      isActiveTurn={state.activeTurnSeat === 'west'}
                      isThinking={state.isAiThinking && state.activeTurnSeat === 'west'}
                      isHighestBidder={state.highestBidder === 'west'}
                      teamTricksWon={state.roundTricksWon.Y}
                      teamTarget={teamYTarget}
                      scorePulseId={teamYPulseId}
                      bidEntry={state.bids.west}
                      showBidBubble={showBidBubbles}
                    />
                  </div>

                  {/* East Avatar & Pill anchored cleanly on the Right Rim */}
                  <div className="absolute right-0 sm:-right-3 top-1/2 -translate-y-1/2 z-30">
                    <PlayerSeat
                      seat="east"
                      playerName={state.playerNames.east}
                      teamName={state.teamNames.Y}
                      cardCount={state.hands.east.length}
                      hasHiddenTrump={
                        state.trump.hiddenBy === 'east' && state.trump.cardInCenterSlot
                      }
                      isDealer={state.dealerSeat === 'east'}
                      isActiveTurn={state.activeTurnSeat === 'east'}
                      isThinking={state.isAiThinking && state.activeTurnSeat === 'east'}
                      isHighestBidder={state.highestBidder === 'east'}
                      teamTricksWon={state.roundTricksWon.Y}
                      teamTarget={teamYTarget}
                      scorePulseId={teamYPulseId}
                      bidEntry={state.bids.east}
                      showBidBubble={showBidBubbles}
                    />
                  </div>

                  {/* Compact Mobile Status Caption anchored at bottom inside felt */}
                  <div className="pointer-events-none sm:hidden absolute bottom-3 left-1/2 -translate-x-1/2 z-20 max-w-[78%]">
                    <div className="px-2.5 py-0.5 rounded-full bg-[#062013]/75 border border-white/12 text-[10px] font-semibold text-[#D6ECE0] truncate">
                      {state.statusBannerBn}
                    </div>
                  </div>
                </div>
              </div>

              {/* Bidding Dock Overlay (Phase 2 when Human bids) */}
              <div className="relative z-35 w-full flex items-center justify-center">
                <AnimatePresence mode="wait">
                  {isHumanBiddingTurn && (
                    <BiddingDock
                      key="bidding-dock"
                      highestBid={state.highestBid}
                      onBid={(amount) => {
                        triggerHaptic(settings.vibrationEnabled, 14);
                        submitBidAction('south', 'bid', amount);
                      }}
                      onPass={() => {
                        triggerHaptic(settings.vibrationEnabled, 10);
                        submitBidAction('south', 'pass');
                      }}
                    />
                  )}
                </AnimatePresence>
              </div>

              {/* Bottom Edge: South Avatar + Username Pill + Full-Width Fanned User Hand */}
              <PlayerHand
                profile={profile}
                playerName={state.playerNames.south}
                teamName={state.teamNames.X}
                cards={state.hands.south}
                selectedCardId={state.selectedCardId}
                hasHiddenTrumpInSlot={
                  state.trump.hiddenBy === 'south' && state.trump.cardInCenterSlot
                }
                isDealer={state.dealerSeat === 'south'}
                isActiveTurn={state.activeTurnSeat === 'south'}
                isHumanHideTrumpTurn={isHumanHideTrumpTurn}
                isHumanTrickTurn={isHumanTrickTurn}
                legalCardIds={humanLegalCardIds}
                canShowTrump={canHumanShowTrump}
                leadSuit={state.leadSuit}
                isHighestBidder={state.highestBidder === 'south'}
                teamTricksWon={state.roundTricksWon.X}
                teamTarget={teamXTarget}
                scorePulseId={teamXPulseId}
                bidEntry={state.bids.south}
                showBidBubble={showBidBubbles}
                onCardClick={handleCardClick}
                onConfirmHideTrump={(cardId) => {
                  triggerHaptic(settings.vibrationEnabled, 16);
                  commitHiddenTrump('south', cardId);
                }}
                onConfirmPlaySelected={(cardId) => {
                  triggerHaptic(settings.vibrationEnabled, 14);
                  playCard('south', cardId);
                }}
                onShowTrump={() => {
                  triggerHaptic(settings.vibrationEnabled, 22);
                  triggerShowTrump('south', false);
                }}
              />
            </main>
          </motion.div>
        )}
      </AnimatePresence>

      {/* First-Time Launch Username Setup Modal */}
      <FirstTimeUsernameModal
        open={firstLaunchOpen}
        initialAvatarId={profile.avatarId}
        onComplete={handleCompleteFirstLaunch}
      />

      {/* Lobby Popups: Profile, Settings, Strict Private Lobby */}
      <ProfileModal
        open={profileOpen}
        profile={profile}
        savedPoints={state.cumulativePoints.X}
        roundsPlayed={state.roundHistory.length}
        onSave={handleSaveProfile}
        onClose={() => setProfileOpen(false)}
      />

      <SettingsModal
        open={settingsOpen}
        isMuted={isMuted}
        settings={settings}
        onToggleMute={toggleMute}
        onUpdateSettings={handleUpdateSettings}
        onResetProgress={
          state.phase === 'TITLE'
            ? handleResetProgressFromLobby
            : () => resetMatch('south')
        }
        onClose={() => setSettingsOpen(false)}
      />

      <PrivateLobbyModal
        open={privateLobbyOpen}
        profile={profile}
        onClose={() => setPrivateLobbyOpen(false)}
        onStartPrivateMatch={handleLaunchPrivateMatch}
      />

      {/* Round Summary Modal (End of 13 Tricks) */}
      <RoundSummaryModal
        open={state.phase === 'ROUND_SUMMARY'}
        roundNumber={state.roundNumber}
        dealerSeat={state.dealerSeat}
        playerNames={state.playerNames}
        teamNames={state.teamNames}
        matchTargetScore={settings.matchTargetScore}
        scoreResult={state.lastRoundScore}
        cumulativePoints={state.cumulativePoints}
        roundHistory={state.roundHistory}
        onNextRound={startNextRound}
        onResetMatch={() => resetMatch('south')}
      />

      {/* Royal-Blue Scoreboard & History Inspection Modal */}
      <RoundSummaryModal
        open={historyOpen && state.phase !== 'ROUND_SUMMARY'}
        roundNumber={state.roundNumber}
        dealerSeat={state.dealerSeat}
        playerNames={state.playerNames}
        teamNames={state.teamNames}
        matchTargetScore={settings.matchTargetScore}
        scoreResult={null}
        cumulativePoints={state.cumulativePoints}
        roundHistory={state.roundHistory}
        historyOnlyMode
        onNextRound={startNextRound}
        onResetMatch={() => {
          setHistoryOpen(false);
          resetMatch('south');
        }}
        onClose={() => setHistoryOpen(false)}
      />

      {/* Rules (?) & In-Game Menu Modals */}
      <RulesModal open={rulesOpen} onClose={() => setRulesOpen(false)} />
      <GameMenuModal
        open={menuOpen}
        roundNumber={state.roundNumber}
        dealerName={state.playerNames[state.dealerSeat]}
        hasHistory={hasSavedProgress}
        onClose={() => setMenuOpen(false)}
        onOpenHistory={() => setHistoryOpen(true)}
        onNextRound={startNextRound}
        onResetMatch={() => resetMatch('south')}
        onReturnTitle={handleReturnToTitle}
      />
    </>
  );
}
