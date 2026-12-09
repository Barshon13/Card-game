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
import { HiddenTrumpSlot, TableCenter } from './components/TableCenter';
import { LastTrickPopover } from './components/TableExtras';
import { TitleScreen } from './components/TitleScreen';
import { TopHud } from './components/TopHud';
import { createOfflinePlayerNames } from './engine/deck';
import { LanguageProvider } from './engine/i18n';
import { networkManager } from './engine/networkManager';
import {
  AppLanguage,
  GameSettings,
  getActiveTableTheme,
  hasSavedPlayerProfile,
  loadGameSettings,
  loadPlayerProfile,
  PlayerProfile,
  saveGameSettings,
  savePlayerProfile,
  TABLE_THEMES,
  triggerHaptic,
} from './engine/profileStorage';
import { Card, MatchIdentityConfig, SeatId } from './engine/types';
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
    isHumanAutoSevenMandatory,
    isHumanHideTrumpTurn,
    isHumanTrickTurn,
    humanLegalCardIds,
    canHumanShowTrump,
    canOfferOfflineUndo,
    seatReactions,
    turnTimer,
    peerConnectionStatus,
    sendReaction,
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
    performOfflineRewardedUndo,
    pendingRemoteMove,
    remoteMoveError,
    dismissRemoteMoveError,
  } = useDakGame(offlineIdentity, settings.matchTargetScore);

  useEffect(() => {
    syncOfflineIdentity(offlineIdentity);
  }, [offlineIdentity, syncOfflineIdentity]);

  // Reconnect & Disconnect Protection: auto-rejoin exact Private seat if saved in sessionStorage
  useEffect(() => {
    let active = true;
    networkManager.attemptAutoRejoin(profile.name, profile.avatarId).then((res) => {
      if (!active || !res.restored || !res.identity) return;
      startPrivateMatch(res.identity);
    });
    return () => {
      active = false;
    };
  }, []);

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

  const handleChangeLanguage = (nextLang: AppLanguage) => {
    const next: GameSettings = { ...settings, language: nextLang };
    setSettings(next);
    saveGameSettings(next);
    triggerHaptic(settings.vibrationEnabled, 8);
  };

  const handleCardClick = (card: Card) => {
    triggerHaptic(settings.vibrationEnabled, 10);

    if (isHumanHideTrumpTurn) {
      // Single tap immediately selects & glides card into the blue locked card-back icon in Top HUD
      commitHiddenTrump('south', card.id);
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

  const handleSwipePlayCard = (card: Card) => {
    triggerHaptic(settings.vibrationEnabled, 14);
    if (isHumanHideTrumpTurn) {
      commitHiddenTrump('south', card.id);
      return;
    }
    if (isHumanTrickTurn && humanLegalCardIds.has(card.id)) {
      playCard('south', card.id);
    }
  };

  const isBidPhaseOrWinnerHold =
    state.phase === 'BIDDING' ||
    state.phase === 'HIDE_TRUMP' ||
    state.phase === 'DEALING_WAVE_2' ||
    state.phase === 'DEALING_PAUSE' ||
    state.phase === 'DEALING_WAVE_3';

  const isBiddingFinalized =
    state.phase !== 'TITLE' &&
    state.phase !== 'DEALING_WAVE_1' &&
    state.phase !== 'BIDDING' &&
    roundTargets.callingTeam !== null;

  const teamXTarget = isBiddingFinalized
    ? roundTargets.callingTeam === 'X'
      ? roundTargets.callingTarget
      : roundTargets.oppositeTeam === 'X'
        ? roundTargets.oppositeTarget
        : null
    : null;

  const teamYTarget = isBiddingFinalized
    ? roundTargets.callingTeam === 'Y'
      ? roundTargets.callingTarget
      : roundTargets.oppositeTeam === 'Y'
        ? roundTargets.oppositeTarget
        : null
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
    <LanguageProvider language={settings.language} onChangeLanguage={handleChangeLanguage}>
      <AppStage
        profile={profile}
        settings={settings}
        firstLaunchOpen={firstLaunchOpen}
        state={state}
        roundTargets={roundTargets}
        isMuted={isMuted}
        hasSavedProgress={hasSavedProgress}
        isHumanBiddingTurn={isHumanBiddingTurn}
        isHumanAutoSevenMandatory={isHumanAutoSevenMandatory}
        isHumanHideTrumpTurn={isHumanHideTrumpTurn}
        isHumanTrickTurn={isHumanTrickTurn}
        humanLegalCardIds={humanLegalCardIds}
        canHumanShowTrump={canHumanShowTrump}
        canOfferOfflineUndo={canOfferOfflineUndo}
        seatReactions={seatReactions}
        turnTimer={turnTimer}
        peerConnectionStatus={peerConnectionStatus}
        showBidBubbles={isBidPhaseOrWinnerHold}
        teamXTarget={teamXTarget}
        teamYTarget={teamYTarget}
        teamXPulseId={teamXPulseId}
        teamYPulseId={teamYPulseId}
        rulesOpen={rulesOpen}
        menuOpen={menuOpen}
        settingsOpen={settingsOpen}
        profileOpen={profileOpen}
        privateLobbyOpen={privateLobbyOpen}
        historyOpen={historyOpen}
        setRulesOpen={setRulesOpen}
        setMenuOpen={setMenuOpen}
        setSettingsOpen={setSettingsOpen}
        setProfileOpen={setProfileOpen}
        setPrivateLobbyOpen={setPrivateLobbyOpen}
        setHistoryOpen={setHistoryOpen}
        toggleMute={toggleMute}
        handleSaveProfile={handleSaveProfile}
        handleCompleteFirstLaunch={handleCompleteFirstLaunch}
        handleUpdateSettings={handleUpdateSettings}
        handleCardClick={handleCardClick}
        handleSwipePlayCard={handleSwipePlayCard}
        handleSendReaction={(text) => {
          triggerHaptic(settings.vibrationEnabled, 8);
          sendReaction(text);
        }}
        handleLaunchOfflineMatch={handleLaunchOfflineMatch}
        handleLaunchPrivateMatch={handleLaunchPrivateMatch}
        handleReturnToTitle={handleReturnToTitle}
        handleResetProgressFromLobby={handleResetProgressFromLobby}
        submitBidAction={submitBidAction}
        playCard={playCard}
        triggerShowTrump={triggerShowTrump}
        performOfflineRewardedUndo={performOfflineRewardedUndo}
        pendingRemoteMove={pendingRemoteMove}
        remoteMoveError={remoteMoveError}
        dismissRemoteMoveError={dismissRemoteMoveError}
        startNextRound={startNextRound}
        resetMatch={resetMatch}
      />
    </LanguageProvider>
  );
}

interface AppStageProps {
  profile: PlayerProfile;
  settings: GameSettings;
  firstLaunchOpen: boolean;
  state: ReturnType<typeof useDakGame>['state'];
  roundTargets: ReturnType<typeof useDakGame>['roundTargets'];
  isMuted: boolean;
  hasSavedProgress: boolean;
  isHumanBiddingTurn: boolean;
  isHumanAutoSevenMandatory: boolean;
  isHumanHideTrumpTurn: boolean;
  isHumanTrickTurn: boolean;
  humanLegalCardIds: Set<string>;
  canHumanShowTrump: boolean;
  canOfferOfflineUndo: boolean;
  seatReactions: ReturnType<typeof useDakGame>['seatReactions'];
  turnTimer: ReturnType<typeof useDakGame>['turnTimer'];
  peerConnectionStatus: ReturnType<typeof useDakGame>['peerConnectionStatus'];
  showBidBubbles: boolean;
  teamXTarget: number | null;
  teamYTarget: number | null;
  teamXPulseId: number | null;
  teamYPulseId: number | null;
  rulesOpen: boolean;
  menuOpen: boolean;
  settingsOpen: boolean;
  profileOpen: boolean;
  privateLobbyOpen: boolean;
  historyOpen: boolean;
  setRulesOpen: (v: boolean) => void;
  setMenuOpen: (v: boolean) => void;
  setSettingsOpen: (v: boolean) => void;
  setProfileOpen: (v: boolean) => void;
  setPrivateLobbyOpen: (v: boolean) => void;
  setHistoryOpen: (v: boolean) => void;
  toggleMute: () => void;
  handleSaveProfile: (next: PlayerProfile) => void;
  handleCompleteFirstLaunch: (next: PlayerProfile) => void;
  handleUpdateSettings: (next: GameSettings) => void;
  handleCardClick: (card: Card) => void;
  handleSwipePlayCard: (card: Card) => void;
  handleSendReaction: (text: string) => void;
  handleLaunchOfflineMatch: () => void;
  handleLaunchPrivateMatch: (identity: MatchIdentityConfig) => void;
  handleReturnToTitle: () => void;
  handleResetProgressFromLobby: () => void;
  submitBidAction: ReturnType<typeof useDakGame>['submitBidAction'];
  playCard: ReturnType<typeof useDakGame>['playCard'];
  triggerShowTrump: ReturnType<typeof useDakGame>['triggerShowTrump'];
  performOfflineRewardedUndo: () => boolean;
  pendingRemoteMove: ReturnType<typeof useDakGame>['pendingRemoteMove'];
  remoteMoveError: ReturnType<typeof useDakGame>['remoteMoveError'];
  dismissRemoteMoveError: () => void;
  startNextRound: () => void;
  resetMatch: ReturnType<typeof useDakGame>['resetMatch'];
}

function AppStage({
  profile,
  settings,
  firstLaunchOpen,
  state,
  roundTargets,
  isMuted,
  hasSavedProgress,
  isHumanBiddingTurn,
  isHumanAutoSevenMandatory,
  isHumanHideTrumpTurn,
  isHumanTrickTurn,
  humanLegalCardIds,
  canHumanShowTrump,
  canOfferOfflineUndo,
  seatReactions,
  turnTimer,
  peerConnectionStatus,
  showBidBubbles,
  teamXTarget,
  teamYTarget,
  teamXPulseId,
  teamYPulseId,
  rulesOpen,
  menuOpen,
  settingsOpen,
  profileOpen,
  privateLobbyOpen,
  historyOpen,
  setRulesOpen,
  setMenuOpen,
  setSettingsOpen,
  setProfileOpen,
  setPrivateLobbyOpen,
  setHistoryOpen,
  toggleMute,
  handleSaveProfile,
  handleCompleteFirstLaunch,
  handleUpdateSettings,
  handleCardClick,
  handleSwipePlayCard,
  handleSendReaction,
  handleLaunchOfflineMatch,
  handleLaunchPrivateMatch,
  handleReturnToTitle,
  handleResetProgressFromLobby,
  submitBidAction,
  playCard,
  triggerShowTrump,
  performOfflineRewardedUndo,
  pendingRemoteMove,
  remoteMoveError,
  dismissRemoteMoveError,
  startNextRound,
  resetMatch,
}: AppStageProps) {
  const isPrivateMatch = state.matchMode === 'PRIVATE';
  const activeThemeId = getActiveTableTheme(settings);
  const activeThemeMeta = TABLE_THEMES[activeThemeId];

  const getSeatTurnTimer = (seat: SeatId) =>
    turnTimer && turnTimer.seat === seat
      ? {
          secondsLeft: turnTimer.secondsLeft,
          totalSeconds: turnTimer.totalSeconds,
          startedAt: turnTimer.startedAt,
          turnKey: turnTimer.turnKey,
        }
      : null;

  const getSeatConnectionStatus = (seat: SeatId) =>
    isPrivateMatch ? peerConnectionStatus[seat] : null;

  const showSeatBidBubble = (_seat: SeatId) => {
    return showBidBubbles && state.phase === 'BIDDING';
  };

  return (
    <div className="relative h-[100dvh] w-full overflow-hidden bg-[#04150D]">
      <AnimatePresence initial={false}>
        {state.phase === 'TITLE' ? (
          <motion.div
            key="lobby-view"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.2, ease: 'easeOut' }}
            className="fixed inset-0 z-10 w-full h-[100dvh]"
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
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.2, ease: 'easeOut' }}
            className="fixed inset-0 z-20 h-[100dvh] w-full dak-wood-ambient overflow-hidden"
          >
            {/* Minimal Top HUD Strip: Back (<) on Top-Left & Settings (⚙) on Top-Right */}
            <TopHud
              onBack={handleReturnToTitle}
              onOpenMenu={() => setMenuOpen(true)}
              onOpenSettings={() => setSettingsOpen(true)}
            />

            {/* Landscape Table Play Area */}
            <main className="relative h-full w-full overflow-hidden">
              {/* Oval Emerald Felt Table with Mahogany Rim — expanded width with all 3 opponent avatars & Trump Slot inside */}
              <div
                className="pointer-events-none absolute inset-x-0 flex items-center justify-center"
                style={{
                  top: 'calc(max(10px, env(safe-area-inset-top)) + 2px)',
                  bottom: 'clamp(86px, calc(19.5vh + 10px), 108px)',
                }}
              >
                <div
                  className="pointer-events-auto relative h-full max-h-[440px] dak-leather-rim rounded-[88px] sm:rounded-[136px] md:rounded-[180px] p-2 sm:p-2.5 flex"
                  style={{ width: 'min(94vw, 820px)', margin: '0 auto' }}
                >
                  {/* Inner Oval Felt matching active Table Theme (Classic Emerald, Royal Blue, Classic Maroon, Golden VIP) */}
                  <div
                    className="relative flex-1 dak-oval-felt rounded-[78px] sm:rounded-[126px] md:rounded-[170px] flex items-center justify-center overflow-visible transition-colors duration-300"
                    style={
                      activeThemeId !== 'EMERALD'
                        ? {
                            background: `radial-gradient(ellipse at 50% 50%, ${activeThemeMeta.feltColors[0]} 0%, ${activeThemeMeta.feltColors[1]} 58%, ${activeThemeMeta.feltColors[2]} 100%)`,
                          }
                        : undefined
                    }
                  >
                    {/* Top-Left Inner Curve: Hidden / Exact Revealed Trump Card Slot */}
                    <HiddenTrumpSlot
                      state={state}
                      isHumanHideTrumpTurn={isHumanHideTrumpTurn}
                      canShowTrump={canHumanShowTrump}
                      onShowTrump={() => {
                        triggerHaptic(settings.vibrationEnabled, 22);
                        triggerShowTrump('south', false);
                      }}
                    />

                    {/* TOP PLAYER (Partner): Centered cleanly inside the top inner edge of the green felt */}
                    <div className="absolute top-[10px] left-1/2 -translate-x-1/2 z-30">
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
                        showBidBubble={showSeatBidBubble('north')}
                        turnTimer={getSeatTurnTimer('north')}
                        connectionStatus={getSeatConnectionStatus('north')}
                        reaction={seatReactions.north ?? null}
                      />
                    </div>

                    {/* LEFT PLAYER (Bot 1): Centered vertically inside the left inner edge of the green felt */}
                    <div className="absolute left-[14px] top-1/2 -translate-y-1/2 z-30">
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
                        showBidBubble={showSeatBidBubble('west')}
                        turnTimer={getSeatTurnTimer('west')}
                        connectionStatus={getSeatConnectionStatus('west')}
                        reaction={seatReactions.west ?? null}
                      />
                    </div>

                    {/* RIGHT PLAYER (Bot 2): Centered vertically inside the right inner edge of the green felt */}
                    <div className="absolute right-[14px] top-1/2 -translate-y-1/2 z-30">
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
                        showBidBubble={showSeatBidBubble('east')}
                        turnTimer={getSeatTurnTimer('east')}
                        connectionStatus={getSeatConnectionStatus('east')}
                        reaction={seatReactions.east ?? null}
                      />
                    </div>

                    {/* Top-Right Felt Utility Group: 1-Time Offline Undo (Ad) + Last Trick Viewer + Crisp White Notepad Scoreboard */}
                    <div className="absolute top-[10px] right-[44px] sm:right-[68px] md:right-[88px] z-30 flex items-center gap-1.5">
                      {state.matchMode === 'OFFLINE' &&
                        state.phase === 'TRICK_PLAY' &&
                        canOfferOfflineUndo && (
                          <button
                            type="button"
                            onClick={() => {
                              triggerHaptic(settings.vibrationEnabled, 14);
                              performOfflineRewardedUndo();
                            }}
                            title="1-Time Offline Undo (Rewarded Video Ad)"
                            className="inline-flex items-center gap-1 px-2.5 py-1 rounded-full bg-gradient-to-r from-[#92400E] to-[#B45309] border border-[#FACC15] text-[10px] font-black text-white shadow-lg hover:brightness-110 active:scale-95 transition-all cursor-pointer"
                          >
                            <span>↺ UNDO (AD)</span>
                          </button>
                        )}
                      <LastTrickPopover
                        lastTrick={state.lastCompletedTrick}
                        playerNames={state.playerNames}
                      />
                      <button
                        type="button"
                        onClick={() => setHistoryOpen(true)}
                        aria-label="Open Scoreboard"
                        title="Scoreboard"
                        className="group inline-flex items-center justify-center gap-1.5 px-2 py-1 rounded-lg bg-black/38 hover:bg-black/52 border border-white/25 shadow-lg transition-all active:scale-95 cursor-pointer tabular-nums leading-none"
                      >
                        <svg
                          viewBox="0 0 28 32"
                          className="w-4 h-5 sm:w-5 sm:h-6 drop-shadow-[0_2px_4px_rgba(0,0,0,0.45)] shrink-0 group-hover:scale-105 transition-transform"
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
                        <span className="text-[10.5px] sm:text-xs font-black text-white leading-none drop-shadow">
                          {state.cumulativePoints.X}:{state.cumulativePoints.Y}
                        </span>
                      </button>
                    </div>

                    {/* Center Cross-Cluster, Q-K-A Felt Watermark, Deal Deck & Reveal Animation */}
                    <div className="w-full h-full flex items-center justify-center">
                      <TableCenter
                        state={state}
                        isHumanHideTrumpTurn={isHumanHideTrumpTurn}
                      />
                    </div>

                    {/* Dead-Center Golden-Bordered 4x2 Bidding Panel */}
                    <div className="pointer-events-none absolute inset-x-0 top-[54%] -translate-y-1/2 z-40 flex items-center justify-center px-2">
                      <AnimatePresence mode="wait">
                        {isHumanBiddingTurn && (
                          <BiddingDock
                            key="bidding-dock"
                            playerName={state.playerNames.south}
                            highestBid={state.highestBid}
                            highestBidderName={
                              state.highestBidder ? state.playerNames[state.highestBidder] : null
                            }
                            isAutoSevenMandatory={isHumanAutoSevenMandatory}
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

                  </div>
                </div>
              </div>

              {/* Minimal Hidden Trump Selection Pill ONLY when human must pick a card to hide */}
              <div
                className="pointer-events-none absolute left-1/2 -translate-x-1/2 z-35 flex flex-col items-center gap-2"
                style={{ bottom: 'clamp(116px, calc(21vh + 34px), 136px)' }}
              >
                <AnimatePresence>
                  {isHumanHideTrumpTurn && (
                    <motion.div
                      key="hide-trump-banner"
                      initial={{ opacity: 0, y: 8, scale: 0.92 }}
                      animate={{
                        opacity: 1,
                        y: 0,
                        scale: 1,
                        boxShadow: [
                          '0 4px 16px rgba(0,0,0,0.55), 0 0 8px rgba(250,204,21,0.28)',
                          '0 4px 16px rgba(0,0,0,0.55), 0 0 18px rgba(250,204,21,0.55)',
                          '0 4px 16px rgba(0,0,0,0.55), 0 0 8px rgba(250,204,21,0.28)',
                        ],
                      }}
                      exit={{ opacity: 0, y: 6, scale: 0.92 }}
                      transition={{
                        opacity: { duration: 0.18 },
                        y: { type: 'spring', stiffness: 420, damping: 26 },
                        scale: { type: 'spring', stiffness: 420, damping: 26 },
                        boxShadow: { duration: 1.8, repeat: Infinity, ease: 'easeInOut' },
                      }}
                      className="px-3.5 py-1 rounded-full bg-[rgba(0,0,0,0.72)] border border-[#EAB308] text-xs font-extrabold text-[#FEF08A] inline-flex items-center gap-1.5 whitespace-nowrap backdrop-blur-xs will-change-[transform,opacity]"
                    >
                      <span aria-hidden="true">🔒</span>
                      <span>Select Trump</span>
                    </motion.div>
                  )}
                </AnimatePresence>
                {/* Guest → host move feedback: sending state + host rejection.
                    (state.toast is set by the hook but never rendered in the
                    web app, so rejections are shown here explicitly.) */}
                <AnimatePresence>
                  {pendingRemoteMove && (
                    <motion.div
                      key="remote-move-pending"
                      initial={{ opacity: 0, y: 8, scale: 0.92 }}
                      animate={{ opacity: 1, y: 0, scale: 1 }}
                      exit={{ opacity: 0, y: 6, scale: 0.92 }}
                      transition={{ opacity: { duration: 0.18 } }}
                      className="px-3.5 py-1 rounded-full bg-[rgba(0,0,0,0.72)] border border-[#38BDF8] text-xs font-extrabold text-[#BAE6FD] inline-flex items-center gap-1.5 whitespace-nowrap backdrop-blur-xs"
                    >
                      <span
                        className="inline-block h-2 w-2 rounded-full bg-[#38BDF8] animate-pulse"
                        aria-hidden="true"
                      />
                      <span>{pendingRemoteMove.labelBn} পাঠানো হচ্ছে…</span>
                    </motion.div>
                  )}
                  {remoteMoveError && !pendingRemoteMove && (
                    <motion.div
                      key="remote-move-error"
                      initial={{ opacity: 0, y: 8, scale: 0.92 }}
                      animate={{ opacity: 1, y: 0, scale: 1 }}
                      exit={{ opacity: 0, y: 6, scale: 0.92 }}
                      transition={{ opacity: { duration: 0.18 } }}
                      className="pointer-events-auto px-3.5 py-1 rounded-full bg-[rgba(0,0,0,0.72)] border border-[#F87171] text-xs font-extrabold text-[#FECACA] inline-flex items-center gap-1.5 whitespace-nowrap backdrop-blur-xs"
                    >
                      <span>{remoteMoveError.reasonBn}</span>
                      <button
                        type="button"
                        aria-label="বন্ধ করুন"
                        onClick={dismissRemoteMoveError}
                        className="pointer-events-auto ml-1 rounded-full px-1.5 py-0.5 text-[#FECACA] hover:bg-white/10"
                      >
                        ✕
                      </button>
                    </motion.div>
                  )}
                </AnimatePresence>
              </div>

              {/* BOTTOM PLAYER (South): Fanned Hand raised cleanly above bottom edge + bottom-left badge + Quick Chat */}
              <PlayerHand
                profile={profile}
                playerName={state.playerNames.south}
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
                isHighestBidder={state.highestBidder === 'south'}
                teamTricksWon={state.roundTricksWon.X}
                teamTarget={teamXTarget}
                scorePulseId={teamXPulseId}
                bidEntry={state.bids.south}
                showBidBubble={showSeatBidBubble('south')}
                turnTimer={getSeatTurnTimer('south')}
                connectionStatus={getSeatConnectionStatus('south')}
                reaction={seatReactions.south ?? null}
                onCardClick={handleCardClick}
                onSwipePlayCard={handleSwipePlayCard}
                onConfirmPlaySelected={(cardId) => {
                  triggerHaptic(settings.vibrationEnabled, 14);
                  playCard('south', cardId);
                }}
                onSendReaction={handleSendReaction}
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
        open={state.phase === 'ROUND_SUMMARY' || state.phase === 'MATCH_END'}
        roundNumber={state.roundNumber}
        dealerSeat={state.dealerSeat}
        playerNames={state.playerNames}
        teamNames={state.teamNames}
        matchTargetScore={settings.matchTargetScore}
        scoreResult={state.lastRoundScore}
        cumulativePoints={state.cumulativePoints}
        roundHistory={state.roundHistory}
        isMatchOver={state.phase === 'MATCH_END'}
        onNextRound={startNextRound}
        onResetMatch={() => resetMatch('south')}
        onNewMatch={handleReturnToTitle}
        onRematch={() => resetMatch('south')}
      />

      {/* Royal-Blue Scoreboard & History Inspection Modal */}
      <RoundSummaryModal
        open={historyOpen && state.phase !== 'ROUND_SUMMARY' && state.phase !== 'MATCH_END'}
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
    </div>
  );
}
