package com.barshon.dak.network

import com.barshon.dak.engine.Card
import com.barshon.dak.engine.Suit
import org.json.JSONObject

/**
 * Zero-dependency JSON wire protocol using Android SDK `org.json`
 * shared by both Firebase Realtime Database (`OnlineRoomManager`)
 * and Offline Nearby Connections (`NearbyBluetoothManager`).
 */
/** Card wire encodings (short code, compact id, JSON object). */
object DakCardCodec {
    fun encodeShortCardCode(card: Card): String {
        val rankStr = when (card.rank) {
            14 -> "A"
            13 -> "K"
            12 -> "Q"
            11 -> "J"
            else -> card.rank.toString()
        }
        val suitChar = when (card.suit) {
            Suit.SPADES -> "S"
            Suit.HEARTS -> "H"
            Suit.CLUBS -> "C"
            Suit.DIAMONDS -> "D"
        }
        return "$rankStr$suitChar"
    }

    fun decodeShortCardCode(code: String): Card? {
        val clean = code.trim().uppercase()
        if (clean.length < 2) return null
        val suit = when (clean.last()) {
            'S' -> Suit.SPADES
            'H' -> Suit.HEARTS
            'C' -> Suit.CLUBS
            'D' -> Suit.DIAMONDS
            else -> return null
        }
        val rankStr = clean.dropLast(1)
        val rank = when (rankStr) {
            "A" -> 14
            "K" -> 13
            "Q" -> 12
            "J" -> 11
            else -> rankStr.toIntOrNull()?.takeIf { it in 2..10 } ?: return null
        }
        return Card(id = "${suit.name.lowercase()}-$rank", suit = suit, rank = rank)
    }

    internal fun encodeCompactCard(card: Card): String = "${card.suit.name.lowercase()}-${card.rank}"

    internal fun decodeCardAny(raw: Any?): Card? {
        return when (raw) {
            is String -> decodeCompactCard(raw) ?: decodeShortCardCode(raw)
            is JSONObject -> decodeCard(raw)
            else -> null
        }
    }

    internal fun decodeCompactCard(token: String): Card? {
        val parts = token.split('-')
        if (parts.size != 2) return null
        val suit = runCatching { Suit.valueOf(parts[0].uppercase()) }.getOrNull() ?: return null
        val rank = parts[1].toIntOrNull()?.takeIf { it in 2..14 } ?: return null
        return Card(id = "${suit.name.lowercase()}-$rank", suit = suit, rank = rank)
    }

    internal fun encodeCard(card: Card): JSONObject = JSONObject().apply {
        put("id", card.id)
        put("suit", card.suit.name)
        put("rank", card.rank)
    }

    internal fun decodeCard(obj: JSONObject): Card {
        val suit = Suit.valueOf(obj.getString("suit"))
        val rank = obj.getInt("rank").takeIf { it in 2..14 }
            ?: throw IllegalArgumentException("rank out of range")
        // Id is derived, never trusted: a crafted id could duplicate a
        // real card or break hand identity checks. The one exception is
        // the masked-trump placeholder in offline saves, which must
        // stay masked (never become a real 2 of spades) on restore.
        val rawId = obj.optString("id")
        val id = if (rawId == "hidden-masked") rawId else "${suit.name.lowercase()}-$rank"
        return Card(id = id, suit = suit, rank = rank)
    }
}
