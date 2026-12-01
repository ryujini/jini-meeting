package com.jini.meeting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 설정 화면의 "최신 버전 확인" 상태. */
sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class Done(val info: UpdateInfo) : UpdateUiState
    data class Failed(val message: String) : UpdateUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    appName: String,
    currentVersion: String,
    models: List<ModelItemState>,
    modelBusy: Boolean,
    updateState: UpdateUiState,
    packStatus: Map<String, Boolean>,
    onBack: () -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDownloadModels: () -> Unit,
    onDeleteModel: (ModelFile) -> Unit,
    onPreparePack: (String, String) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("환경설정", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionCard("앱 정보") {
                Text("$appName  v$currentVersion", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "완전 무료 온디바이스 앱 · 서버 비용 없음",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = onCheckUpdate, enabled = updateState !is UpdateUiState.Checking) {
                        if (updateState is UpdateUiState.Checking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.size(8.dp))
                        }
                        Text(if (updateState is UpdateUiState.Checking) "확인 중…" else "최신 버전 확인")
                    }
                }
                Spacer(Modifier.height(8.dp))
                when (updateState) {
                    is UpdateUiState.Idle -> Text(
                        "GitHub Releases 에서 새 버전을 확인합니다",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    is UpdateUiState.Checking -> Unit

                    is UpdateUiState.Done -> {
                        val info = updateState.info
                        if (info.hasUpdate) {
                            Text(
                                "새 버전 v${info.latestVersion} 이 있습니다",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(6.dp))
                            Button(onClick = { onOpenUrl(info.releaseUrl) }) {
                                Text("업데이트 열기")
                            }
                        } else {
                            Text(
                                "최신 버전입니다 (v${info.latestVersion})",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (info.releaseUrl.isNotBlank()) {
                                TextButton(onClick = { onOpenUrl(info.releaseUrl) }) {
                                    Text("릴리스 페이지 열기")
                                }
                            }
                        }
                    }

                    is UpdateUiState.Failed -> Text(
                        updateState.message,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            SectionCard("온디바이스 모델") {
                Text(
                    "처음 한 번만 내려받으면 그 뒤로는 인터넷 없이 회의할 수 있습니다.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                models.forEach { item ->
                    ModelRow(item = item, onDownload = onDownloadModels, onDelete = { onDeleteModel(item.file) })
                    Spacer(Modifier.height(10.dp))
                }
                OutlinedButton(
                    onClick = onDownloadModels,
                    enabled = !modelBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (modelBusy) "내려받는 중…" else "부족한 모델 모두 받기")
                }
            }

            SectionCard("번역 언어팩 (ML Kit)") {
                Text(
                    "번역 언어팩은 폰 안에서 번역할 때 쓰는 작은 사전입니다. 처음 번역할 때 자동으로 받습니다.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Lang.targets.forEach { code ->
                    val pairKey = "${Lang.KOREAN}>$code"
                    val reverseKey = "$code>${Lang.KOREAN}"
                    if (code == Lang.KOREAN) return@forEach
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "한국어 → ${Lang.label(code)} · ${Lang.label(code)} → 한국어",
                                fontSize = 13.sp
                            )
                            Text(
                                if (packStatus[pairKey] == true && packStatus[reverseKey] == true) "준비됨"
                                else "필요할 때 자동으로 받음",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = {
                                onPreparePack(Lang.KOREAN, code)
                                onPreparePack(code, Lang.KOREAN)
                            }
                        ) {
                            Text(if (packStatus[pairKey] == true) "확인" else "지금 받기")
                        }
                    }
                }
            }

            SectionCard("개인정보") {
                Text(
                    "음성과 회의 내용은 폰 밖으로 나가지 않습니다. 음성 인식·화자 구분·번역 모두 " +
                        "기기 안에서 처리하고, 외부 서버로 보내는 것은 모델 파일을 내려받는 통신과 " +
                        "업데이트 확인뿐입니다.",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun ModelRow(item: ModelItemState, onDownload: () -> Unit, onDelete: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.file.title, fontSize = 13.sp)
                Text(
                    if (item.ready) {
                        "준비됨 · ${formatBytes(item.bytes)}"
                    } else {
                        "없음 · ${item.file.sizeLabel}"
                    },
                    fontSize = 11.sp,
                    color = if (item.ready) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (item.ready) {
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "삭제",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                IconButton(onClick = onDownload) {
                    Icon(Icons.Filled.Download, contentDescription = "내려받기")
                }
            }
        }
        if (!item.ready && item.bytes > 0) {
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { item.progress },
                modifier = Modifier.fillMaxWidth().height(4.dp)
            )
        }
    }
}
