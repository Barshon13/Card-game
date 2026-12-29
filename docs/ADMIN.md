# Dak Admin

Private control app for Barshon (`com.barshon.dak.admin`, module
`android/admin`). **Not for Play Store** — sideload only.

## How config flows (v37+)

1. Dak reads Firebase RTDB `/adminConfig` first (public read, live
   listener — admin changes apply without restart).
2. If the node is absent/unreadable (rules not yet published), Dak
   falls back to GitHub `remote-ads.json`.
3. Last-known-good cache (3-day TTL), then fail-closed defaults.
   **Ads are OFF by default** in both sources until turned on here.

**Save writes both sources** (Admin v3): Firebase RTDB
`/adminConfig` and GitHub `remote-ads.json` on `main`, via the GitHub
Contents API. The Control tab shows each result separately. For the
GitHub half, paste a fine-grained personal access token (only
`Barshon13/Card-game`, Contents read/write) into Control → GitHub
sync once; it is stored encrypted on the phone only (AndroidKeyStore
AES-GCM), never in the repo, Firebase, or the APK. Without a token,
Save still writes Firebase and says GitHub was skipped.

Controls: ads master/per-placement toggles, cooldowns, rewarded daily
cap, ad unit IDs, min/latest versionCode (force/soft update),
announcement dialog, maintenance mode (blocks online create/join;
offline/Bluetooth keep working), live rooms + players-online estimate,
close room. "Matches today" is not available — Dak does not record
match completions server-side.

## One-time setup (Barshon)

1. Firebase console → project `dak-be904` → Add app → Android →
   package `com.barshon.dak.admin` → download the updated
   `google-services.json` (contains both packages) → replace the
   `GOOGLE_SERVICES_JSON` GitHub secret with its full contents.
2. Firebase console → Authentication → Sign-in method → enable
   **Email/Password**. Then Authentication → Users → Add user: create
   the single admin account (your email + a strong password).
3. Install the admin APK, log in. It shows "Access denied" with your
   **uid** — copy and send that uid to Muse. It gets filled into
   `ADMIN_UID` (admin app) and `database.rules.json`, then a new build
   is made. Until then no account can write anything.
4. Firebase console → Realtime Database → Rules → paste the repo's
   `database.rules.json` → Publish. (Also required for the earlier
   escrow fix.) Rollback: Rules → history.
5. Log in again — controls open. First Save creates `/adminConfig`.

## Security notes

- Real gate is the rules: `/adminConfig` write and room delete only
  for the admin uid; `/rooms` read only for the admin uid (RTDB read
  grants cascade, so the admin uid can read room children — owner-only
  account, keep the password strong and unique).
- The admin APK must never be shared or published; anyone with it
  still needs the admin email/password, and rules reject other uids.
- Announcement/maintenance text is capped at 300 chars in app+rules.

## CI workflow change (paste once)

The workflow builds `./gradlew assembleRelease bundleRelease` at the
android root, so `:admin` already compiles in CI. Only the artifact
upload + google-services copy need two small additions (workflow files
cannot be pushed by the GitHub App). In
`.github/workflows/build-apk.yml`:

After the "Configure google-services.json" step, add:

```yaml
      - name: Copy google-services.json to admin module
        run: |
          if [ -f "android/app/google-services.json" ]; then
            cp android/app/google-services.json android/admin/google-services.json
          fi
```

After the "Upload DAK-Signed-Release-AAB" step, add:

```yaml
      - name: Upload DAK-Admin-APK
        uses: actions/upload-artifact@v4
        with:
          name: DAK-Admin-APK
          path: android/admin/build/outputs/apk/release/admin-release.apk
          if-no-files-found: error
```

Note: until step 1 of setup is done, the copied `google-services.json`
has no `com.barshon.dak.admin` client and the google-services Gradle
plugin will fail the admin build — so paste the workflow change only
together with updating the secret, or keep the copy step out until then
(admin then builds with the setup screen).

## Admin v6 / Dak v51 (2026-12-29)

- Version safety: Control records the Play-live version; Force above it
  shows a red warning and Save needs explicit confirmation.
- Ads control in one place: Unity + Vungle placement IDs (remote),
  Vungle-first/Unity-first fullscreen toggle, per-placement toggles,
  cooldowns, quick presets (ads off / banner only / all ads).
- Announcement preview + schedule (now / tomorrow 24h / 7 days);
  maintenance preview. Dak honours the schedule window.
- Dashboard: match history with writer player UID (`dak_…`, tap to
  copy), UID search, per-player grouping, version + language/country
  breakdown, ads-status summary, match CSV copy, mark-all-read
  feedback, close-expired-rooms, Admin font-size slider.
- Match events carry `playerUid`, `language`, `country` from v51.
  **Deploy the updated `database.rules.json`** for UID + the new
  adminConfig fields to reach Firebase; until then Dak retries match
  events without the new fields and Admin Save retries Firebase with
  the legacy subset (GitHub always gets everything), so nothing breaks.
- Push notifications are NOT sent from Admin (that needs a server
  key, which must never live in an APK); announcement + schedule is
  the in-app equivalent.
