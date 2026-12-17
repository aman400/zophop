package dev.zophop.feature.location.engine

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.data.AppSettings
import dev.zophop.data.LiveLocationMode
import dev.zophop.data.LiveLocationPolicyStatus
import dev.zophop.data.PeerLocationPolicyRepository
import dev.zophop.data.PeerLocationSharePolicy
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.model.AppJson
import dev.zophop.feature.location.permission.LocationPermissionHelper
import dev.zophop.feature.location.service.LiveLocationForegroundService
import dev.zophop.feature.location.state.LiveLocationState
import dev.zophop.feature.location.state.LiveLocationStateStore
import dev.zophop.feature.location.worker.LongTermLocationWorker
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pLiveLocationControlPayload
import dev.zophop.plugin.p2p.P2pLiveLocationUpdatePayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LiveLocationCoordinator
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val settingsRepository: SettingsRepository,
        private val policyRepository: PeerLocationPolicyRepository,
        private val stateStore: LiveLocationStateStore,
        private val transport: LiveLocationTransport,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private val requestCooldownMap = ConcurrentHashMap<String, Long>()
        private val outboundMissingRequestMap = ConcurrentHashMap<String, Long>()
        private val watchLeaseMap = ConcurrentHashMap<String, Long>() // peerId -> leaseExpiresAtMs
        private var watchJob: Job? = null
        private var timedExpiryJob: Job? = null

        @Volatile
        private var passiveListener: LocationListener? = null

        private val _permissionWarningState = MutableStateFlow(PermissionWarningState())
        val permissionWarningState: StateFlow<PermissionWarningState> = _permissionWarningState.asStateFlow()

        data class PermissionWarningState(
            val timedRevoked: Boolean = false,
            val backgroundMissingForAlways: Boolean = false,
            val foregroundMissingForAlways: Boolean = false,
        ) {
            val hasAnyWarning: Boolean
                get() = timedRevoked || backgroundMissingForAlways || foregroundMissingForAlways
        }

        val policies: StateFlow<Map<String, PeerLocationSharePolicy>>
            get() = policyRepository.policies

        val liveSessions: StateFlow<Map<String, LiveLocationState>>
            get() = stateStore.sessions

        init {
            hydrateOutgoingPoliciesToStateStore()
            scope.launch {
                stateStore.hydrateFromAnchorMessages()
            }
        }

        private fun hydrateOutgoingPoliciesToStateStore() {
            val nowMs = System.currentTimeMillis()
            policyRepository.getAllPolicies().values
                .filter { it.isActiveNow(nowMs) && it.sessionId.isNotBlank() }
                .forEach { policy ->
                    stateStore.seedIfMissing(
                        LiveLocationState(
                            sessionId = policy.sessionId,
                            chatId = policy.chatId,
                            peerId = policy.peerId,
                            isOutgoing = true,
                            mode = policy.mode,
                            isActive = true,
                            isApproximate = policy.isApproximate,
                            latitude = policy.lastSentLat,
                            longitude = policy.lastSentLng,
                            updatedAtMs = policy.lastSentAtMs.takeIf { it > 0L } ?: nowMs,
                            expiresAtMs = policy.expiresAtMs,
                            status = policy.status,
                        ),
                    )
                }
        }

        suspend fun startTimedSharing(
            peerId: String,
            chatId: String,
            durationMs: Long,
            isApproximate: Boolean,
        ): Result<String> {
            if (!LocationPermissionHelper.hasForegroundLocationPermission(context)) {
                return Result.failure(SecurityException("Location permission not granted"))
            }
            val nowMs = System.currentTimeMillis()
            val expiresAtMs = nowMs + durationMs.coerceAtLeast(60_000L)
            val sessionId = "live_${UUID.randomUUID()}"

            val initialFix = LocationProviderHelper.fetchFreshFix(context, requireBackground = false)
            val (lat, lng, acc) =
                if (initialFix != null) {
                    LiveLocationGeoUtils.applyPrecision(
                        initialFix.latitude,
                        initialFix.longitude,
                        initialFix.accuracyMeters,
                        isApproximate,
                    )
                } else {
                    Triple(0.0, 0.0, 0f)
                }

            val policy =
                PeerLocationSharePolicy(
                    peerId = peerId,
                    chatId = chatId,
                    mode = LiveLocationMode.TIMED,
                    isApproximate = isApproximate,
                    expiresAtMs = expiresAtMs,
                    sessionId = sessionId,
                    lastSentLat = lat,
                    lastSentLng = lng,
                    lastSentAtMs = if (initialFix != null) nowMs else 0L,
                    status = LiveLocationPolicyStatus.ACTIVE,
                )
            policyRepository.upsertPolicy(policy)

            stateStore.upsertAndPersist(
                LiveLocationState(
                    sessionId = sessionId,
                    chatId = chatId,
                    peerId = peerId,
                    isOutgoing = true,
                    mode = LiveLocationMode.TIMED,
                    isActive = true,
                    isApproximate = isApproximate,
                    latitude = lat,
                    longitude = lng,
                    accuracyMeters = acc,
                    bearingDegrees = initialFix?.bearingDegrees ?: -1f,
                    speedMps = initialFix?.speedMps ?: -1f,
                    updatedAtMs = nowMs,
                    expiresAtMs = expiresAtMs,
                    status = LiveLocationPolicyStatus.ACTIVE,
                ),
                forcePersist = true,
            )

            transport.createAndSendLiveLocationAnchorMessage(
                peerId = peerId,
                chatId = chatId,
                sessionId = sessionId,
                mode = LiveLocationMode.TIMED,
                expiresAtMs = expiresAtMs,
                isApproximate = isApproximate,
                latitude = lat,
                longitude = lng,
                accuracyMeters = acc,
            )

            startForegroundServiceIfNeeded()
            scheduleTimedExpiryCheck()
            return Result.success(sessionId)
        }

        suspend fun stopTimedSharing(
            peerId: String,
            reason: String = "USER_STOPPED",
        ) {
            val policy = policyRepository.getPolicy(peerId)
            val sessionId = policy?.sessionId.orEmpty()
            if (policy?.mode == LiveLocationMode.TIMED) {
                policyRepository.removePolicy(peerId)
            }
            if (sessionId.isNotBlank()) {
                stateStore.markStopped(
                    sessionId = sessionId,
                    chatId = policy?.chatId?.ifBlank { "p2p:$peerId" } ?: "p2p:$peerId",
                    peerId = peerId,
                )
                transport.sendLiveLocationControl(
                    peerId = peerId,
                    topic = P2pConstants.LIVE_LOCATION_STOP_TOPIC,
                    payload =
                        P2pLiveLocationControlPayload(
                            sessionId = sessionId,
                            chatId = policy?.chatId?.ifBlank { "p2p:$peerId" } ?: "p2p:$peerId",
                            action = "STOP",
                            reason = reason,
                        ),
                )
            }
            stopForegroundServiceIfNoActiveTimed()
        }

        suspend fun stopAllTimedSharing(reason: String = "USER_STOPPED") {
            val timedPeers =
                policyRepository.getAllPolicies().values.filter { it.mode == LiveLocationMode.TIMED }
            timedPeers.forEach { stopTimedSharing(it.peerId, reason) }
        }

        suspend fun setAlwaysSharingPolicy(
            peerId: String,
            chatId: String,
            enabled: Boolean,
            isApproximate: Boolean,
            sendAnchorMessage: Boolean = false,
        ) {
            val existing = policyRepository.getPolicy(peerId)
            if (!enabled) {
                val oldSessionId = existing?.sessionId.orEmpty()
                policyRepository.removePolicy(peerId)
                if (oldSessionId.isNotBlank()) {
                    stateStore.markStopped(oldSessionId)
                    transport.sendLiveLocationControl(
                        peerId = peerId,
                        topic = P2pConstants.LIVE_LOCATION_STOP_TOPIC,
                        payload =
                            P2pLiveLocationControlPayload(
                                sessionId = oldSessionId,
                                chatId = chatId,
                                action = "STOP",
                                reason = "ALWAYS_DISABLED",
                            ),
                    )
                }
                syncBackgroundEngines()
                return
            }

            val hasBg = LocationPermissionHelper.hasBackgroundLocationPermission(context)
            val hasFg = LocationPermissionHelper.hasForegroundLocationPermission(context)
            val status =
                when {
                    !hasFg -> LiveLocationPolicyStatus.PAUSED_PERMISSION_REVOKED
                    !hasBg -> LiveLocationPolicyStatus.BACKGROUND_PERMISSION_MISSING
                    else -> LiveLocationPolicyStatus.ACTIVE
                }
            val sessionId =
                existing?.sessionId?.takeIf { it.isNotBlank() && existing.mode == LiveLocationMode.ALWAYS }
                    ?: "always_${UUID.randomUUID()}"
            val nowMs = System.currentTimeMillis()
            val fix =
                if (hasFg) LocationProviderHelper.fetchFreshFix(context, requireBackground = false) else null
            val (lat, lng, acc) =
                if (fix != null) {
                    LiveLocationGeoUtils.applyPrecision(
                        fix.latitude,
                        fix.longitude,
                        fix.accuracyMeters,
                        isApproximate,
                    )
                } else {
                    Triple(existing?.lastSentLat ?: 0.0, existing?.lastSentLng ?: 0.0, 0f)
                }

            val updated =
                PeerLocationSharePolicy(
                    peerId = peerId,
                    chatId = chatId,
                    mode = LiveLocationMode.ALWAYS,
                    isApproximate = isApproximate,
                    expiresAtMs = 0L,
                    sessionId = sessionId,
                    lastSentLat = lat,
                    lastSentLng = lng,
                    lastSentAtMs = if (fix != null) nowMs else existing?.lastSentAtMs ?: 0L,
                    lastAccessedAtMs = existing?.lastAccessedAtMs ?: 0L,
                    status = status,
                )
            policyRepository.upsertPolicy(updated)

            if (sendAnchorMessage) {
                stateStore.upsertAndPersist(
                    LiveLocationState(
                        sessionId = sessionId,
                        chatId = chatId,
                        peerId = peerId,
                        isOutgoing = true,
                        mode = LiveLocationMode.ALWAYS,
                        isActive = true,
                        isApproximate = isApproximate,
                        latitude = lat,
                        longitude = lng,
                        accuracyMeters = acc,
                        bearingDegrees = fix?.bearingDegrees ?: -1f,
                        speedMps = fix?.speedMps ?: -1f,
                        updatedAtMs = nowMs,
                        expiresAtMs = 0L,
                        status = status,
                    ),
                    forcePersist = true,
                )
                transport.createAndSendLiveLocationAnchorMessage(
                    peerId = peerId,
                    chatId = chatId,
                    sessionId = sessionId,
                    mode = LiveLocationMode.ALWAYS,
                    expiresAtMs = 0L,
                    isApproximate = isApproximate,
                    latitude = lat,
                    longitude = lng,
                    accuracyMeters = acc,
                )
            } else if (fix != null && status == LiveLocationPolicyStatus.ACTIVE) {
                sendLocationFixToPeer(updated, fix)
            }

            syncBackgroundEngines()
        }

        fun hasActiveOutgoingShareForPeer(peerId: String): Boolean {
            if (peerId.isBlank()) return false
            return policyRepository.getPolicy(peerId)?.isActiveNow() == true
        }

        fun requestPeerLocationIfMissing(peerId: String) {
            if (peerId.isBlank()) return
            val hasIncoming =
                stateStore.sessions.value.values.any {
                    !it.isOutgoing && it.peerId.equals(peerId, ignoreCase = true) && it.isEffectivelyActive()
                }
            if (hasIncoming) return
            val nowMs = System.currentTimeMillis()
            val lastReq = outboundMissingRequestMap[peerId] ?: 0L
            if (nowMs - lastReq < MISSING_REQUEST_COOLDOWN_MS) return
            outboundMissingRequestMap[peerId] = nowMs
            scope.launch {
                requestPeerLocation(
                    peerId = peerId,
                    chatId = "p2p:$peerId",
                    sessionId = "",
                )
            }
        }

        suspend fun requestPeerLocation(
            peerId: String,
            chatId: String,
            sessionId: String,
        ) {
            transport.sendLiveLocationControl(
                peerId = peerId,
                topic = P2pConstants.LIVE_LOCATION_REQUEST_TOPIC,
                payload =
                    P2pLiveLocationControlPayload(
                        sessionId = sessionId,
                        chatId = chatId,
                        action = "REQUEST",
                    ),
            )
        }

        suspend fun sendWatchHeartbeat(
            peerId: String,
            chatId: String,
            sessionId: String,
            isStart: Boolean,
        ) {
            transport.sendLiveLocationControl(
                peerId = peerId,
                topic = P2pConstants.LIVE_LOCATION_WATCH_TOPIC,
                payload =
                    P2pLiveLocationControlPayload(
                        sessionId = sessionId,
                        chatId = chatId,
                        action = if (isStart) "WATCH_START" else "WATCH_HEARTBEAT",
                        leaseDurationMs = WATCH_LEASE_DURATION_MS,
                    ),
            )
        }

        suspend fun sendWatchStop(
            peerId: String,
            chatId: String,
            sessionId: String,
        ) {
            transport.sendLiveLocationControl(
                peerId = peerId,
                topic = P2pConstants.LIVE_LOCATION_WATCH_TOPIC,
                payload =
                    P2pLiveLocationControlPayload(
                        sessionId = sessionId,
                        chatId = chatId,
                        action = "WATCH_STOP",
                        leaseDurationMs = 0L,
                    ),
            )
        }

        fun handleInboundLocationSignal(
            peerId: String,
            topic: String,
            body: String,
        ) {
            scope.launch {
                when {
                    topic.equals(P2pConstants.LIVE_LOCATION_UPDATE_TOPIC, ignoreCase = true) -> {
                        val payload =
                            runCatching { AppJson.decodeFromString<P2pLiveLocationUpdatePayload>(body) }.getOrNull()
                                ?: return@launch
                        val chatId = payload.chatId.ifBlank { "p2p:$peerId" }
                        stateStore.upsertAndPersist(
                            LiveLocationState(
                                sessionId = payload.sessionId,
                                chatId = chatId,
                                peerId = peerId,
                                isOutgoing = false,
                                mode = payload.mode.ifBlank { LiveLocationMode.TIMED },
                                isActive = true,
                                isApproximate = payload.isApproximate,
                                latitude = payload.latitude,
                                longitude = payload.longitude,
                                accuracyMeters = payload.accuracyMeters,
                                bearingDegrees = payload.bearingDegrees,
                                speedMps = payload.speedMps,
                                updatedAtMs = payload.timestampMs,
                                expiresAtMs = payload.expiresAtMs,
                                status = LiveLocationPolicyStatus.ACTIVE,
                            ),
                        )
                    }

                    topic.equals(P2pConstants.LIVE_LOCATION_STOP_TOPIC, ignoreCase = true) -> {
                        val payload =
                            runCatching { AppJson.decodeFromString<P2pLiveLocationControlPayload>(body) }.getOrNull()
                                ?: return@launch
                        if (payload.sessionId.isNotBlank()) {
                            stateStore.markStopped(
                                sessionId = payload.sessionId,
                                stoppedAtMs = payload.timestampMs,
                                chatId = payload.chatId.ifBlank { "p2p:$peerId" },
                                peerId = peerId,
                            )
                        }
                    }

                    topic.equals(P2pConstants.LIVE_LOCATION_REQUEST_TOPIC, ignoreCase = true) -> {
                        withLocationWakeLock {
                            handleInboundLocationRequest(peerId)
                        }
                    }

                    topic.equals(P2pConstants.LIVE_LOCATION_WATCH_TOPIC, ignoreCase = true) -> {
                        val payload =
                            runCatching { AppJson.decodeFromString<P2pLiveLocationControlPayload>(body) }.getOrNull()
                                ?: return@launch
                        withLocationWakeLock {
                            handleInboundWatchLease(peerId, payload)
                        }
                    }
                }
            }
        }

        @SuppressLint("WakelockTimeout")
        private suspend fun withLocationWakeLock(block: suspend () -> Unit) {
            val powerManager = context.getSystemService(PowerManager::class.java)
            val wakeLock =
                runCatching {
                    powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZopHop:LiveLocationWakeLock")
                }.getOrNull()
            runCatching { wakeLock?.acquire(25_000L) }
            try {
                block()
            } finally {
                runCatching {
                    if (wakeLock?.isHeld == true) {
                        wakeLock.release()
                    }
                }
            }
        }

        private suspend fun fetchFreshFixOrCachedFallback(
            policy: PeerLocationSharePolicy,
            requireBackground: Boolean,
        ): LocationFix? =
            LocationProviderHelper.fetchFreshFix(context, requireBackground = requireBackground)
                ?: if (policy.lastSentAtMs > 0L && (policy.lastSentLat != 0.0 || policy.lastSentLng != 0.0)) {
                    LocationFix(
                        latitude = policy.lastSentLat,
                        longitude = policy.lastSentLng,
                        accuracyMeters = 0f,
                        bearingDegrees = -1f,
                        speedMps = -1f,
                        timestampMs = policy.lastSentAtMs,
                    )
                } else {
                    null
                }

        private suspend fun handleInboundLocationRequest(peerId: String) {
            val policy = policyRepository.getPolicy(peerId)
            val nowMs = System.currentTimeMillis()
            val lastReq = requestCooldownMap[peerId] ?: 0L
            if (policy != null && policy.isActiveNow() && nowMs - lastReq >= REQUEST_COOLDOWN_MS) {
                requestCooldownMap[peerId] = nowMs
                val requireBg = policy.mode == LiveLocationMode.ALWAYS
                val hasFg = LocationPermissionHelper.hasForegroundLocationPermission(context)
                val hasBg = LocationPermissionHelper.hasBackgroundLocationPermission(context)
                if (!hasFg) {
                    evaluatePermissionsAndUpdateState(notifyIfRevoked = true)
                    return
                }
                if (requireBg && !hasBg) {
                    evaluatePermissionsAndUpdateState(notifyIfRevoked = true)
                }
                val fix = fetchFreshFixOrCachedFallback(policy, requireBackground = requireBg && hasBg)
                if (fix != null) {
                    policyRepository.upsertPolicy(policy.copy(lastAccessedAtMs = nowMs))
                    sendLocationFixToPeer(policy, fix)
                }
            }
        }

        private suspend fun handleInboundWatchLease(
            peerId: String,
            payload: P2pLiveLocationControlPayload,
        ) {
            val policy = policyRepository.getPolicy(peerId) ?: return
            if (!policy.isActiveNow()) return
            if (payload.action.equals("WATCH_STOP", ignoreCase = true)) {
                watchLeaseMap.remove(peerId)
                if (watchLeaseMap.isEmpty()) {
                    watchJob?.cancel()
                    watchJob = null
                }
                return
            }
            val leaseMs = payload.leaseDurationMs.coerceIn(10_000L, WATCH_LEASE_DURATION_MS)
            watchLeaseMap[peerId] = System.currentTimeMillis() + leaseMs
            policyRepository.upsertPolicy(policy.copy(lastAccessedAtMs = System.currentTimeMillis()))
            ensureWatchLoopRunning()
        }

        private fun ensureWatchLoopRunning() {
            if (watchJob?.isActive == true) return
            watchJob =
                scope.launch {
                    while (watchLeaseMap.isNotEmpty()) {
                        val now = System.currentTimeMillis()
                        val expiredPeers = watchLeaseMap.filterValues { it <= now }.keys
                        expiredPeers.forEach { watchLeaseMap.remove(it) }
                        if (watchLeaseMap.isEmpty()) break

                        val activePolicies =
                            watchLeaseMap.keys.mapNotNull { policyRepository.getPolicy(it) }
                                .filter { it.isActiveNow(now) }
                        if (activePolicies.isNotEmpty()) {
                            val requireBg = activePolicies.any { it.mode == LiveLocationMode.ALWAYS }
                            val hasFg = LocationPermissionHelper.hasForegroundLocationPermission(context)
                            val hasBg = LocationPermissionHelper.hasBackgroundLocationPermission(context)
                            if (!hasFg) {
                                evaluatePermissionsAndUpdateState(notifyIfRevoked = true)
                            } else {
                                if (requireBg && !hasBg) {
                                    evaluatePermissionsAndUpdateState(notifyIfRevoked = true)
                                }
                                val effectiveRequireBg = requireBg && hasBg
                                val fix = LocationProviderHelper.fetchFreshFix(context, requireBackground = effectiveRequireBg)
                                if (fix != null) {
                                    activePolicies.forEach { sendLocationFixToPeer(it, fix) }
                                } else {
                                    activePolicies.forEach { policy ->
                                        fetchFreshFixOrCachedFallback(policy, effectiveRequireBg)?.let { fallback ->
                                            sendLocationFixToPeer(policy, fallback)
                                        }
                                    }
                                }
                            }
                        }
                        delay(WATCH_POLL_INTERVAL_MS)
                    }
                }
        }

        suspend fun broadcastTimedFix(fix: LocationFix) {
            val now = System.currentTimeMillis()
            val timedPolicies =
                policyRepository.getAllPolicies().values.filter {
                    it.mode == LiveLocationMode.TIMED && it.isActiveNow(now)
                }
            if (timedPolicies.isEmpty()) {
                stopForegroundServiceIfNoActiveTimed()
                return
            }
            timedPolicies.forEach { policy ->
                sendLocationFixToPeer(policy, fix)
            }
        }

        suspend fun sendLocationFixToPeer(
            policy: PeerLocationSharePolicy,
            fix: LocationFix,
        ) {
            val (lat, lng, acc) =
                LiveLocationGeoUtils.applyPrecision(
                    fix.latitude,
                    fix.longitude,
                    fix.accuracyMeters,
                    policy.isApproximate,
                )
            val nowMs = System.currentTimeMillis()
            val resolvedChatId = policy.chatId.ifBlank { "p2p:${policy.peerId}" }
            val payload =
                P2pLiveLocationUpdatePayload(
                    sessionId = policy.sessionId,
                    chatId = resolvedChatId,
                    latitude = lat,
                    longitude = lng,
                    accuracyMeters = acc,
                    bearingDegrees = fix.bearingDegrees,
                    speedMps = fix.speedMps,
                    timestampMs = nowMs,
                    expiresAtMs = policy.expiresAtMs,
                    mode = policy.mode,
                    isApproximate = policy.isApproximate,
                )
            withTimeoutOrNull(12_000L) {
                transport.sendLiveLocationUpdate(policy.peerId, payload)
            }
            policyRepository.upsertPolicy(
                policy.copy(
                    lastSentLat = lat,
                    lastSentLng = lng,
                    lastSentAtMs = nowMs,
                    status = LiveLocationPolicyStatus.ACTIVE,
                ),
            )
            stateStore.upsertAndPersist(
                LiveLocationState(
                    sessionId = policy.sessionId,
                    chatId = resolvedChatId,
                    peerId = policy.peerId,
                    isOutgoing = true,
                    mode = policy.mode,
                    isActive = true,
                    isApproximate = policy.isApproximate,
                    latitude = lat,
                    longitude = lng,
                    accuracyMeters = acc,
                    bearingDegrees = fix.bearingDegrees,
                    speedMps = fix.speedMps,
                    updatedAtMs = nowMs,
                    expiresAtMs = policy.expiresAtMs,
                    status = LiveLocationPolicyStatus.ACTIVE,
                ),
            )
        }

        fun onAppResume() {
            scope.launch {
                val restored = evaluatePermissionsAndUpdateState(notifyIfRevoked = false)
                if (restored) {
                    val now = System.currentTimeMillis()
                    val hasUnexpiredTimed =
                        policyRepository.getAllPolicies().values.any {
                            it.mode == LiveLocationMode.TIMED && it.isActiveNow(now)
                        }
                    if (hasUnexpiredTimed) {
                        startForegroundServiceIfNeeded()
                        scheduleTimedExpiryCheck()
                    }
                }
                syncBackgroundEngines()
            }
        }

        fun onRuntimeSecurityException(isBackground: Boolean) {
            scope.launch {
                evaluatePermissionsAndUpdateState(notifyIfRevoked = true, forceBackgroundCheck = isBackground)
                syncBackgroundEngines()
            }
        }

        @Suppress("ReturnCount")
        fun evaluatePermissionsAndUpdateState(
            notifyIfRevoked: Boolean,
            forceBackgroundCheck: Boolean = false,
        ): Boolean {
            val allPolicies = policyRepository.getAllPolicies().values
            if (allPolicies.isEmpty()) {
                _permissionWarningState.value = PermissionWarningState()
                return false
            }

            val hasFg = LocationPermissionHelper.hasForegroundLocationPermission(context)
            val hasBg = LocationPermissionHelper.hasBackgroundLocationPermission(context)
            val hasTimed = allPolicies.any { it.mode == LiveLocationMode.TIMED && it.isActiveNow() }
            val hasAlways = allPolicies.any { it.mode == LiveLocationMode.ALWAYS }

            val timedRevoked = hasTimed && !hasFg
            val fgMissingAlways = hasAlways && !hasFg
            val bgMissingAlways = hasAlways && hasFg && (!hasBg || forceBackgroundCheck && !hasBg)

            val prevWarning = _permissionWarningState.value
            _permissionWarningState.value =
                PermissionWarningState(
                    timedRevoked = timedRevoked,
                    backgroundMissingForAlways = bgMissingAlways,
                    foregroundMissingForAlways = fgMissingAlways,
                )

            if (timedRevoked) {
                stateStore.updateOutgoingStatus(LiveLocationPolicyStatus.PAUSED_PERMISSION_REVOKED)
                stopForegroundServiceIfNoActiveTimed(force = true)
                if (!prevWarning.timedRevoked) {
                    val activeTimed =
                        allPolicies.filter { it.mode == LiveLocationMode.TIMED && it.isActiveNow() }
                    scope.launch {
                        activeTimed.forEach { policy ->
                            if (policy.sessionId.isNotBlank()) {
                                transport.sendLiveLocationControl(
                                    peerId = policy.peerId,
                                    topic = P2pConstants.LIVE_LOCATION_STOP_TOPIC,
                                    payload =
                                        P2pLiveLocationControlPayload(
                                            sessionId = policy.sessionId,
                                            chatId = policy.chatId.ifBlank { "p2p:${policy.peerId}" },
                                            action = "STOP",
                                            reason = "PERMISSION_REVOKED",
                                        ),
                                )
                            }
                        }
                    }
                }
                if (notifyIfRevoked) {
                    LocationPermissionHelper.postPermissionRevokedNotification(
                        context = context,
                        title = "Location sharing paused",
                        body = "Location permission was revoked. Tap to re-enable in Settings.",
                    )
                }
            }
            if (fgMissingAlways || bgMissingAlways) {
                val status =
                    if (fgMissingAlways) {
                        LiveLocationPolicyStatus.PAUSED_PERMISSION_REVOKED
                    } else {
                        LiveLocationPolicyStatus.BACKGROUND_PERMISSION_MISSING
                    }
                policyRepository.updateAllStatuses(status)
                if (notifyIfRevoked) {
                    LocationPermissionHelper.postPermissionRevokedNotification(
                        context = context,
                        title = "Always-On location paused",
                        body = "Grant \"Allow all the time\" location access in App Settings to resume Always-On sharing.",
                    )
                }
            }

            if (!timedRevoked && !fgMissingAlways && !bgMissingAlways) {
                policyRepository.updateAllStatuses(LiveLocationPolicyStatus.ACTIVE)
                stateStore.updateOutgoingStatus(LiveLocationPolicyStatus.ACTIVE)
                return prevWarning.hasAnyWarning
            }
            return false
        }

        @SuppressLint("MissingPermission")
        fun syncBackgroundEngines() {
            val settings = settingsRepository.getSettings()
            val alwaysPolicies =
                policyRepository.getAllPolicies().values.filter { it.mode == LiveLocationMode.ALWAYS }
            val hasAlways = alwaysPolicies.isNotEmpty()
            val hasBg = LocationPermissionHelper.hasBackgroundLocationPermission(context)
            val usePeriodic =
                hasAlways &&
                    hasBg &&
                    settings.longTermLocationIdleMode == AppSettings.LONG_TERM_IDLE_PASSIVE_AND_PERIODIC

            val workManager = WorkManager.getInstance(context)
            if (usePeriodic) {
                val intervalMinutes = settings.longTermLocationPeriodicMinutes.toLong().coerceIn(15L, 120L)
                val request =
                    PeriodicWorkRequestBuilder<LongTermLocationWorker>(intervalMinutes, TimeUnit.MINUTES)
                        .build()
                workManager.enqueueUniquePeriodicWork(
                    LongTermLocationWorker.WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    request,
                )
                registerPassiveListenerIfNeeded()
            } else {
                workManager.cancelUniqueWork(LongTermLocationWorker.WORK_NAME)
                unregisterPassiveListener()
            }
        }

        @SuppressLint("MissingPermission")
        private fun registerPassiveListenerIfNeeded() {
            if (passiveListener != null) return
            if (!LocationPermissionHelper.hasBackgroundLocationPermission(context)) return
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
            val listener =
                object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        val fix = location.toLocationFix()
                        scope.launch {
                            val settings = settingsRepository.getSettings()
                            if (settings.longTermLocationIdleMode != AppSettings.LONG_TERM_IDLE_PASSIVE_AND_PERIODIC) {
                                return@launch
                            }
                            val minDist = settings.longTermLocationMinDistanceMeters.toFloat()
                            val alwaysPolicies =
                                policyRepository.getAllPolicies().values.filter {
                                    it.mode == LiveLocationMode.ALWAYS
                                }
                            alwaysPolicies.forEach { policy ->
                                val movedEnough =
                                    policy.lastSentAtMs == 0L ||
                                        LiveLocationGeoUtils.distanceMeters(
                                            policy.lastSentLat,
                                            policy.lastSentLng,
                                            fix.latitude,
                                            fix.longitude,
                                        ) >= minDist
                                if (movedEnough) {
                                    sendLocationFixToPeer(policy, fix)
                                }
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(
                        provider: String?,
                        status: Int,
                        extras: Bundle?,
                    ) {}
                }
            try {
                lm.requestLocationUpdates(
                    LocationManager.PASSIVE_PROVIDER,
                    60_000L,
                    100f,
                    listener,
                    Looper.getMainLooper(),
                )
                passiveListener = listener
            } catch (_: SecurityException) {
                onRuntimeSecurityException(isBackground = true)
            } catch (_: Exception) {
            }
        }

        private fun unregisterPassiveListener() {
            val listener = passiveListener ?: return
            passiveListener = null
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
            runCatching { lm.removeUpdates(listener) }
        }

        fun restoreOnBoot() {
            scope.launch {
                hydrateOutgoingPoliciesToStateStore()
                stateStore.hydrateFromAnchorMessages()
                val now = System.currentTimeMillis()
                val all = policyRepository.getAllPolicies().values
                all.filter { it.mode == LiveLocationMode.TIMED }.forEach { policy ->
                    if (policy.isActiveNow(now)) {
                        val canStartLocationFgsFromBoot =
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                LocationPermissionHelper.hasBackgroundLocationPermission(context)
                            } else {
                                LocationPermissionHelper.hasForegroundLocationPermission(context)
                            }
                        if (canStartLocationFgsFromBoot) {
                            startForegroundServiceIfNeeded()
                            scheduleTimedExpiryCheck()
                        } else {
                            evaluatePermissionsAndUpdateState(notifyIfRevoked = true, forceBackgroundCheck = true)
                        }
                    } else {
                        stopTimedSharing(policy.peerId, reason = "EXPIRED")
                    }
                }
                evaluatePermissionsAndUpdateState(notifyIfRevoked = false)
                syncBackgroundEngines()
            }
        }

        private fun scheduleTimedExpiryCheck() {
            timedExpiryJob?.cancel()
            timedExpiryJob =
                scope.launch {
                    while (true) {
                        val now = System.currentTimeMillis()
                        val timed =
                            policyRepository.getAllPolicies().values.filter {
                                it.mode == LiveLocationMode.TIMED
                            }
                        if (timed.isEmpty()) break
                        timed.filter { !it.isActiveNow(now) }.forEach {
                            stopTimedSharing(it.peerId, reason = "EXPIRED")
                        }
                        val nextExpiry =
                            policyRepository.getAllPolicies().values
                                .filter { it.mode == LiveLocationMode.TIMED && it.isActiveNow(now) }
                                .minOfOrNull { it.expiresAtMs }
                                ?: break
                        val delayMs = (nextExpiry - System.currentTimeMillis()).coerceIn(1_000L, 60_000L)
                        delay(delayMs)
                    }
                }
        }

        private fun startForegroundServiceIfNeeded() {
            if (!LocationPermissionHelper.hasForegroundLocationPermission(context)) return
            val intent =
                Intent(context, LiveLocationForegroundService::class.java).apply {
                    action = LiveLocationForegroundService.ACTION_START
                }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure {
                if (it is SecurityException) {
                    onRuntimeSecurityException(isBackground = false)
                }
            }
        }

        private fun stopForegroundServiceIfNoActiveTimed(force: Boolean = false) {
            val hasActiveTimed =
                if (force) {
                    false
                } else {
                    policyRepository.getAllPolicies().values.any {
                        it.mode == LiveLocationMode.TIMED && it.isActiveNow()
                    }
                }
            if (!hasActiveTimed) {
                val intent =
                    Intent(context, LiveLocationForegroundService::class.java).apply {
                        action = LiveLocationForegroundService.ACTION_STOP
                    }
                runCatching { context.stopService(intent) }
            }
        }

        companion object {
            private const val REQUEST_COOLDOWN_MS = 3_000L
            private const val MISSING_REQUEST_COOLDOWN_MS = 30_000L
            private const val WATCH_LEASE_DURATION_MS = 60_000L
            private const val WATCH_POLL_INTERVAL_MS = 7_500L
        }
    }
