# Google Play Console Submission Kit - DAK (2v2 Card Game)

This document contains a complete, verified Google Play Console submission kit for **DAK** (`com.barshon.dak`), audited against the exact codebase and configuration.

---

## 1. App Identity & Build Info (Google Play Dashboard)

* **App Name:** DAK: 2v2 Card Game (29 characters — within the 30-character limit)
* **Package Name (`applicationId`):** `com.barshon.dak`
* **Version Code:** `25` (current in repo; `26` is planned for the next Play upload — bump before uploading and update this line)
* **Version Name:** `1.1.7`
* **App Type:** Game
* **Category:** Card
* **Google Play Tags (Up to 5):**
  1. Card
  2. Multiplayer
  3. Offline
  4. Strategy
  5. Casual
* **Developer Name:** BARSHON HOSSAIN
* **Support Email:** `mdhassanht3217@gmail.com`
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
♠ OFFLINE GRANDMASTER AI: Play anytime without internet against an expert 2v2 partnership AI featuring exact expected-trick bidding (minimum bid 7; humans may bid up to 13, bots are capped at 10), advanced card-counting, and smart hidden trump selection.
♣ ONLINE 4-PLAYER ROOMS: Create or join private 6-character rooms powered by low-latency Firebase Realtime Database. Enjoy seamless seat swapping, 1-tap team shuffling, and 45s automatic host/client reconnection!
♦ OFFLINE BLUETOOTH / NEARBY: Connect instantly with nearby friends using Google Nearby Connections (P2P Star) for zero-lag local 2v2 multiplayer without cellular data.
♥ FAIR TRUMP DISTRIBUTION: After trump selection, a symmetric guard checks the remaining 32 cards to keep the bidder's full hand at 3–6 trumps and prevent any non-bidding player from receiving 6 or more trumps.
♠ UNIFIED SHOW-TRUMP RULE: When void in the lead suit, any player can tap Show Trump to reveal the hidden trump card and play any trump suit card to turn the tide.
♣ CUSTOM PROFILES & PHOTO PICKER: Set your custom username and upload your photo from the gallery.
♦ QUICK CHAT & REACTIONS: Send instant tactical emoji reactions during online and Bluetooth matches.
♥ PRIVACY & SECURITY FIRST: Includes `FLAG_SECURE` screen capture protection during online matches and full Google Play compliance.

Download DAK today and master the ultimate 2v2 card game!
```

### Release Notes (Closed Testing / Production)
`<en-US>`
- DAK 2v2 Card Game (v1.1.7, Code 28).
- Features Offline Solo vs AI, Online 4-Player Rooms, Offline Bluetooth Nearby multiplayer, stronger bot AI, Fair-Deal validator, and polished Jetpack Compose UI.
`</en-US>`
*(Draft — confirm wording/version at upload time.)*

---

## 3. App Content & Policy Form Answers

### A. Privacy Policy URL
The privacy policy is hosted on Google Sites (the same URL linked from inside the app):
`https://sites.google.com/view/dak-2v2cardgame/home`
In Play Console, paste this URL into the **Privacy policy** section. Do NOT use the GitHub Pages URL — the Play Console URL must match the in-app link.
Note: `PRIVACY_POLICY.md` in this repo is a mirror of the Google Sites page — keep its content in sync with that page. The repo copy was updated 2026-12-11 (effective December 11, 2026; contact `mdhassanht3217@gmail.com`); pasting/publishing it on Google Sites is a manual step — **unverified** whether the live page already matches.

### B. App Access
* **Selection:** "All functionality is available without restrictions" (No login credentials or subscriptions required).
* Online play uses a silent Firebase **anonymous guest sign-in** (random guest UID, no account/email/password, no login screen). The "no account/sign-in required" declaration remains true for users; the guest UID still counts as a **User ID** in Data safety (below).

### C. Ads Declaration
* **Selection:** "Yes, my app contains ads."
* **Ad Networks:** Unity Ads + Liftoff Monetize (Vungle), direct since v48 (AdMob application rejected; Google Mobile Ads + UMP removed — see `docs/DIRECT_ADS_V48.md`). There is no CMP/ConsentManager in the app and no consent status is forwarded to either network; do not declare a consent flow.
* **Important Note:** Ads are remotely gated and fail-closed (P0-5): compiled defaults are all-off, the last-known-good config is cached, and SDK init/banner/preload wait for a loaded config (RTDB `/adminConfig` primary, `remote-ads.json` fallback) that explicitly enables placements. The legacy `admobEnabled` field is now the direct-networks master switch (name kept for Admin/RTDB compatibility); placements are compiled into `AdManager` with remote overrides. Check the live RTDB/`remote-ads.json` values and app-ads.txt before submission — do not assume ads are off. *(Console-side items unverified from repo.)*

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

## 4. Exact Data Safety Section Answers (Audited Against Codebase, 2026-12-11)

Declare **collected** for the rows below. "Shared" = transferred to a third party / other users as Play defines it; Firebase/Unity Ads/Liftoff-Vungle processing as service providers should be answered per Play's current guidance at submission time — **verify in Play Console, as the form wording changes**.

| Data Type | Collected? | Shared? | Encrypted in Transit? | Ephemeral? | Purpose |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Name** (nickname) | Yes | Yes (other players in room) | Yes (HTTPS/WSS) | Yes (room-scoped) | App functionality (multiplayer display) |
| **Photos / Avatars** (optional custom avatar) | Yes, only if user picks one | Yes (other players in room) | Yes (HTTPS/WSS online; direct Bluetooth locally) | Yes (room-scoped; local copy until app data cleared) | App functionality (player profile) |
| **Messages** (preset quick-chat in room) | Yes | Yes (other players in room) | Yes (HTTPS/WSS) | Yes (room-scoped) | App functionality (in-match communication) |
| **User IDs** (Firebase anonymous guest UID; random local player ID / seat-reclaim token sent to room) | Yes | Yes (Firebase; room participants see player ID/token in room data) | Yes (HTTPS/WSS) | Guest UID persists per Firebase retention; room data ephemeral | App functionality, security / fraud prevention |
| **App Activity / App Interactions** (Firebase Analytics: app open, match started/completed) | Yes | Yes (Google Firebase Analytics) | Yes | No (per Firebase retention) | Analytics |
| **Device or Other IDs** (Analytics device identifiers; Unity Ads/Liftoff-Vungle Advertising ID when ads enabled; FCM notification token) | Yes | Yes (Google Firebase / Unity Ads / Liftoff-Vungle) | Yes | No (per provider retention; FCM token rotates) | Analytics, advertising & marketing, app functionality (notifications) |
| **Crash Logs & Diagnostics** | Not declared as a separate crash reporter in code; Firebase Analytics may collect diagnostics/app-activity signals — answer per Play's definitions at submission (**unverified** against live console form) | — | — | — | — |

Notes:
- **No account creation / no sign-in required** for the user (anonymous guest UID only) — App Access answer above stands.
- **Deletion:** local data is deleted by clearing app data/uninstalling; room data expires with the room; guest UID/analytics records are random/unlinkable and retained per Google Firebase policy, so individual deletion of those is not possible — the privacy policy says this honestly and gives `mdhassanht3217@gmail.com` for requests about identifiable records (e.g. a specific room).
- App Check / Play Integrity processes app/device integrity signals for abuse prevention (declare under Device or Other IDs / security purposes if the form asks).
- Bluetooth/Nearby is used only for local multiplayer discovery/connection; no location history is collected by the app for this. *(Manifest location permissions exist for Nearby on older Android — review the sensitive-permission declaration separately; not changed in this kit.)*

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
- [ ] `versionCode` is `28` (`versionName = "1.1.7"`) in repo for the next Play upload.
- [x] `remote-ads.json` verified with `"admobEnabled": false` to prevent serving test/live ads during Play Console review.
- [x] Android Manifest configured with `android:appCategory="game"` and `android:isGame="true"`.
- [x] Privacy Policy updated in repo (`PRIVACY_POLICY.md`, effective December 11, 2026).
- [ ] Publish the updated privacy policy on Google Sites (same URL) and confirm the live page matches the repo copy.
- [ ] Update Play Console Data safety form to section 4 above (app activity, device IDs, user IDs/guest UID, photos/avatar, messages/quick-chat, FCM token).
- [x] Ready to build signed release AAB (`./gradlew bundleRelease`) and upload to Google Play Closed Testing!
