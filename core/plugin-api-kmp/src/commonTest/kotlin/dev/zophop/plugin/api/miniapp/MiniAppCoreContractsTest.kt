package dev.zophop.plugin.api.miniapp

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MiniAppCoreContractsTest {
    @AfterTest
    fun tearDown() {
        MiniAppRegistry.clear()
    }

    @Test
    fun interceptorChainRespectsPriorityAndTransformsRequestAndResponse() =
        runTest {
            val order = mutableListOf<String>()
            val high =
                PipelineInterceptor<String, String> { chain ->
                    order += "high:in"
                    val res = chain.proceed("${chain.request}|high")
                    order += "high:out"
                    "[$res]"
                }.let {
                    object : PipelineInterceptor<String, String> by it {
                        override val id: String = "high"
                        override val priority: Int = 100
                    }
                }
            val low =
                RequestTransformer<String, String>(
                    id = "low",
                    priority = 10,
                ) { req ->
                    order += "low"
                    "$req|low"
                }

            val result =
                RealInterceptorChain.execute(
                    interceptors = listOf(low, high),
                    request = "start",
                ) { finalReq ->
                    order += "terminal"
                    "done:$finalReq"
                }

            assertEquals("[done:start|high|low]", result)
            assertEquals(listOf("high:in", "low", "terminal", "high:out"), order)
        }

    @Test
    fun interceptorChainSkipsByPredicateAndTripsCircuitBreaker() =
        runTest {
            var nowMs = 1_000L
            val breaker = InterceptorCircuitBreaker(failureThreshold = 2, cooldownMs = 5_000L, clockMs = { nowMs })
            var predicateCalls = 0
            var failCalls = 0
            val telemetry = mutableListOf<InterceptorTelemetry>()

            val skipped =
                object : PipelineInterceptor<String, String> {
                    override val id: String = "skipped"
                    override val priority: Int = 100

                    override fun appliesTo(request: String): Boolean {
                        predicateCalls++
                        return false
                    }

                    override suspend fun intercept(chain: PipelineInterceptor.Chain<String, String>): String =
                        error("Should not execute")
                }

            val flaky =
                object : PipelineInterceptor<String, String> {
                    override val id: String = "flaky"
                    override val priority: Int = 50
                    override val failurePolicy: InterceptorFailurePolicy = InterceptorFailurePolicy.CIRCUIT_BREAK
                    override val timeoutMs: Long = 50L

                    override suspend fun intercept(chain: PipelineInterceptor.Chain<String, String>): String {
                        failCalls++
                        delay(200L)
                        return "never"
                    }
                }

            repeat(3) {
                val res =
                    RealInterceptorChain.execute(
                        interceptors = listOf(skipped, flaky),
                        request = "msg",
                        circuitBreaker = breaker,
                        onTelemetry = { telemetry += it },
                        clockMs = { nowMs },
                    ) { "ok:$it" }
                assertEquals("ok:msg", res)
            }

            assertEquals(3, predicateCalls)
            assertEquals(2, failCalls)
            assertTrue(telemetry.any { it.circuitBroken && it.interceptorId == "flaky" })

            // After cooldown, breaker closes again.
            nowMs += 6_000L
            assertFalse(breaker.isOpen("flaky"))
        }

    @Test
    fun failFastInterceptorRethrowsError() =
        runTest {
            val failing =
                object : PipelineInterceptor<String, String> {
                    override val id: String = "boom"
                    override val failurePolicy: InterceptorFailurePolicy = InterceptorFailurePolicy.FAIL_FAST

                    override suspend fun intercept(chain: PipelineInterceptor.Chain<String, String>): String =
                        throw IllegalStateException("fatal")
                }

            assertFailsWith<IllegalStateException> {
                RealInterceptorChain.execute(listOf(failing), "x") { it }
            }
        }

    @Test
    fun capabilityScopeAndRegistryBlockLocalOnlyP2pSync() {
        val privateApp =
            object : MiniAppPlugin {
                override val appId: String = "dev.zophop.periods"
                override val displayName: String = "Periods"
                override val description: String = "Private health tracker"
                override val isLocalOnly: Boolean = true
                override val requiredPermissions: Set<MiniAppPermission> =
                    setOf(
                        MiniAppPermission.PRIVATE_LOCAL_STORAGE,
                        MiniAppPermission.P2P_ENVELOPE_SYNC,
                    )

                override fun p2pEnvelopeInterceptors(): List<MiniAppP2pEnvelopeInterceptor> =
                    listOf(
                        object : MiniAppP2pEnvelopeInterceptor {
                            override val appId: String = "dev.zophop.periods"

                            override suspend fun intercept(
                                chain: PipelineInterceptor.Chain<P2pMiniAppEnvelope, Boolean>,
                            ): Boolean = chain.proceed(chain.request)
                        },
                    )
            }

        assertFalse(privateApp.capabilityScope().canSyncOverP2p())
        MiniAppRegistry.register(privateApp)
        assertTrue(MiniAppRegistry.getP2pEnvelopeInterceptors().isEmpty())
        assertEquals(1, MiniAppRegistry.getEnabledPlugins().size)

        MiniAppRegistry.setEnabled(privateApp.appId, false)
        assertTrue(MiniAppRegistry.getEnabledPlugins().isEmpty())
    }

    @Test
    fun mediaRefRoundTripsJsonSerialization() {
        val json = Json { classDiscriminator = "kind" }
        val ref: MediaRef =
            MediaRef.AuthenticatedStream(
                credentialId = "cred-1",
                url = "https://jellyfin.local/items/42/stream",
                mimeType = "audio/flac",
                fileName = "track.flac",
                sizeBytes = 12345L,
                sourceAppId = "dev.zophop.jellyfin",
            )
        val decoded = json.decodeFromString<MediaRef>(json.encodeToString(ref))
        assertEquals(ref, decoded)
    }

    @Test
    fun eventBusDeliversNonBlockingEvents() =
        runTest {
            val bus = MiniAppEventBus()
            val expected =
                MiniAppEvent.CallLifecycle(
                    callId = "c1",
                    peerId = "p1",
                    phase = "ENDED",
                    mediaType = "AUDIO",
                    durationSeconds = 42L,
                )
            var received: MiniAppEvent? = null
            val job = launch { received = bus.events.first() }
            testScheduler.runCurrent()
            assertTrue(bus.tryPublish(expected))
            job.join()
            assertEquals(expected, received)
        }

    @Test
    fun inMemoryStorageNamespacesKeys() =
        runTest {
            val storage = InMemoryMiniAppStorage("dev.zophop.appointments")
            storage.put("appt:1", """{"title":"Dentist"}""")
            storage.put("note:1", """{"text":"Call back"}""")
            assertEquals(listOf("appt:1"), storage.listKeys("appt:"))
            storage.delete("appt:1")
            assertNull(storage.get("appt:1"))
            storage.clear()
            assertTrue(storage.listKeys().isEmpty())
        }

    @Test
    fun miniAppRegistryRegistersCompanionPermissionsAndRespectsDefaults() {
        CompanionPermissionRegistry.clear()
        MiniAppRegistry.clear()
        val plugin =
            object : MiniAppPlugin {
                override val appId: String = "dev.zophop.miniapp.test_perms"
                override val displayName: String = "Test Perms"
                override val description: String = "Test"

                override fun companionPermissions(): List<CompanionPermissionSpec> =
                    listOf(
                        CompanionPermissionSpec(
                            key = "TEST_PERM_ON",
                            title = "On by default",
                            description = "Enabled",
                            groupId = "test_group",
                            groupTitle = "Test Group",
                            iconKey = "apps",
                            defaultGranted = true,
                            appId = appId,
                        ),
                        CompanionPermissionSpec(
                            key = "TEST_PERM_OFF",
                            title = "Off by default",
                            description = "Disabled",
                            groupId = "test_group",
                            groupTitle = "Test Group",
                            iconKey = "lock",
                            defaultGranted = false,
                            appId = appId,
                        ),
                    )
            }
        MiniAppRegistry.register(plugin)
        assertTrue(CompanionPermissionRegistry.isValid("TEST_PERM_ON"))
        assertTrue(CompanionPermissionRegistry.isValid("TEST_PERM_OFF"))
        assertTrue("TEST_PERM_ON" in CompanionPermissionRegistry.defaultKeys())
        assertFalse("TEST_PERM_OFF" in CompanionPermissionRegistry.defaultKeys())
        assertEquals(2, CompanionPermissionRegistry.permissionsForApp(plugin.appId).size)
        CompanionPermissionRegistry.clear()
        MiniAppRegistry.clear()
    }
}
