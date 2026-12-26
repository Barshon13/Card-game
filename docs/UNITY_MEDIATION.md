# Unity Ads mediation (via AdMob) — setup

Barshon approved 2026-12-26. The app side is done: Unity Ads SDK
4.13.1 + Google's Unity mediation adapter 4.13.1.0 are in
`android/app/build.gradle.kts` (the pair built/tested against
play-services-ads 23.6.0). No app code, manifest entry, or test ad
IDs are needed — the adapter initializes from the Game ID + Placement
ID mapping in AdMob. Until the steps below are done, mediation is
inert and AdMob serves exactly as before. Real ads stay ON.

## Barshon's steps (one-time, ~20 minutes)

### 1. Unity dashboard — create the project, get Game ID + placements
1. Sign in / sign up at https://cloud.unity.com (Unity Ads).
2. **Projects → New** → create a project for Dak.
3. Open the **Unity Ads Monetization** tab → **Enable ads**.
4. In the modal choose **I will use Mediation** and mediation partner
   **Google AdMob/Ad Manager** → Next → finish the form → **Add project**.
5. Note the **Game ID** (Android).
6. **Unity Ads Monetization → Placements → Add ad unit** — create one
   per format Dak uses, each with Setup = **Bidding**:
   - Banner (placement name e.g. `Banner_Android`)
   - Interstitial (e.g. `Interstitial_Android`)
   - Rewarded (e.g. `Rewarded_Android`)
   Note each **Placement ID**.

### 2. AdMob — mediation groups (one per format)
1. https://apps.admob.com → **Mediation → Create Mediation Group**.
2. Pick format + Android → Continue → name it (e.g. `Dak Banner`),
   locations = all, status **Enabled** → **Add Ad Units** → select the
   matching existing Dak ad unit → Done.
3. **Ad Sources → Bidding → Add ad source → Unity Ads**.
4. **How to sign a partnership agreement** → sign the bidding
   partnership with Unity Ads → **Acknowledge & agree → Continue**.
5. **Add mapping** → enter the **Game ID** and that format's
   **Placement ID** → Save.
6. Repeat for Interstitial and Rewarded (3 mediation groups total).

### 3. Consent partners (GDPR / US states)
- AdMob → **Privacy & messaging**: add **Unity Ads** to the European
  regulations and US state regulations ad partners lists. (The GDPR
  consent message itself is still to be published — separate step.)

### 4. app-ads.txt
- Add Unity's line to https://barshon.me/app-ads.txt (Unity dashboard
  shows the exact line under its app-ads.txt setup; it is Unity's
  seller ID with your Unity publisher ID). Keep the existing AdMob line.

### 5. Payment / tax
- Unity dashboard → payout settings: add payout method + tax info,
  otherwise Unity earnings cannot be paid out (minimum threshold applies).

## Testing (do NOT click your own real ads)
- Unity dashboard → **Unity Ads Monetization → Testing**: add your own
  phone as a test device (force test mode ON for that device only —
  never for all devices, that would kill real revenue).
- In AdMob, register the same phone as a test device, then use
  **Ad Inspector → single ad source testing → Unity Ads (Bidding)**
  to confirm Unity fills.

## Notes
- Income will be small until the player base grows; mediation only
  fills impressions AdMob would otherwise miss / bids against AdMob.
- Version pinning: adapter 4.13.1.0 matches GMA 23.6.0. If
  play-services-ads is ever upgraded, bump unity-ads + adapter to the
  matching pair from Google's Unity mediation guide at the same time.
- Play Data safety / privacy policy: Unity Ads collects advertising ID
  etc. like AdMob — add Unity as a data-sharing partner in the Play
  Data safety form and privacy page before the mediated build ships
  to Production.

---

# Meta Audience Network mediation (via AdMob) — setup

Also approved 2026-12-26. App side done: Google's Meta adapter
6.19.0.0 (built/tested against play-services-ads 23.6.0, bundles the
Audience Network SDK) is in `android/app/build.gradle.kts`. Bidding
only, no app code/manifest/test IDs needed; inert until the mapping
below exists.

## Barshon's steps
1. **Meta Business Manager** (business.facebook.com): create/use a
   business account → **Monetization Manager** → create a property
   for Dak (Android, package `com.barshon.dak`, Play Store link).
2. Set up the **payment account** (payout method + tax) when prompted.
3. Choose mediation platform **Google AdMob** (not LevelPlay).
4. Create placements, one per format: Banner, Interstitial, Rewarded.
   Note each **Placement ID** (looks like `1234567890_1234567890`).
5. **AdMob** → Mediation → open each mediation group (same 3 groups
   as Unity) → **Ad Sources → Bidding → Add ad source → Meta Audience
   Network** → sign the bidding partnership → **Add mapping** → enter
   that format's Meta **Placement ID** → Save.
6. AdMob → **Privacy & messaging**: add **Meta** to the European and
   US state regulations ad partners lists (Meta uses Additional
   Consent, not the IAB vendor list).
7. Add Meta's line to https://barshon.me/app-ads.txt (Monetization
   Manager shows it), keeping the AdMob + Unity lines.
8. Testing: add your phone as a test device in Monetization Manager
   and in AdMob; verify with Ad Inspector single ad source testing →
   **Meta Audience Network (Bidding)**. Never click your own real ads.

Note: Meta reviews the property/app before live ads serve, and
Audience Network has its own payout threshold — earnings are paid by
Meta separately from AdMob and Unity.
