// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.text

/**
 * Azerbaijani (Latin script, as the tinyasr tr-az pack emits it) -> the Perso-Arabic
 * script Azerbaijani Turks in Iran actually write with.
 *
 * Armin's rule (2026-12-18): «با فارسی، چون ما لاتین نمی‌نویسیم» — Azerbaijani
 * dictation must never reach the user in Latin letters. This is the single step
 * every Azerbaijani transcript passes through: live preview, final insertion and
 * file transcription. Persian dictation never comes here, and Persian cleanup
 * rules (می‌/نمی‌, ها/های, spoken Persian punctuation) never run on this text.
 *
 * Orthography follows the regional Azerbaijani of Tabriz, Urmia and the
 * Turkic towns around Urmia (Armin, 0.1.21) — not Istanbul Turkish and not
 * Baku standard alone: نئجه‌سن، حالین، هارداسان، ایشلییر، قشنگ، تزه.
 * Varlıq-style, as
 * typed on a Persian keyboard): a=ا/آ, ə=ا/ه (short medial ə unwritten, as in
 * من، گل، شهر), e=ائ/ئ, i/ı=ای/ی, o/u/ü=او/و, ö=اؤ/ؤ, ğ=غ, x=خ, q=ق, ç=چ, ş=ش,
 * c=ج, j=ژ. A lexicon pins frequent words and Persian loanwords to their usual
 * spelling (سلام، تشکر، مکتب، اورمیه). Genuinely technical Latin tokens (URLs,
 * e-mail, acronyms, product names) are kept as-is.
 */
object AzerbaijaniText {

    private const val ZWNJ = '‌'

    /** True when [text] carries Azerbaijani Latin letters (ə, ğ, ı, ö, ü, ç, ş). */
    fun looksAzerbaijaniLatin(text: String): Boolean =
        text.any { it in "əƏğĞıİöÖüÜçÇşŞ" }

    /**
     * [keepTechnical] false (automatic fa/az winner, 0.1.18): even technical
     * Latin tokens are transliterated, so the inserted text carries no Latin
     * letters at all — Armin reported Persian/Turkish letters constantly
     * mixed. [greetingFixes] false when this is only a script-purity pass over
     * a Persian winner: Azerbaijani lexicon fixes must not touch Persian text.
     */
    fun convert(
        text: String,
        keepTechnical: Boolean = true,
        greetingFixes: Boolean = true,
    ): String {
        if (text.isEmpty()) return text
        val spoken = applySpokenPunctuation(text)
        val out = StringBuilder(spoken.length)
        var i = 0
        while (i < spoken.length) {
            val ch = spoken[i]
            when {
                ch.isLetter() || ch.isDigit() -> {
                    var j = i
                    while (j < spoken.length && (spoken[j].isLetter() || spoken[j].isDigit() ||
                            ((spoken[j] == '-' || spoken[j] == '\'') && j + 1 < spoken.length && spoken[j + 1].isLetter()))
                    ) j++
                    out.append(convertToken(spoken.substring(i, j), keepTechnical))
                    i = j
                }
                ch == ',' -> {
                    val prevDigit = out.lastOrNull()?.isDigit() == true ||
                        (out.lastOrNull() in '۰'..'۹')
                    val nextDigit = spoken.getOrNull(i + 1)?.isDigit() == true
                    out.append(if (prevDigit && nextDigit) '٫' else '،')
                    i++
                }
                ch == '?' -> { out.append('؟'); i++ }
                ch == ';' -> { out.append('؛'); i++ }
                else -> { out.append(ch); i++ }
            }
        }
        return if (greetingFixes) applyGreetingFixes(out.toString()) else out.toString()
    }

    /**
     * Conservative greeting fixes (0.1.16, Armin's device witness): in the mixed
     * sentence «نه وار، نه یوخ، نئجه‌سن، هارداسان؟» the az decode came out as
     * «ناوار نایخ نجاسا، هار تا سانه‌ای نیستن». Only the witnessed, unambiguous
     * greeting forms are repaired, and only in greeting context; the garbled
     * «هار تا سانه‌ای نیستن» tail is deliberately NOT guessed at. This runs only
     * on Azerbaijani output — Persian dictation never passes through here.
     */
    private fun applyGreetingFixes(text: String): String {
        var t = text
        t = Regex("""ناوار\s*[،,]?\s*نایخ""").replace(t, "نه وار، نه یوخ")
        t = Regex("""ناوار\s*[،,]?\s*نایوخ""").replace(t, "نه وار، نه یوخ")
        // نجاسا/نجسن -> نئجه‌سن only right after the greeting or before هارداسان/؟.
        t = Regex("""نه یوخ\s*[،,]?\s+(?:نجاسا|نجسن)(?=\s*[،,؟?]|$)""")
            .replace(t, "نه یوخ، نئجه‌سن")
        t = Regex("""(?:نجاسا|نجسن)(?=\s*[،,]\s*هارداسان)""").replace(t, "نئجه‌سن")
        // Latin mishearings convert word by word; restore the greeting commas.
        t = Regex("""نه وار\s+نه یوخ\s+نئجه‌سن""").replace(t, "نه وار، نه یوخ، نئجه‌سن")
        t = Regex("""نه وار\s+نه یوخ(?=\s*[،,؟?]|$)""").replace(t, "نه وار، نه یوخ")
        // 0.1.20 witness: «کیبوردنان» (from the keyboard) split into
        // «کی، بوردان» by the az pack. Only this exact split is rejoined,
        // only on Azerbaijani output.
        t = Regex("""کی\s*[،,]\s*بوردان""").replace(t, "کیبوردنان")
        t = Regex("""کی\s+بوردان(?=\s|$)""").replace(t, "کیبوردنان")
        // Exact witnessed greeting garbles (0.1.19/20) -> Tabrizi Azerbaijani.
        t = Regex("""هالته\s+تؤرجه\s+خبر""").replace(t, "حالین نئجه‌دی، نه خبر")
        t = Regex("""آناهالین\s+ایجادینا\s+خبر""").replace(t, "آنا حالین نئجه‌دی، نه خبر")
        // «آناهالین» joined greeting (0.1.20 witness) -> «آنا حالین».
        t = Regex("""آناهالین(?=\s|$)""").replace(t, "آنا حالین")
        // 0.1.20 witness 23:39: «آنا نئجه‌سن؟ نظرین کیبورد قشنگ ایشلییر»
        // came out «نزریین کیبور قشه ایشلییر». Only these witnessed
        // Azerbaijani-context spellings are repaired; Persian text never
        // passes through here (greetingFixes=false on the Persian pass).
        t = Regex("""نزریین(?=\s|$|[،؟?.])""").replace(t, "نظرین")
        t = Regex("""کیبور(?=\s|$|[،؟?.])""").replace(t, "کیبورد")
        t = Regex("""قشه(?=\s|$|[،؟?.])""").replace(t, "قشنگ")
        // 0.1.21 witness 2026-12-20 01:01: «یاخچی، کیبوردون تازه
        // نسخه‌سیندن تست ائلییرم» came out «یاغچی، کیبوردون تزه.
        // نوسخسیندن تئز‌تئز ائلییرم». Only these witnessed Azerbaijani
        // spellings, only in their witnessed context: یاغچی is not a word,
        // تزه alone stays (it is the Azerbaijani word for fresh) and is
        // repaired only before نسخه‌سیندن, تئز‌تئز only before ائلییرم.
        t = Regex("""یاغچی(?=\s|$|[،؟?.])""").replace(t, "یاخچی")
        t = Regex("""تزه\s*[.؟?]?\s*نوسخسیندن(?=\s|$|[،؟?.])""")
            .replace(t, "تازه نسخه‌سیندن")
        t = Regex("""نوسخسیندن(?=\s|$|[،؟?.])""").replace(t, "نسخه‌سیندن")
        t = Regex("""تئز[‌\s]?تئز(?=\s+ائلییرم)""").replace(t, "تست")
        return t
    }

    /** Length of the converted stable head, for the live-preview card's two-tone text. */
    fun convertedStableLength(text: String, stableChars: Int): Int {
        val stable = stableChars.coerceIn(0, text.length)
        return convert(text.substring(0, stable)).length.coerceAtMost(convert(text).length)
    }

    /** Spoken Azerbaijani punctuation, only in the clear command position. */
    private fun applySpokenPunctuation(text: String): String {
        var t = text
        t = Regex("""(?i)\s+sual\s+işarəsi\s*([.؟?])?\s*$""").replace(t, "؟")
        t = Regex("""(?i)\s+nöqtə\s*([.])?\s*$""").replace(t, ".")
        t = Regex("""(?i)\s+vergül\s*(,)?(?=\s|$)""").replace(t, "،")
        return t
    }

    private fun convertToken(token: String, keepTechnical: Boolean = true): String {
        if (token.none { it.isLetter() }) return persianDigits(token)
        if (keepTechnical && isTechnical(token)) return token
        // Hyphenated compounds: convert each side, join with ZWNJ.
        if ('-' in token) return token.split('-')
            .joinToString(ZWNJ.toString()) { convertToken(it, keepTechnical) }
        val word = lowerAz(token.replace("'", ""))
        LEXICON[word]?.let { return it }
        // Future -əcəyəm/-acəyəm: gedəcəyəm -> گئده‌جیم, gələcəyəm -> گله‌جیم.
        for (suffix in listOf("əcəyəm", "acəyəm")) {
            if (word.endsWith(suffix) && word.length > suffix.length + 1) {
                val stem = word.dropLast(suffix.length)
                val joiner = if (suffix.startsWith("ə")) "ه" else "ا"
                return convertWord(stem) + joiner + ZWNJ + "جیم"
            }
        }
        // Copula suffix -dır/-dir/-dur/-dür joins with ZWNJ: gözəldir -> گؤزل‌دیر.
        for (suffix in listOf("dır", "dir", "dur", "dür")) {
            if (word.endsWith(suffix) && word.length > suffix.length + 2) {
                val stem = word.dropLast(suffix.length)
                if (stem !in COPULA_EXCEPTIONS) {
                    val tail = if (suffix == "dur" || suffix == "dür") "دور" else "دیر"
                    return convertWord(stem) + ZWNJ + tail
                }
            }
        }
        return convertWord(word)
    }

    private fun convertWord(word: String): String {
        LEXICON[word]?.let { return it }
        val out = StringBuilder(word.length + 2)
        for ((index, ch) in word.withIndex()) {
            val first = index == 0
            val last = index == word.lastIndex
            when (ch) {
                'a' -> out.append(if (first) "آ" else "ا")
                'ə' -> out.append(when { first -> "ا"; last -> "ه"; else -> "" })
                'e' -> out.append(when { first -> "ائ"; last -> "ئه"; else -> "ئ" })
                'i', 'ı' -> out.append(if (first) "ای" else "ی")
                'o', 'u', 'ü' -> out.append(if (first) "او" else "و")
                'ö' -> out.append(if (first) "اؤ" else "ؤ")
                'b' -> out.append('ب')
                'p' -> out.append('پ')
                't' -> out.append('ت')
                'd' -> out.append('د')
                'k' -> out.append('ک')
                'g' -> out.append('گ')
                'q' -> out.append('ق')
                'x' -> out.append('خ')
                'ğ' -> out.append('غ')
                'f' -> out.append('ف')
                'v' -> out.append('و')
                's' -> out.append('س')
                'z' -> out.append('ز')
                'ş' -> out.append('ش')
                'j' -> out.append('ژ')
                'ç' -> out.append('چ')
                'c' -> out.append('ج')
                'h' -> out.append('ه')
                'm' -> out.append('م')
                'n' -> out.append('ن')
                'l' -> out.append('ل')
                'r' -> out.append('ر')
                'y' -> out.append('ی')
                in '0'..'9' -> out.append('۰' + (ch - '0'))
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    private fun lowerAz(s: String): String = buildString(s.length) {
        for (ch in s) append(
            when (ch) {
                'İ' -> 'i'
                'I' -> 'ı'
                'Ə' -> 'ə'; 'Ğ' -> 'ğ'; 'Ö' -> 'ö'; 'Ü' -> 'ü'; 'Ç' -> 'ç'; 'Ş' -> 'ş'
                else -> ch.lowercaseChar()
            }
        )
    }

    private fun persianDigits(s: String): String = buildString(s.length) {
        for (ch in s) append(if (ch in '0'..'9') '۰' + (ch - '0') else ch)
    }

    /** Tokens that genuinely stay Latin: acronyms, product names, letter+digit mixes. */
    private fun isTechnical(token: String): Boolean {
        if (token.any { it.isDigit() } && token.any { it.isLetter() }) return true
        val letters = token.filter { it.isLetter() }
        if (letters.length >= 2 && letters.all { it.isUpperCase() }) return true
        // CamelCase product names (TipVoice, iPhone) keep their spelling.
        if (token.drop(1).any { it.isUpperCase() }) return true
        return lowerAz(token) in TECHNICAL
    }

    private val TECHNICAL = setOf(
        "tipvoice", "tipstopnetwork", "android", "iphone", "ios", "windows", "wifi", "wi-fi",
        "bluetooth", "telegram", "whatsapp", "instagram", "google", "youtube", "github",
        "vpn", "usb", "sim", "sms", "gps", "url", "http", "https", "www", "com", "ir", "org", "net"
    )

    private val COPULA_EXCEPTIONS = setOf("qadır", "sədir", "xədir")

    /** Frequent words, Urmia usage and Persian loanwords in their usual spelling. */
    private val LEXICON: Map<String, String> = mapOf(
        // greetings & everyday
        "salam" to "سلام", "sağ" to "ساغ", "ol" to "اول", "olun" to "اولون",
        "xoş" to "خوش", "gəldin" to "گلدین", "gəldiniz" to "گلدینیز",
        "necəsən" to "نئجه‌سن", "necəsiniz" to "نئجه‌سینیز", "necə" to "نئجه",
        // 0.1.20 short-greeting witness: حال is the Arabic loanword spelling
        // (not هال), and necədir is written نئجه‌دی in Iranian Azerbaijani.
        "halın" to "حالین", "halin" to "حالین", "halım" to "حالیم",
        "necədir" to "نئجه‌دی", "xəbər" to "خبر",
        // Witnessed mishearings of the greeting (0.1.16 device log).
        "navar" to "نه وار", "nayox" to "نه یوخ", "nayx" to "نه یوخ",
        "nəcəsə" to "نئجه‌سن", "hardasan" to "هارداسان", "hardasınız" to "هارداسینیز",
        "yaxşıyam" to "یاخشی‌یام", "yaxşısan" to "یاخشی‌سان", "yaxşı" to "یاخشی",
        "təşəkkür" to "تشکر", "edirəm" to "ائدیرم", "çox" to "چوخ",
        "bəli" to "بلی", "yox" to "یوخ", "hə" to "هه", "xeyr" to "خیر",
        "zəhmət" to "زحمت", "olmasa" to "اولماسا", "buyur" to "بویور", "buyurun" to "بویورون",
        // pronouns & question words
        "mən" to "من", "sən" to "سن", "o" to "او", "biz" to "بیز", "siz" to "سیز",
        "onlar" to "اونلار", "bu" to "بو", "bunlar" to "بونلار", "nə" to "نه",
        "kim" to "کیم", "hara" to "هارا", "harada" to "هارادا", "haradan" to "هارادان",
        "niyə" to "نییه", "nəvaxt" to "نه واخت", "vaxt" to "واخت",
        "mənim" to "منیم", "sənin" to "سنین", "onun" to "اونون", "bizim" to "بیزیم", "sizin" to "سیزین",
        "mənə" to "منه", "sənə" to "سنه", "ona" to "اونا", "bizə" to "بیزه", "sizə" to "سیزه",
        "məni" to "منی", "səni" to "سنی", "onu" to "اونو",
        // places & identity
        "azərbaycan" to "آذربایجان", "azərbaycanlı" to "آذربایجانلی", "azərbaycanlıyam" to "آذربایجانلی‌یام",
        "urmiyadanam" to "اورمیه‌دنم", "urmiyada" to "اورمیه‌ده", "urmiyaya" to "اورمیه‌یه", "urmiyalıyam" to "اورمیه‌لی‌یام",
        "azərbaycanca" to "آذربایجانجا", "türk" to "تورک", "türkcə" to "تورکجه",
        "urmiya" to "اورمیه", "urmiyə" to "اورمیه", "urmu" to "اورمو",
        "təbriz" to "تبریز", "iran" to "ایران", "tehran" to "تهران",
        "şəhər" to "شهر", "kənd" to "کند", "ölkə" to "اؤلکه", "dil" to "دیل",
        "armin" to "آرمین",
        // family & people
        "ana" to "آنا", "ata" to "آتا", "qardaş" to "قارداش", "bacı" to "باجی",
        "uşaq" to "اوشاق", "adam" to "آدام", "dost" to "دوست", "ailə" to "عایله",
        "kişi" to "کیشی", "qadın" to "قادین", "qız" to "قیز", "oğlan" to "اوغلان",
        // common verbs (Urmia everyday forms)
        "gəl" to "گل", "gəlin" to "گلین", "get" to "گئت", "gedin" to "گئدین",
        "gəlirəm" to "گلیرم", "gəlirsən" to "گلیرسن", "gəlir" to "گلیر",
        "gedirəm" to "گئدیرم", "gedirsən" to "گئدیرسن", "gedir" to "گئدیر",
        "istəyirəm" to "ایسته‌ییرم", "istəyirsən" to "ایسته‌ییرسن", "istəyir" to "ایسته‌ییر",
        "danışıram" to "دانیشیرام", "danışırsan" to "دانیشیرسان", "danışır" to "دانیشیر",
        "başa" to "باشا", "düşürəm" to "دوشورم", "düşmürəm" to "دوشمورم",
        "bilirəm" to "بیلیرم", "bilmirəm" to "بیلمیرم", "deyirəm" to "دئییرم",
        "görürəm" to "گؤرورم", "eşidirəm" to "ائشیدیرم", "yazıram" to "یازیرام",
        "oxuyuram" to "اوخویورام", "işləyirəm" to "ایشله‌ییرم", "yaşayıram" to "یاشاییرام",
        "var" to "وار", "yoxdur" to "یوخدور", "vardır" to "واردیر",
        // time
        "gün" to "گون", "gecə" to "گئجه", "səhər" to "سحر", "axşam" to "آخشام",
        "indi" to "ایندی", "sabah" to "صاباح", "dünən" to "دونن", "bu" to "بو",
        "həmişə" to "همیشه", "heç" to "هئچ", "hər" to "هر",
        // numbers
        "bir" to "بیر", "iki" to "ایکی", "üç" to "اوچ", "dörd" to "دؤرد",
        "beş" to "بئش", "altı" to "آلتی", "yeddi" to "یئددی", "səkkiz" to "سککیز",
        "doqquz" to "دوققوز", "on" to "اون", "iyirmi" to "اییرمی", "otuz" to "اوتوز",
        "qırx" to "قیرخ", "əlli" to "اللی", "altmış" to "آلتمیش", "yetmiş" to "یئتمیش",
        "səksən" to "سکسان", "doxsan" to "دوخسان", "yüz" to "یوز", "min" to "مین",
        // everyday nouns & Persian loanwords
        "ev" to "ائو", "evə" to "ائوه", "kitab" to "کیتاب", "məktəb" to "مکتب",
        "telefon" to "تلفن", "maşın" to "ماشین", "bazar" to "بازار", "pul" to "پول",
        "iş" to "ایش", "çörək" to "چؤرک", "su" to "سو", "çay" to "چای",
        "yemək" to "یئمک", "qapı" to "قاپی", "yol" to "یول", "dağ" to "داغ",
        "ağac" to "آغاج", "gözəl" to "گؤزل", "ürək" to "اورک", "göz" to "گؤز",
        "söz" to "سؤز", "öz" to "اؤز", "qış" to "قیش", "yay" to "یای",
        "əl" to "ال", "baş" to "باش", "üz" to "اوز", "ağız" to "آغیز",
        "internet" to "اینترنت", "kompüter" to "کامپیوتر", "proqram" to "برنامه",
        "xəstə" to "خسته", "həkim" to "حکیم", "dərman" to "درمان",
        "bura" to "بورا", "ora" to "اورا", "burada" to "بورادا", "orada" to "اورادا",
        "belə" to "بئله", "elə" to "ائله", "həm" to "هم", "və" to "و", "ya" to "یا",
        "amma" to "اما", "çünki" to "چونکی", "əgər" to "اگر", "bəlkə" to "بلکه",
        "bir az" to "بیر آز", "az" to "آز", "böyük" to "بؤیوک", "kiçik" to "کیچیک",
        "yeni" to "یئنی", "köhnə" to "کؤهنه", "isti" to "ایستی", "soyuq" to "سویوق",
        // Tabrizi Azerbaijani everyday/family vocabulary (0.1.21, for Armin's
        // mother). Azerbaijani/Tabrizi forms only — no Istanbul Turkish
        // (nasıl/nerede/geliyorum/istiyorum/anne/kardeş/abla/evet/hayır/
        // lütfen/günaydın are deliberately absent and never produced).
        "nəzər" to "نظر", "nəzərin" to "نظرین", "nəzərində" to "نظرینده",
        "nəzərimdə" to "نظریمده", "qəşəng" to "قشنگ",
        "klaviatura" to "کیبورد", "kibord" to "کیبورد", "kibordnan" to "کیبوردنان",
        "işləyir" to "ایشلییر", "işləyirsən" to "ایشلییرسن", "işləyirəm" to "ایشلییرم",
        "işləmir" to "ایشله‌میر", "təzə" to "تزه",
        "nənə" to "ننه", "baba" to "بابا", "mama" to "ماما",
        "sabahın" to "صاباحین", "xeyir" to "خئیر", "gecən" to "گئجه‌ن",
        "xoş" to "خوش", "gəldiniz" to "گلدینیز", "sağ" to "ساغ", "olun" to "اولون",
        "acmısan" to "آجمیسان", "susamısan" to "سوسامی‌سان", "yorulmusan" to "یورولموسان",
        "ağrıyır" to "آغریییر", "başım" to "باشیم", "başın" to "باشین",
        "xəstəxana" to "خسته‌خانا", "həkimə" to "حکیمه", "dərmanı" to "درمانی",
        "otur" to "اوتور", "dur" to "دور", "yat" to "یات", "ye" to "یئ",
        "iç" to "ایچ", "bax" to "باخ", "dinlə" to "دینله", "danış" to "دانیش",
        "gör" to "گؤر", "eşit" to "ائشیت", "de" to "دئ", "demə" to "دئمه",
        "istəyirsən" to "ایسته‌ییرسن", "istəmirəm" to "ایسته‌میرم",
        "nə" to "نه", "istəyir" to "ایسته‌ییر", "hansı" to "هانسی",
        "neçə" to "نئچه", "qədər" to "قدر", "üçün" to "اوچون",
        "əvvəl" to "اول", "sonra" to "سونرا", "həmişə" to "همیشه",
        "heç" to "هئچ", "vaxt" to "واخت", "bəlkə" to "بلکه",
        "ona" to "اونا", "görə" to "گؤره", "evdə" to "ائوده", "evdən" to "ائودن", "evdədir" to "ائوده‌دی",
        "bazara" to "بازارا", "bazardan" to "بازاردان", "çörəyi" to "چؤره‌یی",
        "çayı" to "چایی", "suyu" to "سویو", "yeməyi" to "یئمه‌یی",
        "gündüz" to "گوندوز", "gecə" to "گئجه", "səhər" to "سحر",
        "uşaqlar" to "اوشاقلار", "qardaşım" to "قارداشیم", "bacım" to "باجیم",
        "anam" to "آنام", "atam" to "آتام", "nənəm" to "ننه‌م",
        "zəhmət" to "زحمت", "olmasa" to "اولماسا", "buyurun" to "بویورون"
    )
}
