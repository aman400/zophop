package dev.zophop.ui.p2p

import android.widget.Toast
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.zophop.core.ui.components.BiometricAuthHelper

@Suppress("LongParameterList")
@Composable
internal fun ProtectedRelaySecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visibilityContentDescription: String,
    isLockEnabled: Boolean,
    unlockTitle: String,
    unlockSubtitle: String,
    modifier: Modifier = Modifier,
    fieldTestTag: String? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var secretVisible by remember { mutableStateOf(false) }
    val textFieldState = rememberTextFieldState(value)
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    var lastEmittedValue by remember { mutableStateOf(value) }

    LaunchedEffect(value) {
        if (value != lastEmittedValue && textFieldState.text.toString() != value) {
            lastEmittedValue = value
            textFieldState.setTextAndPlaceCursorAtEnd(value)
        }
    }

    LaunchedEffect(isLockEnabled) {
        if (isLockEnabled) {
            secretVisible = false
        }
    }

    DisposableEffect(lifecycleOwner, isLockEnabled) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (isLockEnabled && event == Lifecycle.Event.ON_STOP) {
                    secretVisible = false
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }
            .collect { updated ->
                lastEmittedValue = updated
                if (updated != currentValue) {
                    currentOnValueChange(updated)
                }
            }
    }

    val fieldModifier =
        if (fieldTestTag.isNullOrBlank()) {
            modifier
        } else {
            modifier.testTag(fieldTestTag)
        }

    OutlinedSecureTextField(
        state = textFieldState,
        label = { Text(label) },
        modifier = fieldModifier,
        textObfuscationMode =
            if (secretVisible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
            ),
        trailingIcon = {
            IconButton(
                onClick = {
                    if (secretVisible) {
                        secretVisible = false
                    } else if (isLockEnabled) {
                        BiometricAuthHelper.requestBiometricUnlock(
                            context = context,
                            title = unlockTitle,
                            subtitle = unlockSubtitle,
                            onSuccess = { secretVisible = true },
                            onError = { message ->
                                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                            },
                        )
                    } else {
                        secretVisible = true
                    }
                },
            ) {
                Icon(
                    imageVector = if (secretVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    contentDescription = visibilityContentDescription,
                )
            }
        },
    )
}
