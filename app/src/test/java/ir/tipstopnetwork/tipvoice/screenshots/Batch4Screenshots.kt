// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.screenshots

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.files.FileJob
import ir.tipstopnetwork.tipvoice.files.JobSegment
import ir.tipstopnetwork.tipvoice.files.JobStatus
import ir.tipstopnetwork.tipvoice.screenshots.ScreenshotSupport.shoot
import ir.tipstopnetwork.tipvoice.ui.FileJobScreen
import ir.tipstopnetwork.tipvoice.ui.FilesScreen
import ir.tipstopnetwork.tipvoice.ui.HomeTab
import ir.tipstopnetwork.tipvoice.ui.HomeTabsBar
import ir.tipstopnetwork.tipvoice.ui.NewJobDraft
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Files tab (0.6.0): job list, new-job dialog, progress and the transcript. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class Batch4Screenshots {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun check() = ScreenshotSupport.assumeEnabled()

    private val t0 = 1796463000000L
    private val phone = ServerProfile.onDevice("en-fa", listOf("en", "fa"), "English · Persian")
    private val server = ServerProfile(name = "Home server", baseUrl = "http://100.64.0.2:8000")
    private val sec = 16_000L

    private fun seg(startS: Long, endS: Long, text: String?) = JobSegment(startS * sec, endS * sec, text)

    private val meeting = FileJob(
        id = "a", title = "Weekly sync", sourceName = "Recording 12.m4a", sourceUri = "", createdAt = t0,
        profileId = phone.id, profileName = phone.name, onDevice = true, status = JobStatus.DONE, prepared = true,
        durationMs = 1_934_000,
        segments = listOf(
            seg(1, 27, "Good morning everyone. Let's start with the roadmap: the beta goes out on Friday, and we still need the release notes."),
            seg(27, 54, "Sara will take the onboarding screens, and I'll look at the crash reports from last week."),
            seg(54, 80, "سلام به همه. امروز درباره‌ی برنامه‌ی انتشار و گزارش‌های خطا صحبت می‌کنیم."),
            seg(80, 104, "Any questions before we move on to the budget?"),
        ),
    )
    private val lectureLines = listOf(
        "Today we pick up where we left off: the first law, and what it means for a closed system.",
        "Energy is conserved. The change in internal energy equals the heat added minus the work done by the system.",
        "Keep the sign convention in mind, because the textbook and the problem sets use different ones.",
    )
    private val lecture = FileJob(
        id = "b", title = "Lecture 7 – Thermodynamics", sourceName = "lecture-07.mp3", sourceUri = "", createdAt = t0 - 3_600_000,
        profileId = server.id, profileName = server.name, status = JobStatus.TRANSCRIBING, prepared = true, durationMs = 4_802_000,
        segments = (0 until 180).map { i -> seg(i * 26L, i * 26L + 26, if (i < 71) lectureLines[i % lectureLines.size] else null) },
    )
    private val voice = FileJob(
        id = "c", title = "یادداشت صوتی", sourceName = "voice-note.ogg", sourceUri = "", createdAt = t0 - 86_400_000,
        profileId = phone.id, status = JobStatus.FAILED, error = "Piece 3 of 9: Could not reach the server.", prepared = true, durationMs = 241_000,
        segments = (0 until 9).map { i -> seg(i * 26L, i * 26L + 26, if (i < 2) "x" else null) },
    )
    private val jobs = listOf(meeting, lecture, voice)

    @androidx.compose.runtime.Composable
    private fun Tabs(content: @androidx.compose.runtime.Composable () -> Unit) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) { content() }
            HomeTabsBar(HomeTab.FILES, {})
        }
    }

    private fun list(dark: Boolean) = rule.shoot("50-files-tab", dark) {
        Tabs { FilesScreen(jobs, listOf(phone, server), null, {}, {}, {}, {}, {}) }
    }
    @Test fun filesLight() = list(false)
    @Test fun filesDark() = list(true)

    private fun empty(dark: Boolean) = rule.shoot("51-files-empty", dark) {
        Tabs { FilesScreen(emptyList(), listOf(phone), null, {}, {}, {}, {}, {}) }
    }
    @Test fun emptyLight() = empty(false)
    @Test fun emptyDark() = empty(true)

    private fun dialog(dark: Boolean) = rule.shoot("52-files-new-job", dark) {
        Tabs {
            FilesScreen(jobs, listOf(phone, server), NewJobDraft(listOf("Recording 12.m4a"), phone.id, language = "fa"), {}, {}, {}, {}, {})
        }
    }
    @Test fun dialogLight() = dialog(false)
    @Test fun dialogDark() = dialog(true)

    private fun progress(dark: Boolean) = rule.shoot("53-files-progress", dark) {
        FileJobScreen(lecture, true, false, {}, {}, { _, _ -> }, {}, {}, { _, _ -> }, {}, {}, {}, {}, {})
    }
    @Test fun progressLight() = progress(false)
    @Test fun progressDark() = progress(true)

    private fun result(dark: Boolean) = rule.shoot("54-files-result", dark) {
        FileJobScreen(meeting, true, false, {}, {}, { _, _ -> }, {}, {}, { _, _ -> }, {}, {}, {}, {}, {})
    }
    @Test fun resultLight() = result(false)
    @Test fun resultDark() = result(true)

    private fun editing(dark: Boolean) = rule.shoot("55-files-editing", dark) {
        FileJobScreen(meeting, false, true, {}, {}, { _, _ -> }, {}, {}, { _, _ -> }, {}, {}, {}, {}, {})
    }
    @Test fun editingLight() = editing(false)
    @Test fun editingDark() = editing(true)
}
