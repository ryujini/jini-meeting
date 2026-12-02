package com.jini.meeting

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 회의 기록 화면(목록·다시 듣기·재생 바)이 실제 Compose 트리로 제대로 그려지는지 확인합니다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ko-rKR-w411dp-h891dp-xhdpi")
class HistoryLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    private val startedAt = 1_764_640_800_000L // 2025-12-02 09:00 (KST 기준)

    private val summary = MeetingSummary(
        id = "20261202-083015",
        title = "회의 12월 2일 (수) 08:30",
        startedAt = startedAt,
        endedAt = startedAt + 754_000L,
        lineCount = 12,
        audioDurationMs = 754_000L,
        interrupted = false
    )

    private val record = MeetingRecord(
        id = summary.id,
        title = summary.title,
        startedAt = summary.startedAt,
        endedAt = summary.endedAt,
        audioDurationMs = summary.audioDurationMs,
        targetLang = "en",
        lines = listOf(
            TranscriptLine(
                id = 1,
                speaker = "A",
                original = "회의를 시작하겠습니다",
                sourceLang = "ko",
                translations = mapOf("en" to "Let's start the meeting")
            ),
            TranscriptLine(
                id = 2,
                speaker = "B",
                original = "네 잘 들립니다",
                sourceLang = "ko",
                translations = mapOf("en" to "Yes, I can hear you")
            )
        )
    )

    @Test
    fun emptyHistoryExplainsWhatWillBeSaved() {
        compose.setContent {
            JiniMeetingTheme {
                HistoryScreen(meetings = emptyList(), onBack = {}, onOpen = {})
            }
        }
        compose.onNodeWithText("아직 저장된 회의가 없습니다").assertExists()
        compose.onNodeWithText("자막과 녹음이 자동으로 저장되고", substring = true).assertExists()
    }

    @Test
    fun historyRowShowsDateLinesAndRecordingLength() {
        compose.setContent {
            JiniMeetingTheme {
                HistoryScreen(meetings = listOf(summary), onBack = {}, onOpen = {})
            }
        }
        compose.onNodeWithText("자막 12줄 · 녹음 12:34").assertExists()
        compose.onNodeWithText("다시 듣기").assertExists()
        compose.onNodeWithText("길이 12:34").assertExists()
    }

    @Test
    fun tappingHistoryRowOpensThatMeeting() {
        var opened: String? = null
        compose.setContent {
            JiniMeetingTheme {
                HistoryScreen(meetings = listOf(summary), onBack = {}, onOpen = { opened = it })
            }
        }
        compose.onNodeWithText("다시 듣기").performClick()
        assertTrue(opened == summary.id)
    }

    @Test
    fun interruptedMeetingIsMarked() {
        val interrupted = summary.copy(interrupted = true)
        compose.setContent {
            JiniMeetingTheme {
                HistoryScreen(meetings = listOf(interrupted), onBack = {}, onOpen = {})
            }
        }
        compose.onNodeWithText("중간에 끊김").assertExists()
    }

    @Test
    fun playbackBarShowsBothTimesAndPlayButton() {
        var toggled = false
        compose.setContent {
            JiniMeetingTheme {
                PlaybackBar(
                    playing = false,
                    positionMs = 0L,
                    totalMs = 754_000L,
                    enabled = true,
                    onToggle = { toggled = true },
                    onSeek = {}
                )
            }
        }
        compose.onNodeWithText("0:00").assertExists()
        compose.onNodeWithText("12:34").assertExists()
        compose.onNodeWithContentDescription("재생").assertIsEnabled().performClick()
        assertTrue(toggled)
    }

    @Test
    fun playingStateShowsPauseButton() {
        compose.setContent {
            JiniMeetingTheme {
                PlaybackBar(
                    playing = true,
                    positionMs = 60_000L,
                    totalMs = 754_000L,
                    enabled = true,
                    onToggle = {},
                    onSeek = {}
                )
            }
        }
        compose.onNodeWithContentDescription("일시정지").assertExists()
        compose.onNodeWithText("1:00").assertExists()
    }

    @Test
    fun detailShowsSavedTranscriptAndExportActions() {
        compose.setContent {
            JiniMeetingTheme {
                MeetingDetailScreen(
                    record = record,
                    audioFile = null,
                    loading = false,
                    onBack = {},
                    onDelete = {},
                    onExportAudio = {},
                    onExportText = {},
                    onShareAudio = {}
                )
            }
        }
        compose.onNodeWithText("회의를 시작하겠습니다").assertExists()
        // v1.0.3은 한국어 전용: 저장된 번역이 있어도 화면에는 원문만 보입니다.
        compose.onAllNodesWithText("Let's start the meeting").assertCountEquals(0)
        compose.onNodeWithText("회의 내용 · 화자").assertExists()
        compose.onNodeWithText("녹음 저장").assertExists()
        compose.onNodeWithText("자막 저장").assertExists()
        // 녹음 파일이 없으면 그 사실을 알려 줍니다.
        compose.onNodeWithText("녹음 파일이 남아 있지 않습니다", substring = true).assertExists()
    }
}
