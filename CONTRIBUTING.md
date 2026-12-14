# Contributing to Dak

Thanks for your interest in Dak! Bug fixes are welcome — this guide explains how to send one.

## Please note: source-available, not open source

This repository is **source-available**: the code is public so you can read it and propose fixes, but it is **not** open source. All rights are reserved by Barshon. No license is granted to copy, redistribute, or publish this app (or a modified version of it) anywhere, including app stores.

## How to send a bug fix

1. **Fork** this repository.
2. Create a **branch** from `main` for your fix (e.g. `fix/bluetooth-rejoin`).
3. Make your change, then **test it** before opening a PR:
   - Run the unit tests: `gradle testDebugUnitTest` from the `android/` directory (JDK 17 + Android SDK required).
   - If your change touches gameplay or multiplayer, test on a real device if you can — ideally the mode your fix affects (offline, online host/guest, or Bluetooth).
4. Open a **pull request** against `main`. Describe the bug, how to reproduce it, and what your fix changes. Screenshots or a short video help a lot for UI issues.

## Keep PRs focused

- One fix per PR. Small, focused PRs get reviewed and merged much faster.
- **Do not** change the app version (`versionCode`/`versionName`), ads code or configuration, or `remote-ads.json` — releases and ads are handled by the maintainer.
- **Game-rule changes** (bidding, trump, scoring, turn order, etc.) need discussion first: open an issue and wait for agreement before writing code. PRs that change rules without prior discussion may be closed.
- Match the existing code style and avoid unrelated reformatting.

## Contribution terms

By submitting a contribution (pull request, patch, or code in an issue), you grant Barshon a perpetual, worldwide, royalty-free license to use, modify, and distribute your contribution as part of Dak, including commercially. You also confirm that the contribution is your own work and that you have the right to submit it under these terms.

Merging is at the maintainer's discretion. Thank you for helping make Dak better!
