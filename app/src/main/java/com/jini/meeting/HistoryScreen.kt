package com.jini.meeting

import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlinx.coroutines.delay

/**
 * 회의 기록 목록. 저장된 회의를 최근 것부터 보여 주고, 누르면 자막·녹음을 다시 엽니다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    meetings: List<MeetingSummary>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("회의 기록", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { padding ->
        if (meetings.isEmpty()) {
            Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .padding(horizontal = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Filled.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "아직 저장된 회의가 없습니다",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "회의를 시작하면 자막과 녹음이 자동으로 저장되고,\n여기에서 언제든 다시 들을 수 있어요",
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(meetings, key = { it.id }) { meeting ->
                    HistoryRow(meeting = meeting, onClick = { onOpen(meeting.id) })
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(meeting: MeetingSummary, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Mic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    MeetingFormat.dayAndTime(meeting.startedAt),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        meeting.detailLabel,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (meeting.interrupted) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                        ) {
                            Text(
                                "중간에 끊김",
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                if (meeting.durationMs > 0L) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "길이 " + MeetingFormat.duration(meeting.durationMs),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                }
            }
            Text(
                "다시 듣기",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/**
 * 회의 기록 하나를 다시 여는 화면: 저장된 자막 전체 + 녹음 재생 바 + 내보내기/공유/삭제.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeetingDetailScreen(
    record: MeetingRecord?,
    audioFile: File?,
    loading: Boolean,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    onExportAudio: () -> Unit,
    onExportText: () -> Unit,
    onShareAudio: () -> Unit
) {
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        record?.title ?: "회의 기록",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                },
                actions = {
                    if (record != null) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = "회의 삭제",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { padding ->
        when {
            loading -> Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
            }

            record == null -> Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "회의 기록을 찾을 수 없습니다",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            else -> Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                DetailHeader(record)
                PlaybackCard(record = record, audioFile = audioFile)
                ExportRow(
                    record = record,
                    hasAudio = audioFile?.isFile == true,
                    onExportAudio = onExportAudio,
                    onExportText = onExportText,
                    onShareAudio = onShareAudio
                )
                TranscriptPane(
                    lines = record.lines,
                    targetLang = record.targetLang,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("이 회의 기록을 지울까요?") },
            text = { Text("자막과 녹음 파일이 함께 지워지고, 되돌릴 수 없습니다.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text("지우기") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("취소") }
            }
        )
    }
}

@Composable
private fun DetailHeader(record: MeetingRecord) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                MeetingFormat.fullTime(record.startedAt),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (record.interrupted) {
                Spacer(Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                ) {
                    Text(
                        "중간에 끊김",
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            "자막 ${record.lines.count { !it.partial }}줄 · " +
                if (record.hasAudio) "녹음 " + MeetingFormat.duration(record.audioDurationMs)
                else "녹음 없음",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 녹음 재생 카드: 재생/일시정지, 시크바, 현재/전체 시간. */
@Composable
private fun PlaybackCard(record: MeetingRecord, audioFile: File?) {
    val player = rememberMeetingPlayer(audioFile, record.audioDurationMs)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            PlaybackBar(
                playing = player.playing,
                positionMs = player.positionMs,
                totalMs = player.totalMs,
                enabled = player.available,
                onToggle = { player.toggle() },
                onSeek = { fraction -> player.seekToFraction(fraction) }
            )
            if (!player.available) {
                Text(
                    "이 회의는 녹음 파일이 남아 있지 않습니다(자막만 저장됨)",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (player.error != null) {
                Text(
                    player.error ?: "",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

/**
 * 재생 바(모양만 담당). 실제 소리는 [MeetingPlayerState] 가 냅니다.
 */
@Composable
fun PlaybackBar(
    playing: Boolean,
    positionMs: Long,
    totalMs: Long,
    enabled: Boolean,
    onToggle: () -> Unit,
    onSeek: (Float) -> Unit
) {
    val total = totalMs.coerceAtLeast(1L)
    var dragging by remember { mutableStateOf<Float?>(null) }
    val fraction = (dragging ?: (positionMs.toFloat() / total)).coerceIn(0f, 1f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            onClick = onToggle,
            enabled = enabled,
            shape = CircleShape,
            color = if (enabled) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (playing) "일시정지" else "재생",
                    tint = if (enabled) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Slider(
                value = fraction,
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    dragging?.let(onSeek)
                    dragging = null
                },
                enabled = enabled
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    MeetingFormat.duration(if (dragging != null) (total * dragging!!).toLong() else positionMs),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    MeetingFormat.duration(totalMs),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 음성 저장 · 공유 · 텍스트 저장 버튼 줄. */
@Composable
private fun ExportRow(
    record: MeetingRecord,
    hasAudio: Boolean,
    onExportAudio: () -> Unit,
    onExportText: () -> Unit,
    onShareAudio: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ActionChip("녹음 저장", Icons.Outlined.Download, enabled = hasAudio, onClick = onExportAudio)
        ActionChip("공유", Icons.Filled.Share, enabled = hasAudio, onClick = onShareAudio)
        ActionChip("자막 저장", Icons.Outlined.Save, enabled = record.lines.isNotEmpty(), onClick = onExportText)
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun ActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                label,
                fontSize = 12.sp,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
        }
    }
}

/**
 * 녹음 파일 하나를 재생하는 상태. 화면이 사라질 때 [release] 로 소리를 정리합니다.
 */
class MeetingPlayerState internal constructor(
    private val file: File?,
    totalHintMs: Long
) {
    var playing by mutableStateOf(false)
        private set
    var positionMs by mutableStateOf(0L)
        private set
    var totalMs by mutableStateOf(totalHintMs.coerceAtLeast(0L))
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var player: MediaPlayer? = null

    val available: Boolean get() = file != null && file.isFile && file.length() > 44L

    fun toggle() {
        if (!available) return
        if (playing) {
            pause()
            return
        }
        val source = file ?: return
        try {
            var media = player
            if (media == null) {
                media = MediaPlayer().apply {
                    setDataSource(source.absolutePath)
                    setOnCompletionListener {
                        playing = false
                        positionMs = totalMs
                    }
                    prepare()
                }
                val reported = runCatching { media.duration.toLong() }.getOrDefault(0L)
                if (reported > 0L) totalMs = reported
                player = media
            }
            media.start()
            playing = true
            error = null
        } catch (e: Exception) {
            playing = false
            error = "녹음을 재생할 수 없습니다: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun pause() {
        runCatching { player?.pause() }
        playing = false
        sync()
    }

    fun seekToFraction(fraction: Float) {
        val total = totalMs.coerceAtLeast(1L)
        val target = (total * fraction.coerceIn(0f, 1f)).toLong()
        positionMs = target
        runCatching { player?.seekTo(target.toInt()) }
        if (!playing) runCatching { player?.pause() }
    }

    fun sync() {
        val media = player ?: return
        if (!playing) return
        positionMs = runCatching { media.currentPosition.toLong() }.getOrDefault(positionMs)
    }

    fun release() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        playing = false
    }
}

@Composable
fun rememberMeetingPlayer(file: File?, totalHintMs: Long): MeetingPlayerState {
    val state = remember(file?.absolutePath, totalHintMs) {
        MeetingPlayerState(file, totalHintMs)
    }
    DisposableEffect(state) {
        onDispose { state.release() }
    }
    LaunchedEffect(state, state.playing) {
        while (state.playing) {
            state.sync()
            delay(250)
        }
    }
    return state
}

/** 재생 카드에서 쓰는 색(테마 파생). */
private val playbackTint = Color.Unspecified
