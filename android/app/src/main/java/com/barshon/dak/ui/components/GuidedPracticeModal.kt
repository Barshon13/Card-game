package com.barshon.dak.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.barshon.dak.engine.AppLanguage
import com.barshon.dak.engine.Card
import com.barshon.dak.engine.DakBotAi
import com.barshon.dak.engine.GuidedPractice
import com.barshon.dak.engine.GuidedPracticeStep
import com.barshon.dak.engine.SeatId
import com.barshon.dak.ui.theme.DakColors
import com.barshon.dak.ui.theme.LocalDakStrings

/**
 * Guided practice hand (v41): one scripted, deterministic tutorial round.
 * Teaches bidding from 7, hiding trump, following suit, the Show Trump
 * moment and reading a partner signal, with step hints in English or
 * Bengali (following the app language). Skippable at every step; it never
 * touches match state, scores or saves.
 */
@Composable
fun GuidedPracticeModal(
    onDismiss: () -> Unit,
    onPlayOffline: (() -> Unit)? = null,
) {
    val bn = LocalDakStrings.current.language == AppLanguage.BENGALI
    var step by remember { mutableStateOf(GuidedPracticeStep.WELCOME) }
    var hint by remember { mutableStateOf<String?>(null) }
    var trumpRevealed by remember { mutableStateOf(false) }

    fun advance() {
        hint = null
        val next = GuidedPractice.nextStep(step)
        if (next == null) onDismiss() else step = next
    }
    fun wrong(messageEn: String, messageBn: String) {
        hint = if (bn) messageBn else messageEn
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp)
                .heightIn(max = 640.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DakColors.PanelDark)
                .border(1.5.dp, DakColors.GoldWarm.copy(alpha = 0.80f), RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (bn) "গাইডেড প্র্যাকটিস হাত" else "Guided Practice Hand",
                    color = DakColors.GoldBright,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Black,
                )
                Text(
                    text = "${step.ordinal + 1} / ${GuidedPractice.steps.size}",
                    color = DakColors.MintMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            // Progress dots
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                GuidedPractice.steps.forEach { s ->
                    Box(
                        modifier = Modifier
                            .weight(if (s == step) 2f else 1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                when {
                                    s == step -> DakColors.GoldBright
                                    s.ordinal < step.ordinal -> DakColors.PositiveGreen.copy(alpha = 0.85f)
                                    else -> Color.White.copy(alpha = 0.18f)
                                }
                            ),
                    )
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                when (step) {
                    GuidedPracticeStep.WELCOME -> {
                        PracticeTitle(if (bn) "স্বাগতম! আপনি দক্ষিণে, পার্টনার উত্তরে" else "Welcome! You are South, your partner is North")
                        PracticeBody(
                            if (bn) "ডাক ২ বনাম ২ দলগত খেলা। আপনি আর আপনার পার্টনার এক দল; পূর্ব ও পশ্চিম প্রতিপক্ষ। এই ছোট্ট প্র্যাকটিস হাতে ধাপে ধাপে ডাক, তুরুপ লুকানো, রঙ অনুসরণ আর Show Trump শিখবেন। যেকোনো সময় Skip করতে পারবেন।"
                            else "DAK is 2 vs 2. You and your partner (North) are one team; East and West are the opponents. In this short practice hand you will learn bidding, hiding trump, following suit and Show Trump, step by step. You can skip at any time."
                        )
                        PracticePrimaryButton(if (bn) "শুরু করুন" else "Start") { advance() }
                    }
                    GuidedPracticeStep.BIDDING -> {
                        PracticeTitle(if (bn) "ধাপ ১: ডাক শুরু ৭ থেকে" else "Step 1: Bidding starts at 7")
                        PracticeBody(
                            if (bn) "প্রথমে সবাই ৫টি করে তাস পায়। ডাক মানে: আপনার দল ১৩ হাতের মধ্যে কয়টি জিতবে বলে প্রতিশ্রুতি দিচ্ছেন। সবচেয়ে ছোট ডাক ৭। আপনার হাতে A♠ K♠ Q♠ আছে — শক্ত হাত! ৭ ডাক দিন।"
                            else "Everyone first gets 5 cards. A bid is a promise: how many of the 13 tricks your team will win. The smallest bid is 7. You hold A♠ K♠ Q♠ — a strong hand! Bid 7."
                        )
                        PracticeHand(GuidedPractice.openingHand) { }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            PracticeChoiceButton(if (bn) "পাস" else "Pass", Modifier.weight(1f)) {
                                wrong(
                                    "Not with A♠ K♠ Q♠! Passing wastes a strong hand. Bid 7.",
                                    "A♠ K♠ Q♠ থাকতে পাস নয়! শক্ত হাত নষ্ট হবে। ৭ ডাক দিন।",
                                )
                            }
                            PracticeChoiceButton(if (bn) "ডাক ৭" else "Bid 7", Modifier.weight(1f), primary = true) {
                                if (GuidedPractice.isTeachingBid(7)) advance()
                            }
                            PracticeChoiceButton(if (bn) "ডাক ৮" else "Bid 8", Modifier.weight(1f)) {
                                wrong(
                                    "Too bold for a first hand — you have only seen 5 cards. Start safe at 7.",
                                    "প্রথম হাতের জন্য বেশি ঝুঁকি — মাত্র ৫টি তাস দেখেছেন। নিরাপদে ৭ থেকে শুরু করুন।",
                                )
                            }
                        }
                    }
                    GuidedPracticeStep.HIDE_TRUMP -> {
                        PracticeTitle(if (bn) "ধাপ ২: তুরুপ লুকান" else "Step 2: Hide your trump")
                        PracticeBody(
                            if (bn) "আপনি ডাক জিতেছেন! এবার আপনার সবচেয়ে শক্ত রঙের একটি তাস উল্টে লুকিয়ে রাখুন — সেটাই তুরুপ (trump) হবে, কিন্তু কেউ জানবে না কোন রঙ। ছোট তাস ২♠ লুকানো সবচেয়ে ভালো, বড় তাস হাতে থাকে। একটি ♠ তাসে ট্যাপ করুন।"
                            else "You won the bid! Now hide one card of your strongest suit face-down — that suit becomes trump, but nobody knows which. Hiding the small 2♠ is best, so your big cards stay in hand. Tap a ♠ card."
                        )
                        PracticeHand(GuidedPractice.openingHand) { card ->
                            if (GuidedPractice.isCorrectHiddenTrump(card)) {
                                advance()
                            } else {
                                wrong(
                                    "That is not a spade. Hide a ♠ so spades become trump.",
                                    "এটা ইস্কাবন নয়। ♠ লুকান, যাতে ইস্কাবনই তুরুপ হয়।",
                                )
                            }
                        }
                    }
                    GuidedPracticeStep.FOLLOW_SUIT -> {
                        PracticeTitle(if (bn) "ধাপ ৩: রঙ অনুসরণ করুন" else "Step 3: Follow suit")
                        PracticeBody(
                            if (bn) "পূর্ব ৯♥ দিয়েছে, পার্টনার Q♥, পশ্চিম ৪♥। আপনার হাতে ♥ আছে, তাই ♥-ই দিতে হবে — এটাই নিয়ম: রঙ থাকলে সেই রঙই অনুসরণ করতে হয়। একটি ♥ তাসে ট্যাপ করুন।"
                            else "East led 9♥, partner played Q♥, West 4♥. You hold hearts, so you must play a heart — that is the rule: if you have the led suit, you must follow it. Tap a ♥ card."
                        )
                        PracticeTable(GuidedPractice.followSuitTable.map { it.seat to it.card }, bn)
                        PracticeHand(GuidedPractice.followSuitHand) { card ->
                            if (GuidedPractice.isCorrectFollowSuit(card)) {
                                advance()
                            } else {
                                wrong(
                                    "You still hold hearts, so you cannot play another suit yet. Follow suit with a ♥.",
                                    "আপনার হাতে এখনো ♥ আছে, তাই অন্য রঙ দেওয়া যাবে না। ♥ দিয়ে রঙ অনুসরণ করুন।",
                                )
                            }
                        }
                    }
                    GuidedPracticeStep.SHOW_TRUMP -> {
                        PracticeTitle(if (bn) "ধাপ ৪: Show Trump-এর মুহূর্ত" else "Step 4: The Show Trump moment")
                        PracticeBody(
                            if (bn) "পূর্ব A♦ দিয়েছে, কিন্তু আপনার হাতে একটাও ♦ নেই — আপনি এই রঙে শূন্য (void)! ঠিক এই মুহূর্তেই Show Trump চাপা যায়: তুরুপ (♠) সবার সামনে খুলে যাবে, তারপর আপনাকে একটি তুরুপ দিতেই হবে। প্রথমে Show Trump চাপুন।"
                            else "East led A♦, but you hold no diamonds — you are void in this suit! This is exactly when you may press Show Trump: trump (♠) is revealed to everyone, then you must play a trump. Press Show Trump first."
                        )
                        PracticeTable(GuidedPractice.showTrumpTable.map { it.seat to it.card }, bn)
                        if (!trumpRevealed) {
                            PracticePrimaryButton("Show Trump") { trumpRevealed = true; hint = null }
                        } else {
                            PracticeBody(
                                if (bn) "তুরুপ খুলে গেছে: ♠! এবার একটি ♠ দিয়ে এই হাত কেটে নিন।"
                                else "Trump is revealed: ♠! Now cut this trick with a ♠."
                            )
                        }
                        PracticeHand(GuidedPractice.showTrumpHand) { card ->
                            when {
                                !trumpRevealed -> wrong(
                                    "Trump is still hidden. Press Show Trump first — you are void in diamonds, so it is legal now.",
                                    "তুরুপ এখনো লুকানো। আগে Show Trump চাপুন — ♦ না থাকায় এখনই এটা বৈধ।",
                                )
                                GuidedPractice.isCorrectTrumpPlay(card) -> advance()
                                else -> wrong(
                                    "After Show Trump you must play a trump (♠) if you hold one.",
                                    "Show Trump-এর পর হাতে তুরুপ (♠) থাকলে সেটাই দিতে হয়।",
                                )
                            }
                        }
                    }
                    GuidedPracticeStep.PARTNER_SIGNAL -> {
                        PracticeTitle(if (bn) "ধাপ ৫: পার্টনারের সিগন্যাল পড়ুন" else "Step 5: Read your partner's signal")
                        PracticeBody(
                            if (bn) "শুরুর দিকে পার্টনার বড় তাস (J/Q/K/A) দিয়ে শুরু করলে বুঝবেন ওই রঙে তিনি শক্ত — পরে সেই রঙ ফেরত দিন। ছোট তাস (৭ বা তার নিচে) দিয়ে শুরু মানে ওই রঙে দুর্বল, তুরুপ বাঁচিয়ে রেখেছেন। পার্টনার এখন K♣ দিয়েছেন। এর মানে কী?"
                            else "Early in a round, if partner leads a high card (J/Q/K/A) they are strong in that suit — return it later. A low lead (7 or under) means weak there, trump saved. Partner just led K♣. What does it mean?"
                        )
                        PracticeTable(listOf(GuidedPractice.partnerSignalLead.seat to GuidedPractice.partnerSignalLead.card), bn)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            PracticeChoiceButton(
                                if (bn) "♣-এ শক্ত" else "Strong in ♣",
                                Modifier.weight(1f),
                                primary = true,
                            ) {
                                if (GuidedPractice.isCorrectSignalReading(DakBotAi.PartnerSignal.STRONG)) advance()
                            }
                            PracticeChoiceButton(
                                if (bn) "♣-এ দুর্বল" else "Weak in ♣",
                                Modifier.weight(1f),
                            ) {
                                wrong(
                                    "K♣ is a high lead — that signals strength in clubs. A low lead (7 or under) would mean weak.",
                                    "K♣ বড় তাসের লিড — মানে চিড়িতনে শক্ত। ছোট তাস (৭ বা নিচে) হলে দুর্বল বোঝাত।",
                                )
                            }
                        }
                    }
                    GuidedPracticeStep.DONE -> {
                        PracticeTitle(if (bn) "হয়ে গেছে! 🎉" else "You did it! 🎉")
                        PracticeBody(
                            if (bn) "আপনি শিখলেন: ডাক ৭ থেকে শুরু, তুরুপ লুকানো, রঙ অনুসরণ, শূন্য হলে Show Trump, আর পার্টনারের সিগন্যাল পড়া। এবার আসল খেলায় নামুন — প্রথমে অফলাইন বটদের সঙ্গে অনুশীলন সবচেয়ে ভালো।"
                            else "You learned: bidding from 7, hiding trump, following suit, Show Trump when void, and reading partner's signal. Now play for real — offline against the bots is the best first step."
                        )
                        if (onPlayOffline != null) {
                            PracticePrimaryButton(if (bn) "অফলাইন খেলুন" else "Play Offline") {
                                onDismiss()
                                onPlayOffline()
                            }
                        }
                        PracticeChoiceButton(if (bn) "বন্ধ করুন" else "Close", Modifier.fillMaxWidth()) { onDismiss() }
                    }
                }

                hint?.let {
                    Text(
                        text = it,
                        color = DakColors.GoldSoft,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF2A1E05))
                            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (step != GuidedPracticeStep.DONE) {
                    Text(
                        text = if (bn) "Skip করুন" else "Skip tutorial",
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onDismiss() }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                } else {
                    Spacer(modifier = Modifier.size(1.dp))
                }
                Text(
                    text = if (bn) "বন্ধ ✕" else "Close ✕",
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onDismiss() }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun PracticeTitle(text: String) {
    Text(text = text, color = DakColors.GoldSoft, fontSize = 15.sp, fontWeight = FontWeight.Black)
}

@Composable
private fun PracticeBody(text: String) {
    Text(text = text, color = DakColors.MintCream, fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
}

@Composable
private fun PracticePrimaryButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = DakColors.GoldBright,
            contentColor = DakColors.OnGoldText,
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().height(46.dp),
    ) {
        Text(text = text, fontSize = 13.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun PracticeChoiceButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) DakColors.GoldBright else DakColors.PanelMid,
            contentColor = if (primary) DakColors.OnGoldText else Color.White,
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.height(46.dp),
    ) {
        Text(text = text, fontSize = 13.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
    }
}

@Composable
private fun PracticeCardChip(card: Card, onClick: (() -> Unit)? = null) {
    val ink = if (card.suit.isRed) DakColors.SuitRed else DakColors.SuitBlack
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 52.dp, height = 72.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(DakColors.CardIvory)
            .border(1.dp, DakColors.GoldWarm.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
    ) {
        Text(
            text = "${card.rankLabel}\n${card.suit.symbol}",
            color = ink,
            fontSize = 16.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PracticeHand(cards: List<Card>, onCardTap: (Card) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        modifier = Modifier.fillMaxWidth(),
    ) {
        cards.forEach { card -> PracticeCardChip(card) { onCardTap(card) } }
    }
}

@Composable
private fun PracticeTable(plays: List<Pair<SeatId, Card>>, bn: Boolean) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DakColors.FeltEdge)
            .padding(vertical = 10.dp),
    ) {
        plays.forEach { (seat, card) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PracticeCardChip(card)
                Text(
                    text = when (seat) {
                        SeatId.NORTH -> if (bn) "পার্টনার" else "Partner"
                        SeatId.EAST -> if (bn) "পূর্ব" else "East"
                        SeatId.WEST -> if (bn) "পশ্চিম" else "West"
                        SeatId.SOUTH -> if (bn) "আপনি" else "You"
                    },
                    color = DakColors.MintMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
