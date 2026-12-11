# Privacy Policy for DAK

**Effective Date:** December 11, 2026

**Developer:** BARSHON HOSSAIN

**Contact Email:** mdhassanht3217@gmail.com

BARSHON HOSSAIN ("I," "our," or "us") built the **DAK** mobile game ("App") as a free-to-play card game. This Privacy Policy explains how information is collected, used, and protected when you use our App.

> This file mirrors the published policy at https://sites.google.com/view/dak-2v2cardgame/home — keep the two in sync.

## 1. Information We Collect

To provide offline gameplay, online 2v2 multiplayer rooms, and local Bluetooth play, the App processes the following limited data:

- **Player Nickname (Display Name):** You choose an in-game nickname (up to 32 characters) to display to other players during multiplayer matches. We do not require your real name, phone number, password, or email address to play.

- **Player Avatar (Optional Photo):** If you choose a custom avatar photo from your device, a small copy of that image is stored locally on your device and shared with the other players in your multiplayer room (online via Firebase Realtime Database, or directly device-to-device over Bluetooth/Nearby) so they can see your seat avatar. It is not used for anything else. If you never pick a photo, no photo data is collected.

- **Anonymous Guest ID:** To keep online rooms secure, the App silently signs in as a guest using Firebase Authentication before creating or joining an online room. This creates a random guest user ID only — no account, email, password, or personal profile is created, and you never see a login screen. The App also generates a random local player ID and a seat-reclaim token on your device; these are sent to the online room so you can rejoin your seat after a disconnect. They are random values, not linked to your real identity.

- **Multiplayer Match Data:** Temporary room codes, seat assignments, preset quick-chat messages you send in a room, and active card-game states are processed via Firebase Realtime Database strictly to synchronize live matches. Room data is temporary and expires after matches end.

- **Device & Analytics Data:** We use **Firebase Analytics** to understand app stability, active user counts, and gameplay events (such as app opens, match starts, and match completions). This may collect anonymized device identifiers, OS version, app activity, crash diagnostics, and general country-level location.

- **App Verification Data:** We use **Firebase App Check** with the **Google Play Integrity API** to verify that requests to our online services come from the genuine DAK app installed from Google Play. This processes app and device integrity signals only to prevent abuse, bots, and unauthorized access to online rooms.

- **Advertising Data:** The App contains the **Google AdMob** SDK (and optional remote sponsor banners). Ads are controlled remotely and are only initialized and shown when advertising is enabled for the App; when ads are shown (for example on the Home Screen, after matches, or as optional rewarded ads), Google AdMob may collect and use your device's Advertising ID and IP address to serve relevant or non-personalized ads. Where required, we ask for your consent before personalized advertising.

- **Notifications:** If you allow notifications, the App uses **Firebase Cloud Messaging** to send game-related notifications (such as update or match alerts). A notification token is generated for your device; you can turn notifications off anytime in your device settings.

- **Bluetooth & Nearby Connections:** When using local Bluetooth multiplayer, the App requests Bluetooth / Nearby Devices permissions strictly to discover and connect with nearby friends' devices. Your nickname and avatar are exchanged directly with the devices in your local game. No location history is stored or transmitted to our servers.

## 2. How We Use Information

We use the collected information solely to:

- Operate and synchronize real-time 2v2 Online and Bluetooth matches.
- Secure online rooms using anonymous guest IDs and app verification, so only genuine players can join matches.
- Save your local game progress, settings, and match statistics on your device.
- Enforce fair-play and anti-cheat protections (such as screen-capture prevention and screenshot alerts during online matches).
- Monitor app performance, fix bugs, understand how the game is played, and display ads to keep the game free.

We do not sell your personal information.

## 3. Third-Party Services

The App uses trusted third-party services that have their own Privacy Policies:

- [Google Play Services](https://policies.google.com/privacy)
- [Firebase (Analytics, Authentication, Realtime Database, Cloud Messaging, App Check)](https://firebase.google.com/support/privacy)
- [Google AdMob](https://support.google.com/admob/answer/6128543)

## 4. Data Retention & Deletion

- **Local Data:** Your profile nickname, avatar, stats, and offline saved games are stored locally on your device and can be deleted anytime by clearing the App's data or uninstalling the App.

- **Online Match Data:** Temporary room states in Firebase (including nickname, avatar, and quick-chat messages in that room) expire and are removed once a match finishes or the room expires.

- **Guest ID & Analytics Data:** The anonymous guest ID and analytics data are retained by Google Firebase according to their retention policies. Because the guest ID is random and not linked to your identity, we cannot identify which records belong to you, so we cannot selectively delete an individual guest ID or analytics record on request.

- **Deletion Requests:** If you have any questions or wish to request deletion of any associated records we can identify (for example, a specific online room — please include the room code, your nickname, and the approximate date/time), contact us at **mdhassanht3217@gmail.com**.

## 5. Children's Privacy

DAK is intended for users aged **13 and older**. We do not knowingly collect personal information from children under 13. If you believe a child under 13 has provided personal data, please contact us so we can remove it immediately.

## 6. Changes to This Policy

We may update this Privacy Policy from time to time. Any updates will be posted on this page with a revised Effective Date.

## 7. Contact Us

If you have any questions regarding this Privacy Policy, contact **BARSHON HOSSAIN** at:

**Email:** mdhassanht3217@gmail.com
