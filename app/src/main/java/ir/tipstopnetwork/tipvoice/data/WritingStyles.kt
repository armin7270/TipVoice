package ir.tipstopnetwork.tipvoice.data

import kotlinx.serialization.Serializable

/** Where a dictation lands, grouped so one style can apply to many apps. */
enum class AppCategory(val label: String, val mechanic: String) {
    PERSONAL("Personal", "Chats and social apps"),
    WORK("Work", "Team chat and workplace apps"),
    EMAIL("Email", "Mail apps"),
    OTHER("Other", "Everything else"),
}

/** Presets for how dictated text is shaped. [AS_SPOKEN] leaves the text exactly as transcribed. */
enum class WritingStyle(val label: String, val mechanic: String) {
    AS_SPOKEN("As spoken", "No changes"),
    FORMAL("Formal", "Capitals and full punctuation"),
    CASUAL("Casual", "Capitals, no final period"),
    VERY_CASUAL("Very casual", "Lowercase, less punctuation"),
    EXCITED("Excited", "Capitals and an exclamation mark"),
}

/** Illustrative before/after sentences shown in the picker. Real LLM output varies by model. */
object StyleExamples {
    const val RAW_EN = "hey are we still on for lunch tomorrow i can do noon"
    const val RAW_FA = "سلام فردا ناهار با هم میریم ظهر برای من خوبه"

    fun english(style: WritingStyle): String = when (style) {
        WritingStyle.AS_SPOKEN -> RAW_EN
        WritingStyle.FORMAL -> "Hello, are we still on for lunch tomorrow? I can do noon."
        WritingStyle.CASUAL -> "Hey, are we still on for lunch tomorrow? I can do noon"
        WritingStyle.VERY_CASUAL -> "hey are we still on for lunch tomorrow? i can do noon"
        WritingStyle.EXCITED -> "Hey, are we still on for lunch tomorrow? I can do noon!"
    }

    fun persian(style: WritingStyle): String = when (style) {
        WritingStyle.AS_SPOKEN -> RAW_FA
        WritingStyle.FORMAL -> "سلام، آیا فردا برای ناهار قرار داریم؟ ظهر برای من مناسب است."
        WritingStyle.CASUAL -> "سلام، فردا ناهار با هم می‌ریم؟ ظهر برای من خوبه"
        WritingStyle.VERY_CASUAL -> "سلام فردا ناهار با هم می‌ریم؟ ظهر خوبه"
        WritingStyle.EXCITED -> "سلام! فردا ناهار با هم می‌ریم؟ ظهر برای من عالیه!"
    }
}

/** Per-category style choices and the user's own app-to-category mappings. */
@Serializable
data class StyleSettings(
    val styles: Map<String, String> = emptyMap(),
    val customApps: Map<String, String> = emptyMap(),
) {
    fun styleFor(category: AppCategory): WritingStyle =
        WritingStyle.entries.firstOrNull { it.name == styles[category.name] } ?: WritingStyle.AS_SPOKEN

    fun withStyle(category: AppCategory, style: WritingStyle) =
        copy(styles = styles + (category.name to style.name))

    fun categoryFor(packageName: String?): AppCategory {
        if (packageName.isNullOrBlank()) return AppCategory.OTHER
        customApps[packageName]?.let { n -> AppCategory.entries.firstOrNull { it.name == n }?.let { return it } }
        return KnownApps.categoryOf(packageName)
    }

    /** Package names the user mapped to [category]. */
    fun customAppsIn(category: AppCategory): List<String> =
        customApps.filterValues { it == category.name }.keys.sorted()

    fun withApp(packageName: String, category: AppCategory): StyleSettings {
        val pkg = packageName.trim()
        if (!KnownApps.isValidPackage(pkg)) return this
        return copy(customApps = customApps + (pkg to category.name))
    }

    fun withoutApp(packageName: String) = copy(customApps = customApps - packageName)
}

/** Built-in app hints. Only well-known package names, so no permission to list installed apps is needed. */
object KnownApps {
    private val labels: Map<String, Pair<String, AppCategory>> = mapOf(
        "com.whatsapp" to ("WhatsApp" to AppCategory.PERSONAL),
        "org.telegram.messenger" to ("Telegram" to AppCategory.PERSONAL),
        "org.thoughtcrime.securesms" to ("Signal" to AppCategory.PERSONAL),
        "com.google.android.apps.messaging" to ("Messages" to AppCategory.PERSONAL),
        "com.samsung.android.messaging" to ("Samsung Messages" to AppCategory.PERSONAL),
        "com.instagram.android" to ("Instagram" to AppCategory.PERSONAL),
        "com.discord" to ("Discord" to AppCategory.PERSONAL),
        "com.slack" to ("Slack" to AppCategory.WORK),
        "com.Slack" to ("Slack" to AppCategory.WORK),
        "com.microsoft.teams" to ("Teams" to AppCategory.WORK),
        "com.google.android.apps.dynamite" to ("Google Chat" to AppCategory.WORK),
        "us.zoom.videomeetings" to ("Zoom" to AppCategory.WORK),
        "com.linkedin.android" to ("LinkedIn" to AppCategory.WORK),
        "com.google.android.gm" to ("Gmail" to AppCategory.EMAIL),
        "com.microsoft.office.outlook" to ("Outlook" to AppCategory.EMAIL),
        "net.thunderbird.android" to ("Thunderbird" to AppCategory.EMAIL),
        "com.fsck.k9" to ("K-9 Mail" to AppCategory.EMAIL),
        "ch.protonmail.android" to ("Proton Mail" to AppCategory.EMAIL),
    )

    fun categoryOf(packageName: String): AppCategory = labels[packageName]?.second ?: AppCategory.OTHER

    fun labelOf(packageName: String): String = labels[packageName]?.first ?: packageName

    fun builtInIn(category: AppCategory): List<String> =
        labels.filterValues { it.second == category }.keys.filter { it != "com.Slack" }.sorted()

    private val packagePattern = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
    fun isValidPackage(value: String) = packagePattern.matches(value)
}
