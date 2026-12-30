# Direct ads v48 — Unity Ads + Liftoff/Vungle (AdMob dropped)

Barshon's decision 2026-12-28: the AdMob application was **rejected**
(loads failed with code 3, no fill), so v48/1.3.7 removes the Google
Mobile Ads SDK, Google UMP, and both AdMob mediation adapters, and
runs **Unity Ads + Liftoff/Vungle direct** with a code-level waterfall
(Unity first, Vungle fallback, backoff retry 30s/60s/120s). AdMob is
appealed separately; nothing in the app depends on it anymore.
`docs/UNITY_MEDIATION.md` is superseded.

## Wiring (compiled in `AdManager`)

| Network | App/Game ID | Banner | Interstitial | Rewarded |
|---|---|---|---|---|
| Unity Ads 4.13.1 | Game ID `800560219` | `BP_BANNER` | `BP_INTERSTITIAL` | `BP_Rewarded` |
| Liftoff/Vungle 7.4.3 (`com.vungle:vungle-ads:7.4.3`) | App ID `6b2feed39f50059c6e7f4ab8` | `DAK_BANNER-2382960` | `DAK_INTERSTITIAL-8998352` | `DAK_REWARDED-8122290` |

- Real ads only: Unity `testMode=false`, no test placements. Never
  click your own ads.
- Placement rules unchanged: banner Home-only (320x50), interstitial
  match-over only (180s cooldown), rewarded theme/song/hint (900s
  cooldown, daily cap 8). Remote config still gates everything
  fail-closed; the legacy `admobEnabled` JSON/Admin field is now the
  direct-networks master switch (name kept for compatibility).
- Legacy AdMob unit IDs are blanked in `remote-ads.json` and Admin
  defaults, so old AdMob builds stop requesting the rejected AdMob
  account while v48+ serves direct. After installing the new Admin,
  Save once (latest=48, unit IDs blank) so RTDB `/adminConfig`
  matches — RTDB is the primary config source.
- Diagnostics: last error per placement (network + code + message)
  shows in Settings → Ads status, in the rewarded toast suffix, and
  in the Home banner placeholder, same as v46.

## ⚠️ Dashboard action needed: bidding → waterfall/regular

The Unity placements and Vungle placements were created for AdMob
**bidding/mediation**. Direct SDK loads against a bidding placement
typically fail (Vungle: "header bidding status does not match",
code 224; Unity: no fill / load error). Before/while testing v48:

1. **Unity dashboard** → project → Monetization → Ad units: set each
   ad unit (`BP_BANNER`, `BP_INTERSTITIAL`,
   `BP_Rewarded`) to a regular/waterfall ad unit for direct
   integration (not "mediated/bidding"), or create fresh direct ad
   units and update the constants in `AdManager` + this doc.
2. **Liftoff dashboard** → app → placements `DAK_BANNER-2382960`,
   `DAK_INTERSTITIAL-8998352`, `DAK_REWARDED-8122290`: turn
   **In-App Bidding OFF** for each placement.
3. Confirm both apps are **live/active** (not test mode) and payout +
   tax details are filled in both dashboards, or earnings cannot be
   paid out.
4. `app-ads.txt` on barshon.me must carry the Unity and Liftoff lines
   (each dashboard shows its exact line). The AdMob line may stay
   while the appeal is pending.

If ads still do not fill, read Settings → Ads status: the exact
network + code distinguishes bidding-mismatch (Vungle 224), no fill,
and init failures.

## Privacy / Play Data safety notes

- Removed: Google Mobile Ads + UMP. The UMP consent form and the
  Settings privacy-options row are gone, and there is **no
  ConsentManager / CMP in the app** (verified in code Phase 3: no
  `gdpr.consent` MetaData is set for Unity and no `setConsentStatus`
  is called for Vungle, so no consent status is forwarded to either
  network). Whether either SDK shows its own consent flow or limits
  serving by region is SDK/dashboard behaviour, **unverified from
  this repo** — do not claim in the privacy policy, Play listing, or
  code comments that consent is asked. Adding a CMP later = create
  the consent manager, gate `AdManager.initializeIfAllowed` on it,
  and forward the result to Unity (`gdpr.consent` MetaData) /
  Vungle (`setConsentStatus`) before init/load.
- Unity Ads and Liftoff/Vungle collect the Advertising ID, IP
  address, device/app info and ad-interaction data for ad delivery
  and measurement. `PRIVACY_POLICY.md` now names both networks
  instead of AdMob.
- Play Console → Data safety: keep **Device or other IDs**
  (Advertising ID) collected + shared for **Advertising or
  marketing**, and approximate location (IP-derived) if declared.
  Remove any AdMob-specific declarations only if they were entered
  as AdMob-only; the data types themselves do not change. The
  `AD_ID` permission stays declared.
- Target audience stays 18+; no child-directed treatment is set on
  either network.


## v50 update (2026-12-29)

Unity rewarded ads ran up to ~180 seconds on Barshon's phone, so
fullscreen placements (interstitial + rewarded) now load **Vungle
first, Unity fallback**; banner stays Unity-first. The order is
remote-controlled by `fullscreenVungleFirst` in `remote-ads.json`
(default `true`, also preserved by Dak Admin Save) — set it to
`false` to return to Unity-first fullscreen without a new build.
If Vungle init hangs, fullscreen preload falls back to Unity after
8 seconds instead of waiting forever.

## v57 update (2026-12-30)

Default is **Vungle only**: `unityEnabled=false`, `vungleEnabled=true`
(missing fields in an old Admin/RTDB save keep this default). Admin has
Unity/Vungle toggles and remote fields for every existing-network code:
Unity Game ID, Vungle App ID, and all six placement IDs. Changing those
needs no build (Admin Save -> Firebase + GitHub remote-ads.json; deploy
the updated database.rules.json for the new Firebase fields).

Limit: a **brand-new ad network cannot be added by remote code alone**.
Its SDK, initialization, load/show callbacks, privacy/Data safety
declarations and app-ads.txt entry must be integrated in a new build;
after that one build, its switches/IDs can be remote like Unity/Vungle.
