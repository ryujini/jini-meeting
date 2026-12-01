package com.jini.meeting

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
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
 * 회의 자막판: 왼쪽 절반 원문(화자 라벨), 오른쪽 절반 번역.
 *
 * 두 칸은 같은 Row 안에서 `weight(1f)` 를 똑같이 나눠 쓰기 때문에, 줄마다 높이가 달라도
 * 좌우가 정확히 같은 줄에 놓입니다.
 */
@Composable
fun TranscriptPane(
    lines: List<TranscriptLine>,
    targetLang: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        PaneHeader(targetLang)
        if (lines.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "회의가 시작되면\n왼쪽에 원문, 오른쪽에 번역이 나란히 쌓입니다",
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
                    start = 10.dp, end = 10.dp, top = 4.dp, bottom = 12.dp
                )
            ) {
                items(lines, key = { it.id }) { line ->
                    TranscriptRow(line, targetLang)
                }
            }
        }
    }
}

@Composable
private fun PaneHeader(targetLang: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "원문 · 화자",
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        VerticalDivider(
            modifier = Modifier.fillMaxHeight(),
            color = MaterialTheme.colorScheme.surfaceVariant
        )
        Text(
            text = "번역 · ${Lang.label(targetLang)}",
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
fun TranscriptRow(line: TranscriptLine, targetLang: String) {
    val color = speakerColor(line.speaker)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 2.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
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
            Spacer(Modifier.width(8.dp))
            Text(
                text = line.original,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                fontStyle = if (line.partial) FontStyle.Italic else FontStyle.Normal,
                modifier = Modifier.weight(1f)
            )
        }
        VerticalDivider(
            modifier = Modifier.fillMaxHeight(),
            color = MaterialTheme.colorScheme.surfaceVariant
        )
        val translation = line.translation(targetLang)
        Text(
            text = when {
                translation.isNotBlank() -> translation
                line.partial -> "듣는 중…"
                else -> "…"
            },
            color = if (translation.isNotBlank()) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            },
            fontSize = 15.sp,
            lineHeight = 21.sp,
            fontStyle = if (line.partial) FontStyle.Italic else FontStyle.Normal,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp)
        )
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

/** 아래쪽 조작부: 번역 언어 버튼 + 녹음 시작/정지 + 복사/저장. */
@Composable
fun MeetingBottomBar(
    state: MeetingUiState,
    onSelectTarget: (String) -> Unit,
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
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Lang.targets.forEach { code ->
                    val selected = code == state.targetLang
                    Surface(
                        onClick = { onSelectTarget(code) },
                        shape = RoundedCornerShape(50),
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurface
                    ) {
                        Text(
                            text = Lang.label(code),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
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
