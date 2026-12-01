package com.jini.meeting

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 화면 배치를 실제 Compose 트리로 확인합니다(에뮬레이터 없이 Robolectric).
 * 핵심은 세 가지: 왼쪽 원문·오른쪽 번역이 같은 줄에 놓이는지, 화자 라벨이 보이는지,
 * 아래쪽 번역 언어 버튼이 동작하는지.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "ko-rKR-w411dp-h891dp-xhdpi")
class MeetingLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    private val lines = listOf(
        TranscriptLine(
            id = 1,
            speaker = "A",
            original = "안녕하세요, 회의를 시작하겠습니다",
            sourceLang = "ko",
            translations = mapOf("ja" to "こんにちは、会議を始めます")
        ),
        TranscriptLine(
            id = 2,
            speaker = "B",
            original = "네, 잘 들립니다",
            sourceLang = "ko",
            translations = mapOf("ja" to "はい、よく聞こえます")
        )
    )

    @Test
    fun originalAndTranslationSitOnTheSameRow() {
        compose.setContent {
            JiniMeetingTheme {
                TranscriptPane(lines = lines, targetLang = "ja")
            }
        }

        val left = compose.onNodeWithText("안녕하세요, 회의를 시작하겠습니다")
            .fetchSemanticsNode().boundsInRoot
        val right = compose.onNodeWithText("こんにちは、会議を始めます")
            .fetchSemanticsNode().boundsInRoot

        // 오른쪽 번역은 왼쪽 원문보다 오른쪽에 있어야 합니다.
        assertTrue("번역이 원문보다 오른쪽에 있어야 합니다", right.left > left.left)
        // 같은 줄이므로 세로 위치가 같아야 합니다(폰트가 같아 한두 픽셀 차이만 허용).
        assertEquals(left.top, right.top, 2f)
    }

    @Test
    fun eachUtteranceShowsItsSpeakerLabel() {
        compose.setContent {
            JiniMeetingTheme {
                TranscriptPane(lines = lines, targetLang = "ja")
            }
        }
        compose.onNodeWithText("A").assertExists()
        compose.onNodeWithText("B").assertExists()
        compose.onAllNodesWithText("A").assertCountEquals(1)
    }

    @Test
    fun paneHeaderNamesBothSides() {
        compose.setContent {
            JiniMeetingTheme {
                TranscriptPane(lines = lines, targetLang = "en")
            }
        }
        compose.onNodeWithText("원문 · 화자").assertExists()
        compose.onNodeWithText("번역 · 영어").assertExists()
    }

    @Test
    fun emptyStateExplainsTheLayout() {
        compose.setContent {
            JiniMeetingTheme {
                TranscriptPane(lines = emptyList(), targetLang = "ko")
            }
        }
        compose.onNodeWithText("회의가 시작되면", substring = true).assertExists()
    }

    @Test
    fun bottomBarOffersFourLanguagesAndRecords() {
        var picked: String? = null
        var toggled = false
        compose.setContent {
            JiniMeetingTheme {
                MeetingBottomBar(
                    state = MeetingUiState(targetLang = "ko", status = "대기 중"),
                    onSelectTarget = { picked = it },
                    onToggleRecording = { toggled = true },
                    onCopy = {},
                    onSave = {},
                    onClear = {}
                )
            }
        }
        compose.onNodeWithText("한국어").assertExists()
        compose.onNodeWithText("일본어").assertExists()
        compose.onNodeWithText("영어").assertExists()
        compose.onNodeWithText("중국어").assertExists()

        compose.onNodeWithText("일본어").performClick()
        assertEquals("ja", picked)

        compose.onNodeWithContentDescription("소리 시작").performClick()
        assertTrue(toggled)
    }

    @Test
    fun runningStateShowsStopButton() {
        compose.setContent {
            JiniMeetingTheme {
                MeetingBottomBar(
                    state = MeetingUiState(targetLang = "ko", running = true, status = "듣는 중"),
                    onSelectTarget = {},
                    onToggleRecording = {},
                    onCopy = {},
                    onSave = {},
                    onClear = {}
                )
            }
        }
        compose.onNodeWithText("멈추기").assertExists()
        compose.onNodeWithText("듣는 중").assertExists()
    }

    @Test
    fun partialLineStaysInTheSameRowAsItsTranslation() {
        val partial = TranscriptLine(
            id = 3,
            speaker = "C",
            original = "그래서 다음 안건은",
            sourceLang = "ko",
            translations = emptyMap(),
            partial = true
        )
        compose.setContent {
            JiniMeetingTheme {
                TranscriptPane(lines = listOf(partial), targetLang = "en")
            }
        }
        compose.onNodeWithText("그래서 다음 안건은").assertExists()
        compose.onNodeWithText("듣는 중…").assertExists()
    }
}
