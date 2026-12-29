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
    val animationsLabel: String,
    val animationsDescription: String,
    val botDifficultyLabel: String,
    val botDifficultyEasy: String,
    val botDifficultyHard: String,
    val botDifficultyDescription: String,
    val suggestedBidLabel: (Int) -> String,
    val suggestedPassLabel: String,
    val hintLabel: String,
    val hintLockedLabel: String,
    val hintCardLabel: (String) -> String,
    val hintShowTrumpLabel: String,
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
    val applyTheme: String,
    val activeThemeOnTable: String,
    val activeThemeRemainingMinutes: (Int) -> String,
    // Private Lobby Modal
    val privateRoomTitle: String,
    val onlineRoomTab: String,
    val bluetoothNearbyTab: String,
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
    val yourBid: String,
    val passLabel: String,
    val forcedSeven: String,
    val yourTurn: String,
    val trumpLabel: String,
    val showTrumpLabel: String,
    val peekLabel: String,
    val hideLabel: String,
    val selectTrumpLabel: String,
    val sendingMove: String,
    val undoLabel: String,
    val undoLockedLabel: String,
    val lastTrickLabel: String,
    val homeLabel: String,
    val pauseLabel: String,
    val quickChatLabel: String,
    val scoreboardLabel: String,
    val privacyActiveLabel: String,
    val privacyActiveToast: String,
    val moveUndoneToast: String,
    val roundCol: String,
    val bidCol: String,
    val totalLabel: String,
    val noRoundsYet: String,
    val waitingForHost: String,
    val teamXName: String,
    val teamYName: String,
    val welcomeDak: String,
    val playerProfile: String,
    val chooseNamePhoto: String,
    val careerStats: String,
    val avgTricksLabel: String,
    val outOf13Tricks: String,
    val favoritePartnerLabel: String,
    val noHistory: String,
    val noneYet: String,
    val processingPhoto: String,
    val customPhotoActive: String,
    val profilePhoto: String,
    val tapAvatarGallery: String,
    val removePhoto: String,
    val uploadPhoto: String,
    val displayNameLabel: String,
    val enterNameHint: String,
    val nameCharsHint: String,
    val reservedYouHint: String,
    val requiredNameHint: String,
    val enterTable: String,
    val tableThemesPlain: String,
    val themeHintAds: String,
    val themeHintNoAds: String,
    val defaultThemeLabel: String,
    val freeThemeLabel: String,
    val activePlain: String,
    val previewingPlain: String,
    val unlockedPlain: String,
    val selectedExpiredLabel: String,
    val previewingTapAd: String,
    val tapPreviewAd: String,
    val tapPreviewLocked: String,
    val watchAdUnlock: String,
    val extendAdLabel: String,
    val previewOnlyLocked: String,
    val adClosedNoUnlock: String,
    val adClosedNoExtension: String,
    val adUnavailable: String,
    val adNotReadyToast: String,
    val adLoadFailToast: String,
    val adCooldownToast: String,
    val adDailyCapToast: String,
    val playingLabel: String,
    val watchAdPlain: String,
    val lockedAdsUnavailable: String,
    val extendHourChip: String,
    val privacyPolicyLabel: String,
    val rulesTitle: String,
    val victoryLabel: String,
    val defeatLabel: String,
    val vsLabel: String,
    val rematchRequestedWait: String,
    val tapRequestRematch: String,
    val backToHomeFull: String,
    val requestRematch: String,
    val requestedLabel: String,
    val updateAvailable: String,
    val requiredUpdate: String,
    val mandatoryUpdateMsg: String,
    val newVersionMsg: String,
    val laterLabel: String,
    val updateAppLabel: String,
    val faceDownCard: String,
    val playableLabel: String,
    val notPlayableLabel: String,
    val nicknameLabel: String,
    val badgeLabel: String,
    val takeYourSeat: String,
    val currentBidLabel: (Int, String?) -> String,
    val minBidLabel: (Int) -> String,
    val bidChipLabel: (Int, Boolean) -> String,
    val nextRoundIn: (Int) -> String,
    val targetColon: (Int) -> String,
    val lifetimePts: (Int) -> String,
    val scorePts: (Int) -> String,
    val matchesRounds: (Int, Int) -> String,
    val wonOf: (Int, Int) -> String,
    val matchCount: (Int) -> String,
    val minutesLeftLabel: (Int) -> String,
    val themeUnlockedToast: (String) -> String,
    val songUnlockedToast: (String) -> String,
    val songExtendedToast: (String) -> String,
    val tapToPlayMinutes: (Int) -> String,
    val teamWinsLabel: (String) -> String,
    val roundsCount: (Int) -> String,
    val playersReadyRematch: (Int) -> String,
    val screenshotToast: (String) -> String,
    val applyThemeMinutes: (Int) -> String,
    val lastTrickNumber: (Int) -> String,
    val reconnectingLabel: (Int?) -> String,
    val bidAmountLabel: (Int) -> String,
    val passPlain: String,
) {
    /** Bengali digits when language is BN; Latin digits otherwise. */
    fun num(value: Int): String = num(value.toString())
    fun num(value: Long): String = num(value.toString())
    fun num(text: String): String =
        if (language == AppLanguage.BENGALI) bengaliDigits(text) else text

    fun suitName(suit: com.barshon.dak.engine.Suit): String = when (language) {
        AppLanguage.ENGLISH -> suit.displayName
        AppLanguage.BENGALI -> when (suit) {
            com.barshon.dak.engine.Suit.SPADES -> "ইস্কাবন"
            com.barshon.dak.engine.Suit.HEARTS -> "হরতন"
            com.barshon.dak.engine.Suit.CLUBS -> "চিড়িতন"
            com.barshon.dak.engine.Suit.DIAMONDS -> "রুহিতন"
        }
    }

    /** TalkBack label for a card, e.g. "Ace of Spades, playable, selected". */
    fun cardDescription(
        card: com.barshon.dak.engine.Card,
        playable: Boolean? = null,
        selected: Boolean = false,
    ): String {
        val rank = when (card.rank) {
            14 -> if (language == AppLanguage.BENGALI) "টেক্কা" else "Ace"
            13 -> if (language == AppLanguage.BENGALI) "সাহেব" else "King"
            12 -> if (language == AppLanguage.BENGALI) "বিবি" else "Queen"
            11 -> if (language == AppLanguage.BENGALI) "গোলাম" else "Jack"
            else -> num(card.rank)
        }
        val base = if (language == AppLanguage.BENGALI) {
            "$rank ${suitName(card.suit)}"
        } else {
            "$rank of ${suitName(card.suit)}"
        }
        return buildString {
            append(base)
            if (playable != null) append(", ").append(if (playable) playableLabel else notPlayableLabel)
            if (selected) append(", ").append(selectedLabel)
        }
    }

    fun themeAestheticNote(theme: TableTheme): String = when (language) {
        AppLanguage.ENGLISH -> when (theme) {
            TableTheme.LIQUID_GLASS -> "Frosted glass panels floating over deep emerald felt"
            TableTheme.CASINO_ROYALE -> "Burgundy velvet and champagne gold in a near-black VIP lounge"
            TableTheme.MINIMAL_LIGHT -> "Bright paper and pale sage — calm, clear, daytime friendly"
            TableTheme.NEON_NIGHT -> "Deep navy felt with cyan and magenta neon glow"
            TableTheme.HERITAGE -> "Deep green and maroon with brass alpana trim"
            TableTheme.EMERALD -> "Signature emerald tournament felt with warm gold pinstripe"
            TableTheme.ROYAL_BLUE -> "Deep sapphire casino felt with high-contrast gold stitching"
            TableTheme.CLASSIC_MAROON -> "Velvet crimson club felt with classic mahogany & gold trim"
            TableTheme.GOLDEN_VIP -> "Imperial amber-gold felt with luminous VIP gold accents"
            TableTheme.ROYAL_CRIMSON_VELVET -> "Deep ruby-red velvet felt with a brushed 24K gold rail"
            TableTheme.MIDNIGHT_SAPPHIRE_VIP -> "Rich royal navy felt with platinum-silver & gold rail"
            TableTheme.OBSIDIAN_GOLD -> "Matte charcoal-black felt with a glowing champagne-gold rail"
            TableTheme.IMPERIAL_AMETHYST -> "Deep royal purple felt with an elegant rose-gold rail"
            TableTheme.EMERALD_GRANDMASTER -> "Vibrant tournament emerald with dark mahogany & brass rail"
        }
        AppLanguage.BENGALI -> when (theme) {
            TableTheme.LIQUID_GLASS -> "গভীর এমেরাল্ড ফেল্টের ওপর ভাসমান ফ্রস্টেড গ্লাস প্যানেল"
            TableTheme.CASINO_ROYALE -> "প্রায়-কালো ভিআইপি লাউঞ্জে বারগান্ডি ভেলভেট ও শ্যাম্পেন সোনা"
            TableTheme.MINIMAL_LIGHT -> "উজ্জ্বল কাগজ ও হালকা সেজ — শান্ত, পরিষ্কার, দিনের আলোয় ভালো"
            TableTheme.NEON_NIGHT -> "গভীর নেভি ফেল্টে সায়ান ও ম্যাজেন্টা নিয়ন আলো"
            TableTheme.HERITAGE -> "গভীর সবুজ ও মেরুনে পিতলের আলপনা ধার"
            TableTheme.EMERALD -> "উষ্ণ সোনালি ডোরাসহ চিরচেনা এমেরাল্ড টুর্নামেন্ট ফেল্ট"
            TableTheme.ROYAL_BLUE -> "উচ্চ-কনট্রাস্ট সোনালি সেলাইসহ গভীর স্যাফায়ার ক্যাসিনো ফেল্ট"
            TableTheme.CLASSIC_MAROON -> "ক্লাসিক মেহগনি ও সোনার ধারসহ ভেলভেট ক্রিমসন ক্লাব ফেল্ট"
            TableTheme.GOLDEN_VIP -> "ঝলমলে ভিআইপি সোনার ছোঁয়াসহ রাজকীয় অ্যাম্বার-সোনা ফেল্ট"
            TableTheme.ROYAL_CRIMSON_VELVET -> "ব্রাশড ২৪K সোনার রেলসহ গভীর রুবি-লাল ভেলভেট ফেল্ট"
            TableTheme.MIDNIGHT_SAPPHIRE_VIP -> "প্ল্যাটিনাম-রুপা ও সোনার রেলসহ সমৃদ্ধ রাজকীয় নেভি ফেল্ট"
            TableTheme.OBSIDIAN_GOLD -> "জ্বলজ্বলে শ্যাম্পেন-সোনার রেলসহ ম্যাট কাঠকয়লা-কালো ফেল্ট"
            TableTheme.IMPERIAL_AMETHYST -> "মার্জিত রোজ-গোল্ড রেলসহ গভীর রাজকীয় বেগুনি ফেল্ট"
            TableTheme.EMERALD_GRANDMASTER -> "গাঢ় মেহগনি ও পিতলের রেলসহ প্রাণবন্ত টুর্নামেন্ট এমেরাল্ড"
        }
    }

    val rulesBody: String
        get() = when (language) {
            AppLanguage.ENGLISH ->
                "• 52-card 2v2 partnership game (You + Partner vs Bot 1 + Bot 2).\n" +
                    "• Deal 5 cards each -> Bidding starts from Dealer's right (7–13 or Pass; Auto-7 if first 3 pass).\n" +
                    "• Highest bidder hides 1 card face-down as Hidden Trump -> Deal remaining 4 + 4 cards.\n" +
                    "• Trick 1 starts from the highest bidder's right. Must follow lead suit if held.\n" +
                    "• Void in lead suit while trump is hidden? Tap Show to flip the exact trump card and return it to the bidder.\n" +
                    "• Bid-vs-5 Scoring: Calling team targets their Bid; opposing team targets 5 tricks."
            AppLanguage.BENGALI ->
                "• ৫২ তাসের ২ বনাম ২ পার্টনারশিপ খেলা (আপনি + পার্টনার বনাম বট ১ + বট ২)।\n" +
                    "• সবাইকে ৫টি করে তাস -> ডিলারের ডান পাশ থেকে ডাক শুরু (৭–১৩ অথবা পাস; প্রথম ৩ জন পাস করলে অটো-৭)।\n" +
                    "• সর্বোচ্চ ডাকদাতা ১টি তাস উল্টো করে গোপন তুরুপ রাখেন -> বাকি ৪ + ৪ তাস বাঁটা হয়।\n" +
                    "• প্রথম হাত শুরু হয় সর্বোচ্চ ডাকদাতার ডান পাশ থেকে। চলমান রঙ হাতে থাকলে সেই রঙেই খেলতে হবে।\n" +
                    "• তুরুপ লুকানো অবস্থায় চলমান রঙ না থাকলে? 'দেখান' ট্যাপ করে আসল তুরুপ তাসটি উল্টে ডাকদাতাকে ফেরত দিন।\n" +
                    "• ডাক-বনাম-৫ স্কোরিং: ডাকদাতা দলের লক্ষ্য তাদের ডাক; প্রতিপক্ষ দলের লক্ষ্য ৫ হাত।"
        }


    /**
     * Localizes known engine/network error toasts and banners.
     *
     * Curated English copy from the engine/network layer is translated
     * for Bengali and passed through for English. Anything that still
     * looks like a raw SDK exception (Firebase/Nearby wording, class
     * names, ERROR_* codes) is mapped to a short generic message in
     * both languages instead of being shown to the player; the raw
     * text stays in logcat at the call site. Unknown non-SDK text
     * (host/admin-written reasons) passes through unchanged.
     */
    fun localizeErrorMessage(message: String): String {
        val bn = language == AppLanguage.BENGALI
        fun pick(english: String, bengali: String): String = if (bn) bengali else english
        if (bn) {
            val exact = mapOf(
                "Disconnected from Nearby Host" to "নিয়ারবাই হোস্ট থেকে সংযোগ ছিন্ন হয়েছে",
                "Bluetooth & Nearby permissions are required for Offline Nearby play." to
                    "অফলাইন নিয়ারবাই খেলতে ব্লুটুথ ও নিয়ারবাই অনুমতি লাগবে।",
                "Host didn't respond — your move was not applied. Check connection and try again." to
                    "হোস্ট সাড়া দেয়নি — আপনার চাল প্রয়োগ হয়নি। সংযোগ দেখে আবার চেষ্টা করুন।",
                "The saved match was damaged and could not be resumed." to
                    "সেভ করা ম্যাচটি নষ্ট হয়ে গেছে, চালু করা যায়নি।",
                "The saved match was damaged and could not be resumed. Starting a new match." to
                    "সেভ করা ম্যাচটি নষ্ট হয়ে গেছে, চালু করা যায়নি। নতুন ম্যাচ শুরু হচ্ছে।",
                "Connection lost — your move was not sent. Check internet and try again." to
                    "সংযোগ হারিয়েছে — চাল পাঠানো হয়নি। ইন্টারনেট দেখে আবার চেষ্টা করুন।",
                "This device is not authorized to reclaim that seat" to
                    "এই ডিভাইসের ওই সিট ফিরে পাওয়ার অনুমতি নেই",
                "Connection rejected or failed" to "সংযোগ প্রত্যাখ্যাত বা ব্যর্থ হয়েছে",
                "Seat swap failed — the match has already started." to
                    "সিট বদল ব্যর্থ — ম্যাচ ইতিমধ্যে শুরু হয়ে গেছে।",
                "Seat swap failed — the request is no longer valid." to
                    "সিট বদল ব্যর্থ — অনুরোধটি আর বৈধ নয়।",
                "Enter a valid 6-character Room Code" to "সঠিক ৬-অক্ষরের রুম কোড দিন",
                "Move was too large to send — please try again." to
                    "চালটি পাঠানোর জন্য বেশি বড় — আবার চেষ্টা করুন।",
                "Online play is unavailable right now (Firebase could not start)." to
                    "অনলাইন খেলা এখন বন্ধ (Firebase শুরু হয়নি)।",
                "Bluetooth is OFF. Turn Bluetooth on, then try again." to
                    "ব্লুটুথ বন্ধ আছে। ব্লুটুথ চালু করে আবার চেষ্টা করুন।",
                "This device has no Bluetooth adapter, so Offline Nearby play is unavailable." to
                    "এই ডিভাইসে ব্লুটুথ নেই, তাই অফলাইন নিয়ারবাই খেলা যাবে না।",
            )
            exact[message]?.let { return it }
        }
        return when {
            // Curated copy that mentions Firebase/a code on purpose:
            // translate the sentence, keep the short diagnostic suffix.
            message.startsWith("Online play needs a secure guest sign-in") -> {
                if (!bn) {
                    message
                } else {
                    val detail = message.substringAfter(" (", "")
                        .removeSuffix(")")
                    "অনলাইন খেলতে নিরাপদ গেস্ট লগইন লাগবে, সেটা হয়নি। " +
                        "ইন্টারনেট সংযোগ দেখে আবার চেষ্টা করুন।" +
                        if (detail.isBlank()) "" else " ($detail)"
                }
            }
            message.startsWith("Online play is unavailable") ->
                pick(message, "অনলাইন খেলা এখন বন্ধ। একটু পরে আবার চেষ্টা করুন।")
            message.startsWith("Timed out") ->
                pick(message, "সময় শেষ — ইন্টারনেট সংযোগ দেখে আবার চেষ্টা করুন।")
            message.startsWith("Could not save the match") ->
                pick(message, "এই ডিভাইসে ম্যাচ সেভ করা যায়নি।")
            message.startsWith("Could not create the room") ->
                pick(message, "রুম তৈরি করা যায়নি — সংযোগ দেখে আবার চেষ্টা করুন।")
            message.startsWith("Could not join the room") ->
                pick(message, "রুমে যোগ দেওয়া যায়নি — কোড ও সংযোগ দেখে আবার চেষ্টা করুন।")
            message.startsWith("Could not reach Room #") ->
                pick(message, "রুমে পৌঁছানো যায়নি। সংযোগ দেখে আবার চেষ্টা করুন।")
            message.startsWith("Could not confirm Room #") ->
                pick(message, "রুম নিশ্চিত করা যায়নি — আবার যোগ দেওয়ার চেষ্টা করুন।")
            message.startsWith("Online room access was denied") ->
                pick(message, "অনলাইন রুমে ঢোকার অনুমতি মেলেনি। রুমে আবার যোগ দিয়ে চেষ্টা করুন।")
            message.startsWith("Connection problem") ->
                pick(message, "সংযোগে সমস্যা — ইন্টারনেট দেখে আবার চেষ্টা করুন।")
            message.startsWith("Online connection was interrupted") ->
                pick(message, "অনলাইন সংযোগ ছিন্ন হয়েছে — ইন্টারনেট দেখে আবার চেষ্টা করুন।")
            message.startsWith("Online update failed") ->
                pick(message, "অনলাইন আপডেট হয়নি — আবার চেষ্টা করুন।")
            message.startsWith("Sync problem") ||
                message.startsWith("Sync buffer overflowed") ->
                pick(message, "সিঙ্কে সমস্যা — আবার মিলিয়ে নেওয়া হচ্ছে…")
            message.startsWith("Host migration failed") ->
                pick(message, "হোস্ট বদল হয়নি — রুমে আবার যোগ দেওয়ার চেষ্টা করুন।")
            message.startsWith("Seat rollback failed") ->
                pick(message, "সিট ফেরত নেওয়া যায়নি — আবার যোগ দেওয়ার চেষ্টা করুন।")
            message.startsWith("Seat move failed") ->
                pick(message, "সিট বদল হয়নি — আবার চেষ্টা করুন।")
            message.startsWith("Seat swap failed") ->
                pick(message, "সিট বদল হয়নি — আবার চেষ্টা করুন।")
            message.startsWith("Seat shuffle failed") ->
                pick(message, "সিট এলোমেলো করা যায়নি — আবার চেষ্টা করুন।")
            message.startsWith("Room settings failed") ->
                pick(message, "রুমের সেটিংস বদল হয়নি — আবার চেষ্টা করুন।")
            message.startsWith("Profile update failed") ->
                pick(message, "প্রোফাইল আপডেট হয়নি — আবার চেষ্টা করুন।")
            message.startsWith("Message was not sent") ->
                pick(message, "বার্তা পাঠানো হয়নি — আবার চেষ্টা করুন।")
            message.startsWith("Match could not start") ->
                pick(message, "ম্যাচ শুরু করা যায়নি — আবার চেষ্টা করুন।")
            message.startsWith("Room could not be closed") ->
                pick(message, "রুম বন্ধ করা যায়নি — আবার চেষ্টা করুন।")
            message.startsWith("Failed to accept the nearby connection") ->
                pick(message, "নিয়ারবাই সংযোগ গ্রহণ করা যায়নি — আবার চেষ্টা করুন।")
            message.startsWith("Bluetooth / Nearby advertising failed") ->
                pick(message, "ব্লুটুথ / নিয়ারবাই চালু হয়নি — ব্লুটুথ দেখে আবার চেষ্টা করুন।")
            message.startsWith("Bluetooth / Nearby scan failed") ->
                pick(message, "ব্লুটুথ / নিয়ারবাই খোঁজা যায়নি — ব্লুটুথ দেখে আবার চেষ্টা করুন।")
            message.startsWith("Connect request failed") ->
                pick(message, "সংযোগের অনুরোধ হয়নি — হোস্টের কাছে থেকে আবার চেষ্টা করুন।")
            message.startsWith("Bluetooth Nearby is unavailable") ->
                pick(message, "এই ডিভাইসে ব্লুটুথ নিয়ারবাই পাওয়া যাচ্ছে না। অনলাইন ও একা খেলা চলবে।")
            message.startsWith("Location is OFF") ->
                pick(message, "লোকেশন বন্ধ আছে। নিয়ারবাই খুঁজতে লোকেশন চালু করে আবার চেষ্টা করুন।")
            message.contains("has expired") ->
                pick(message, "রুমটির মেয়াদ শেষ হয়ে গেছে")
            message.contains("is no longer available") ->
                pick(message, "রুমটি আর পাওয়া যাচ্ছে না")
            message.contains("is full") ->
                pick(message, "রুমটি ভরে গেছে")
            message.contains("has already started") ->
                pick(message, "রুমের ম্যাচ ইতিমধ্যে শুরু হয়ে গেছে")
            message.contains("newer online protocol") ->
                pick(message, "এই রুম নতুন সংস্করণের — Google Play থেকে DAK আপডেট করুন।")
            message.contains("older version of DAK") ->
                pick(message, "এই রুম পুরনো সংস্করণে তৈরি — হোস্টকে DAK আপডেট করে নতুন রুম খুলতে বলুন।")
            // Raw SDK exception text that reached the UI anyway.
            message.contains("permission denied", ignoreCase = true) ||
                message.contains("PERMISSION_DENIED") ->
                pick(
                    "Online room access was denied. Please rejoin the room and try again.",
                    "অনলাইন রুমে ঢোকার অনুমতি মেলেনি। রুমে আবার যোগ দিয়ে চেষ্টা করুন।",
                )
            message.contains("Unable to resolve host", ignoreCase = true) ||
                message.contains("Failed to connect", ignoreCase = true) ||
                message.contains("network error", ignoreCase = true) ||
                message.contains("SocketTimeout", ignoreCase = true) ->
                pick(
                    "Connection problem — check your internet and try again.",
                    "সংযোগে সমস্যা — ইন্টারনেট দেখে আবার চেষ্টা করুন।",
                )
            message.contains("Firebase", ignoreCase = true) ||
                message.contains("com.google.", ignoreCase = true) ||
                message.contains("Exception") ||
                message.contains("ERROR_") ->
                pick(
                    "Something went wrong online — please try again.",
                    "অনলাইনে কিছু একটা সমস্যা হয়েছে — আবার চেষ্টা করুন।",
                )
            else -> message
        }
    }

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

private val BENGALI_DIGITS = charArrayOf('০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯')

/** Converts Latin digits in [text] to Bengali digits; other characters pass through. */
fun bengaliDigits(text: String): String = buildString(text.length) {
    for (ch in text) append(if (ch in '0'..'9') BENGALI_DIGITS[ch - '0'] else ch)
}

val EnglishDakStrings = DakStrings(
    language = AppLanguage.ENGLISH,
    goodMorning = "Good Morning",
    goodAfternoon = "Good Afternoon",
    goodEvening = "Good Evening",
    readyForQuickHand = "Ready for a quick hand?",
    pullUpAChair = "Pull Up a Chair",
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
    animationsLabel = "Card Animations",
    animationsDescription = "Deal, throw and sweep animations. Turn off for instant cards.",
    botDifficultyLabel = "Bot Difficulty (Offline)",
    botDifficultyEasy = "Easy",
    botDifficultyHard = "Hard",
    botDifficultyDescription = "How strongly the offline bots play. Hard is the default.",
    suggestedBidLabel = { "Suggested: Bid $it" },
    suggestedPassLabel = "Suggested: Pass",
    hintLabel = "HINT (AD)",
    hintLockedLabel = "HINT 🔒",
    hintCardLabel = { "Hint: play $it" },
    hintShowTrumpLabel = "Hint: Show Trump",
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
    applyTheme = "Apply Theme",
    activeThemeOnTable = "✓ Active Theme on Table",
    activeThemeRemainingMinutes = { m -> "✓ Active Theme • ${m}m left" },
    privateRoomTitle = "Private Room",
    onlineRoomTab = "Online Room",
    bluetoothNearbyTab = "Bluetooth Nearby",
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
    yourBid = "YOUR BID",
    passLabel = "PASS",
    forcedSeven = "Forced: 7",
    yourTurn = "YOUR TURN",
    trumpLabel = "TRUMP",
    showTrumpLabel = "Show",
    peekLabel = "Peek",
    hideLabel = "Hide",
    selectTrumpLabel = "Select Trump",
    sendingMove = "Sending move to host…",
    undoLabel = "UNDO (AD)",
    undoLockedLabel = "UNDO 🔒",
    lastTrickLabel = "Last Trick",
    homeLabel = "Home",
    pauseLabel = "Pause",
    quickChatLabel = "Quick Chat",
    scoreboardLabel = "Scoreboard",
    privacyActiveLabel = "Online Privacy Active",
    privacyActiveToast = "Online Privacy Active: Screenshots blocked",
    moveUndoneToast = "Move undone! Play another card.",
    roundCol = "Rnd",
    bidCol = "Bid",
    totalLabel = "TOTAL",
    noRoundsYet = "No rounds yet.",
    waitingForHost = "Waiting for Host...",
    teamXName = "Team X",
    teamYName = "Team Y",
    welcomeDak = "Welcome to DAK!",
    playerProfile = "Player Profile",
    chooseNamePhoto = "Choose name & photo",
    careerStats = "Career Statistics",
    avgTricksLabel = "Avg Tricks / Rnd",
    outOf13Tricks = "Out of 13 Tricks",
    favoritePartnerLabel = "FAVORITE TEAM PARTNER",
    noHistory = "No history",
    noneYet = "None yet",
    processingPhoto = "Processing photo...",
    customPhotoActive = "Custom Photo Active",
    profilePhoto = "Profile Photo",
    tapAvatarGallery = "Tap avatar to pick from Gallery",
    removePhoto = "Remove Photo",
    uploadPhoto = "Upload Profile Photo",
    displayNameLabel = "Display Name",
    enterNameHint = "Enter your name",
    nameCharsHint = "Letters (incl. Bengali), numbers, spaces, _ or - only",
    reservedYouHint = "\"You\" is reserved — pick another name",
    requiredNameHint = "Required to enter the game",
    enterTable = "Enter Table",
    tableThemesPlain = "Table Themes",
    themeHintAds = "Tap any theme to preview — premium themes unlock for 1 hour with one ad (max 2 ads per hour)",
    themeHintNoAds = "Tap any theme to preview — ad unlock is currently unavailable",
    defaultThemeLabel = "Default",
    freeThemeLabel = "Free",
    activePlain = "Active",
    previewingPlain = "Previewing",
    unlockedPlain = "Unlocked",
    selectedExpiredLabel = "Selected • Expired",
    previewingTapAd = "Previewing • Tap again for Ad",
    tapPreviewAd = "Tap to Preview • 🎬 1h",
    tapPreviewLocked = "Tap to Preview • 🔒 Ads unavailable",
    watchAdUnlock = "🎬 Watch Ad to Unlock (1h)",
    extendAdLabel = "🎬 Extend +1h (Watch Ad)",
    previewOnlyLocked = "Preview Only • 🔒 Ad Unlock Unavailable",
    adClosedNoUnlock = "Ad closed before the reward — no unlock granted. Tap to try again.",
    adClosedNoExtension = "Ad closed before the reward — no extension granted.",
    adUnavailable = "Ad unlock is currently unavailable.",
    adNotReadyToast = "Ad isn't ready yet — tap again in a moment.",
    adLoadFailToast = "Ad couldn't load — check your connection and tap to retry.",
    adCooldownToast = "Please wait a bit before watching another ad — try again later.",
    adDailyCapToast = "You've reached today's ad limit — try again tomorrow.",
    playingLabel = "Playing",
    watchAdPlain = "🎬 Watch Ad",
    lockedAdsUnavailable = "🔒 Locked • Ads unavailable",
    extendHourChip = "🎬 +1h",
    privacyPolicyLabel = "Privacy Policy",
    rulesTitle = "DAK — Rules",
    victoryLabel = "VICTORY",
    defeatLabel = "DEFEAT",
    vsLabel = "VS",
    rematchRequestedWait = "Rematch requested — waiting for Host to deal...",
    tapRequestRematch = "Tap Request Rematch or wait for Host to start.",
    backToHomeFull = "Back to Home",
    requestRematch = "Request Rematch",
    requestedLabel = "Requested ✓",
    updateAvailable = "Update Available",
    requiredUpdate = "Required Update Available",
    mandatoryUpdateMsg = "Mandatory update required to play",
    newVersionMsg = "New version on Google Play",
    laterLabel = "Later",
    updateAppLabel = "Update App",
    faceDownCard = "Face-down card",
    playableLabel = "playable",
    notPlayableLabel = "not playable",
    nicknameLabel = "Your table nickname",
    badgeLabel = "Badge:",
    takeYourSeat = "Take Your Seat",
    currentBidLabel = { bid, name -> if (name.isNullOrBlank()) "Current: $bid" else "Current: $bid ($name)" },
    minBidLabel = { "Min Bid: $it" },
    bidChipLabel = { v, en -> if (en) "Bid $v" else "Bid $v, unavailable" },
    nextRoundIn = { "Next round in ${it}s..." },
    targetColon = { "TARGET: $it" },
    lifetimePts = { "Lifetime: $it pts" },
    scorePts = { "Score: $it" },
    matchesRounds = { m, r -> "$m Matches • $r Rnds" },
    wonOf = { w, m -> "$w / $m Won" },
    matchCount = { if (it == 1) "1 match" else "$it matches" },
    minutesLeftLabel = { "${it}m left" },
    themeUnlockedToast = { "$it unlocked/extended by 1 hour!" },
    songUnlockedToast = { "$it unlocked for 1 hour!" },
    songExtendedToast = { "$it extended by 1 hour!" },
    tapToPlayMinutes = { "Tap to Play • ${it}m left" },
    teamWinsLabel = { "$it Wins!" },
    roundsCount = { "$it Rounds" },
    playersReadyRematch = { if (it == 1) "1 player ready for Rematch" else "$it players ready for Rematch" },
    screenshotToast = { "🛡 $it tried to take a screenshot!" },
    applyThemeMinutes = { "Apply Theme (${it}m left)" },
    lastTrickNumber = { "Last Trick #$it" },
    reconnectingLabel = { if (it != null) "Reconnecting (${it}s)..." else "Reconnecting..." },
    bidAmountLabel = { "Bid $it" },
    passPlain = "Pass",
)

val BengaliDakStrings = DakStrings(
    language = AppLanguage.BENGALI,
    goodMorning = "শুভ সকাল",
    goodAfternoon = "শুভ অপরাহ্ণ",
    goodEvening = "শুভ সন্ধ্যা",
    readyForQuickHand = "এক হাত খেলতে প্রস্তুত?",
    pullUpAChair = "টেবিলে বসুন",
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
    animationsLabel = "কার্ড অ্যানিমেশন",
    animationsDescription = "ডিল, কার্ড ছোড়া ও সুইপ অ্যানিমেশন। বন্ধ করলে কার্ড সঙ্গে সঙ্গে আসবে।",
    botDifficultyLabel = "বটের কঠিনতা (অফলাইন)",
    botDifficultyEasy = "সহজ",
    botDifficultyHard = "কঠিন",
    botDifficultyDescription = "অফলাইন বট কতটা শক্তভাবে খেলবে। ডিফল্ট হলো কঠিন।",
    suggestedBidLabel = { "পরামর্শ: ডাক ${bengaliDigits(it.toString())}" },
    suggestedPassLabel = "পরামর্শ: পাস",
    hintLabel = "হিন্ট (বিজ্ঞাপন)",
    hintLockedLabel = "হিন্ট 🔒",
    hintCardLabel = { "হিন্ট: $it খেলুন" },
    hintShowTrumpLabel = "হিন্ট: তুরুপ দেখান",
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
    vipActiveRemainingMinutes = { m -> "ভিআইপি চালু • ${bengaliDigits(m.toString())} মিনিট বাকি" },
    adLimitRetryMinutes = { m -> "${bengaliDigits(m.toString())} মিনিট পরে আবার চেষ্টা করুন" },
    resetMatch = "ম্যাচ রিসেট",
    save = "সেভ করুন",
    close = "বন্ধ",
    applyTheme = "থিম ব্যবহার করুন",
    activeThemeOnTable = "✓ বর্তমান সক্রিয় থিম",
    activeThemeRemainingMinutes = { m -> "✓ সক্রিয় থিম • ${bengaliDigits(m.toString())} মিনিট বাকি" },
    privateRoomTitle = "প্রাইভেট রুম",
    onlineRoomTab = "অনলাইন রুম",
    bluetoothNearbyTab = "ব্লুটুথ নিয়ারবাই",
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
    savedOfflineTitle = "সেভ করা ম্যাচ পাওয়া গেছে",
    resumeSaved = "আগের ম্যাচ চালু",
    startNewMatch = "নতুন ম্যাচ",
    dailyChallengeLabel = "দৈনিক চ্যালেঞ্জ",
    dailyCompletedBadge = "সম্পন্ন",
    dailyStreakLabel = { d -> "🔥 ${bengaliDigits(d.toString())} দিন" },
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
    yourBid = "আপনার ডাক",
    passLabel = "পাস",
    forcedSeven = "বাধ্যতামূলক: ৭",
    yourTurn = "আপনার চাল",
    trumpLabel = "তুরুপ",
    showTrumpLabel = "দেখান",
    peekLabel = "উঁকি",
    hideLabel = "লুকান",
    selectTrumpLabel = "তুরুপ বাছুন",
    sendingMove = "হোস্টের কাছে চাল পাঠানো হচ্ছে…",
    undoLabel = "ফিরিয়ে নিন (বিজ্ঞাপন)",
    undoLockedLabel = "ফিরিয়ে নিন 🔒",
    lastTrickLabel = "শেষ হাত",
    homeLabel = "হোম",
    pauseLabel = "বিরতি",
    quickChatLabel = "কুইক চ্যাট",
    scoreboardLabel = "স্কোরবোর্ড",
    privacyActiveLabel = "অনলাইন গোপনীয়তা চালু",
    privacyActiveToast = "অনলাইন গোপনীয়তা চালু: স্ক্রিনশট বন্ধ",
    moveUndoneToast = "চাল ফিরিয়ে নেওয়া হয়েছে! অন্য তাস খেলুন।",
    roundCol = "রাউন্ড",
    bidCol = "ডাক",
    totalLabel = "মোট",
    noRoundsYet = "এখনো কোনো রাউন্ড হয়নি।",
    waitingForHost = "হোস্টের জন্য অপেক্ষা...",
    teamXName = "টিম X",
    teamYName = "টিম Y",
    welcomeDak = "ডাকে স্বাগতম!",
    playerProfile = "খেলোয়াড় প্রোফাইল",
    chooseNamePhoto = "নাম ও ছবি বাছুন",
    careerStats = "ক্যারিয়ার পরিসংখ্যান",
    avgTricksLabel = "গড় হাত / রাউন্ড",
    outOf13Tricks = "১৩ হাতের মধ্যে",
    favoritePartnerLabel = "প্রিয় টিম পার্টনার",
    noHistory = "কোনো ইতিহাস নেই",
    noneYet = "এখনো কেউ নয়",
    processingPhoto = "ছবি প্রসেস হচ্ছে...",
    customPhotoActive = "নিজের ছবি চালু",
    profilePhoto = "প্রোফাইল ছবি",
    tapAvatarGallery = "গ্যালারি থেকে ছবি নিতে অ্যাভাটারে ট্যাপ করুন",
    removePhoto = "ছবি সরান",
    uploadPhoto = "প্রোফাইল ছবি আপলোড",
    displayNameLabel = "নাম (বাংলা/English)",
    enterNameHint = "আপনার নাম লিখুন",
    nameCharsHint = "অক্ষর (বাংলাসহ), সংখ্যা, স্পেস, _ বা - শুধু",
    reservedYouHint = "\"You\" সংরক্ষিত — অন্য নাম বাছুন",
    requiredNameHint = "খেলায় ঢুকতে নাম আবশ্যক",
    enterTable = "টেবিলে ঢুকুন",
    tableThemesPlain = "টেবিল থিম",
    themeHintAds = "প্রিভিউ দেখতে থিমে ট্যাপ করুন — প্রিমিয়াম থিম একটি বিজ্ঞাপনে ১ ঘণ্টা খুলবে (ঘণ্টায় সর্বোচ্চ ২টি)",
    themeHintNoAds = "প্রিভিউ দেখতে থিমে ট্যাপ করুন — বিজ্ঞাপনে আনলক এখন বন্ধ",
    defaultThemeLabel = "ডিফল্ট",
    freeThemeLabel = "ফ্রি",
    activePlain = "সক্রিয়",
    previewingPlain = "প্রিভিউ চলছে",
    unlockedPlain = "আনলক",
    selectedExpiredLabel = "বাছাই করা • মেয়াদ শেষ",
    previewingTapAd = "প্রিভিউ • বিজ্ঞাপনের জন্য আবার ট্যাপ",
    tapPreviewAd = "প্রিভিউ দেখুন • 🎬 ১ ঘণ্টা",
    tapPreviewLocked = "প্রিভিউ দেখুন • 🔒 বিজ্ঞাপন বন্ধ",
    watchAdUnlock = "🎬 বিজ্ঞাপন দেখে আনলক (১ ঘণ্টা)",
    extendAdLabel = "🎬 আরও ১ ঘণ্টা (বিজ্ঞাপন দেখুন)",
    previewOnlyLocked = "শুধু প্রিভিউ • 🔒 বিজ্ঞাপনে আনলক বন্ধ",
    adClosedNoUnlock = "পুরস্কারের আগেই বিজ্ঞাপন বন্ধ — আনলক হয়নি। আবার ট্যাপ করুন।",
    adClosedNoExtension = "পুরস্কারের আগেই বিজ্ঞাপন বন্ধ — মেয়াদ বাড়েনি।",
    adUnavailable = "বিজ্ঞাপনে আনলক এখন বন্ধ।",
    adNotReadyToast = "বিজ্ঞাপন এখনো তৈরি নয় — একটু পরে আবার ট্যাপ করুন।",
    adLoadFailToast = "বিজ্ঞাপন লোড হয়নি — সংযোগ দেখে আবার ট্যাপ করুন।",
    adCooldownToast = "আরেকটি বিজ্ঞাপন দেখার আগে একটু অপেক্ষা করুন — পরে আবার চেষ্টা করুন।",
    adDailyCapToast = "আজকের বিজ্ঞাপনের সীমা শেষ — কাল আবার চেষ্টা করুন।",
    playingLabel = "বাজছে",
    watchAdPlain = "🎬 বিজ্ঞাপন দেখুন",
    lockedAdsUnavailable = "🔒 লক • বিজ্ঞাপন বন্ধ",
    extendHourChip = "🎬 +১ ঘণ্টা",
    privacyPolicyLabel = "গোপনীয়তা নীতি",
    rulesTitle = "ডাক — নিয়মাবলি",
    victoryLabel = "জয়",
    defeatLabel = "পরাজয়",
    vsLabel = "বনাম",
    rematchRequestedWait = "আবার খেলার অনুরোধ পাঠানো হয়েছে — হোস্টের অপেক্ষায়...",
    tapRequestRematch = "আবার খেলার অনুরোধ করুন অথবা হোস্টের শুরুর অপেক্ষা করুন।",
    backToHomeFull = "হোমে ফিরুন",
    requestRematch = "আবার খেলার অনুরোধ",
    requestedLabel = "অনুরোধ পাঠানো ✓",
    updateAvailable = "আপডেট পাওয়া গেছে",
    requiredUpdate = "আবশ্যক আপডেট পাওয়া গেছে",
    mandatoryUpdateMsg = "খেলতে আপডেট করা আবশ্যক",
    newVersionMsg = "Google Play-তে নতুন সংস্করণ",
    laterLabel = "পরে",
    updateAppLabel = "অ্যাপ আপডেট করুন",
    faceDownCard = "উল্টানো তাস",
    playableLabel = "খেলা যাবে",
    notPlayableLabel = "খেলা যাবে না",
    nicknameLabel = "টেবিলে আপনার ডাকনাম",
    badgeLabel = "ব্যাজ:",
    takeYourSeat = "আসন নিন",
    currentBidLabel = { bid, name -> if (name.isNullOrBlank()) "বর্তমান: ${bengaliDigits(bid.toString())}" else "বর্তমান: ${bengaliDigits(bid.toString())} ($name)" },
    minBidLabel = { "সর্বনিম্ন ডাক: ${bengaliDigits(it.toString())}" },
    bidChipLabel = { v, en -> if (en) "ডাক ${bengaliDigits(v.toString())}" else "ডাক ${bengaliDigits(v.toString())}, পাওয়া যাবে না" },
    nextRoundIn = { "পরবর্তী রাউন্ড ${bengaliDigits(it.toString())} সেকেন্ডে..." },
    targetColon = { "টার্গেট: ${bengaliDigits(it.toString())}" },
    lifetimePts = { "সর্বমোট: ${bengaliDigits(it.toString())} পয়েন্ট" },
    scorePts = { "স্কোর: ${bengaliDigits(it.toString())}" },
    matchesRounds = { m, r -> "${bengaliDigits(m.toString())} ম্যাচ • ${bengaliDigits(r.toString())} রাউন্ড" },
    wonOf = { w, m -> "${bengaliDigits(w.toString())} / ${bengaliDigits(m.toString())} জয়" },
    matchCount = { "${bengaliDigits(it.toString())} ম্যাচ" },
    minutesLeftLabel = { "${bengaliDigits(it.toString())} মিনিট বাকি" },
    themeUnlockedToast = { "$it ১ ঘণ্টার জন্য আনলক/বাড়ানো হয়েছে!" },
    songUnlockedToast = { "$it ১ ঘণ্টার জন্য আনলক হয়েছে!" },
    songExtendedToast = { "$it আরও ১ ঘণ্টা বাড়ানো হয়েছে!" },
    tapToPlayMinutes = { "বাজাতে ট্যাপ করুন • ${bengaliDigits(it.toString())} মিনিট বাকি" },
    teamWinsLabel = { "$it জিতেছে!" },
    roundsCount = { "${bengaliDigits(it.toString())} রাউন্ড" },
    playersReadyRematch = { "${bengaliDigits(it.toString())} জন আবার খেলতে প্রস্তুত" },
    screenshotToast = { "🛡 $it স্ক্রিনশট নেওয়ার চেষ্টা করেছে!" },
    applyThemeMinutes = { "থিম ব্যবহার করুন (${bengaliDigits(it.toString())} মিনিট বাকি)" },
    lastTrickNumber = { "শেষ হাত #${bengaliDigits(it.toString())}" },
    reconnectingLabel = { if (it != null) "আবার সংযোগ হচ্ছে (${bengaliDigits(it.toString())} সেকেন্ড)..." else "আবার সংযোগ হচ্ছে..." },
    bidAmountLabel = { "ডাক ${bengaliDigits(it.toString())}" },
    passPlain = "পাস",
)

fun dakStringsFor(language: AppLanguage): DakStrings = when (language) {
    AppLanguage.ENGLISH -> EnglishDakStrings
    AppLanguage.BENGALI -> BengaliDakStrings
}

val LocalDakStrings = staticCompositionLocalOf { EnglishDakStrings }
 val DakStrings.selectedLabel: String get() = if (language == AppLanguage.BENGALI) "বাছাই করা" else "selected"
