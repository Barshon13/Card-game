# Unity Ads mediation (via AdMob) — setup

> **SUPERSEDED 2026-12-28 (v48):** AdMob application rejected; Unity +
> Liftoff/Vungle now run direct. See `docs/DIRECT_ADS_V48.md`. This
> file is kept only as history of the mediation setup.

Barshon approved 2026-12-26. The app side is done: Unity Ads SDK
4.13.1 + Google's Unity mediation adapter 4.13.1.0 are in
`android/app/build.gradle.kts` (the pair built/tested against
play-services-ads 23.6.0). No app code, manifest entry, or test ad
IDs are needed — the adapter initializes from the Game ID + Placement
ID mapping in AdMob. Until the steps below are done, mediation is
inert and AdMob serves exactly as before. Real ads stay ON. Meta Audience Network is OFF — see the last section.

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

# Meta Audience Network — OFF (not active)

Per Barshon 2026-12-26, Meta Audience Network mediation is **OFF**.
The `com.google.ads.mediation:facebook` adapter dependency and its
R8/ProGuard keep/dontwarn rules were removed from the app; Unity Ads
(above) and Liftoff Monetize/Vungle are the mediation partners. A Meta property may exist in
Meta Business Manager / Monetization Manager, but it is unused: do
not add a Meta mapping to the AdMob mediation groups, do not add
Meta to the Privacy & messaging ad-partner lists for this build, and
no Meta line is needed in app-ads.txt for the app as shipped.
Re-enabling Meta would require re-adding the adapter dependency
(matching the then-current play-services-ads), its R8 rules, the
AdMob mediation mapping, consent-partner entry, app-ads.txt line,
and Play Data safety / privacy updates — a separate decision.

---

# Liftoff Monetize (Vungle) mediation — added 2026-12-26

Barshon opened a Vungle account and created placements. App side:
`com.google.ads.mediation:vungle:7.4.3.0` in
`android/app/build.gradle.kts` (built/tested by Google against
play-services-ads 23.6.0, Vungle SDK 7.4.3) + R8 keep rules.
No code/manifest entry; inert until AdMob mapping exists.

AdMob mapping (bidding source in each existing mediation group):
- App ID: `6b2feed39f50059c6e7f4ab8`
- Banner placement: `DAK_BANNER-2382960`
- Interstitial placement: `DAK_INTERSTITIAL-8998352`
- Rewarded placement: `DAK_REWARDED-8122290`

Also: add Liftoff to AdMob Privacy & messaging European + US state
partner lists; app-ads.txt vungle.com/liftoff.ai lines; Play Data
safety + privacy page declare Liftoff as ads data-sharing partner
before this build ships to Production. Payout/tax in Liftoff
dashboard is Barshon's personal step. Never click own real ads.
