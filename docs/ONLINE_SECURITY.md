# Dak online security (protocol v2)

Fixes audit P0-1 (hand/trump leak), P0-2 (rules/schema mismatch),
P0-3 (public reclaim token + brute-forceable room code) and
P0-4 (self-asserted guest identity). App changes ship in v26
(versionCode 26 / 1.1.5); `database.rules.json` is rewritten to the
real schema in the same release train but is **not deployed by code** —
Barshon deploys it manually after the online test (see deploy order).

## Identity (P0-2/P0-3/P0-4)

- An online player's id **is** their anonymous Firebase Auth uid.
  Create/join/rejoin/check/migrate require a signed-in uid; on sign-in
  failure the operation fails with a clear error. There is no fallback
  to the old locally generated `dak_…` id (still used for Bluetooth).
- The plaintext `playerToken` is gone from the readable tree. Seat
  reclaim is bound to the uid: only that uid can write `players/{uid}`.
- Guest writes are uid-scoped and the host derives the sender's seat
  from the path, ignoring claimed `playerId`/`seat` fields in packets:
  - moves: `lastAction/{uid}/{pushId}` (host validates seat/turn/legality)
  - quick chat: `quickChat/{uid}` (no seat sent; receivers map uid→seat)
  - screenshot alert: `alerts/{uid}/{pushId}` (no username sent)
  - rematch vote: via `lastAction/{uid}`, seat derived by host
  - room dismiss: seated uid only (rules-enforced)
  - swap request: `swapRequests/{targetUid}` with `fromPlayerId` forced
    to the sender uid and cross-checked against the roster on accept
  - action rejections: `actionRejections/{uid}/{pushId}` (own node only)
- Seat claims are transactional on `seats/{SEAT}`; a post-claim re-check
  rolls back deterministically if the match started or a racing join
  pushed the room over its human cap.

## Information leak (P0-1)

- The round **seed is never sent to online guests**. Round start is a
  redacted `RoundDeal` authority move (names/teams/target only, no
  cards). Trump hide is `HideTrump` (seat only) + a card-free
  `Wave23Deal`. The hidden trump card is broadcast only on a legitimate
  reveal (`ShowTrump`, including trick-13 auto-reveal).
- Each guest's hand is delivered only under `private/{uid}`; a guest
  client only ever receives its own hand. The public checkpoint
  (`gameState`) and public move stream (`moves`) contain no secrets
  (bid/pass/play/collect are public events).
- The full authoritative snapshot (all hands, undealt deck, hidden
  trump, seq counters) is written by the host to `escrow`. Rules allow
  reading it only by the current host (H1, 2026-12-17 review): host
  migration transacts `hostId` to the new host first and only then
  fetches the escrow, so a seated guest never reads it — not even while
  the old host is offline/stale, which previously leaked every hand +
  the hidden trump for the whole round to any seated guest. Host
  takeover (`hostId` transaction) still requires the old host to be
  offline/stale under the rules, so a seated guest cannot usurp a live
  host.
- Rejoin: a guest recovers public checkpoint + own hand + folded public
  moves. The host recovers from escrow + newer public moves. If the
  escrow is missing/corrupt mid-round (migration or host rejoin), the
  round is unrecoverable — other hands are unknowable — so the new host
  restarts the same round fresh (same dealer, scores/history kept, new
  deal + fresh escrow) instead of freezing on guest-move rejections or
  reconstructing a duplicate deck (H4).
- Lobby seat shuffle writes the full seat permutation in one multi-path
  update, explicit `null` for unassigned seats, and rejects invalid
  compositions (M4) — no stale duplicate seat claims survive.
- Ghost-seat cleanup (lobby only) matches client and rules (M8): a seat
  whose player is offline, whose heartbeat is stale (>45s), or who never
  sent a heartbeat and joined >45s ago may be deleted by a joiner;
  mid-match seats with a player row are never cleaned.
- Bluetooth is unchanged (deterministic seed stream over Nearby);
  its hardening is audit P1-7, out of scope here.

### Residual risks (honest)

- **The host device knows every hand.** Host-authoritative play without
  a server cannot avoid this; a modified host client can cheat. Guests
  can no longer see each other's hands or the hidden trump.
- Until the new rules are deployed, the database itself is still open:
  anyone who learns a room code could read `private/{uid}`/`escrow`
  directly from RTDB. The 6-character code (~887M possibilities) makes
  guessing impractical, but rules deployment is what closes this.
- Host migration is exact via escrow once the `hostId` transaction
  commits (the new host then reads escrow as current host). If the
  escrow is missing/corrupt, the round restarts fresh with scores kept
  (H4) rather than continuing degraded.
- App Check Enforce remains OFF (separate decision after rollout).

## Room codes (P0-3)

6 characters from a 31-symbol unambiguous alphabet
(`ABCDEFGHJKMNPQRSTUVWXYZ23456789`, no 0/O/1/I/L) ≈ 887M codes,
generated with `SecureRandom`. Input is normalized (case/separators),
join UI, deep links (`dak://join?room=ABCDEF`), share text and saved
sessions all use the new format. Old 4-digit codes/sessions are invalid.

## Protocol version & compatibility

Rooms carry `protocolVersion` (now 2). Join/rejoin accept a supported
**range** (`MIN_SUPPORTED_PROTOCOL..MAX_SUPPORTED_PROTOCOL`), not an
exact app-version lock, so future releases keeping protocol 2 can join
v26 rooms.

- New client + old room (protocol 0/1, incl. 4-digit codes): clear
  version-mismatch error, no state corruption.
- Old client (≤v25) + new room: the old exact `appVersionCode` check
  rejects it with its update message; the 6-char code also doesn't fit
  its 4-digit join box.
- Once the new rules are deployed, old app versions cannot play online
  at all (their paths/identity don't satisfy the rules) — see deploy
  order for the `minRequiredVersionCode` consideration.

## RTDB schema (rooms/{code})

| Node | Writer | Reader (rules) |
| --- | --- | --- |
| `hostId`, `hostSeat`, `mode`, `status`, `protocolVersion`, `appVersionCode`, `teamXName`, `teamYName`, `createdAt`, `expiresAt`, `dismissReason` | host (dismiss: seated) | authenticated (pre-join meta) |
| `players/{uid\|bot_*}` | own uid / host for bots+seats | authenticated (roster) |
| `seats/{SOUTH\|EAST\|NORTH\|WEST}` → uid/bot key | claim: self; moves: self/host/swap partner | authenticated |
| `gameState` (public checkpoint) | host | seated + host |
| `moves/{seq}` (public, secret-free) | host | seated + host |
| `private/{uid}` (own hand) | host | owner uid + host |
| `escrow` (full snapshot) | host | current host only (H1) |
| `lastAction/{uid}/{pushId}` | own uid; host deletes | host |
| `actionRejections/{uid}/{pushId}` | host; owner deletes | owner uid |
| `quickChat/{uid}` | own uid (seated) | seated + host |
| `alerts/{uid}/{pushId}` | own uid (seated) | seated + host |
| `swapRequests/{targetUid}` | seated sender (`fromPlayerId` = auth uid) | target uid |

Default is deny; everything requires authentication. Basic shape/size
validation is in the rules (string caps, seat enum/range, player shape).

## Deploy order (Barshon)

1. Ship app v26 (Play rollout) and run the 2-phone online test
   (create/join with 6-char code, play, rejoin, host disconnect +
   migration) **before** deploying rules — the app works against the
   current open database.
2. Consider raising `minRequiredVersionCode` in `remote-ads.json`
   toward 26 once v26 adoption is high enough; deploying rules breaks
   online play for ≤v25 regardless, so the force-update floor and the
   rules deploy should land close together. (This release keeps
   `minRequiredVersionCode` at 21 and ads disabled.)
3. Deploy `database.rules.json` to dak-be904 (RTDB, asia-southeast1).
   Re-run the online test immediately after; if anything is denied,
   roll back to the previous rules in the Firebase console (rules
   history) and report the exact error.
4. App Check Enforce stays OFF until Play Integrity linking + rollout
   are confirmed; enabling it is a separate step.

## Rules allow/deny reasoning (simulator-style)

Allow: authenticated meta/roster read pre-join; host creates a room
with `hostId == auth.uid`; guest claims an empty seat
(`seats/{SEAT}` null → own uid) and writes `players/{own uid}`;
reclaim updates own player node; guest writes `lastAction/{own uid}`,
`quickChat/{own uid}`, `alerts/{own uid}` while seated; host writes
`gameState`/`moves`/`private/*`/`escrow`; guest reads own
`private/{uid}`, seated reads `gameState`/`moves`; host reads
`lastAction`; guest reads/deletes own `actionRejections`; seated
dismiss; host migration takeover when old host is offline/stale, then
escrow read as the new current host; lobby ghost cleanup (offline OR
stale/missing heartbeat past grace, M8); expired room delete.

Deny: unauthenticated anything; reading another guest's
`private/{uid}`; reading `escrow` as anyone but the current host
(including a seated guest while the host is offline/stale); writing `lastAction/{other uid}`, `players/{other uid}`,
`quickChat/{other uid}`; guest writing `gameState`/`moves`/`escrow`/
`private/*`; claiming an occupied seat; creating a room with someone
else's `hostId` or overwriting an active room; host takeover while the
old host is online; oversized strings / malformed player nodes;
unknown top-level nodes.
