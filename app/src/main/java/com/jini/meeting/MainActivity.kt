package com.jini.meeting

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: MeetingViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 설정의 '외부 인터넷 연결 허용' 값을 앱이 켜질 때 한 번 읽어 둡니다(기본 켜짐).
        InternetGate.install(this)
        // 회의 중 화면이 꺼지지 않게 합니다.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            JiniMeetingTheme {
                AppRoot(viewModel)
            }
        }
    }

    /** 알림의 '회의 끝내기' 등으로 앱을 다시 열었을 때 화면을 새로 고칩니다. */
    override fun onResume() {
        super.onResume()
        viewModel.refreshHistory()
    }
}

private const val SCREEN_MEETING = "meeting"
private const val SCREEN_SETTINGS = "settings"
private const val SCREEN_HISTORY = "history"
private const val SCREEN_DETAIL = "detail"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: MeetingViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val models by vm.models.collectAsStateWithLifecycle()
    val modelBusy by vm.modelBusy.collectAsStateWithLifecycle()
    val update by vm.update.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val detail by vm.detail.collectAsStateWithLifecycle()
    val modelDownload by ModelDownloadBus.state.collectAsStateWithLifecycle()
    val internetAllowed by InternetGate.allowed.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var screen by rememberSaveable { mutableStateOf(SCREEN_MEETING) }

    // 다운로드 진행률·"새 버전 준비됨" 알림을 보여 주려면 알림 권한이 필요합니다(안드로이드 13+).
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            vm.toggleRecording()
        } else {
            scope.launch { snackbar.showSnackbar("마이크 권한을 허용해야 회의를 받아쓸 수 있습니다") }
        }
    }

    LaunchedEffect(state.notice) {
        val notice = state.notice
        if (notice != null) {
            snackbar.showSnackbar(notice)
            vm.consumeNotice()
        }
    }

    val onToggleRecording = {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) vm.toggleRecording() else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    val openUrl: (String) -> Unit = { url ->
        if (!InternetGate.isAllowed(context)) {
            scope.launch { snackbar.showSnackbar(InternetGate.NOTICE) }
        } else {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }.onFailure {
                scope.launch { snackbar.showSnackbar("링크를 열 수 없습니다") }
            }
        }
    }

    val openHistory: () -> Unit = {
        vm.refreshHistory()
        screen = SCREEN_HISTORY
    }

    // 뒤로 가기: 상세 → 목록 → 회의 화면 순서로 돌아갑니다.
    BackHandler(enabled = screen != SCREEN_MEETING) {
        when (screen) {
            SCREEN_DETAIL -> {
                vm.closeDetail()
                screen = SCREEN_HISTORY
            }
            SCREEN_HISTORY -> screen = SCREEN_MEETING
            SCREEN_SETTINGS -> screen = SCREEN_MEETING
            else -> screen = SCREEN_MEETING
        }
    }

    Box(Modifier.fillMaxSize()) {
        when (screen) {
            SCREEN_SETTINGS -> SettingsScreen(
                appName = context.getString(R.string.app_name),
                currentVersion = BuildConfig.VERSION_NAME,
                models = models,
                modelBusy = modelBusy,
                modelLabel = modelDownload.label,
                update = update,
                internetAllowed = internetAllowed,
                onToggleInternet = { vm.setInternetAllowed(it) },
                onBack = { screen = SCREEN_MEETING },
                onCheckUpdate = { vm.checkForUpdate() },
                onInstallUpdate = { vm.installUpdate() },
                onOpenUrl = openUrl,
                onDownloadModels = { vm.downloadMissingModels() },
                onDeleteModel = { vm.deleteModel(it) }
            )

            SCREEN_HISTORY -> HistoryScreen(
                meetings = history,
                onBack = { screen = SCREEN_MEETING },
                onOpen = { id ->
                    vm.openMeeting(id)
                    screen = SCREEN_DETAIL
                }
            )

            SCREEN_DETAIL -> {
                val record = detail.record
                MeetingDetailScreen(
                    record = record,
                    audioFile = detail.audio,
                    loading = detail.loading,
                    onBack = {
                        vm.closeDetail()
                        screen = SCREEN_HISTORY
                    },
                    onDelete = {
                        record?.let {
                            vm.deleteMeeting(it.id)
                            screen = SCREEN_HISTORY
                        }
                    },
                    onExportAudio = { vm.exportDetailAudio() },
                    onExportText = { vm.exportDetailText() },
                    onShareAudio = { vm.shareDetailAudio() }
                )
            }

            else -> MeetingScaffold(
                state = state,
                modelDownload = modelDownload,
                internetAllowed = internetAllowed,
                onOpenHistory = openHistory,
                onOpenSettings = { vm.refreshModels(); screen = SCREEN_SETTINGS },
                onToggleRecording = onToggleRecording,
                onCopy = { vm.copyTranscript() },
                onSave = { vm.saveTranscript() },
                onClear = { vm.clearTranscript() }
            )
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (screen == SCREEN_MEETING) 132.dp else 12.dp)
        )
    }

    UpdateOfferDialog(update, onUpdate = { vm.installUpdate() }, onLater = { vm.laterUpdate() })
}

/** 회의 화면(자막판 + 아래쪽 조작부). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MeetingScaffold(
    state: MeetingUiState,
    modelDownload: ModelDownloadState,
    internetAllowed: Boolean,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleRecording: () -> Unit,
    onCopy: () -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit
) {
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            context.getString(R.string.app_name),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "온디바이스",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenHistory) {
                        Icon(Icons.Filled.History, contentDescription = "회의 기록")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "환경설정")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            MeetingBottomBar(
                state = state,
                onToggleRecording = onToggleRecording,
                onCopy = onCopy,
                onSave = onSave,
                onClear = onClear
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            if (state.running) RecordingBanner(state.level)
            if (modelDownload.running && !state.running) ModelDownloadBanner(modelDownload)
            if (!internetAllowed) InternetOffBanner()
            TranscriptPane(
                lines = state.lines,
                modifier = Modifier.weight(1f)
            )
            // 회의를 마치면 기록으로 들어가지 않아도 바로 녹음을 들어 볼 수 있습니다.
            val finished = state.lastFinished
            if (!state.running && finished != null) {
                LastMeetingCard(finished = finished, onOpenHistory = onOpenHistory)
            }
        }
    }
}

/** '외부 인터넷 연결'을 꺼 둔 동안 조용히 알려 주는 얇은 띠. */
@Composable
private fun InternetOffBanner() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.CloudOff,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "외부 인터넷 연결 꺼짐 · 폰 안 기능만 동작합니다",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 녹음 중임을 알려 주는 얇은 띠. 목소리 크기에 따라 막대가 움직입니다. */
@Composable
private fun RecordingBanner(level: Float) {
    val transition = rememberInfiniteTransition(label = "rec")
    val pulse by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "pulse"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier
                .size(8.dp)
                .background(Color(0xFFEF4444).copy(alpha = pulse), CircleShape)
        )
        Text("녹음 중 · 저장 중", fontSize = 11.sp, color = Color(0xFFEF4444))
        LinearProgressIndicator(
            progress = { (level * 6f).coerceIn(0f, 1f) },
            modifier = Modifier
                .weight(1f)
                .height(4.dp)
        )
    }
    Spacer(Modifier.height(2.dp))
}

/**
 * 다 받아 둔 새 버전이 있으면 묻는 창.
 * "업데이트" → 기다림 없이 바로 설치 화면, "나중에" → 이 버전은 다시 묻지 않습니다.
 */
@Composable
private fun UpdateOfferDialog(update: AppUpdateUi, onUpdate: () -> Unit, onLater: () -> Unit) {
    val version = update.offerVersion ?: return
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text("새 버전(v$version)이 준비됐어요") },
        text = {
            Column {
                Text("지금 바로 업데이트할까요? 미리 받아 두어서 기다리지 않아도 됩니다.")
                Spacer(Modifier.height(8.dp))
                Text(
                    "'나중에'를 누르면 이 버전은 다시 묻지 않습니다. 설정 › 최신 버전에서 언제든 설치할 수 있어요.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onUpdate) { Text("업데이트") }
        },
        dismissButton = {
            TextButton(onClick = onLater) { Text("나중에") }
        }
    )
}

/** 모델을 백그라운드로 받는 동안 회의 화면 위에 보여 주는 얇은 진행 띠. */
@Composable
private fun ModelDownloadBanner(download: ModelDownloadState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(8.dp))
            Text(
                download.label.ifBlank { "모델 준비 중…" },
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { download.percent ?: 0f },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
        )
    }
}
