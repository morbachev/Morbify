package com.morbify.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.morbify.app.cloud.CloudSyncRuntime
import com.morbify.app.diagnostics.DiagnosticRepository
import com.morbify.app.diagnostics.SpotifyNotificationListenerService
import com.morbify.app.history.PlaybackHistoryRuntime
import com.morbify.app.history.export.HistoryExportFormat
import com.morbify.app.history.export.HistoryExportRange
import com.morbify.app.ui.MorbifyDiagnosticScreen
import com.morbify.app.ui.theme.MorbifyTheme
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MorbifyTheme {
                MorbifyDiagnosticScreen(
                    stateFlow = DiagnosticRepository.state,
                    historyStateFlow = PlaybackHistoryRuntime.state,
                    cloudStateFlow = CloudSyncRuntime.state,
                    onOpenNotificationAccess = ::openNotificationAccess,
                    onReconnect = {
                        SpotifyNotificationListenerService.requestReconnect(this)
                    },
                    onStartCapture = {
                        DiagnosticRepository.startCapture()
                        SpotifyNotificationListenerService.requestSnapshot()
                    },
                    onStopCapture = DiagnosticRepository::stopCapture,
                    onSnapshot = SpotifyNotificationListenerService::requestSnapshot,
                    onExportDiagnostic = ::shareDiagnosticLog,
                    onExportHistory = ::exportAndShareHistory,
                    onClearDiagnostic = DiagnosticRepository::clearLog,
                    onDismissDiagnosticError = DiagnosticRepository::clearError,
                    onDismissHistoryError = PlaybackHistoryRuntime::clearError,
                    onSaveCloudSettings = CloudSyncRuntime::saveSettings,
                    onConnectOneDrive = { CloudSyncRuntime.connect(this) },
                    onConfirmAccountBinding = CloudSyncRuntime::confirmAccountBinding,
                    onDisconnectOneDrive = CloudSyncRuntime::disconnect,
                    onManualSync = CloudSyncRuntime::manualSync,
                    onRecheckConflicts = CloudSyncRuntime::recheckConflicts,
                    onRestore = CloudSyncRuntime::restore,
                    onDismissCloudMessage = CloudSyncRuntime::clearMessage,
                    onCopyAuthDiagnostic = ::copyAuthenticationDiagnostic,
                    onCopySyncDiagnostic = ::copySyncDiagnostic,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        DiagnosticRepository.refreshNotificationAccess()
    }

    private fun openNotificationAccess() {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    private fun copyAuthenticationDiagnostic() {
        val report = CloudSyncRuntime.safeAuthenticationDiagnosticReport()
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Morbify authentication diagnostic", report))
        Toast.makeText(this, "個人情報を含まない認証診断をコピーしました", Toast.LENGTH_SHORT).show()
    }

    private fun copySyncDiagnostic() {
        val report = CloudSyncRuntime.safeSyncDiagnosticReport()
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Morbify sync diagnostic", report))
        Toast.makeText(this, "個人情報を含まない同期診断をコピーしました", Toast.LENGTH_SHORT).show()
    }

    private fun shareDiagnosticLog() {
        runCatching {
            val export = DiagnosticRepository.createExport()
            shareJsonFile(export, DiagnosticRepository.exportAuthority(), "診断ログを共有")
        }.onFailure { exception ->
            DiagnosticRepository.reportError(
                "診断ログの共有に失敗しました: ${exception.javaClass.simpleName}",
                recordInCapture = false,
            )
        }
    }

    private fun exportAndShareHistory(format: HistoryExportFormat, range: HistoryExportRange) {
        lifecycleScope.launch {
            runCatching {
                val export = PlaybackHistoryRuntime.export(format, range)
                if (export.recordCount == 0) {
                    PlaybackHistoryRuntime.reportError("${range.label}に確定済み履歴はありません")
                    return@runCatching
                }
                shareJsonFile(
                    file = export.file,
                    authority = PlaybackHistoryRuntime.exportAuthority(),
                    chooserTitle = if (format == HistoryExportFormat.MORBIFY) {
                        "Morbify履歴JSONを共有"
                    } else {
                        "Spotify互換履歴JSONを共有"
                    },
                )
            }.onFailure { exception ->
                PlaybackHistoryRuntime.reportError(
                    "履歴JSONの出力に失敗しました: ${exception.javaClass.simpleName}",
                )
            }
        }
    }

    private fun shareJsonFile(file: File, authority: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(this, authority, file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(shareIntent, chooserTitle))
    }
}
