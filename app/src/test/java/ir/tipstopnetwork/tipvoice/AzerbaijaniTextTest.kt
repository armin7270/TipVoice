package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.DictationLanguageSwitch
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.data.SpeechEngine
import ir.tipstopnetwork.tipvoice.text.AzerbaijaniText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AzerbaijaniTextTest {

    @Test fun keyboardLoanwordSplitRejoinedOnlyInAzerbaijani() {
        // 0.1.19 witness: «کیبوردنان» split into «کی، بوردان» by the az pack;
        // rejoined only on Azerbaijani output, never in the Persian pass.
        assertEquals(
            "آنا ایندی تزه کیبوردنان سنه دانیشیرام.",
            AzerbaijaniText.convert("آنا ایندی تزه کی، بوردان سنه دانیشیرام."),
        )
        assertEquals(
            "کی، بوردان",
            AzerbaijaniText.convert("کی، بوردان", keepTechnical = false, greetingFixes = false),
        )
        assertEquals("آنا حالین نئجه‌دی", AzerbaijaniText.convert("آناهالین نئجه‌دی"))
    }

    @Test fun tabriziUrmiaWitnessSpellings() {
        // 0.1.20 witness 23:39, regional Tabriz/Urmia Azerbaijani.
        assertEquals(
            "آنا، نئجه‌سن؟ نظرین کیبورد قشنگ ایشلییر",
            AzerbaijaniText.convert("آنا، نئجه‌سن؟ نزریین کیبور قشه ایشلییر"),
        )
        assertEquals(
            "آنا، نئجه‌سن؟ نظرین کیبورد قشنگ ایشلییر؟",
            AzerbaijaniText.convert("Ana, necəsən? Nəzərin klaviatura qəşəng işləyir?"),
        )
        // Persian pass untouched by Azerbaijani fixes.
        assertEquals(
            "نزریین کیبور قشه",
            AzerbaijaniText.convert("نزریین کیبور قشه", keepTechnical = false, greetingFixes = false),
        )
        assertEquals("آنا حالین نئجه‌دی، نه خبر", AzerbaijaniText.convert("آناهالین ایجادینا خبر"))
        assertEquals("حالین نئجه‌دی، نه خبر", AzerbaijaniText.convert("هالته تؤرجه خبر"))
        // Family everyday regional forms; no Istanbul forms produced.
        assertEquals("آنام ائوده‌دی، ننه‌م گلیر.", AzerbaijaniText.convert("Anam evdədir, nənəm gəlir."))
        assertEquals("زحمت اولماسا بویورون.", AzerbaijaniText.convert("Zəhmət olmasa buyurun."))
    }

    @Test fun witness0121KeyboardVersionSpellings() {
        // 0.1.21 witness 2026-12-20 01:01: «یاخچی، کیبوردون تازه
        // نسخه‌سیندن تست ائلییرم» inserted as the garble below.
        assertEquals(
            "یاخچی، کیبوردون تازه نسخه‌سیندن تست ائلییرم",
            AzerbaijaniText.convert("یاغچی، کیبوردون تزه. نوسخسیندن تئز‌تئز ائلییرم"),
        )
        // تزه alone is the Azerbaijani word for fresh and stays.
        assertEquals("تزه چؤرک", AzerbaijaniText.convert("تزه چؤرک"))
        // Persian pass untouched.
        assertEquals(
            "یاغچی تزه نوسخسیندن",
            AzerbaijaniText.convert("یاغچی تزه نوسخسیندن", keepTechnical = false, greetingFixes = false),
        )
    }

    @Test fun greetingsInPersoArabicScript() {
        assertEquals("سلام، نئجه‌سن؟", AzerbaijaniText.convert("Salam, necəsən?"))
        assertEquals("یاخشی‌یام، چوخ ساغ اول.", AzerbaijaniText.convert("Yaxşıyam, çox sağ ol."))
        assertEquals("خوش گلدین!", AzerbaijaniText.convert("Xoş gəldin!"))
        assertEquals("تشکر ائدیرم.", AzerbaijaniText.convert("Təşəkkür edirəm."))
    }

    @Test fun urumiaIdentitySentence() {
        assertEquals(
            "من آذربایجانلی‌یام، اورمیه‌دنم.",
            AzerbaijaniText.convert("Mən Azərbaycanlıyam, Urmiyadanam.")
        )
        assertEquals("من تورکجه دانیشیرام.", AzerbaijaniText.convert("Mən türkcə danışıram."))
    }

    @Test fun everySpecialLetter() {
        // ə ğ ı ö ü ç ş x q c j in real words
        assertEquals("گل", AzerbaijaniText.convert("gəl"))
        assertEquals("داغ", AzerbaijaniText.convert("dağ"))
        assertEquals("قیز", AzerbaijaniText.convert("qız"))
        assertEquals("گؤز", AzerbaijaniText.convert("göz"))
        assertEquals("اوچ", AzerbaijaniText.convert("üç"))
        assertEquals("چؤرک", AzerbaijaniText.convert("çörək"))
        assertEquals("شهر", AzerbaijaniText.convert("şəhər"))
        assertEquals("خوش", AzerbaijaniText.convert("xoş"))
        assertEquals("قاپی", AzerbaijaniText.convert("qapı"))
        assertEquals("گئجه", AzerbaijaniText.convert("gecə"))
        assertEquals("ژورنال", AzerbaijaniText.convert("jurnal"))
    }

    @Test fun vowelsInitialMedialFinal() {
        assertEquals("آنا", AzerbaijaniText.convert("ana"))
        assertEquals("ال", AzerbaijaniText.convert("əl"))
        assertEquals("ائو", AzerbaijaniText.convert("ev"))
        assertEquals("ایکی", AzerbaijaniText.convert("iki"))
        assertEquals("اون", AzerbaijaniText.convert("on"))
        assertEquals("اؤلکه", AzerbaijaniText.convert("ölkə"))
        assertEquals("اوشاق", AzerbaijaniText.convert("uşaq"))
        assertEquals("اورک", AzerbaijaniText.convert("ürək"))
        assertEquals("کیتاب", AzerbaijaniText.convert("kitab"))
        assertEquals("مکتب", AzerbaijaniText.convert("məktəb"))
        assertEquals("گؤزل‌دیر", AzerbaijaniText.convert("gözəldir"))
    }

    @Test fun numbersAndPunctuation() {
        assertEquals("بیر، ایکی، اوچ، دؤرد، بئش", AzerbaijaniText.convert("bir, iki, üç, dörd, beş"))
        assertEquals("آلتی، یئددی، سککیز، دوققوز، اون", AzerbaijaniText.convert("altı, yeddi, səkkiz, doqquz, on"))
        assertEquals("۱۲۳", AzerbaijaniText.convert("123"))
        assertEquals("۳٫۵", AzerbaijaniText.convert("3,5"))
        assertEquals("هاراداسان؟", AzerbaijaniText.convert("Haradasan?"))
    }

    @Test fun noLatinLeftInOrdinaryText() {
        val out = AzerbaijaniText.convert("Sabah bazara gedəcəyəm, dostumla görüşəcəyəm.")
        assertFalse(out, out.any { it in 'a'..'z' || it in 'A'..'Z' || it in "əğışçöü" })
    }

    @Test fun technicalTokensStayLatin() {
        assertEquals("TipVoice", AzerbaijaniText.convert("TipVoice"))
        assertEquals("Android", AzerbaijaniText.convert("Android"))
        assertTrue(AzerbaijaniText.convert("WiFi").contains("WiFi"))
    }

    @Test fun persianTextPassesThrough() {
        assertEquals("سلام، خوبی؟", AzerbaijaniText.convert("سلام، خوبی؟"))
    }

    @Test fun spokenPunctuation() {
        assertEquals("سلام.", AzerbaijaniText.convert("Salam nöqtə"))
        assertEquals("سلام، نئجه‌سن", AzerbaijaniText.convert("Salam vergül necəsən"))
    }

    @Test fun witnessedGreetingMishearingsRepaired() {
        // Armin's 0.1.15 device witness (mixed sentence, az winner).
        assertEquals(
            "نه وار، نه یوخ، نئجه‌سن، هار تا سانه‌ای نیستن",
            AzerbaijaniText.convert("ناوار نایخ نجاسا، هار تا سانه‌ای نیستن"),
        )
        assertEquals(
            "نه وار، نه یوخ، نئجه‌سن، هارداسان؟",
            AzerbaijaniText.convert("navar nayx nəcəsə, hardasan?"),
        )
        // نجسن only in greeting context, not as a random word.
        assertEquals(
            "نه وار، نه یوخ، نئجه‌سن؟",
            AzerbaijaniText.convert("ناوار نایخ، نجسن؟"),
        )
        assertEquals("نجسن", AzerbaijaniText.convert("نجسن"))
    }

    @Test fun greetingFixesNeverTouchPersianPath() {
        // Persian cleanup/normalisation must not apply Azerbaijani greeting fixes.
        val persian = "ناوار نایخ نجاسا"
        assertTrue(
            ir.tipstopnetwork.tipvoice.text.PersianTextNormalizer.normalize(persian, true)
                .contains("ناوار"),
        )
    }

    @Test fun stableLengthForLiveCard() {
        val raw = "Salam necəsən"
        val stable = AzerbaijaniText.convertedStableLength(raw, 5)
        assertEquals("سلام".length, stable)
        assertTrue(stable <= AzerbaijaniText.convert(raw).length)
    }
}

class DictationLanguageSwitchTest {

    private fun persian() = ServerProfile(
        id = DictationLanguageSwitch.PERSIAN_PROFILE_ID,
        name = "فارسی آفلاین",
        languages = listOf("fa"),
        enabled = true,
        engine = SpeechEngine.ON_DEVICE,
        packId = "en-fa",
    )

    @Test fun switchToAzerbaijaniCreatesDedicatedProfileAndDisablesPersian() {
        val result = DictationLanguageSwitch.switch(listOf(persian()), "az")
        assertEquals(DictationLanguageSwitch.AZERBAIJANI_PROFILE_ID, result.activeProfileId)
        val az = result.profiles.first { it.id == DictationLanguageSwitch.AZERBAIJANI_PROFILE_ID }
        assertEquals("tr-az", az.packId)
        assertEquals(listOf("az"), az.languages)
        assertTrue(az.enabled)
        assertFalse(result.profiles.first { it.id == DictationLanguageSwitch.PERSIAN_PROFILE_ID }.enabled)
        assertEquals("az", DictationLanguageSwitch.currentCode(result.profiles, result.activeProfileId))
    }

    @Test fun switchBackToPersianReusesProfiles() {
        val az = DictationLanguageSwitch.switch(listOf(persian()), "az")
        val fa = DictationLanguageSwitch.switch(az.profiles, "fa")
        assertEquals(2, fa.profiles.size)
        assertEquals(DictationLanguageSwitch.PERSIAN_PROFILE_ID, fa.activeProfileId)
        assertTrue(fa.profiles.first { it.id == DictationLanguageSwitch.PERSIAN_PROFILE_ID }.enabled)
        assertFalse(fa.profiles.first { it.id == DictationLanguageSwitch.AZERBAIJANI_PROFILE_ID }.enabled)
        assertEquals("fa", DictationLanguageSwitch.currentCode(fa.profiles, fa.activeProfileId))
    }

    @Test fun otherProfilesUntouched() {
        val custom = ServerProfile(name = "Mine", languages = listOf("en"), enabled = true)
        val result = DictationLanguageSwitch.switch(listOf(persian(), custom), "az")
        assertTrue(result.profiles.first { it.id == custom.id }.enabled)
    }
}
