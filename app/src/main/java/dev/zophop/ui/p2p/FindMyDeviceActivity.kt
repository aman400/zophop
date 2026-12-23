package dev.zophop.ui.p2p

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import dev.zophop.p2p.FindMyDeviceAlarmHelper
import kotlinx.coroutines.delay
import java.util.Date
import kotlin.math.sin
import kotlin.time.Duration.Companion.seconds

private val AlarmBackground = Color(0xFF0D0F14)
private val AlarmAccent = Color(0xFFEF4444)
private val AlarmAccentSoft = Color(0xFFF87171)
private val AlarmSurface = Color(0xFF1A1D26)
private val AlarmTextPrimary = Color(0xFFF8FAFC)
private val AlarmTextMuted = Color(0xFF94A3B8)

/**
 * Full-screen alarm-style ringer displayed over the lock screen when a linked companion
 * device triggers Find My Device.
 */
class FindMyDeviceActivity : ComponentActivity() {
    private var intentSourceName by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        configureLockscreenFlags()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        if (!FindMyDeviceAlarmHelper.isRinging) {
            finishAndRemoveTask()
            return
        }

        intentSourceName = intent?.getStringExtra(EXTRA_SOURCE_DEVICE_NAME).orEmpty()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        setContent {
            val isRinging by FindMyDeviceAlarmHelper.isRingingFlow.collectAsState()
            val helperSourceName by FindMyDeviceAlarmHelper.sourceDeviceNameFlow.collectAsState()
            val startedAtMs by FindMyDeviceAlarmHelper.ringingStartedAtMsFlow.collectAsState()
            val displaySource = helperSourceName.ifBlank { intentSourceName }

            LaunchedEffect(isRinging) {
                if (!isRinging) {
                    finishAndRemoveTask()
                }
            }

            MaterialTheme {
                FindMyDeviceRingerScreen(
                    sourceDeviceName = displaySource,
                    startedAtMs = startedAtMs,
                    onStopRinging = ::stopAndClose,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intentSourceName = intent.getStringExtra(EXTRA_SOURCE_DEVICE_NAME).orEmpty()
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent?,
    ): Boolean {
        val isVolumeKey =
            keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        return if (isVolumeKey) {
            stopAndClose()
            true
        } else {
            super.onKeyDown(keyCode, event)
        }
    }

    private fun stopAndClose() {
        FindMyDeviceAlarmHelper.stopRinging(this)
        finishAndRemoveTask()
    }

    private fun configureLockscreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    companion object {
        const val EXTRA_SOURCE_DEVICE_NAME = "extra_source_device_name"

        fun createIntent(
            context: Context,
            sourceDeviceName: String = "",
        ): Intent =
            Intent(context, FindMyDeviceActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_NO_USER_ACTION,
                )
                putExtra(EXTRA_SOURCE_DEVICE_NAME, sourceDeviceName)
            }
    }
}

@Composable
private fun FindMyDeviceRingerScreen(
    sourceDeviceName: String,
    startedAtMs: Long,
    onStopRinging: () -> Unit,
) {
    val context = LocalContext.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1.seconds)
        }
    }

    val clockText =
        remember(nowMs / 30_000L) {
            DateFormat.getTimeFormat(context).format(Date(nowMs))
        }
    val elapsedSec =
        if (startedAtMs > 0L) {
            ((nowMs - startedAtMs) / 1000L).coerceAtLeast(0L)
        } else {
            0L
        }
    val maxSec = FindMyDeviceAlarmHelper.AUTO_STOP_TIMEOUT_MS / 1000L
    val remainingSec = (maxSec - elapsedSec).coerceAtLeast(0L)

    val transition = rememberInfiniteTransition(label = "fmdAlarm")
    val pulseState =
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
            label = "ringWave",
        )
    val shakeState =
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Restart),
            label = "bellShake",
        )

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(AlarmBackground)
                .drawBehind {
                    val glow = 0.24f + 0.10f * sin(pulseState.value * Math.PI * 2.0).toFloat()
                    drawCircle(
                        brush =
                            Brush.radialGradient(
                                colors = listOf(AlarmAccent.copy(alpha = glow), Color.Transparent),
                                center = Offset(size.width / 2f, size.height * 0.42f),
                                radius = size.minDimension * 0.85f,
                            ),
                    )
                }
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
    ) {
        AlarmTopHeader(
            clockText = clockText,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        AlarmCenterBeacon(
            sourceDeviceName = sourceDeviceName,
            elapsedSec = elapsedSec,
            remainingSec = remainingSec,
            pulseState = pulseState,
            shakeState = shakeState,
            modifier = Modifier.align(Alignment.Center),
        )
        AlarmStopFooter(
            onStopRinging = onStopRinging,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun AlarmTopHeader(
    clockText: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(top = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = AlarmAccent.copy(alpha = 0.16f),
            border = BorderStroke(1.dp, AlarmAccent.copy(alpha = 0.4f)),
        ) {
            Text(
                text = "FIND MY DEVICE ALARM",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.4.sp,
                color = AlarmAccentSoft,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
        Text(
            text = clockText,
            fontSize = 44.sp,
            fontWeight = FontWeight.Light,
            color = AlarmTextPrimary,
            fontFamily = FontFamily.SansSerif,
        )
    }
}

@Composable
private fun AlarmCenterBeacon(
    sourceDeviceName: String,
    elapsedSec: Long,
    remainingSec: Long,
    pulseState: State<Float>,
    shakeState: State<Float>,
    modifier: Modifier = Modifier,
) {
    val subtitle =
        if (sourceDeviceName.isNotBlank()) {
            "Ringing from $sourceDeviceName"
        } else {
            "Ringing from your linked companion"
        }
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(210.dp)
                    .drawBehind {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val maxR = size.minDimension / 2f
                        repeat(3) { idx ->
                            val phase = (pulseState.value + idx / 3f) % 1f
                            val radius = maxR * (0.45f + 0.55f * phase)
                            drawCircle(
                                color = AlarmAccent.copy(alpha = (1f - phase) * 0.34f),
                                radius = radius,
                                center = center,
                            )
                        }
                    },
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = CircleShape,
                color = AlarmAccent,
                shadowElevation = 12.dp,
                modifier = Modifier.size(104.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = Color.White,
                        modifier =
                            Modifier
                                .size(50.dp)
                                .graphicsLayer {
                                    rotationZ = sin(shakeState.value * Math.PI * 6.0).toFloat() * 14f
                                },
                    )
                }
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Find My Device",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = AlarmTextPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyLarge,
                color = AlarmTextMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = AlarmSurface,
                border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.12f)),
            ) {
                Text(
                    text = "${formatDuration(elapsedSec)} elapsed  •  auto-stops in ${formatDuration(remainingSec)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = AlarmTextPrimary.copy(alpha = 0.85f),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun AlarmStopFooter(
    onStopRinging: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(
            onClick = onStopRinging,
            shape = RoundedCornerShape(999.dp),
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = AlarmAccent,
                    contentColor = Color.White,
                ),
            modifier = Modifier.fillMaxWidth().height(64.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsOff,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Stop Ringing",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Text(
            text = "Tap Stop Ringing or press a volume button to silence",
            style = MaterialTheme.typography.bodySmall,
            color = AlarmTextMuted,
            textAlign = TextAlign.Center,
        )
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val mins = totalSeconds / 60L
    val secs = totalSeconds % 60L
    return "%d:%02d".format(mins, secs)
}
