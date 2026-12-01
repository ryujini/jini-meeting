package com.jini.meeting

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
        // 회의 중 화면이 꺼지지 않게 합니다.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            JiniMeetingTheme {
                AppRoot(viewModel)
            }
        }
    }
}

private const val SCREEN_MEETING = "meeting"
private const val SCREEN_SETTINGS = "settings"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: MeetingViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val models by vm.models.collectAsStateWithLifecycle()
    val modelBusy by vm.modelBusy.collectAsStateWithLifecycle()
    val packs by vm.packs.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var screen by rememberSaveable { mutableStateOf(SCREEN_MEETING) }
    var updateState by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }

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
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            scope.launch { snackbar.showSnackbar("링크를 열 수 없습니다") }
        }
    }

    if (screen == SCREEN_SETTINGS) {
        SettingsScreen(
            appName = context.getString(R.string.app_name),
            currentVersion = BuildConfig.VERSION_NAME,
            models = models,
            modelBusy = modelBusy,
            updateState = updateState,
            packStatus = packs,
            onBack = { screen = SCREEN_MEETING },
            onCheckUpdate = {
                updateState = UpdateUiState.Checking
                scope.launch {
                    val checker = VersionChecker(
                        BuildConfig.VERSION_NAME,
                        BuildConfig.GITHUB_OWNER,
                        BuildConfig.GITHUB_REPO
                    )
                    updateState = checker.check().fold(
                        onSuccess = { UpdateUiState.Done(it) },
                        onFailure = { error ->
                            UpdateUiState.Failed(
                                if (error is VersionChecker.NoReleaseException) {
                                    "아직 GitHub 에 올린 릴리스가 없습니다 (개발 빌드 v${BuildConfig.VERSION_NAME})"
                                } else {
                                    "확인하지 못했습니다: ${error.message ?: "네트워크 오류"}"
                                }
                            )
                        }
                    )
                }
            },
            onOpenUrl = openUrl,
            onDownloadModels = { vm.downloadMissingModels() },
            onDeleteModel = { vm.deleteModel(it) },
            onPreparePack = { source, target -> vm.prepareTranslationPack(source, target) }
        )
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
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
                    IconButton(onClick = { vm.refreshModels(); screen = SCREEN_SETTINGS }) {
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
                onSelectTarget = { vm.selectTarget(it) },
                onToggleRecording = onToggleRecording,
                onCopy = { vm.copyTranscript() },
                onSave = { vm.saveTranscript() },
                onClear = { vm.clearTranscript() }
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
            TranscriptPane(
                lines = state.lines,
                targetLang = state.targetLang,
                modifier = Modifier.weight(1f)
            )
        }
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
        Text("녹음 중", fontSize = 11.sp, color = Color(0xFFEF4444))
        LinearProgressIndicator(
            progress = { (level * 6f).coerceIn(0f, 1f) },
            modifier = Modifier
                .weight(1f)
                .height(4.dp)
        )
    }
    Spacer(Modifier.height(2.dp))
}
