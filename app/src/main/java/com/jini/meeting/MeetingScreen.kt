package com.jini.meeting

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 회의 자막판: 전체 화면 너비 **한 칸**에 화자 배지 + 받아쓴 원문을 넣습니다.
 *
 * 예전에는 왼쪽 원문·오른쪽 번역의 2단(분할) 레이아웃이었지만, 사용자 요청으로 번역을
 * 주석 처리하고 한국어 전용으로 바꾸면서 본문이 화면 너비를 그대로 쓰도록 개편했습니다.
 *
 * ```
 * ┌──────────────────────────────────────────┐
 * │ 회의 내용 · 화자                    한국어 │
 * ├──────────────────────────────────────────┤
 * │ (A)  안녕하세요, 회의를 시작하겠습니다      │
 * │ (B)  네, 잘 들립니다                      │
 * └──────────────────────────────────────────┘
 * ```
 *
 * 번역 2단으로 되돌릴 때는 [Lang.TRANSLATION_ENABLED] 를 true 로 바꾸고 아래
 * `TranscriptRow`의 주석(번역 칸)을 풀면 됩니다.
 */
@Composable
fun TranscriptPane(
    lines: List<TranscriptLine>,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        PaneHeader()
        if (lines.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "회의가 시작되면\n받아쓴 말이 화자와 함께 여기에 쌓입니다",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    fontSize = 14.sp,
                    lineHeight = 22.sp
                )
            }
        } else {
            val listState = rememberLazyListState()
            LaunchedEffect(lines.size, lines.lastOrNull()?.original) {
                if (lines.isNotEmpty()) {
                    listState.animateScrollToItem(lines.lastIndex)
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp
                )
            ) {
                items(lines, key = { it.id }) { line ->
                    TranscriptRow(line)
                }
            }
        }
    }
}

/** 자막판 머리말. 오른쪽에는 지금 한국어 전용이라는 것만 조용히 적어 둡니다. */
@Composable
private fun PaneHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "회의 내용 · 화자",
            modifier = Modifier.weight(1f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = Lang.label(Lang.KOREAN),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

/** 자막 한 줄: 화자 배지 + 원문(화면 너비 전체). 진행 중인 발화는 기울임 + '듣는 중'. */
@Composable
fun TranscriptRow(line: TranscriptLine) {
    val color = speakerColor(line.speaker)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .background(color.copy(alpha = if (line.partial) 0.45f else 1f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = line.speaker,
                color = Color(0xFF08111F),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = line.original,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            fontStyle = if (line.partial) FontStyle.Italic else FontStyle.Normal,
            modifier = Modifier
                .weight(1f)
                .padding(top = 2.dp)
        )
        if (line.partial) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = "듣는 중",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        // --- 번역 칸(주석 처리): 한국어 전용이라 화면에 넣지 않습니다 ------------------
        // val translation = line.translation(targetLang)
        // Text(
        //     text = when {
        //         translation.isNotBlank() -> translation
        //         line.partial -> "듣는 중…"
        //         else -> "…"
        //     },
        //     fontSize = 15.sp,
        //     lineHeight = 21.sp,
        //     modifier = Modifier.weight(1f).padding(start = 10.dp)
        // )
        // -------------------------------------------------------------------------
    }
    VerticalDividerLine()
}

@Composable
private fun VerticalDividerLine() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
    )
}

@Composable
fun RoundIconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.material3.IconButton(onClick = onClick, modifier = Modifier.size(38.dp)) {
            androidx.compose.material3.Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(21.dp)
            )
        }
        Text(
            text = label,
            fontSize = 9.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun RecordButton(running: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = if (running) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(72.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(
                    imageVector = if (running) Icons.Filled.Stop else Icons.Filled.Mic,
                    contentDescription = if (running) "회의 멈추기" else "소리 시작",
                    tint = Color(0xFF08111F),
                    modifier = Modifier.size(32.dp)
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = if (running) "멈추기" else "소리 시작",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (running) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary
        )
    }
}

/** 아래쪽 조작부: 상태 줄 + 녹음 시작/정지 + 복사/저장/지우기. */
@Composable
fun MeetingBottomBar(
    state: MeetingUiState,
    onToggleRecording: () -> Unit,
    onCopy: () -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                text = state.status,
                fontSize = 12.sp,
                color = if (state.error != null) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            // --- 번역 언어 선택 버튼(주석 처리): 한국어 전용이라 화면에서 빼 두었습니다 -------
            // 번역을 다시 켈 때는 Lang.TRANSLATION_ENABLED 를 true 로 바꾸고 이 블록과
            // MeetingBottomBar 의 onSelectTarget 파라미터를 되살리세요.
            // Spacer(Modifier.height(8.dp))
            // Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            //     Lang.targets.forEach { code ->
            //         val selected = code == state.targetLang
            //         Surface(
            //             onClick = { onSelectTarget(code) },
            //             shape = RoundedCornerShape(50),
            //             color = if (selected) MaterialTheme.colorScheme.primary
            //             else MaterialTheme.colorScheme.surfaceVariant,
            //             contentColor = if (selected) MaterialTheme.colorScheme.onPrimary
            //             else MaterialTheme.colorScheme.onSurface
            //         ) {
            //             Text(
            //                 text = Lang.label(code),
            //                 modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            //                 fontSize = 13.sp,
            //                 fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
            //             )
            //         }
            //     }
            // }
            // -------------------------------------------------------------------------
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RoundIconAction(
                    icon = Icons.Outlined.ContentCopy,
                    label = "복사",
                    onClick = onCopy
                )
                Spacer(Modifier.width(6.dp))
                RoundIconAction(
                    icon = Icons.Outlined.Save,
                    label = "저장",
                    onClick = onSave
                )
                Spacer(Modifier.weight(1f))
                RecordButton(running = state.running, onClick = onToggleRecording)
                Spacer(Modifier.weight(1f))
                RoundIconAction(
                    icon = Icons.Outlined.DeleteOutline,
                    label = "지우기",
                    onClick = onClear
                )
            }
        }
    }
}

/**
 * 방금 끝난 회의를 메인 화면에서 바로 들어 보는 카드.
 *
 * 회의 기록(히스토리)으로 들어가지 않아도 재생·일시정지·시크바·시간이 여기에 그대로 있습니다.
 * 회의를 새로 시작하면 [MeetingUiState.lastFinished] 가 비워져 사라집니다.
 */
@Composable
fun LastMeetingCard(
    finished: FinishedMeeting,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val player = rememberMeetingPlayer(finished.audio, finished.durationMs)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "방금 끝난 회의",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "자막 ${finished.lineCount}줄",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            PlaybackBar(
                playing = player.playing,
                positionMs = player.positionMs,
                totalMs = player.totalMs,
                enabled = player.available,
                onToggle = { player.toggle() },
                onSeek = { fraction -> player.seekToFraction(fraction) }
            )
            when {
                player.error != null -> Text(
                    player.error ?: "",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error
                )

                !player.available -> Text(
                    "이번 회의는 녹음 파일이 남아 있지 않습니다(자막만 저장됨)",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    finished.title,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onOpenHistory) {
                    Text("회의 기록 보기", fontSize = 12.sp)
                }
            }
        }
    }
}
