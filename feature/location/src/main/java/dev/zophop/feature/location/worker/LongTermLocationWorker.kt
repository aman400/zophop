package dev.zophop.feature.location.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.zophop.data.AppSettings
import dev.zophop.data.LiveLocationMode
import dev.zophop.data.PeerLocationPolicyRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.feature.location.engine.LiveLocationCoordinator
import dev.zophop.feature.location.engine.LiveLocationGeoUtils
import dev.zophop.feature.location.engine.LocationProviderHelper
import dev.zophop.feature.location.permission.LocationPermissionHelper

@HiltWorker
class LongTermLocationWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted workerParams: WorkerParameters,
        private val settingsRepository: SettingsRepository,
        private val policyRepository: PeerLocationPolicyRepository,
        private val coordinator: LiveLocationCoordinator,
    ) : CoroutineWorker(appContext, workerParams) {
        override suspend fun doWork(): Result {
            val settings = settingsRepository.getSettings()
            if (settings.longTermLocationIdleMode != AppSettings.LONG_TERM_IDLE_PASSIVE_AND_PERIODIC) {
                return Result.success()
            }

            val alwaysPolicies =
                policyRepository.getAllPolicies().values.filter { it.mode == LiveLocationMode.ALWAYS }
            if (alwaysPolicies.isEmpty()) {
                return Result.success()
            }

            if (!LocationPermissionHelper.hasBackgroundLocationPermission(applicationContext)) {
                coordinator.evaluatePermissionsAndUpdateState(notifyIfRevoked = true)
                return Result.success()
            }

            val fix =
                LocationProviderHelper.fetchFreshFix(
                    context = applicationContext,
                    requireBackground = true,
                ) ?: return Result.success()

            val minDistanceMeters = settings.longTermLocationMinDistanceMeters.toFloat()
            alwaysPolicies.forEach { policy ->
                val movedEnough =
                    policy.lastSentAtMs == 0L ||
                        LiveLocationGeoUtils.distanceMeters(
                            policy.lastSentLat,
                            policy.lastSentLng,
                            fix.latitude,
                            fix.longitude,
                        ) >= minDistanceMeters
                if (movedEnough) {
                    coordinator.sendLocationFixToPeer(policy, fix)
                }
            }
            return Result.success()
        }

        companion object {
            const val WORK_NAME = "zophop_long_term_location_periodic"
        }
    }
