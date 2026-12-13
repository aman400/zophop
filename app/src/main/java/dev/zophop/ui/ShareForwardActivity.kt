package dev.zophop.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import dagger.hilt.android.AndroidEntryPoint
import dev.zophop.core.ui.ZopHopTheme
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.feature.chat.domain.ChatsViewModel

@AndroidEntryPoint
class ShareForwardActivity : ComponentActivity() {
    private val chatsViewModel: ChatsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val forwardedMessageIds =
            if (intent?.action == ACTION_FORWARD) {
                intent.getStringArrayListExtra(EXTRA_MESSAGE_IDS).orEmpty()
            } else {
                emptyList()
            }

        if (forwardedMessageIds.isEmpty()) {
            Toast.makeText(this, "No messages to forward", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setContent {
            ZopHopTheme {
                ShareTargetPickerScreen(
                    uris = emptyList(),
                    text = "",
                    isForwardAction = true,
                    forwardedMessageIds = forwardedMessageIds,
                    initialShortcutId = "",
                    chatsViewModel = chatsViewModel,
                    onDismiss = { finish() },
                    onShareComplete = { selectedTargets ->
                        if (selectedTargets.size == 1) {
                            val target = selectedTargets.first()
                            val chatIntent =
                                Intent(this, MainActivity::class.java).apply {
                                    putExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_ID, target.chatId)
                                    putExtra(ChatNotificationHelper.EXTRA_OPEN_CHAT_TITLE, target.displayName)
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                }
                            startActivity(chatIntent)
                        } else {
                            Toast.makeText(this, "Forwarded to ${selectedTargets.size} chats", Toast.LENGTH_SHORT).show()
                        }
                        finish()
                    },
                )
            }
        }
    }

    companion object {
        const val ACTION_FORWARD = "dev.zophop.ACTION_FORWARD"
        const val EXTRA_MESSAGE_IDS = "message_ids"
    }
}
