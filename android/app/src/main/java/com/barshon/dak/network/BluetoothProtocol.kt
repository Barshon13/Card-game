package com.barshon.dak.network

import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pure (JVM-testable) Bluetooth/Nearby hardening rules (audit P1-7/P1-8):
 * packet role-gate, seat-reclaim tokens and the FCM click-URL allowlist.
 * No Android types here so unit tests can cover every branch.
 */
object BluetoothProtocol {

    /** Packets only the host may send; a guest sending one is forged. */
    val HOST_ONLY_TYPES = setOf(
        "LOBBY_SYNC", "PUBLIC_STATE", "PRIVATE_HAND", "ACTION_REJECTED",
        "VERSION_MISMATCH", "MATCH_DISMISSED", "SEAT_TOKEN", "JOIN_REJECTED",
        "SEAT_RECLAIM_CHALLENGE",
    )

    /** Packets only a guest may send to the host. */
    val GUEST_ONLY_TYPES = setOf(
        "JOIN_HELLO", "JOIN", "BID", "PASS", "HIDE_TRUMP", "PLAY_CARD",
        "SHOW_TRUMP", "REMATCH_VOTE", "MOVE_SEAT", "SWAP_RESPONSE",
        // Gap/stale snapshot resync request (guest -> host only; the
        // snapshot itself is the host-only PUBLIC_STATE + PRIVATE_HAND).
        "RESYNC_REQUEST",
    )

    /** Either side may send these (host forwards guest quick-chat/swap). */
    val SHARED_TYPES = setOf("QUICK_CHAT", "SWAP_REQUEST")

    /**
     * Role-gate one inbound Bluetooth packet. [isHost] is OUR role.
     * Authority-move packets carry a compact `t` field instead of `type`
     * and are host-only. Unknown types are dropped (fail closed).
     */
    fun isPacketAllowedForRole(isHost: Boolean, type: String, authorityMoveType: String = ""): Boolean {
        if (authorityMoveType.isNotBlank()) return !isHost
        return when (type) {
            in HOST_ONLY_TYPES -> !isHost
            in GUEST_ONLY_TYPES -> isHost
            in SHARED_TYPES -> true
            else -> false
        }
    }

    private val secureRandom = SecureRandom()

    /** 128-bit reclaim token, hex. Issued unicast to one guest seat only. */
    fun generateReclaimToken(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** Host stores only this hash, never the token itself. */
    fun reclaimTokenHash(token: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(token.trim().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun reclaimTokenMatches(presentedToken: String?, storedHash: String?): Boolean {
        if (presentedToken.isNullOrBlank() || storedHash.isNullOrBlank()) return false
        val presentedHash = reclaimTokenHash(presentedToken)
        return MessageDigest.isEqual(
            presentedHash.toByteArray(Charsets.UTF_8),
            storedHash.toByteArray(Charsets.UTF_8),
        )
    }

    /**
     * Accept the current OR the previous reclaim-token hash. The host
     * rotates the token on every accepted JoinHello and unicasts the new
     * one; if
     * that SEAT_TOKEN packet is lost (the very disconnect the guest is
     * recovering from), the guest still holds the previous token.
     * Accepting only the newest hash made every later reconnect fail
     * with "seat held" + disconnect, forever.
     */
    fun reclaimTokenMatchesAny(
        presentedToken: String?,
        currentHash: String?,
        previousHash: String?,
    ): Boolean =
        reclaimTokenMatches(presentedToken, currentHash) ||
            reclaimTokenMatches(presentedToken, previousHash)

    /** Nearby Connections BYTES payloads are capped at 32,768 bytes. */
    const val NEARBY_BYTES_LIMIT = 32_768

    /** Peer display-name cap on the BT path (matches the 32-char local
     * username limit; longer peer names are truncated, never stored). */
    const val MAX_PEER_NAME_CHARS = 32

    /** Peer avatar cap on the BT path: legit sync thumbs are <8KB
     * (~10k Base64 chars), so 16k chars is generous headroom while still
     * bounding cache/rebroadcast size from a forged JoinHello/LobbySync. */
    const val MAX_PEER_AVATAR_CHARS = 16_384

    /** Bounded per-endpoint BT send queue (M9): a slow/dead peer can
     * retain at most this many payloads; overflow drops the OLDEST
     * (stale state) so the freshest checkpoint/move always gets through
     * and the public checkpoint heals any dropped intermediate. */
    const val SEND_QUEUE_CAPACITY = 64

    /** True when [byteCount] fits one Nearby BYTES payload with headroom. */
    fun payloadFitsNearby(byteCount: Int): Boolean =
        byteCount in 0..(NEARBY_BYTES_LIMIT - 1_024)

    /**
     * A connected endpoint that has sent nothing (not even a PONG to our
     * 2s PING) for [thresholdMs] is stalled: Nearby can keep a dead
     * endpoint "connected" for minutes, which froze the guest mid-match
     * with no disconnect event and no way to rejoin.
     */
    fun isEndpointStalled(lastSeenElapsedMs: Long, nowElapsedMs: Long, thresholdMs: Long): Boolean =
        lastSeenElapsedMs > 0L && nowElapsedMs - lastSeenElapsedMs > thresholdMs

    /**
     * FCM / remote click URLs may only open Dak's own destinations:
     * `dak://join|room` deep links, the Play Store listing, the privacy
     * page and barshon.me's home/privacy pages only. Anything else
     * (incl. plain http, lookalike hosts, userInfo tricks such as
     * `https://barshon.me@evil.example/`, and prefix paths such as
     * `/store/apps/details-evil`) is rejected and the caller falls back
     * to the Play Store.
     */
    fun isAllowedClickUrl(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > 512) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        // userInfo is never part of a Dak destination; its presence is a
        // host-spoofing attempt (real host hides after the '@').
        if (uri.userInfo != null || uri.rawUserInfo != null) return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase()
        val path = uri.path.orEmpty()
        return when (scheme) {
            "dak" -> host == "join" || host == "room"
            "market" -> host == "details" &&
                uri.rawQuery.orEmpty().split('&').any { it == "id=com.barshon.dak" }
            "https" -> when (host) {
                // Exact path: "/store/apps/details-evil" must not pass.
                "play.google.com" -> path == "/store/apps/details"
                // Path boundary: the site itself or a page under it, not
                // "/view/dak-2v2cardgame-evil".
                "sites.google.com" -> path == "/view/dak-2v2cardgame" ||
                    path.startsWith("/view/dak-2v2cardgame/")
                // Only Dak's own pages on barshon.me, not any path there.
                "barshon.me", "www.barshon.me" -> path in setOf(
                    "", "/", "/index.html", "/dak-privacy.html",
                )
                else -> false
            }
            else -> false
        }
    }

    /**
     * Leaderboard points normalized to the default 50-point target so a
     * 500-point match cannot inflate the board tenfold vs a 50-point one.
     */
    fun normalizedLeaderboardPoints(pointsEarned: Int, matchTargetScore: Int): Int {
        val safePoints = pointsEarned.coerceAtLeast(0)
        val target = matchTargetScore.coerceIn(15, 500)
        return ((safePoints.toLong() * 50L) / target).toInt().coerceAtLeast(0)
    }
}
