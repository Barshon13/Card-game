# Dak

## Build

- **Android:** Open `android/` in Android Studio and build the app, or run `gradle testDebugUnitTest` and `gradle assembleDebug` from that directory with JDK 17 and the Android SDK installed.
- **Web:** Install dependencies with `npm install`, then run `npm run dev` for development or `npm run build` for a production build.

**Firebase rules warning:** Do not deploy `database.rules.json` until Firebase Anonymous Authentication is implemented in the app and each seated player's `auth.uid` is used as their room member ID.

Bug-fix contributions are welcome — see [CONTRIBUTING.md](CONTRIBUTING.md). This project is source-available, not open source; all rights reserved.
