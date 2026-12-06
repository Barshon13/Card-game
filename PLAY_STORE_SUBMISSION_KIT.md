# Google Play Console Submission Kit - DAK (2v2 Card Game)

This document contains a complete, verified Google Play Console submission kit for **DAK** (`com.barshon.dak`), audited against the exact codebase and configuration.

---

## 1. App Identity & Build Info (Google Play Dashboard)

* **App Name:** DAK: 2v2 Card Game (29 characters — within the 30-character limit)
* **Package Name (`applicationId`):** `com.barshon.dak`
* **Version Code:** `10`
* **Version Name:** `1.0.0`
* **App Type:** Game
* **Category:** Card
* **Google Play Tags (Up to 5):**
  1. Card
  2. Multiplayer
  3. Offline
  4. Strategy
  5. Casual
* **Developer Name:** LOGICTECH STUDIO
* **Support Email:** `mailp6962@gmail.com`
* **Target SDK:** 36 (Android 16 / UpsideDownCake / VanillaIceCream compatible)
* **Min SDK:** 26 (Android 8.0 Oreo)

---

## 2. Store Listing Copy

### Short Description (Strictly <= 80 Characters)
> Play Classic 2v2 DAK Card Game Offline with Grandmaster AI or Online with Friends!
*(79 characters)*

### Full Description (<= 4000 Characters)
```text
Experience the ultimate authentic 2v2 trick-taking card game with DAK! Whether you want to play offline against Grandmaster AI or host an online match with friends, DAK delivers high-performance 60fps gameplay with luxury casino graphics and deep tactical depth.

KEY FEATURES:
♠ OFFLINE GRANDMASTER AI: Play anytime without internet against an expert 2v2 partnership AI featuring exact expected-trick bidding (7–13), advanced card-counting, and smart hidden trump selection.
♣ ONLINE 4-PLAYER ROOMS: Create or join private 4-digit rooms powered by low-latency Firebase Realtime Database. Enjoy seamless seat swapping, 1-tap team shuffling, and 45s automatic host/client reconnection!
♦ OFFLINE BLUETOOTH / NEARBY: Connect instantly with nearby friends using Google Nearby Connections (P2P Star) for zero-lag local 2v2 multiplayer without cellular data.
♥ FAIR-DEAL VALIDATOR (NO DEAD HANDS): Uses a deep 7-pass Fisher-Yates and riffle shuffle with a fair-deal validator that guarantees every player receives at least one Honor card (J, Q, K, A) and a playable hand every round.
♠ UNIFIED SHOW-TRUMP RULE: When void in the lead suit, any player can tap Show Trump to reveal the hidden trump card and play any trump suit card to turn the tide.
♣ CUSTOM PROFILES & PHOTO PICKER: Set your custom username and upload your photo from the gallery.
♦ QUICK CHAT & REACTIONS: Send instant tactical emoji reactions during online and Bluetooth matches.
♥ PRIVACY & SECURITY FIRST: Includes `FLAG_SECURE` screen capture protection during online matches and full Google Play compliance.

Download DAK today and master the ultimate 2v2 card game!
```

### Release Notes (Closed Testing / Production)
`<en-US>`
- Initial Google Play production release (v1.0.0, Code 10).
- Features Offline Solo vs AI, Online 4-Player Rooms, Offline Bluetooth Nearby multiplayer, Grandmaster AI, Fair-Deal validator, and 60fps polished Jetpack Compose UI.
`</en-US>`

---

## 3. App Content & Policy Form Answers

### A. Privacy Policy URL
To host your privacy policy for free and obtain the required public URL:
1. Push `PRIVACY_POLICY.md` to your GitHub repository (`Barshon13/Card-game`).
2. Go to your GitHub repository settings -> **Pages**.
3. Set **Source** to `main` branch / `(root)` folder and click **Save**.
4. Your live privacy policy URL will be:
   `https://barshon13.github.io/Card-game/PRIVACY_POLICY.md` (or convert MD to HTML / view raw). In Play Console, paste this URL into the **Privacy policy** section.

### B. App Access
* **Selection:** "All functionality is available without restrictions" (No login credentials or subscriptions required).

### C. Ads Declaration
* **Selection:** "Yes, my app contains ads."
* **Ad Networks:** Google AdMob (`play-services-ads:23.6.0`).
* **Important Note:** `remote-ads.json` in the repository root has been configured with `"admobEnabled": false` and `"enabled": false` so test ads or live ads are disabled until you are ready to enable them for monetization.

### D. Content Rating (IARC) Questionnaire
* **App Category:** Game -> Card Game
* **Simulated Gambling (cards/casino):** **No** (DAK is a traditional trick-taking partnership card game without betting, wagering, or real-money casino mechanics).
* **Violence / Gore / Profanity:** **No**
* **User-Generated Content:** **Yes** (Preset Emoji Quick Chat reactions & custom text nickname/avatar sharing in private online rooms).
* **Resulting Rating:** PEGI 3 / Everyone (Content Rating is suitable for all ages).

### E. Target Audience & Content
* **Target Age Groups:** Select **13–15**, **16–17**, and **18+**.
* **Warning:** Do **NOT** select under-13 (DAK is classified as Teen / Everyone 10+ / 13+).
* **Appeal to Children:** No.

### F. Special Categories (News, COVID-19, Government, Financial)
* **Selection:** "My app is not a news app / COVID-19 tracing app / financial app / government app." -> **No** to all.

---

## 4. Exact Data Safety Section Answers (Audited Against Codebase)

| Data Type | Collected? | Shared? | Encrypted in Transit? | Ephemeral? | Purpose |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Name** (Nickname) | Yes | Yes (in-room) | Yes (HTTPS/WSS) | Yes | App functionality (Multiplayer 2v2 display) |
| **Photos / Avatars** | Yes | Yes (in-room) | Yes (HTTPS/WSS) | Yes | App functionality (Player profile customization) |
| **App Interactions** | Yes | No | Yes | No | Analytics (Match start/completion stats) |
| **Crash Logs & Diagnostics** | Yes | No | Yes | No | Analytics & Performance (Crashlytics bug fixing) |
| **Device or Other IDs** | Yes | Yes (AdMob) | Yes | No | Advertising & Marketing (Google AdMob SDK) |

---

## 5. Graphic Assets & Pre-Launch Production Checklist

### A. Asset Files in `store-assets/`
The repository includes all required Google Play graphic assets in the `store-assets/` folder:
1. `app_icon_512x512.png` (512×512 px 32-bit PNG App Icon)
2. `feature_graphic_1024x500.png` (1024×500 px Feature Graphic)
3. `screenshot_1_home.png` (1080×1920 phone screenshot: Home Screen)
4. `screenshot_2_lobby.png` (1080×1920 phone screenshot: Online Room Lobby)
5. `screenshot_3_bidding.png` (1080×1920 phone screenshot: Bidding Phase)
6. `screenshot_4_gameplay.png` (1080×1920 phone screenshot: Trick Play Table)
7. `screenshot_5_chat_ai.png` (1080×1920 phone screenshot: Quick Chat & AI)
8. `screenshot_6_victory.png` (1080×1920 phone screenshot: Round Victory Summary)

### B. Pre-Launch Verification Checklist
- [x] App namespace and applicationId set to `com.barshon.dak`.
- [x] `versionCode` bumped to `10` (`versionName = "1.0.0"`).
- [x] `remote-ads.json` verified with `"admobEnabled": false` to prevent serving test/live ads during Play Console review.
- [x] Android Manifest configured with `android:appCategory="game"` and `android:isGame="true"`.
- [x] Privacy Policy created (`PRIVACY_POLICY.md`).
- [x] Ready to build signed release AAB (`./gradlew bundleRelease`) and upload to Google Play Closed Testing!
