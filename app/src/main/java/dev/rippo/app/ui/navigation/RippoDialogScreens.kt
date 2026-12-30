package dev.rippo.app.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.rippo.app.domain.filter.BackupImportMode

/**
 * 过滤配置备份与脱敏诊断摘要对话框（原 `PlaceholderScreens.kt` 拆出，包名与签名不变）。
 */
@Composable
fun FilterBackupDialog(
    initialExportJson: String?,
    statusMessage: String?,
    onDismiss: () -> Unit,
    onImport: (String, BackupImportMode) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var jsonText by remember(initialExportJson) { mutableStateOf(initialExportJson.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialExportJson != null) "导出配置 (JSON)" else "导入配置 (JSON)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = jsonText,
                    onValueChange = { jsonText = it },
                    label = { Text("Rippo v1 备份 JSON") },
                    minLines = 5,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_json_input"),
                )
                if (!statusMessage.isNullOrBlank()) {
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (initialExportJson != null) {
                    OutlinedButton(
                        onClick = { clipboard.setText(AnnotatedString(jsonText)) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("复制到剪贴板")
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = { onImport(jsonText, BackupImportMode.MERGE) },
                    enabled = jsonText.isNotBlank(),
                ) {
                    Text("合并导入")
                }
                Button(
                    onClick = { onImport(jsonText, BackupImportMode.REPLACE) },
                    enabled = jsonText.isNotBlank(),
                ) {
                    Text("覆盖导入")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}

@Composable
fun DiagnosticLogDialog(
    summaryText: String,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("脱敏诊断摘要") },
        text = {
            Text(
                text = summaryText,
                style = MaterialTheme.typography.bodySmall,
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    clipboard.setText(AnnotatedString(summaryText))
                    onDismiss()
                },
            ) {
                Text("复制并关闭")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}
