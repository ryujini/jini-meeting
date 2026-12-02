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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 설정 화면의 "최신 버전 확인" 상태는 [AppUpdateUi] 를 그대로 씁니다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    appName: String,
    currentVersion: String,
    models: List<ModelItemState>,
    modelBusy: Boolean,
    modelLabel: String,
    update: AppUpdateUi,
    internetAllowed: Boolean,
    onToggleInternet: (Boolean) -> Unit,
    onBack: () -> Unit,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDownloadModels: () -> Unit,
    onDeleteModel: (ModelFile) -> Unit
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
                    Button(
                        onClick = onCheckUpdate,
                        enabled = !update.checking && !update.downloading
                    ) {
                        if (update.checking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.size(8.dp))
                        }
                        Text(if (update.checking) "확인 중…" else "최신 버전 확인")
                    }
                    if (update.readyVersion != null) {
                        Spacer(Modifier.size(8.dp))
                        Button(onClick = onInstallUpdate) {
                            Text("지금 설치")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (update.downloading) {
                    Text(
                        update.label.ifBlank { "새 버전 준비 중…" },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { update.percent ?: 0f },
                        modifier = Modifier.fillMaxWidth().height(4.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                }
                when {
                    update.readyVersion != null -> {
                        Text(
                            "새 버전 v${update.readyVersion} 이 준비됐어요. 기다림 없이 바로 설치할 수 있습니다.",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    update.upToDate -> Text(
                        "최신 버전입니다 (v$currentVersion)",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    update.downloading -> Unit

                    update.checking -> Unit

                    update.error != null -> Text(
                        update.error,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error
                    )

                    else -> Text(
                        "GitHub Releases 에서 새 버전을 확인합니다",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (update.releaseUrl.isNotBlank()) {
                    TextButton(onClick = { onOpenUrl(update.releaseUrl) }) {
                        Text("릴리스 페이지 열기")
                    }
                }
            }

            SectionCard("외부 인터넷 연결") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "외부 인터넷 연결 허용",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            if (internetAllowed) {
                                "켜짐 · 새 버전 확인과 음성 모델 내려받기를 합니다"
                            } else {
                                "꺼짐 · 폰 안에서 도는 기능만 씁니다"
                            },
                            fontSize = 11.sp,
                            color = if (internetAllowed) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.primary
                        )
                    }
                    Switch(checked = internetAllowed, onCheckedChange = onToggleInternet)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (internetAllowed) {
                        "끄면 업데이트 확인·음성 모델 내려받기·릴리스 페이지 열기를 하지 않습니다. " +
                            "음성 인식·녹음·다시 듣기·자막 보기는 인터넷 없이도 그대로 동작합니다."
                    } else {
                        "음성 인식·녹음·다시 듣기·자막 보기는 그대로 동작합니다. " +
                            "새 버전 확인·음성 모델 내려받기·릴리스 페이지 열기는 멈춰 있습니다."
                    },
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                    Text(
                        if (modelBusy) {
                            modelLabel.ifBlank { "내려받는 중…" }
                        } else {
                            "부족한 모델 모두 받기"
                        }
                    )
                }
            }

            // --- 번역 언어팩(ML Kit) 설정 (주석 처리) ---------------------------------
            // 지금은 한국어 전용이라 번역 언어팩을 받지 않습니다. 번역을 다시 켈 때 되살리세요.
            // SectionCard("번역 언어팩 (ML Kit)") {
            //     Text(
            //         "번역 언어팩은 폰 안에서 번역할 때 쓰는 작은 사전입니다. 처음 번역할 때 자동으로 받습니다.",
            //         fontSize = 12.sp,
            //         color = MaterialTheme.colorScheme.onSurfaceVariant
            //     )
            //     ...
            // }
            // -------------------------------------------------------------------------

            SectionCard("개인정보") {
                Text(
                    "음성과 회의 내용은 폰 밖으로 나가지 않습니다. 음성 인식·화자 구분 모두 " +
                        "기기 안에서 처리합니다. 외부 서버로 나가는 것은 음성 모델을 내려받는 통신과 " +
                        "새 버전 확인뿐이며, 이는 위 '외부 인터넷 연결 허용'을 끄면 멈춥니다.",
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
