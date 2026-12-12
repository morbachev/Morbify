package com.morbify.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.morbify.app.cloud.CloudUiState
import com.morbify.app.cloud.auth.CloudSettings
import com.morbify.app.diagnostics.DiagnosticUiState
import com.morbify.app.history.HistoryUiState
import com.morbify.app.history.export.HistoryExportFormat
import com.morbify.app.history.export.HistoryExportRange
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun MorbifyDiagnosticScreen(
    stateFlow: StateFlow<DiagnosticUiState>,
    historyStateFlow: StateFlow<HistoryUiState>,
    cloudStateFlow: StateFlow<CloudUiState>,
    onOpenNotificationAccess: () -> Unit,
    onReconnect: () -> Unit,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onSnapshot: () -> Unit,
    onExportDiagnostic: () -> Unit,
    onExportHistory: (HistoryExportFormat, HistoryExportRange) -> Unit,
    onClearDiagnostic: () -> Unit,
    onDismissDiagnosticError: () -> Unit,
    onDismissHistoryError: () -> Unit,
    onSaveCloudSettings: (CloudSettings) -> Unit,
    onConnectOneDrive: () -> Unit,
    onConfirmAccountBinding: () -> Unit,
    onDisconnectOneDrive: () -> Unit,
    onManualSync: () -> Unit,
    onRecheckConflicts: () -> Unit,
    onRestore: () -> Unit,
    onDismissCloudMessage: () -> Unit,
    onCopyAuthDiagnostic: () -> Unit,
    onCopySyncDiagnostic: () -> Unit,
) {
    val diagnostic by stateFlow.collectAsStateWithLifecycle()
    val history by historyStateFlow.collectAsStateWithLifecycle()
    val cloud by cloudStateFlow.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf(AppPage.HOME) }
    var showExport by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(contentPadding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Header(page = page, onPage = { page = it })
            }

            diagnostic.lastError?.let { error ->
                item { ErrorCard(error, onDismissDiagnosticError) }
            }
            history.lastError?.let { error ->
                item { ErrorCard(error, onDismissHistoryError) }
            }
            cloud.message?.let { message ->
                item {
                    MessageCard(message, cloud.messageIsError, onDismissCloudMessage)
                }
            }

            if (page == AppPage.HOME) {
                item {
                    ServiceCard(diagnostic, onOpenNotificationAccess, onReconnect)
                }
                item { CurrentMediaCard(diagnostic) }
                item {
                    HistoryCard(
                        history = history,
                        onExport = { showExport = true },
                    )
                }
                item {
                    OneDriveSummaryCard(
                        cloud = cloud,
                        history = history,
                        onManualSync = onManualSync,
                        onRecheckConflicts = onRecheckConflicts,
                        onOpenSettings = { page = AppPage.SETTINGS },
                    )
                }
                item {
                    Text(
                        text = "収集はイベント駆動です。非再生中のポーリング、独自WakeLock、常駐フォアグラウンドサービス、曲ごとの通信は行いません。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else {
                item {
                    OneDriveSettingsCard(
                        cloud = cloud,
                        onSave = onSaveCloudSettings,
                        onConnect = onConnectOneDrive,
                        onConfirmBinding = onConfirmAccountBinding,
                        onDisconnect = onDisconnectOneDrive,
                        onRestoreRequest = { confirmRestore = true },
                    )
                }
                item {
                    AuthenticationDiagnosticCard(
                        cloud = cloud,
                        onCopy = onCopyAuthDiagnostic,
                    )
                }
                item {
                    SyncDiagnosticCard(
                        cloud = cloud,
                        onCopy = onCopySyncDiagnostic,
                    )
                }
                item {
                    DiagnosticControls(
                        state = diagnostic,
                        onStartCapture = onStartCapture,
                        onStopCapture = onStopCapture,
                        onSnapshot = onSnapshot,
                        onExport = onExportDiagnostic,
                        onRequestClear = { confirmClear = true },
                    )
                }
                item {
                    AppCard {
                        SectionTitle("未検証事項")
                        Text(
                            "同一曲リピート、長時間画面消灯、Samsung独自省電力、Spotify Connect、広告等は引き続き実機未検証です。診断機能で確認し、未検証を成功扱いしません。",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }

    if (showExport) {
        HistoryExportDialog(
            onDismiss = { showExport = false },
            onExport = { format, range ->
                showExport = false
                onExportHistory(format, range)
            },
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("診断ログを消去しますか？") },
            text = { Text("診断ログだけを削除します。Roomの再生履歴は削除しません。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClearDiagnostic()
                }) { Text("消去") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("キャンセル") } },
        )
    }
    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("OneDriveから復元しますか？") },
            text = {
                Text("同じUUIDは重複追加せず、内容が異なるレコードは競合として保持します。現在の未同期履歴を上書き・削除しません。")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = false
                    onRestore()
                }) { Text("復元") }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("キャンセル") } },
        )
    }
}

@Composable
private fun SyncDiagnosticCard(
    cloud: CloudUiState,
    onCopy: () -> Unit,
) {
    val diagnostic = cloud.syncDiagnostic
    AppCard {
        SectionTitle("OneDrive同期診断")
        if (diagnostic == null) {
            StatusRow("直近の結果", "未実行")
            Text(
                "同期失敗時の段階と安全な分類コードを表示します。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            StatusRow("結果", diagnostic.outcome.code)
            StatusRow("段階", diagnostic.stage)
            StatusRow("コード", diagnostic.code)
            diagnostic.httpStatusCode?.let { StatusRow("HTTP", it.toString()) }
            diagnostic.retryAfterSeconds?.let { StatusRow("再試行待ち", "${it}秒") }
            diagnostic.transferHost?.let { StatusRow("転送ホスト", it) }
            StatusRow("新規同期", "${diagnostic.newlyUploadedRecords}件")
            StatusRow("クラウド確認済み", "${diagnostic.confirmedExistingRecords}件")
            StatusRow("残り未同期", "${diagnostic.remainingUnsynced}件")
            StatusRow("残り競合", "${diagnostic.remainingConflicts}件")
            if (diagnostic.conflictFieldNames.isNotEmpty()) {
                StatusRow("競合フィールド", diagnostic.conflictFieldNames.joinToString(", "))
            }
        }
        OutlinedButton(onClick = onCopy, modifier = Modifier.fillMaxWidth()) {
            Text("安全な同期診断をコピー")
        }
        Text(
            "トークン、署名付きURL、クエリ、メール、ID、曲名、JSON本文、例外本文は含めません。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun AuthenticationDiagnosticCard(
    cloud: CloudUiState,
    onCopy: () -> Unit,
) {
    val diagnostic = cloud.authDiagnostic
    AppCard {
        SectionTitle("Microsoft認証診断")
        if (diagnostic == null) {
            Text(
                "接続操作後、失敗した段階と安全なエラーコードをここに表示します。設定の自己検査情報はいつでもコピーできます。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            StatusRow("直近の結果", "未実行")
        } else {
            StatusRow(
                "直近の結果",
                when (diagnostic.result) {
                    com.morbify.app.cloud.auth.AuthenticationResult.SUCCESS -> "成功"
                    com.morbify.app.cloud.auth.AuthenticationResult.FAILURE -> "失敗"
                    com.morbify.app.cloud.auth.AuthenticationResult.CANCELLED -> "キャンセル"
                },
            )
            StatusRow("段階", diagnostic.stage.label)
            StatusRow("コード", diagnostic.errorCode)
            diagnostic.msalErrorCode?.let { StatusRow("MSALコード", it) }
            diagnostic.aadstsCode?.let { StatusRow("AADSTSコード", it) }
            diagnostic.httpStatusCode?.let { StatusRow("HTTP", it.toString()) }
            StatusRow("発生日時", formatTimestamp(diagnostic.occurredAtUtcMs))
        }
        OutlinedButton(onClick = onCopy, modifier = Modifier.fillMaxWidth()) {
            Text("安全な認証診断をコピー")
        }
        Text(
            "診断にはアクセストークン、リフレッシュトークン、認証コード、メールアドレス、アカウントID、Client IDを含めません。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun Header(page: AppPage, onPage: (AppPage) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Morbify", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Text(
                "Phase 2 ・ 再生履歴とOneDrive",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PageButton("ホーム", page == AppPage.HOME, Modifier.weight(1f)) { onPage(AppPage.HOME) }
            PageButton("設定", page == AppPage.SETTINGS, Modifier.weight(1f)) { onPage(AppPage.SETTINGS) }
        }
    }
}

@Composable
private fun PageButton(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick, modifier = modifier) { Text(text) }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier) { Text(text) }
    }
}

@Composable
private fun ServiceCard(
    state: DiagnosticUiState,
    onOpenNotificationAccess: () -> Unit,
    onReconnect: () -> Unit,
) {
    AppCard {
        SectionTitle("収集サービス")
        StatusRow("通知アクセス", if (state.notificationAccessGranted) "許可済み" else "未許可")
        StatusRow("リスナー", if (state.listenerConnected) "接続済み" else "未接続")
        StatusRow("Spotifyセッション", "${state.activeSessionCount}件")
        if (!state.notificationAccessGranted) {
            Button(onClick = onOpenNotificationAccess, modifier = Modifier.fillMaxWidth()) {
                Text("通知へのアクセスを設定")
            }
        } else if (!state.listenerConnected) {
            OutlinedButton(onClick = onReconnect, modifier = Modifier.fillMaxWidth()) {
                Text("サービスに再接続")
            }
        }
    }
}

@Composable
private fun CurrentMediaCard(state: DiagnosticUiState) {
    AppCard {
        SectionTitle("現在の再生")
        val media = state.currentMedia
        if (media == null) {
            Text(
                if (state.listenerConnected) "Spotifyの再生を待機しています" else "サービス接続後に表示されます",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(media.trackName ?: "曲名を取得できません", fontWeight = FontWeight.SemiBold)
            Text(media.artistName ?: "アーティスト不明", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(media.albumName ?: "アルバム不明", color = MaterialTheme.colorScheme.onSurfaceVariant)
            StatusRow("状態", media.playbackState ?: "不明")
            StatusRow(
                "出力",
                when (media.isLocalPlayback) {
                    true -> "端末内出力"
                    false -> "リモート出力"
                    null -> "不明"
                },
            )
        }
    }
}

@Composable
private fun HistoryCard(history: HistoryUiState, onExport: () -> Unit) {
    AppCard {
        SectionTitle("再生履歴")
        StatusRow("総記録数（確定・部分）", "${history.finalizedCount}件")
        StatusRow("記録中", "${history.inProgressCount}件")
        StatusRow("同期済み", "${history.syncedCount}件")
        StatusRow("未同期", "${history.unsyncedCount}件")
        StatusRow("競合", "${history.conflictCount}件")
        Button(
            onClick = onExport,
            enabled = history.finalizedCount > 0,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("期間指定JSONを出力") }
        Text(
            "同期済み・未同期・部分記録を含み、進行中の曲は確定まで出力しません。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun OneDriveSummaryCard(
    cloud: CloudUiState,
    history: HistoryUiState,
    onManualSync: () -> Unit,
    onRecheckConflicts: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    AppCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionTitle("OneDrive")
            if (cloud.activeOperation != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        cloud.activeOperation.label,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            }
        }
        StatusRow("接続", cloud.connectionLabel())
        StatusRow("最終同期", formatTimestamp(cloud.lastSuccessAtUtcMs))
        cloud.persistentErrorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = onManualSync,
            enabled = cloud.connected && !cloud.accountBindingRequired && !cloud.isBusy && history.unsyncedCount > 0,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("今すぐ同期") }
        if (history.conflictCount > 0) {
            OutlinedButton(
                onClick = onRecheckConflicts,
                enabled = cloud.connected && !cloud.accountBindingRequired && !cloud.isBusy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("競合を再確認") }
        }
        OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
            Text("OneDrive設定")
        }
    }
}

@Composable
private fun OneDriveSettingsCard(
    cloud: CloudUiState,
    onSave: (CloudSettings) -> Unit,
    onConnect: () -> Unit,
    onConfirmBinding: () -> Unit,
    onDisconnect: () -> Unit,
    onRestoreRequest: () -> Unit,
) {
    var clientId by remember { mutableStateOf(cloud.settings.clientId) }
    var automatic by remember { mutableStateOf(cloud.settings.automaticSync) }
    var wifiOnly by remember { mutableStateOf(cloud.settings.wifiOnly) }
    var chargingOnly by remember { mutableStateOf(cloud.settings.chargingOnly) }
    LaunchedEffect(cloud.settings) {
        clientId = cloud.settings.clientId
        automatic = cloud.settings.automaticSync
        wifiOnly = cloud.settings.wifiOnly
        chargingOnly = cloud.settings.chargingOnly
    }

    AppCard {
        SectionTitle("OneDrive接続")
        Text(
            "Microsoft Entraのアプリ登録で取得したApplication (client) IDを入力します。Client IDは秘密情報ではなく、クライアントシークレットは使用しません。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
            value = clientId,
            onValueChange = { clientId = it.trim().take(64) },
            label = { Text("Application (client) ID") },
            singleLine = true,
            enabled = !cloud.connected && !cloud.isBusy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            modifier = Modifier.fillMaxWidth(),
        )
        SettingsSwitch("24時間ごとの自動同期", automatic) { automatic = it }
        SettingsSwitch("Wi-Fi相当の非従量制通信だけ", wifiOnly) { wifiOnly = it }
        SettingsSwitch("充電中だけ", chargingOnly) { chargingOnly = it }
        Button(
            onClick = {
                onSave(CloudSettings(clientId, automatic, wifiOnly, chargingOnly))
            },
            enabled = !cloud.isBusy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("設定を保存") }

        StatusRow("状態", cloud.connectionLabel())
        if (cloud.accountBindingRequired) {
            Text(
                "別アカウントへの誤送信を防ぐため、現在の端末内履歴をこの接続先へ同期してよいか確認が必要です。",
                color = Color(0xFFFFB74D),
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = onConfirmBinding, enabled = !cloud.isBusy, modifier = Modifier.fillMaxWidth()) {
                Text("このアカウントを同期先に設定")
            }
        }
        if (cloud.connected) {
            OutlinedButton(onClick = onDisconnect, enabled = !cloud.isBusy, modifier = Modifier.fillMaxWidth()) {
                Text("Microsoftアカウントを切断")
            }
            OutlinedButton(
                onClick = onRestoreRequest,
                enabled = !cloud.accountBindingRequired && !cloud.isBusy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("OneDriveから履歴を復元") }
        } else {
            Button(
                onClick = onConnect,
                enabled = cloud.configured && !cloud.isBusy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Microsoftアカウントへ接続") }
        }
        Text(
            "要求権限: Files.ReadWrite.AppFolder。保存先: OneDrive/Apps/<アプリ名>/<年>/<年月>.json。OneDrive全体への権限は要求しません。",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "デバッグ署名ハッシュ: HIk+yPLE+VHsmvAD7o3808aFIC8=",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun SettingsSwitch(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onChecked,
            )
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun HistoryExportDialog(
    onDismiss: () -> Unit,
    onExport: (HistoryExportFormat, HistoryExportRange) -> Unit,
) {
    var preset by remember { mutableStateOf(ExportPreset.THIS_MONTH) }
    var format by remember { mutableStateOf(HistoryExportFormat.MORBIFY) }
    var startText by remember { mutableStateOf(LocalDate.now().withDayOfMonth(1).toString()) }
    var endText by remember { mutableStateOf(LocalDate.now().toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("期間指定JSON出力") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ExportPreset.entries.forEach { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = preset == entry,
                                role = Role.RadioButton,
                                onClick = { preset = entry },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = preset == entry, onClick = null)
                        Text(entry.label)
                    }
                }
                if (preset == ExportPreset.CUSTOM) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startText,
                            onValueChange = { startText = it.take(10) },
                            label = { Text("開始 YYYY-MM-DD") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = endText,
                            onValueChange = { endText = it.take(10) },
                            label = { Text("終了 YYYY-MM-DD") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("形式", fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = format == HistoryExportFormat.MORBIFY,
                            role = Role.RadioButton,
                            onClick = { format = HistoryExportFormat.MORBIFY },
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = format == HistoryExportFormat.MORBIFY,
                        onClick = null,
                    )
                    Text("Morbify形式")
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = format == HistoryExportFormat.SPOTIFY_COMPATIBLE,
                            role = Role.RadioButton,
                            onClick = { format = HistoryExportFormat.SPOTIFY_COMPATIBLE },
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = format == HistoryExportFormat.SPOTIFY_COMPATIBLE,
                        onClick = null,
                    )
                    Text("Spotify互換形式")
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val range = runCatching {
                    when (preset) {
                        ExportPreset.THIS_MONTH -> HistoryExportRange.thisMonth()
                        ExportPreset.LAST_MONTH -> HistoryExportRange.lastMonth()
                        ExportPreset.THIS_YEAR -> HistoryExportRange.thisYear()
                        ExportPreset.LAST_YEAR -> HistoryExportRange.lastYear()
                        ExportPreset.ALL -> HistoryExportRange.all()
                        ExportPreset.CUSTOM -> HistoryExportRange.custom(
                            LocalDate.parse(startText),
                            LocalDate.parse(endText),
                        )
                    }
                }.onFailure { error = "日付を確認してください。終了日は開始日以降です。" }.getOrNull()
                if (range != null) onExport(format, range)
            }) { Text("共有") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } },
    )
}

@Composable
private fun DiagnosticControls(
    state: DiagnosticUiState,
    onStartCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onSnapshot: () -> Unit,
    onExport: () -> Unit,
    onRequestClear: () -> Unit,
) {
    AppCard {
        SectionTitle("診断機能")
        StatusRow("状態", if (state.captureActive) "記録中" else "停止中")
        StatusRow("容量", "${state.eventCount}イベント・${formatBytes(state.logBytes)}")
        Button(
            onClick = if (state.captureActive) onStopCapture else onStartCapture,
            enabled = state.notificationAccessGranted,
            modifier = Modifier.fillMaxWidth(),
            colors = if (state.captureActive) {
                ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            } else {
                ButtonDefaults.buttonColors()
            },
        ) { Text(if (state.captureActive) "診断を停止" else "診断を開始") }
        if (state.captureActive) {
            OutlinedButton(onClick = onSnapshot, modifier = Modifier.fillMaxWidth()) {
                Text("現在の状態を記録")
            }
        }
        OutlinedButton(
            onClick = onExport,
            enabled = state.eventCount > 0,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("診断JSONを共有") }
        TextButton(
            onClick = onRequestClear,
            enabled = state.eventCount > 0 && !state.captureActive,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("診断ログを消去") }
    }
}

@Composable
private fun MessageCard(message: String, error: Boolean, onDismiss: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (error) Color(0xFF3A1112) else Color(0xFF113A25),
        ),
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(message, modifier = Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("閉じる") }
        }
    }
}

@Composable
private fun ErrorCard(error: String, onDismiss: () -> Unit) = MessageCard(error, true, onDismiss)

@Composable
private fun AppCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, Color(0xFF242424)),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun StatusRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.Medium)
    }
}

private fun CloudUiState.connectionLabel(): String = when {
    !configured -> "Client ID未設定"
    !connected -> "未接続"
    accountBindingRequired -> "同期先の確認待ち"
    else -> "接続済み"
}

private fun formatTimestamp(value: Long?): String {
    value ?: return "未実施"
    return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ZoneId.of("Asia/Tokyo"))
        .format(Instant.ofEpochMilli(value))
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "${bytes} B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KiB"
    else -> "%.1f MiB".format(bytes.toDouble() / (1024 * 1024))
}

private enum class AppPage { HOME, SETTINGS }

private enum class ExportPreset(val label: String) {
    THIS_MONTH("今月"),
    LAST_MONTH("先月"),
    THIS_YEAR("今年"),
    LAST_YEAR("昨年"),
    ALL("全期間"),
    CUSTOM("任意の開始日・終了日"),
}
