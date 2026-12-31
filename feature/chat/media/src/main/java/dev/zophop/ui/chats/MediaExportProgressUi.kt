package dev.zophop.ui.chats

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.components.WavyLinearProgressIndicator
import dev.zophop.data.ChatMediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class MediaExternalExportState(
    val title: String,
    val fileName: String,
    val bytesRead: Long = 0L,
    val totalBytes: Long = 0L,
) {
    val progress: Float?
        get() = if (totalBytes > 0L) (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
}

@Stable
class MediaExternalActionLauncher(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    var activeState by mutableStateOf<MediaExternalExportState?>(null)
        private set

    private var activeJob: Job? = null
    private var activeCancelFlag: AtomicBoolean? = null

    fun openExternally(
        mediaId: String,
        fileName: String,
        mimeType: String,
    ) {
        launchExport(
            title = "Preparing to open…",
            mediaId = mediaId,
            fileName = fileName,
            onReady = { exported ->
                ChatAttachmentHelper.openExportedFileWithSystemViewer(
                    context = context,
                    exported = exported,
                    fileName = fileName,
                    mimeType = mimeType,
                )
            },
        )
    }

    fun shareExternally(
        mediaId: String,
        fileName: String,
        mimeType: String,
    ) {
        launchExport(
            title = "Preparing to share…",
            mediaId = mediaId,
            fileName = fileName,
            onReady = { exported ->
                ChatAttachmentHelper.shareExportedFile(
                    context = context,
                    exported = exported,
                    fileName = fileName,
                    mimeType = mimeType,
                )
            },
        )
    }

    fun cancel() {
        activeCancelFlag?.set(true)
        activeCancelFlag = null
        activeJob?.cancel()
        activeJob = null
        activeState = null
    }

    private fun launchExport(
        title: String,
        mediaId: String,
        fileName: String,
        onReady: (File) -> Unit,
    ) {
        if (activeJob?.isActive == true) {
            cancel()
        }
        val cancelFlag = AtomicBoolean(false)
        activeCancelFlag = cancelFlag
        val displayName = fileName.ifBlank { mediaId.ifBlank { "Attachment" } }
        activeState = MediaExternalExportState(title = title, fileName = displayName)
        activeJob =
            scope.launch {
                try {
                    val exported =
                        withContext(Dispatchers.IO) {
                            ChatMediaStore.exportDecryptedToShareCacheWithProgress(
                                context = context,
                                mediaId = mediaId,
                                fileName = fileName,
                                isCancelled = { cancelFlag.get() },
                                onProgress = { read, total ->
                                    if (!cancelFlag.get()) {
                                        scope.launch(Dispatchers.Main) {
                                            if (!cancelFlag.get() && activeCancelFlag === cancelFlag) {
                                                activeState =
                                                    MediaExternalExportState(
                                                        title = title,
                                                        fileName = displayName,
                                                        bytesRead = read,
                                                        totalBytes = total,
                                                    )
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    activeState = null
                    if (cancelFlag.get()) return@launch
                    if (exported == null) {
                        Toast.makeText(context, "Attachment unavailable on device", Toast.LENGTH_SHORT).show()
                    } else {
                        onReady(exported)
                    }
                } catch (_: CancellationException) {
                    cancelFlag.set(true)
                    activeState = null
                }
            }
    }
}

@Composable
fun rememberMediaExternalActionLauncher(): MediaExternalActionLauncher {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = remember(context, scope) { MediaExternalActionLauncher(context, scope) }
    launcher.activeState?.let { state ->
        MediaExportProgressDialog(
            state = state,
            onCancel = { launcher.cancel() },
        )
    }
    return launcher
}

@Composable
fun MediaExportProgressDialog(
    state: MediaExternalExportState,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(
                state.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    state.fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val p = state.progress
                if (p != null) {
                    WavyLinearProgressIndicator(
                        progress = { p },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "${formatExportBytes(state.bytesRead)} / ${formatExportBytes(state.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "${(p * 100).toInt().coerceIn(0, 100)}%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                } else {
                    WavyLinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("Cancel")
            }
        },
    )
}

private fun formatExportBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.1f KB", bytes / kb)
        else -> "$bytes B"
    }
}
