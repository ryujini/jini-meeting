package com.jini.meeting

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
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
 *
 * v1.0.3에서 바뀐 점을 중심으로 봅니다.
 * - 번역 칸·언어 버튼이 사라지고 **한국어 전용 한 칸**으로 원문이 화면 너비를 다 쓰는지
 * - 회의를 마친 뒤 **메인 화면에서 바로 녹음을 들을 수 있는 카드**가 뜨는지
 * - 설정의 **'외부 인터넷 연결 허용' 스위치**가 상태를 그대로 보여 주고 콜백을 부르는지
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
    fun transcriptIsOneWideKoreanColumnWithoutTranslation() {
        compose.setContent {
            JiniMeetingTheme {
                TranscriptPane(lines = lines)
            }
        }

        compose.onNodeWithText("안녕하세요, 회의를 시작하겠습니다").assertExists()
        compose.onNodeWithText("네, 잘 들립니다").assertExists()
        // 한국어 전용: 저장된 번역이 있어도 화면에는 나오지 않습니다.
        compose.onAllNodesWithText("こんにちは、会議を始めます").assertCountEquals(0)
        compose.onAllNodesWithText("はい、よく聞こえます").assertCountEquals(0)

        // 원문 한 줄이 화면 절반보다 넓게(전체 너비 한 칸) 놓입니다.
        val pane = compose.onNodeWithText("안녕하세요, 회의를 시작하겠습니다")
            .fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "원문이 화면 너비의 절반보다 넓게 놓여야 합니다 (${pane.width} / ${root.width})",
            pane.width > root.width / 2f
        )
    }

    @Test
    fun eachUtteranceShowsItsSpeakerLabel() {
        compose.setContent {
            JiniMeetingTheme {
                TranscriptPane(lines = lines)
            }
        }
        compose.onNodeWithText("A").assertExists()
        compose.onNodeWithText("B").assertExists()
        compose.onAllNodesWithText("A").assertCountEquals(1)
    }

    @Test
    fun paneHeaderNamesKoreanOnly() {
        compose.setContent {
            JiniMeetingTheme {
                TranscriptPane(lines = lines)
            }
        }
        compose.onNodeWithText("회의 내용 · 화자").assertExists()
        compose.onNodeWithText("한국어").assertExists()
        compose.onAllNodesWithText("번역 · 영어").assertCountEquals(0)
    }

    @Test
    fun emptyStateExplainsTheLayout() {
        compose.setContent {
            JiniMeetingTheme {
                TranscriptPane(lines = emptyList())
            }
        }
        compose.onNodeWithText("회의가 시작되면", substring = true).assertExists()
        compose.onNodeWithText("화자와 함께", substring = true).assertExists()
    }

    @Test
    fun bottomBarHasNoLanguageButtonsAndRecords() {
        var toggled = false
        compose.setContent {
            JiniMeetingTheme {
                MeetingBottomBar(
                    state = MeetingUiState(targetLang = "ko", status = "대기 중"),
                    onToggleRecording = { toggled = true },
                    onCopy = {},
                    onSave = {},
                    onClear = {}
                )
            }
        }
        // 번역 언어 버튼(일본어·영어·중국어)은 화면에서 빠졌습니다.
        compose.onAllNodesWithText("일본어").assertCountEquals(0)
        compose.onAllNodesWithText("영어").assertCountEquals(0)
        compose.onAllNodesWithText("중국어").assertCountEquals(0)

        compose.onNodeWithContentDescription("소리 시작").performClick()
        assertTrue(toggled)
    }

    @Test
    fun runningStateShowsStopButton() {
        compose.setContent {
            JiniMeetingTheme {
                MeetingBottomBar(
                    state = MeetingUiState(targetLang = "ko", running = true, status = "듣는 중"),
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
    fun partialLineShowsListeningHint() {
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
                TranscriptPane(lines = listOf(partial))
            }
        }
        compose.onNodeWithText("그래서 다음 안건은").assertExists()
        compose.onNodeWithText("듣는 중").assertExists()
    }

    @Test
    fun lastMeetingCardAppearsRightAfterTheMeetingEnds() {
        val finished = FinishedMeeting(
            id = "20261203-065000",
            title = "회의 12월 3일 (목) 06:50",
            audio = null,
            durationMs = 754_000L,
            lineCount = 3
        )
        compose.setContent {
            JiniMeetingTheme {
                LastMeetingCard(finished = finished, onOpenHistory = {})
            }
        }
        compose.onNodeWithText("방금 끝난 회의").assertExists()
        compose.onNodeWithText("자막 3줄").assertExists()
        compose.onNodeWithText("12:34").assertExists()
        // 녹음이 없으면 재생 버튼은 눌리지 않고 이유를 알려 줍니다.
        compose.onNodeWithContentDescription("재생").assertIsNotEnabled()
        compose.onNodeWithText("녹음 파일이 남아 있지 않습니다", substring = true).assertExists()
    }

    @Test
    fun lastMeetingCardOpensTheHistory() {
        var opened = false
        compose.setContent {
            JiniMeetingTheme {
                LastMeetingCard(
                    finished = FinishedMeeting(
                        id = "20261203-070000",
                        title = "회의 12월 3일 (목) 07:00",
                        audio = null,
                        durationMs = 60_000L,
                        lineCount = 1
                    ),
                    onOpenHistory = { opened = true }
                )
            }
        }
        compose.onNodeWithText("회의 기록 보기").performClick()
        assertTrue(opened)
    }

    @Test
    fun settingsShowsInternetSwitchAndItsState() {
        var toggled: Boolean? = null
        compose.setContent {
            JiniMeetingTheme {
                SettingsScreen(
                    appName = "지니회의",
                    currentVersion = "1.0.3",
                    models = emptyList(),
                    modelBusy = false,
                    modelLabel = "",
                    update = AppUpdateUi(),
                    internetAllowed = false,
                    onToggleInternet = { toggled = it },
                    onBack = {},
                    onCheckUpdate = {},
                    onInstallUpdate = {},
                    onOpenUrl = {},
                    onDownloadModels = {},
                    onDeleteModel = {}
                )
            }
        }
        compose.onNodeWithText("외부 인터넷 연결 허용").assertExists()
        compose.onNodeWithText("꺼짐 · 폰 안에서 도는 기능만 씁니다").assertExists()
        compose.onNode(isToggleable()).performClick()
        assertEquals(true, toggled)
        // 번역 언어팩 설정은 주석 처리되어 화면에 없습니다.
        compose.onAllNodesWithText("번역 언어팩 (ML Kit)").assertCountEquals(0)
    }
}
