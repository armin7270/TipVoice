// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.text

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max

/**
 * Automatic Persian / Azerbaijani choice (0.1.15). The same buffered audio is decoded
 * sequentially with the en-fa pack (restricted to fa) and the tr-az pack (restricted to az);
 * this pure scorer picks the winner. No single signal is trusted on its own:
 *
 *  - normalised model score: mean token log-probability plus logp per speech second
 *    (mean alone rewards a very short, confident fragment; per-second alone rewards
 *    emitting many tokens);
 *  - speech coverage: words per speech second against a plausible speaking rate, so a
 *    decode that drops half the sentence cannot win on confidence alone;
 *  - transcript damage from [TranscriptGuard] (repeat loops, foreign script);
 *  - linguistic signs: Azerbaijani-specific Latin letters/suffixes/frequent words on the
 *    az side, frequent Persian words and Persian-only letters on the fa side, penalties
 *    for English-looking Latin on the az side and unrelated Arabic-script text on fa;
 *  - a weak prior for the last manual/detected language, only breaking near-ties.
 *
 * The margin is conservative: when the scores are closer than [MARGIN], the prior wins.
 * Weights are starting points for calibration from Armin's phone logs (numeric only,
 * never user text); they are not claimed proven. Short/mixed sentences stay inherently
 * ambiguous — manual switch always remains available.
 */
object AutoLanguageChoice {

    data class Attempt(
        val code: String, // "fa" or "az"
        val text: String,
        val logpSum: Double?,
        val tokenCount: Int,
        val wordCount: Int,
        val damage: Int,
    )

    data class Scored(
        val attempt: Attempt,
        val score: Double,
        val meanLogp: Double,
        val logpPerSecond: Double,
        val coverage: Double,
        val signs: Double,
        /** Relative-coverage adjustment vs the other decode (0.1.17); 0 when comparable. */
        val relativeCoverage: Double = 0.0,
        /** Lexical plausibility of this decode in its own language (0.1.24). */
        val plausibility: Double = 0.0,
    )

    data class Decision(val winner: Scored, val loser: Scored, val margin: Double, val usedPrior: Boolean)

    /** Score gap below which the prior language is kept instead of flipping. */
    const val MARGIN = 0.35
    private const val PRIOR_BONUS = 0.18

    /**
     * Short-take calibration (0.1.20). Armin's 0.1.19 device witness
     * (2026-12-19 20:47 Tehran): three short Azerbaijani takes (~2.1-2.2 s
     * speech, prior=az) came out garbled («آنا، هالته تؤرجه خبر» /
     * «آناهالین ایجادینا خبر») while longer takes the same evening were
     * clean. On a short take the model scores are close and noisy, so the
     * prior counts more and the flip margin widens; a clearly better decode
     * (gap beyond [SHORT_MARGIN]) still wins, which is what keeps a short
     * Persian sentence after an Azerbaijani one working.
     */
    const val SHORT_MARGIN = 0.55
    private const val SHORT_PRIOR_BONUS = 0.38
    private const val SHORT_SPEECH_MS = 3_000L

    private fun isShort(speechMs: Long, fa: Attempt, az: Attempt): Boolean =
        speechMs in 1..SHORT_SPEECH_MS ||
            (wordCountOf(fa) <= 5 && wordCountOf(az) <= 5 && speechMs <= 4_500L)

    fun choose(fa: Attempt, az: Attempt, speechMs: Long, prior: String): Decision {
        val faScored = withRelativeCoverage(score(fa, speechMs, prior), az)
        val azScored = withRelativeCoverage(score(az, speechMs, prior), fa)
        val (winner, loser) = if (faScored.score >= azScored.score) faScored to azScored else azScored to faScored
        val gap = winner.score - loser.score
        // Conservative margin: a near-tie keeps the prior language; wider on
        // short takes, where the scores are noisiest (0.1.20 witness).
        val margin = if (isShort(speechMs, fa, az)) SHORT_MARGIN else MARGIN
        // 0.1.24: the prior never rescues a lexically implausible decode.
        // Armin's 2026-12-20 20:24 auto-mode witness: Persian «کی میای
        // تقریباً» with prior=az inserted «کئینییک تخریبن.» twice — the fa
        // decode was three real Persian words, the az decode nonsense, yet
        // raw az logp + short prior + margin rescue buried it. When the
        // winner is decisively more plausible in its own language than the
        // prior side, the margin rule does not apply.
        val lexGap = winner.plausibility - loser.plausibility
        if (gap < margin && lexGap < 1.0 && loser.attempt.code == prior && winner.attempt.code != prior) {
            return Decision(loser, winner, gap, usedPrior = true)
        }
        return Decision(winner, loser, gap, usedPrior = false)
    }

    /**
     * Cross-pack calibration (0.1.23). Raw logp is NOT comparable between
     * packs: the en-fa pack confidently spells Azerbaijani speech Persian-
     * style, so on Azerbaijani takes its meanLp beats the az pack's own
     * (2026-12-20 19:59 witness, 17 s take, prior=az: fa meanLp=-0.382 vs
     * az real meanLp=-0.528; segment 2 fa -0.214 vs az -0.523). Comparing
     * raw values systematically flips Azerbaijani to fa — Armin: «بدجور
     * قاطی کرد». The az meanLp therefore gets a fixed calibration offset
     * before comparison, and logp-per-second (which double-counts meanLp
     * and punishes the az pack's higher token rate) is down-weighted.
     * Witness check: dictation 2 az then wins clearly; a clear Persian
     * take (fa meanLp -0.30 vs az -0.62, signs fa) still wins fa.
     */
    const val AZ_MEANLP_OFFSET = 0.05
    private const val LP_PER_SEC_WEIGHT = 0.18

    fun score(attempt: Attempt, speechMs: Long, prior: String): Scored {
        val speechSec = max(0.4, speechMs / 1000.0)
        val words = if (attempt.wordCount > 0) attempt.wordCount
            else attempt.text.split(Regex("\\s+")).count { it.isNotBlank() }
        val hasLogp = attempt.logpSum != null && attempt.tokenCount > 0
        val meanLogp = if (hasLogp) {
            attempt.logpSum!! / attempt.tokenCount
        } else {
            // No native score: neutral and EQUAL for both packs so signs
            // decide. The old -1.2/-6.0 defaults crushed whichever side
            // lacked a score (0.1.23 witness above).
            -0.6
        }
        val logpPerSecond = if (attempt.logpSum != null) attempt.logpSum / speechSec else -2.0
        val calibratedMeanLp = if (hasLogp && attempt.code == "az") {
            meanLogp + AZ_MEANLP_OFFSET
        } else meanLogp
        // Plausible dictation rate ~1.2-3.2 words/s; coverage peaks inside, falls outside.
        // Above the plausible rate the penalty grows quadratically (0.1.17): a long
        // hallucinated decode must not win on length/logp-per-second alone.
        val wps = words / speechSec
        val coverage = when {
            words == 0 -> -3.0
            wps < 0.7 -> -1.2 * (0.7 - wps) / 0.7
            wps <= 3.4 -> 0.0
            else -> {
                val excess = wps - 3.4
                -0.35 * excess - 0.15 * excess * excess
            }
        }
        val signs = linguisticSigns(attempt)
        val plausibility = lexicalPlausibility(attempt, speechMs)
        val damagePenalty = (attempt.damage / 250.0).coerceAtMost(3.0)
        val total = 1.6 * calibratedMeanLp +
            LP_PER_SEC_WEIGHT * logpPerSecond.coerceIn(-30.0, 0.0) +
            coverage + signs + plausibility - damagePenalty +
            if (attempt.code == prior) {
                if (speechMs in 1..SHORT_SPEECH_MS) SHORT_PRIOR_BONUS else PRIOR_BONUS
            } else 0.0
        return Scored(attempt, total, meanLogp, logpPerSecond, coverage, signs, plausibility = plausibility)
    }

    /**
     * Relative coverage (0.1.17), from the 2026-12-19 14:26 device witness: a
     * 16 s take decoded to fa 30 words (score 0.957) vs az 7 words (0.182) with
     * prior=az. Absolute words/second already penalised the short side, but a
     * short, confident, incomplete decode can still beat a full one when its
     * mean logp is much better. When one decode covers under 60% of the other's
     * words (and the longer one is substantial), the short side pays up to
     * -1.2 scaled by the shortfall. Comparable lengths (pure-Azerbaijani
     * witness 6 vs 4 words, mixed 9 vs 12) are untouched, and the long side
     * gains nothing here — length alone never wins; an implausibly long decode
     * is handled by the quadratic rate penalty in [score].
     */
    private fun withRelativeCoverage(scored: Scored, other: Attempt): Scored {
        val words = wordCountOf(scored.attempt)
        val otherWords = wordCountOf(other)
        if (otherWords < 8 || words >= otherWords) return scored
        val ratio = words.toDouble() / otherWords
        if (ratio >= 0.6) return scored
        val penalty = -1.2 * (0.6 - ratio) / 0.6
        return scored.copy(score = scored.score + penalty, relativeCoverage = penalty)
    }

    private fun wordCountOf(attempt: Attempt): Int =
        if (attempt.wordCount > 0) attempt.wordCount
        else attempt.text.split(Regex("\\s+")).count { it.isNotBlank() }

    /**
     * Lexical plausibility (0.1.24): how much of this decode is real words /
     * real morphology of ITS OWN language. Signs above only rewarded known
     * words; a nonsense decode paid nothing for unknown words, so on short
     * takes raw cross-pack logp (biased, see calibration) plus the short
     * prior beat a clean decode in the other language (20:24 witness in
     * [choose]). Unknown-token ratio is therefore penalised and known-token
     * ratio rewarded, full weight on short takes where logp is noisiest and
     * reduced weight on long takes where names/loanwords are legitimate.
     * Azerbaijani words inside an fa decode count as unknown for fa (the fa
     * pack spelling Azerbaijani Persian-style), and vice versa.
     */
    fun lexicalPlausibility(attempt: Attempt, speechMs: Long): Double {
        // Remove ZWNJ BEFORE splitting, else می‌روم fragments into می+روم
        // and every Persian verb looks half-unknown.
        val tokens = attempt.text.lowercase().replace("‌", "")
            .split(Regex("[^\\p{L}]+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return -1.5
        val known = tokens.count { isKnownWord(attempt.code, it) }
        val ratio = known.toDouble() / tokens.size
        // Only extreme ratios are decisive evidence: a fully-known decode
        // vs a fully-unknown (nonsense) one. Mid ratios are normal
        // dictionary coverage of a small wordlist (names, loanwords,
        // everyday words not listed) and must stay weak, or long genuine
        // takes flip on vocabulary gaps — CI witnesses proved that.
        val raw = when {
            ratio >= 0.99 -> 0.9
            ratio <= 0.01 -> -1.5
            else -> (ratio - 0.5) * 0.6
        }
        val weight = if (speechMs in 1..SHORT_SPEECH_MS) 1.0 else 0.45
        return raw * weight
    }

    private fun isKnownWord(code: String, token: String): Boolean {
        if (token.any { it.isDigit() }) return true
        return if (code == "az") {
            token in AZ_WORDS || token in AZ_PERSO_WORDS ||
                AZ_SUFFIXES.any { token.length >= it.length + 3 && token.endsWith(it) }
        } else {
            token in FA_WORDS_NORMALIZED ||
                token.startsWith("می") || token.startsWith("نمی") ||
                FA_SUFFIXES.any { token.length >= it.length + 3 && token.endsWith(it) }
        }
    }

    private val FA_SUFFIXES = listOf("ها", "های", "است", "بود", "شد", "ام", "ای", "اند")

    /**
     * Script/lexicon signs, bounded so they can tip a close call but never override a
     * clearly better model score. Azerbaijani model output is Latin script here (the
     * Perso-Arabic conversion happens later, only for the winner).
     */
    fun linguisticSigns(attempt: Attempt): Double {
        val text = attempt.text.lowercase()
        if (text.isBlank()) return -2.0
        val tokens = text.split(Regex("[^\\p{L}]+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return -2.0
        var s = 0.0
        if (attempt.code == "az") {
            val azLetters = text.count { it in "əğışçöü" }
            s += (azLetters * 0.18).coerceAtMost(0.9)
            s += (tokens.count { it in AZ_WORDS } * 0.30).coerceAtMost(1.2)
            s += (tokens.count { t -> AZ_SUFFIXES.any { t.length > it.length + 2 && t.endsWith(it) } } * 0.12)
                .coerceAtMost(0.6)
            // English-looking Latin (the tr-az pack also knows Turkish/English neighbours).
            s -= (tokens.count { it in EN_WORDS } * 0.35).coerceAtMost(1.4)
            // Azerbaijani words already in Perso-Arabic script (حالین، نئجه،
            // هارداسان) are Azerbaijani signs, not script mixing (0.1.20).
            s += (tokens.count { it in AZ_PERSO_WORDS } * 0.30).coerceAtMost(1.2)
            // Arabic-script output from the az pack is not Azerbaijani dictation
            // (0.1.18: Armin — the letters keep getting mixed). Penalise per
            // Arabic-script token, Persian-only letters پ چ گ ژ hardest.
            val arabicTokens = tokens.count { t ->
                t !in AZ_PERSO_WORDS && t.any { it.code in 0x0600..0x06FF }
            }
            s -= (arabicTokens * 0.35).coerceAtMost(1.4)
            val faLettersInAz = text.count { it in "پچگژ" }
            s -= (faLettersInAz * 0.15).coerceAtMost(0.6)
        } else {
            s += (tokens.count { it in FA_WORDS } * 0.30).coerceAtMost(1.2)
            // Persian-only letters پ چ گ ژ and ZWNJ usage.
            val faLetters = text.count { it in "پچگژ" }
            s += (faLetters * 0.10).coerceAtMost(0.5)
            if (text.contains('‌')) s += 0.2
            // Latin output from the fa pack usually means it heard something else
            // (0.1.18 script purity): every Latin token costs, Azerbaijani-only
            // letters ə ğ ı ö ü ş cost extra — that is the other language leaking in.
            val latinTokens = tokens.count { t -> t.any { it in 'a'..'z' || it in "əğışçöü" } }
            s -= (latinTokens * 0.30).coerceAtMost(1.5)
            val azLettersInFa = text.count { it in "əğışçöü" }
            s -= (azLettersInFa * 0.15).coerceAtMost(0.6)
            // Arabic-specific letters that Persian dictation rarely produces;
            // «تؤرجه» in the 0.1.20 witness is this class of nonsense.
            val arabicOnly = text.count { it in "ةؤإأٱ" }
            s -= (arabicOnly * 0.40).coerceAtMost(1.2)
            // Azerbaijani words in Perso-Arabic script inside the fa attempt
            // mean the fa pack heard Azerbaijani and spelled it Persian-style
            // («سن هال ن جده هارداسان», 0.1.18 witness).
            s -= (tokens.count { it in AZ_PERSO_WORDS } * 0.30).coerceAtMost(1.2)
        }
        // Fragmented decode («هال ن جده»): stray single-letter tokens are a
        // mishearing sign in both languages (Persian «و» excluded).
        val fragments = tokens.count { it.length == 1 && it != "و" }
        s -= (fragments * 0.18).coerceAtMost(0.72)
        return s.coerceIn(-2.0, 2.0)
    }

    // Frequent words; deliberately small and unambiguous where possible. Shared loanwords
    // (e.g. salam/sağ ol greetings) are excluded because they appear in both languages.
    private val AZ_WORDS = setOf(
        "mən", "sən", "biz", "siz", "onlar", "bu", "və", "da", "də", "ki", "üçün", "ilə",
        "edirəm", "edirsən", "edir", "gedirəm", "gedir", "gəlirəm", "gəlir", "istəyirəm",
        "deyil", "yox", "var", "necə", "nə", "hara", "harada", "nə vaxt", "indi", "sonra",
        // Short-greeting vocabulary from the 0.1.20 witness («آنا، حالین
        // نئجه‌دی، نه خبر؟»): these decide short takes, so they must count.
        "ana", "halın", "halin", "necədir", "necəsən", "hardasan", "harda",
        "xəbər", "danışıram", "danışırsan", "sənə", "mənə", "təzə",
        // Regional Tabriz/Urmia Azerbaijani (0.1.21), not Istanbul, not Baku-only.
        "nəzərin", "qəşəng", "işləyir", "klaviatura", "nənə", "anam", "evdə",
        "çox", "az", "yaxşı", "pis", "evə", "evdə", "işə", "işdə", "sabah", "bu gün", "gün", "kitab",
        "dünən", "axşam", "səhər", "uşaq", "adam", "qadın", "kişi", "pul", "maşın",
    )
    private val AZ_SUFFIXES = listOf(
        "lər", "lar", "dir", "dır", "dur", "dür", "miş", "mış", "muş", "müş",
        "əcək", "acaq", "irsən", "irəm", "irsiz", "irik", "dən", "dan", "nin", "nın",
        "sən", "san", "ıram", "irəm", "uram", "yuram", "əcəyəm",
    )

    // Azerbaijani words as written in Perso-Arabic script in Iran. In an fa
    // attempt they mean the fa pack misheard Azerbaijani; in an az attempt
    // they are genuine Azerbaijani signs. Shared words (خبر، سلام) excluded.
    private val AZ_PERSO_WORDS = setOf(
        "حالین", "نئجه", "نئجه‌سن", "نئجه‌دی", "هارداسان", "هاردا", "دانیشیرام",
        "نظرین", "قشنگ", "ایشلییر", "کیبورد", "تزه", "ننه", "آنام",
        "دانیشیرسان", "ایندی", "سنه", "منه", "یوخ", "چوخ", "یاخشی", "گئدیرم",
        "گلیرم", "ائو", "ایسته‌ییرم",
    )
    private val FA_WORDS = setOf(
        "من", "تو", "او", "ما", "شما", "آنها", "این", "آن", "و", "که", "را", "به", "از",
        "در", "با", "برای", "می‌کنم", "می‌کنی", "می‌کند", "می‌روم", "می‌رود", "می‌آیم",
        "می‌آید", "می‌خواهم", "نیست", "هست", "است", "بود", "شد", "چطور", "چه", "کجا", "کی", "الان", "بعد",
        "خیلی", "کم", "خوب", "بد", "خانه", "کار", "فردا", "امروز", "دیروز", "شب", "صبح",
        "بچه", "مرد", "زن", "پول", "ماشین", "لطفاً", "ممنون", "بله", "نه",
        // Everyday short-sentence Persian (0.1.24 witness «کی میای تقریباً»).
        "میای", "می‌آیی", "تقریباً", "تقریبا", "میشه", "نمیشه", "کجایی", "چطوری",
        "کتاب", "می‌خوانم", "می‌خونم", "می‌خورم", "می‌گم", "می‌گویم", "دارم", "داری",
        "خب", "صحبت", "جدید", "نسخه", "باهات", "خبر",
    )
    private val FA_WORDS_NORMALIZED = FA_WORDS.map { it.replace("‌", "") }.toSet()
    private val EN_WORDS = setOf(
        "the", "and", "you", "that", "with", "for", "this", "have", "are", "not",
        "what", "when", "where", "how", "please", "thank", "thanks", "hello", "yes",
    )

    /** Numeric-only calibration line; never includes user text. */
    fun logLine(decision: Decision, speechMs: Long, prior: String): String {
        fun fmt(s: Scored) = "${s.attempt.code} score=${"%.3f".format(s.score)} " +
            "meanLp=${"%.3f".format(s.meanLogp)} lpPerSec=${"%.2f".format(s.logpPerSecond)} " +
            "tokens=${s.attempt.tokenCount} words=${s.attempt.wordCount} " +
            "damage=${s.attempt.damage} signs=${"%.2f".format(s.signs)} lex=${"%.2f".format(s.plausibility)} cov=${"%.2f".format(s.coverage)} " +
            "relCov=${"%.2f".format(s.relativeCoverage)}"
        val a = if (decision.winner.attempt.code == "fa") decision.winner else decision.loser
        val b = if (a === decision.winner) decision.loser else decision.winner
        return "auto-lang speechMs=$speechMs prior=$prior ${fmt(a)} | ${fmt(b)} " +
            "winner=${decision.winner.attempt.code} margin=${"%.3f".format(decision.margin)} " +
            "usedPrior=${decision.usedPrior} absMargin=${"%.3f".format(abs(decision.margin))} " +
            "logSpeech=${"%.2f".format(ln(max(1.0, speechMs / 1000.0)))}"
    }
}
