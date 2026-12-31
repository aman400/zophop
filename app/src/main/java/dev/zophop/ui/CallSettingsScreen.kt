package dev.zophop.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.zophop.ui.p2p.P2pCallTraversalSettingsCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallSettingsScreen(
    viewModel: MainViewModel,
    onOpenCredentials: () -> Unit,
    onBack: () -> Unit,
) {
    val uiState by viewModel.chatSettingsUiState.collectAsState()
    val credentialsState by viewModel.credentials.collectAsState()
    val credentials = credentialsState.orEmpty()
    val context = LocalContext.current

    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Call Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "call_settings_traversal", contentType = "call_traversal_card") {
                P2pCallTraversalSettingsCard(
                    iceEnabled = uiState.p2pCallIceEnabled,
                    stunUrls = uiState.p2pCallStunUrls,
                    turnUrl = uiState.p2pCallTurnUrl,
                    turnUsername = uiState.p2pCallTurnUsername,
                    turnPassword = uiState.p2pCallTurnPassword,
                    forceRelay = uiState.p2pCallForceRelay,
                    wakeNodeId = uiState.p2pCallWakeNodeId,
                    credentials = credentials,
                    onToggleIceEnabled = { viewModel.updateP2pCallIceEnabled(it) },
                    onApplyIceConfig = { stun, turn, user, pass, forceRelay ->
                        viewModel.updateP2pCallIceServers(stun, turn, user, pass, forceRelay)
                        Toast.makeText(context, "Updated voice call STUN/TURN config", Toast.LENGTH_SHORT).show()
                    },
                    onSelectWakeNodeId = { viewModel.updateP2pCallWakeNodeId(it) },
                    isLockEnabled = uiState.lockCredentialsWithBiometric,
                    selectedTurnCredentialId = uiState.p2pCallTurnCredentialId,
                    onSelectTurnCredentialId = { viewModel.updateP2pCallTurnCredentialId(it) },
                    videoQuality = uiState.p2pCallVideoQuality,
                    audioQuality = uiState.p2pCallAudioQuality,
                    onSelectVideoQuality = { viewModel.updateP2pCallQuality(videoQuality = it) },
                    onSelectAudioQuality = { viewModel.updateP2pCallQuality(audioQuality = it) },
                    autoPipOnScreenShare = uiState.p2pCallAutoPipOnScreenShare,
                    onToggleAutoPipOnScreenShare = { viewModel.updateP2pCallAutoPipOnScreenShare(it) },
                    onOpenCredentials = onOpenCredentials,
                )
            }
        }
    }
}
