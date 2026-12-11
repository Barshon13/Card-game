package com.barshon.dak.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import com.barshon.dak.engine.AppLanguage
import com.barshon.dak.engine.AudioTheme
import com.barshon.dak.engine.BackgroundSong
import com.barshon.dak.engine.TableTheme

@Immutable
data class DakStrings(
    val language: AppLanguage,
    // Greetings & Welcome
    val goodMorning: String,
    val goodAfternoon: String,
    val goodEvening: String,
    val readyForQuickHand: String,
    val pullUpAChair: String,
    val welcomeToTable: String,
    val edit: String,
    // Home Screen
    val scorePrefix: String,
    val welcomeBack: (String) -> String,
    val rules: String,
    val settings: String,
    val privateTitle: String,
    val privateSubtitle: String,
    val offlineTitle: String,
    val offlineSubtitle: String,
    val tableThemesTitle: String,
    // Settings Modal
    val languageLabel: String,
    val soundEffects: String,
    val vibration: String,
    val backgroundMusic: String,
    val musicVolume: String,
    val audioThemeLabel: String,
    val mutedTag: String,
    val matchTargetScore: String,
    val customTargetLabel: String,
    val targetShortLabel: String,
    val customTargetRangeHint: String,
    val yourTeam: String,
    val opponentTeam: String,
    val tableThemeLabel: String,
    val vipUnlockTapPreview: String,
    val tapToSwitchFelt: String,
    val vipActiveRemainingMinutes: (Int) -> String,
    val adLimitRetryMinutes: (Int) -> String,
    val resetMatch: String,
    val save: String,
    val close: String,
    // Table Theme Modal
    val tableThemeModalTitle: String,
    val tableThemeModalSubtitle: String,
    val applyTheme: String,
    val activeThemeOnTable: String,
    val activeThemeRemainingMinutes: (Int) -> String,
    // Private Lobby Modal
    val privateRoomTitle: String,
    val onlineRoomTab: String,
    val bluetoothNearbyTab: String,
    val hostTab: String,
    val joinTab: String,
    val copyCode: String,
    val copied: String,
    val share: String,
    val generateRoomCodeHint: String,
    val createRoom: String,
    val creating: String,
    val enterFourDigitCode: String,
    val joinRoom: String,
    val joining: String,
    val stopScan: String,
    val closeRoom: String,
    val leaveRoom: String,
    val startGame: String,
    // Pause / Leave / Resume / Scoreboard
    val gamePaused: String,
    val resume: String,
    val saveAndExit: String,
    val restartMatch: String,
    val leaveMatchTitle: String,
    val leaveMatchConfirm: String,
    val cancel: String,
    val leave: String,
    val scoreboard: String,
    val nextRound: String,
    val rematch: String,
    val backToHome: String,
    val savedOfflineTitle: String,
    val resumeSaved: String,
    val startNewMatch: String,
    // Daily Challenge, Leaderboard, How-to-Play, Quick Chat
    val dailyChallengeLabel: String,
    val dailyCompletedBadge: String,
    val dailyStreakLabel: (Int) -> String,
    val leaderboardTitle: String,
    val leaderboardEmpty: String,
    val winsLabel: String,
    val lossesLabel: String,
    val winRateLabel: String,
    val streakLabel: String,
    val bestStreakLabel: String,
    val playerCol: String,
    val howToPlayTitle: String,
    val howToPlayBtn: String,
    val stepBack: String,
    val stepNext: String,
    val stepGotIt: String,
    val guideSteps: List<Pair<String, String>>,
    val quickChatTitle: String,
) {
    fun tableThemeName(theme: TableTheme): String = when (language) {
        AppLanguage.ENGLISH -> theme.displayName
        AppLanguage.BENGALI -> when (theme) {
            TableTheme.LIQUID_GLASS -> "লিকুইড গ্লাস"
            TableTheme.CASINO_ROYALE -> "ক্যাসিনো রয়্যাল"
            TableTheme.MINIMAL_LIGHT -> "মিনিমাল লাইট"
            TableTheme.NEON_NIGHT -> "নিয়ন নাইট"
            TableTheme.HERITAGE -> "ঐতিহ্য"
            TableTheme.EMERALD -> "ক্লাসিক এমেরাল্ড"
            TableTheme.ROYAL_BLUE -> "রয়্যাল ব্লু"
            TableTheme.CLASSIC_MAROON -> "ক্লাসিক মেরুন"
            TableTheme.GOLDEN_VIP -> "গোল্ডেন ভিআইপি"
            TableTheme.ROYAL_CRIMSON_VELVET -> "রয়্যাল ক্রিমসন ভেলভেট"
            TableTheme.MIDNIGHT_SAPPHIRE_VIP -> "মিডনাইট স্যাফায়ার ভিআইপি"
            TableTheme.OBSIDIAN_GOLD -> "অবসিডিয়ান গোল্ড"
            TableTheme.IMPERIAL_AMETHYST -> "ইম্পেরিয়াল অ্যামেথিস্ট"
            TableTheme.EMERALD_GRANDMASTER -> "এমেরাল্ড গ্র্যান্ডমাস্টার"
        }
    }

    fun backgroundSongName(song: BackgroundSong): String = when (language) {
        AppLanguage.ENGLISH -> song.displayName
        AppLanguage.BENGALI -> when (song) {
            BackgroundSong.CLASSIC_LOUNGE -> "ক্লাসিক লাউঞ্জ"
            BackgroundSong.ZEN_GARDEN -> "জেন গার্ডেন"
            BackgroundSong.MIDNIGHT_JAZZ -> "মিডনাইট জ্যাজ"
            BackgroundSong.ROYAL_CASINO_VELVET -> "রয়্যাল ক্যাসিনো ভেলভেট"
            BackgroundSong.GOLDEN_TABLA -> "গোল্ডেন তবলা"
            BackgroundSong.DEEP_EMERALD -> "ডিপ এমেরাল্ড"
            BackgroundSong.HIGH_STAKES_SYNTH -> "হাই স্টেকস সিন্থ"
        }
    }

    fun backgroundSongDescription(song: BackgroundSong): String = when (language) {
        AppLanguage.ENGLISH -> song.description
        AppLanguage.BENGALI -> when (song) {
            BackgroundSong.CLASSIC_LOUNGE -> "উষ্ণ লাউঞ্জ সুর — ক্লাসিক ডাক পরিবেশ"
            BackgroundSong.ZEN_GARDEN -> "নরম পেন্টাটোনিক সুর — শান্ত ও ধীর"
            BackgroundSong.MIDNIGHT_JAZZ -> "মসৃণ জ্যাজ সুর ও ওয়াকিং বেস"
            BackgroundSong.ROYAL_CASINO_VELVET -> "মার্জিত সুইং ও ঝলমলে সুর"
            BackgroundSong.GOLDEN_TABLA -> "উষ্ণ ড্রোনের ওপর মৃদু তবলার ছন্দ"
            BackgroundSong.DEEP_EMERALD -> "গভীর ধীর সুর ও নিচু বেস ড্রোন"
            BackgroundSong.HIGH_STAKES_SYNTH -> "উত্তেজনাপূর্ণ সিন্থ বিট"
        }
    }

    fun audioThemeName(theme: AudioTheme): String = when (language) {
        AppLanguage.ENGLISH -> theme.displayName
        AppLanguage.BENGALI -> when (theme) {
            AudioTheme.CLASSIC_CASINO -> "ক্লাসিক ক্যাসিনো"
            AudioTheme.ZEN_WOOD -> "জেন উড"
            AudioTheme.MODERN_MINIMALIST -> "মিনিমালিস্ট"
        }
    }

    fun audioThemeDescription(theme: AudioTheme): String = when (language) {
        AppLanguage.ENGLISH -> theme.description
        AppLanguage.BENGALI -> when (theme) {
            AudioTheme.CLASSIC_CASINO -> "স্পষ্ট তাসের শব্দ ও ক্লাসিক ক্যাসিনো সুর"
            AudioTheme.ZEN_WOOD -> "মৃদু কাঠের টোকা ও প্রশান্ত বাঁশির ধ্বনি"
            AudioTheme.MODERN_MINIMALIST -> "হালকা আধুনিক ক্লিক ও স্বচ্ছ কাঁচের সুর"
        }
    }
}

val EnglishDakStrings = DakStrings(
    language = AppLanguage.ENGLISH,
    goodMorning = "Good Morning",
    goodAfternoon = "Good Afternoon",
    goodEvening = "Good Evening",
    readyForQuickHand = "Ready for a quick hand?",
    pullUpAChair = "Pull Up a Chair",
    welcomeToTable = "Welcome to the Table",
    edit = "Edit",
    scorePrefix = "Score",
    welcomeBack = { name -> "Welcome back, $name!" },
    rules = "Rules",
    settings = "Settings",
    privateTitle = "PRIVATE",
    privateSubtitle = "Play with Friends",
    offlineTitle = "OFFLINE",
    offlineSubtitle = "Solo vs Smart Bots",
    tableThemesTitle = "TABLE THEMES",
    languageLabel = "Language",
    soundEffects = "Sound Effects",
    vibration = "Vibration",
    backgroundMusic = "Background Music",
    musicVolume = "Music Volume",
    audioThemeLabel = "Audio Theme",
    mutedTag = "Muted",
    matchTargetScore = "Match Target Score",
    customTargetLabel = "Custom",
    targetShortLabel = "Target",
    customTargetRangeHint = "15 – 500 pts",
    yourTeam = "Your Team",
    opponentTeam = "Opponent Team",
    tableThemeLabel = "Table Theme",
    vipUnlockTapPreview = "1h VIP Unlock • Tap to preview",
    tapToSwitchFelt = "Tap to switch table felt",
    vipActiveRemainingMinutes = { m -> "VIP Active • ${m}m left" },
    adLimitRetryMinutes = { m -> "Try again in ${m}m" },
    resetMatch = "Reset Match",
    save = "Save",
    close = "Close",
    tableThemeModalTitle = "Table Theme (1h VIP Unlock)",
    tableThemeModalSubtitle = "Tap any theme to preview on a live table",
    applyTheme = "Apply Theme",
    activeThemeOnTable = "✓ Active Theme on Table",
    activeThemeRemainingMinutes = { m -> "✓ Active Theme • ${m}m left" },
    privateRoomTitle = "Private Room",
    onlineRoomTab = "Online Room",
    bluetoothNearbyTab = "Bluetooth Nearby",
    hostTab = "Host",
    joinTab = "Join",
    copyCode = "Copy Code",
    copied = "Copied!",
    share = "Share",
    generateRoomCodeHint = "Generate a 6-character Room Code for friends",
    createRoom = "Create Room",
    creating = "Creating...",
    enterFourDigitCode = "Enter 6-Character Room Code",
    joinRoom = "Join Room",
    joining = "Joining...",
    stopScan = "Stop Scan",
    closeRoom = "Close Room",
    leaveRoom = "Leave Room",
    startGame = "Start Game",
    gamePaused = "Game Paused",
    resume = "Resume",
    saveAndExit = "Save & Exit",
    restartMatch = "Restart Match",
    leaveMatchTitle = "Leave current match?",
    leaveMatchConfirm = "Are you sure you want to leave this match?",
    cancel = "Cancel",
    leave = "Leave",
    scoreboard = "SCORE",
    nextRound = "Next Round",
    rematch = "Rematch",
    backToHome = "Home",
    savedOfflineTitle = "Saved Match Found",
    resumeSaved = "Resume Match",
    startNewMatch = "New Match",
    dailyChallengeLabel = "DAILY CHALLENGE",
    dailyCompletedBadge = "COMPLETED",
    dailyStreakLabel = { d -> "🔥 ${d}d" },
    leaderboardTitle = "Local Leaderboard (Top 10)",
    leaderboardEmpty = "Finish a match to record your first Top 10 entry!",
    winsLabel = "Wins",
    lossesLabel = "Losses",
    winRateLabel = "Win%",
    streakLabel = "Streak",
    bestStreakLabel = "Best",
    playerCol = "Player",
    howToPlayTitle = "How to Play DAK",
    howToPlayBtn = "How to Play",
    stepBack = "Back",
    stepNext = "Next",
    stepGotIt = "Got It!",
    guideSteps = listOf(
        "1. Dealing (5 + 4 + 4)" to "4 players form 2 partner teams sitting across from each other. Everyone gets 5 cards first for bidding, followed by 4 + 4 cards after Trump is hidden (13 cards each).",
        "2. Counter-Clockwise Bidding (7–13)" to "Bidding goes counter-clockwise starting to the right of the dealer. Call a target from 7 to 13 tricks or Pass. If the first 3 pass, the dealer automatically takes the minimum bid of 7.",
        "3. Hidden & Revealed Trump" to "The highest bidder secretly places 1 card face-down as the Trump suit. During trick play, if you have no cards of the led suit, tap Show Trump to reveal it — or it auto-reveals on Trick 13.",
        "4. Follow-Suit & Winning Tricks" to "You must follow the led suit if you hold it. The highest card of the led suit wins the trick — unless a player plays a Trump card after Trump is revealed, in which case the highest Trump wins.",
        "5. Team Scoring & Victory" to "If the calling team wins at least their bid (7–13), they score +bid points; otherwise they lose points. The defending team scores when holding the callers down and capturing 5+ tricks. First team to reach the match target (30 / 50 / 100) wins!",
    ),
    quickChatTitle = "Quick Chat",
)

val BengaliDakStrings = DakStrings(
    language = AppLanguage.BENGALI,
    goodMorning = "শুভ সকাল",
    goodAfternoon = "শুভ অপরাহ্ণ",
    goodEvening = "শুভ সন্ধ্যা",
    readyForQuickHand = "এক হাত খেলতে প্রস্তুত?",
    pullUpAChair = "টেবিলে বসুন",
    welcomeToTable = "টেবিলে স্বাগতম",
    edit = "এডিট",
    scorePrefix = "স্কোর",
    welcomeBack = { name -> "স্বাগতম, $name!" },
    rules = "নিয়মাবলি",
    settings = "সেটিংস",
    privateTitle = "প্রাইভেট",
    privateSubtitle = "বন্ধুদের সাথে খেলুন",
    offlineTitle = "অফলাইন",
    offlineSubtitle = "স্মার্ট বটের সাথে",
    tableThemesTitle = "টেবিল থিম",
    languageLabel = "ভাষা (Language)",
    soundEffects = "সাউন্ড ইফেক্ট",
    vibration = "ভাইব্রেশন",
    backgroundMusic = "ব্যাকগ্রাউন্ড মিউজিক",
    musicVolume = "মিউজিক ভলিউম",
    audioThemeLabel = "অডিও থিম",
    mutedTag = "মিউট",
    matchTargetScore = "ম্যাচ টার্গেট স্কোর",
    customTargetLabel = "কাস্টম",
    targetShortLabel = "টার্গেট",
    customTargetRangeHint = "১৫ – ৫০০ পয়েন্ট",
    yourTeam = "আপনার টিম",
    opponentTeam = "প্রতিপক্ষ টিম",
    tableThemeLabel = "টেবিল থিম",
    vipUnlockTapPreview = "১ ঘণ্টার ভিআইপি • প্রিভিউ দেখুন",
    tapToSwitchFelt = "টেবিল থিম পরিবর্তন করুন",
    vipActiveRemainingMinutes = { m -> "ভিআইপি চালু • $m মিনিট বাকি" },
    adLimitRetryMinutes = { m -> "$m মিনিট পরে আবার চেষ্টা করুন" },
    resetMatch = "ম্যাচ রিসেট",
    save = "সেভ করুন",
    close = "বন্ধ",
    tableThemeModalTitle = "টেবিল থিম (১ ঘণ্টা ভিআইপি)",
    tableThemeModalSubtitle = "লাইভ টেবিল প্রিভিউ দেখতে যেকোনো থিমে ট্যাপ করুন",
    applyTheme = "থিম ব্যবহার করুন",
    activeThemeOnTable = "✓ বর্তমান সক্রিয় থিম",
    activeThemeRemainingMinutes = { m -> "✓ সক্রিয় থিম • $m মিনিট বাকি" },
    privateRoomTitle = "প্রাইভেট রুম",
    onlineRoomTab = "অনলাইন রুম",
    bluetoothNearbyTab = "ব্লুটুথ নিয়ারবাই",
    hostTab = "হোস্ট",
    joinTab = "জয়েন",
    copyCode = "কোড কপি",
    copied = "কপি হয়েছে!",
    share = "শেয়ার",
    generateRoomCodeHint = "বন্ধুদের জন্য ৬-অক্ষরের রুম কোড তৈরি করুন",
    createRoom = "রুম তৈরি করুন",
    creating = "তৈরি হচ্ছে...",
    enterFourDigitCode = "৬-অক্ষরের রুম কোড দিন",
    joinRoom = "রুমে জয়েন",
    joining = "জয়েন হচ্ছে...",
    stopScan = "স্ক্যান বন্ধ",
    closeRoom = "রুম বন্ধ করুন",
    leaveRoom = "রুম ছাড়ুন",
    startGame = "খেলা শুরু",
    gamePaused = "খেলা বিরতি",
    resume = "চালিয়ে যান",
    saveAndExit = "সেভ করে বের হন",
    restartMatch = "নতুন করে শুরু",
    leaveMatchTitle = "বর্তমান ম্যাচ থেকে বের হতে চান?",
    leaveMatchConfirm = "আপনি কি নিশ্চিত যে ম্যাচ থেকে বের হতে চান?",
    cancel = "বাতিল",
    leave = "বের হন",
    scoreboard = "স্কোর",
    nextRound = "পরবর্তী রাউন্ড",
    rematch = "আবার খেলুন",
    backToHome = "হোম",
    savedOfflineTitle = "সেভ করা ম্যাচ পাওয়া গেছে",
    resumeSaved = "আগের ম্যাচ চালু",
    startNewMatch = "নতুন ম্যাচ",
    dailyChallengeLabel = "দৈনিক চ্যালেঞ্জ",
    dailyCompletedBadge = "সম্পন্ন",
    dailyStreakLabel = { d -> "🔥 $d দিন" },
    leaderboardTitle = "লোকাল লিডারবোর্ড (টপ ১০)",
    leaderboardEmpty = "টপ ১০ তালিকায় নাম তুলতে একটি ম্যাচ সম্পন্ন করুন!",
    winsLabel = "জয়",
    lossesLabel = "হার",
    winRateLabel = "জয়%",
    streakLabel = "স্ট্রিক",
    bestStreakLabel = "সেরা",
    playerCol = "খেলোয়াড়",
    howToPlayTitle = "কিভাবে ডাক খেলবেন",
    howToPlayBtn = "খেলার গাইড",
    stepBack = "আগে",
    stepNext = "পরবর্তী",
    stepGotIt = "বুঝেছি!",
    guideSteps = listOf(
        "১. তাস বাঁটা (৫ + ৪ + ৪)" to "৪ জন খেলোয়াড় ২টি দলে বিভক্ত হয়ে মুখোমুখি বসে খেলেন। প্রথমে ডাকের জন্য সবাইকে ৫টি করে তাস দেওয়া হয়, তুরুপ লুকানোর পর আরও ৪ + ৪ করে মোট ১৩টি তাস দেওয়া হয়।",
        "২. ঘড়ির কাঁটার বিপরীতে ডাক (৭–১৩)" to "ডিলারের ডান পাশ থেকে ঘড়ির কাঁটার বিপরীতে ডাক শুরু হয়। ৭ থেকে ১৩ এর মধ্যে ডাক দিন অথবা পাস করুন। প্রথম ৩ জন পাস করলে ডিলার স্বয়ংক্রিয়ভাবে ৭ ডাক পান।",
        "৩. গোপন ও প্রকাশিত তুরুপ" to "সর্বোচ্চ ডাকদাতা ১টি তাস উল্টো করে লুকিয়ে তুরুপ নির্ধারণ করেন। খেলার সময় চলমান রঙের তাস না থাকলে 'Show Trump' ট্যাপ করে তুরুপ দেখাতে পারেন — নাহলে ১৩তম হাতে তুরুপ নিজেই খুলে যায়।",
        "৪. রঙ অনুসরণ ও হাত জেতা" to "চলমান রঙের তাস হাতে থাকলে অবশ্যই সেই রঙেই খেলতে হবে। চলমান রঙের সবচেয়ে বড় তাস হাত জেতে — তবে তুরুপ খোলার পর তুরুপ কাটলে সবচেয়ে বড় তুরুপ হাত জিতবে।",
        "৫. টিম স্কোরিং ও বিজয়" to "ডাকদাতা টিম নিজেদের ডাক (৭–১৩) তুলতে পারলে +ডাক পয়েন্ট পায়, ব্যর্থ হলে পয়েন্ট কাটা যায়। প্রতিপক্ষ টিম ৫+ হাত তুলে ডাক ঠেকালে পয়েন্ট পায়। প্রথমে টার্গেট স্কোর (৩০ / ৫০ / ১০০) ছোঁয়া দল জয়ী হয়!",
    ),
    quickChatTitle = "কুইক চ্যাট",
)

fun dakStringsFor(language: AppLanguage): DakStrings = when (language) {
    AppLanguage.ENGLISH -> EnglishDakStrings
    AppLanguage.BENGALI -> BengaliDakStrings
}

val LocalDakStrings = staticCompositionLocalOf { EnglishDakStrings }
