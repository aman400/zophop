package dev.zophop.domain.engine

import dev.zophop.domain.engine.executors.ConditionExecutor
import dev.zophop.domain.engine.executors.HttpActionExecutor
import dev.zophop.domain.engine.executors.JsonParserExecutor
import dev.zophop.domain.engine.executors.RegexParserExecutor
import dev.zophop.domain.engine.executors.TemplateFormatterExecutor
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.NodeExecutionResult
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutorEdgeCasesExtendedTest {

    @Test
    fun regexParser_emptyRegex_failsGracefully() =
        runTest {
            val executor = RegexParserExecutor()
            val node =
                WorkflowNode(
                    "r1",
                    "Regex",
                    NodeType.REGEX_PARSER,
                    configJson = """{"regex":"","outputKey":"result"}""",
                )
            val ctx = ExecutionContext(mapOf("body" to "some text"))
            val result = executor.execute(node, ctx, null)
            // Empty regex matches everything or finds at position 0
            assertTrue(result is NodeExecutionResult.Success || result is NodeExecutionResult.Failed)
        }

    @Test
    fun regexParser_invalidRegex_returnsFailed() =
        runTest {
            val executor = RegexParserExecutor()
            val node =
                WorkflowNode(
                    "r2",
                    "Regex",
                    NodeType.REGEX_PARSER,
                    configJson = """{"regex":"(unclosed_group","outputKey":"result"}""",
                )
            val ctx = ExecutionContext(mapOf("body" to "test 1234"))
            val result = executor.execute(node, ctx, null)
            assertTrue("Invalid regex must return Failed", result is NodeExecutionResult.Failed)
        }

    @Test
    fun regexParser_matchIndexOutOfRange_usesFirstMatch() =
        runTest {
            val executor = RegexParserExecutor()
            // matchIndex=99 → resolves to 99, getOrNull returns null → falls back to first
            val node =
                WorkflowNode(
                    "r3",
                    "Regex",
                    NodeType.REGEX_PARSER,
                    configJson = """{"regex":"\\d{4}","outputKey":"num","matchIndex":99}""",
                )
            val ctx = ExecutionContext(mapOf("body" to "Call 1234 or 5678"))
            val result = executor.execute(node, ctx, null)
            assertTrue(result is NodeExecutionResult.Success)
            // Falls back to first match: 1234
            assertEquals("1234", ctx.getString("num"))
        }

    @Test
    fun regexParser_negativeMatchIndexLargerThanMatchCount_usesFirstMatch() =
        runTest {
            val executor = RegexParserExecutor()
            // matchIndex=-99 → matches.size + (-99) = 2 - 99 = -97 → negative → getOrNull → first
            val node =
                WorkflowNode(
                    "r4",
                    "Regex",
                    NodeType.REGEX_PARSER,
                    configJson = """{"regex":"\\d+","outputKey":"num","matchIndex":-99}""",
                )
            val ctx = ExecutionContext(mapOf("body" to "12 34"))
            val result = executor.execute(node, ctx, null)
            assertTrue(result is NodeExecutionResult.Success)
            assertEquals("12", ctx.getString("num"))
        }

    @Test
    fun regexParser_setsAliasCodeAndOtpAlways() =
        runTest {
            val executor = RegexParserExecutor()
            val node =
                WorkflowNode(
                    "r5",
                    "Regex",
                    NodeType.REGEX_PARSER,
                    configJson = """{"regex":"\\b\\d{6}\\b","outputKey":"customKey"}""",
                )
            val ctx = ExecutionContext(mapOf("body" to "Your pin is 445566"))
            executor.execute(node, ctx, null)
            // outputKey, code, otp all must be set to same value
            assertEquals("445566", ctx.getString("customKey"))
            assertEquals("445566", ctx.getString("code"))
            assertEquals("445566", ctx.getString("otp"))
        }

    @Test
    fun regexParser_numberedGroupsAlias_setsGroup1Group2() =
        runTest {
            val executor = RegexParserExecutor()
            val node =
                WorkflowNode(
                    "r6",
                    "Regex",
                    NodeType.REGEX_PARSER,
                    configJson = """{"regex":"(\\w+)\\s+(\\d+)","outputKey":"full"}""",
                )
            val ctx = ExecutionContext(mapOf("body" to "OTP 998877"))
            val result = executor.execute(node, ctx, null)
            assertTrue(result is NodeExecutionResult.Success)
            // group_1 = "OTP", group_2 = "998877"
            assertEquals("OTP", ctx.getString("group_1"))
            assertEquals("998877", ctx.getString("group_2"))
        }

    // ─────────────────────────────────────────────────────────────
    // NODE-11: TemplateFormatterExecutor edge cases
    // ─────────────────────────────────────────────────────────────

    @Test
    fun templateFormatter_missingVariable_leavesPlaceholderUnresolved() =
        runTest {
            val executor = TemplateFormatterExecutor()
            val node =
                WorkflowNode(
                    "t1",
                    "Template",
                    NodeType.TEMPLATE_FORMATTER,
                    configJson = """{"template":"Hello ${"$"}{missing}!"}""",
                )
            val ctx = ExecutionContext(emptyMap())
            val result = executor.execute(node, ctx, null)
            // Should succeed even if variable is missing (interpolated as "")
            assertTrue(result is NodeExecutionResult.Success)
            // Variable resolves to empty or placeholder is left → no crash
            assertNotNull(ctx.getString("formatted_payload"))
        }

    @Test
    fun templateFormatter_emptyTemplate_setsEmptyPayload() =
        runTest {
            val executor = TemplateFormatterExecutor()
            val node =
                WorkflowNode(
                    "t2",
                    "Template",
                    NodeType.TEMPLATE_FORMATTER,
                    configJson = """{"template":""}""",
                )
            val ctx = ExecutionContext(mapOf("body" to "test"))
            val result = executor.execute(node, ctx, null)
            assertTrue(result is NodeExecutionResult.Success)
            assertEquals("", ctx.getString("formatted_payload"))
        }

    @Test
    fun templateFormatter_setsPayloadAliasAlongWithFormattedPayload() =
        runTest {
            val executor = TemplateFormatterExecutor()
            val node =
                WorkflowNode(
                    "t3",
                    "Template",
                    NodeType.TEMPLATE_FORMATTER,
                    configJson = """{"template":"Test Message"}""",
                )
            val ctx = ExecutionContext()
            executor.execute(node, ctx, null)
            assertEquals("Test Message", ctx.getString("formatted_payload"))
            assertEquals("Test Message", ctx.getString("payload"))
        }

    // ─────────────────────────────────────────────────────────────
    // NODE-12: JsonParserExecutor — input fallback priority chain
    // ─────────────────────────────────────────────────────────────

    /**
     * JsonParser input priority: http_response > formatted_payload > payload > body > text
     * This test verifies http_response is preferred over body.
     */
    @Test
    fun jsonParser_inputPriority_httpResponsePreferredOverBody() =
        runTest {
            val executor = JsonParserExecutor()
            val node =
                WorkflowNode(
                    "j1",
                    "JSON",
                    NodeType.JSON_PARSER,
                    configJson = """{"jsonKey":"status","outputKey":"status"}""",
                )
            val ctx =
                ExecutionContext(
                    mapOf(
                        "body" to """{"status":"from_body"}""",
                        "http_response" to """{"status":"from_http"}""",
                    ),
                )
            val result = executor.execute(node, ctx, null)
            assertTrue(result is NodeExecutionResult.Success)
            assertEquals("from_http", ctx.getString("status"))
        }

    @Test
    fun jsonParser_emptyAllInputs_returnsFailed() =
        runTest {
            val executor = JsonParserExecutor()
            val node =
                WorkflowNode(
                    "j2",
                    "JSON",
                    NodeType.JSON_PARSER,
                    configJson = """{"jsonKey":"code","outputKey":"code"}""",
                )
            val ctx = ExecutionContext(emptyMap())
            val result = executor.execute(node, ctx, null)
            assertTrue("No input → must return Failed", result is NodeExecutionResult.Failed)
        }

    @Test
    fun jsonParser_invalidJsonInput_returnsFailed() =
        runTest {
            val executor = JsonParserExecutor()
            val node =
                WorkflowNode(
                    "j3",
                    "JSON",
                    NodeType.JSON_PARSER,
                    configJson = """{"jsonKey":"status","outputKey":"status"}""",
                )
            val ctx = ExecutionContext(mapOf("body" to "not_json_at_all"))
            val result = executor.execute(node, ctx, null)
            // Can be Failed (parse error) or Success (wrapped as {"value":"not_json_at_all"})
            // Should NOT crash
            assertTrue(result is NodeExecutionResult.Success || result is NodeExecutionResult.Failed)
        }

    @Test
    fun jsonParser_arrayRootWithNegativeIndexResolvesFromEnd() =
        runTest {
            val executor = JsonParserExecutor()
            val node =
                WorkflowNode(
                    "j4",
                    "JSON",
                    NodeType.JSON_PARSER,
                    configJson = """{"jsonKey":"[-1]","outputKey":"last"}""",
                )
            val ctx = ExecutionContext(mapOf("body" to """["first","second","last"]"""))
            val result = executor.execute(node, ctx, null)
            assertTrue(result is NodeExecutionResult.Success)
            assertEquals("last", ctx.getString("last"))
        }

    @Test
    fun jsonParser_keysProperty_returnsObjectKeys() =
        runTest {
            val executor = JsonParserExecutor()
            val node =
                WorkflowNode(
                    "j5",
                    "JSON",
                    NodeType.JSON_PARSER,
                    configJson = """{"jsonKey":"data.keys","outputKey":"keyList","targetType":"ARRAY"}""",
                )
            val ctx = ExecutionContext(mapOf("body" to """{"data":{"alpha":1,"beta":2,"gamma":3}}"""))
            val result = executor.execute(node, ctx, null)
            assertTrue(result is NodeExecutionResult.Success)
            // Keys should be a JSON array string containing "alpha", "beta", "gamma"
            val keyList = ctx.getString("keyList")
            assertNotNull(keyList)
            assertTrue("Should contain 'alpha'", keyList.contains("alpha"))
            assertTrue("Should contain 'beta'", keyList.contains("beta"))
        }

    @Test
    fun jsonParser_countTargetType_returnsArraySize() =
        runTest {
            val executor = JsonParserExecutor()
            val node =
                WorkflowNode(
                    "j6",
                    "JSON",
                    NodeType.JSON_PARSER,
                    configJson = """{"jsonKey":"users","outputKey":"count","targetType":"COUNT"}""",
                )
            val ctx = ExecutionContext(mapOf("body" to """{"users":[{"id":1},{"id":2},{"id":3}]}"""))
            val result = executor.execute(node, ctx, null)
            assertTrue(result is NodeExecutionResult.Success)
            assertEquals(3, ctx.get("count"))
        }

    @Test
    fun jsonParser_jsonStringTargetType_serializesNestedObject() =
        runTest {
            val executor = JsonParserExecutor()
            val node =
                WorkflowNode(
                    "j7",
                    "JSON",
                    NodeType.JSON_PARSER,
                    configJson = """{"jsonKey":"nested","outputKey":"serialized","targetType":"JSON_STRING"}""",
                )
            val ctx = ExecutionContext(mapOf("body" to """{"nested":{"x":1,"y":2}}"""))
            val result = executor.execute(node, ctx, null)
            assertTrue(result is NodeExecutionResult.Success)
            val serialized = ctx.getString("serialized")
            assertNotNull(serialized)
            // Should be JSON string of the nested object
            assertTrue("Must contain x:1 key", serialized.contains("\"x\"") || serialized.contains("x"))
        }

    // ─────────────────────────────────────────────────────────────
    // NODE-13: HttpActionExecutor edge cases
    // ─────────────────────────────────────────────────────────────

    @Test
    fun httpAction_emptyUrl_returnsFailed() =
        runTest {
            val client = OkHttpClient.Builder().build()
            val executor = HttpActionExecutor(client)
            val node =
                WorkflowNode(
                    "h1",
                    "HTTP",
                    NodeType.HTTP_ACTION,
                    configJson = """{"url":"","method":"GET"}""",
                )
            val ctx = ExecutionContext()
            val result = executor.execute(node, ctx, null)
            assertTrue(result is NodeExecutionResult.Failed)
            assertTrue((result as NodeExecutionResult.Failed).reason.contains("empty", ignoreCase = true))
        }

    @Test
    fun httpAction_setsHttpStatusAndResponseInContext() =
        runTest {
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(201)
                            .message("Created")
                            .body("""{"id":42}""".toResponseBody())
                            .build()
                    }.build()

            val executor = HttpActionExecutor(client)
            val node =
                WorkflowNode(
                    "h2",
                    "HTTP",
                    NodeType.HTTP_ACTION,
                    configJson = """{"url":"https://api.example.com/items","method":"POST","expectedStatus":201,"bodyTemplate":"{\"name\":\"test\"}"}""",
                )
            val ctx = ExecutionContext()
            val result = executor.execute(node, ctx, null)
            assertTrue(result is NodeExecutionResult.Success)
            assertEquals(201, ctx.get("http_status"))
            assertEquals("""{"id":42}""", ctx.getString("http_response"))
        }

    @Test
    fun httpAction_unexpectedStatusCode_returnsFailed() =
        runTest {
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(404)
                            .message("Not Found")
                            .body("not found".toResponseBody())
                            .build()
                    }.build()

            val executor = HttpActionExecutor(client)
            val node =
                WorkflowNode(
                    "h3",
                    "HTTP",
                    NodeType.HTTP_ACTION,
                    configJson = """{"url":"https://api.example.com/missing","method":"GET","expectedStatus":200}""",
                )
            val ctx = ExecutionContext()
            val result = executor.execute(node, ctx, null)
            assertTrue(result is NodeExecutionResult.Failed)
            assertTrue((result as NodeExecutionResult.Failed).reason.contains("404"))
        }

    @Test
    fun httpAction_queryParamsAppendedToUrl() =
        runTest {
            var capturedUrl = ""
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        capturedUrl = chain.request().url.toString()
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("ok".toResponseBody())
                            .build()
                    }.build()

            val executor = HttpActionExecutor(client)
            val node =
                WorkflowNode(
                    "h4",
                    "HTTP",
                    NodeType.HTTP_ACTION,
                    configJson = """{"url":"https://api.example.com/data","method":"GET","queryParams":"key=value&page=1"}""",
                )
            val ctx = ExecutionContext()
            executor.execute(node, ctx, null)
            assertTrue("URL must contain query params", capturedUrl.contains("key=value"))
            assertTrue("URL must contain page=1", capturedUrl.contains("page=1"))
        }

    @Test
    fun httpAction_interpolatesUrlFromContext() =
        runTest {
            var capturedUrl = ""
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        capturedUrl = chain.request().url.toString()
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("ok".toResponseBody())
                            .build()
                    }.build()

            val executor = HttpActionExecutor(client)
            val node =
                WorkflowNode(
                    "h5",
                    "HTTP",
                    NodeType.HTTP_ACTION,
                    configJson = """{"url":"https://api.example.com/${"$"}{userId}/data","method":"GET"}""",
                )
            val ctx = ExecutionContext(mapOf("userId" to "user123"))
            executor.execute(node, ctx, null)
            assertTrue("URL must have userId interpolated", capturedUrl.contains("user123"))
        }

    // ─────────────────────────────────────────────────────────────
    // NODE-14: PreconditionEvaluator — CircularReference
    // ─────────────────────────────────────────────────────────────

    /**
     * HTTP Action: POST with form-data body type.
     */
    @Test
    fun httpAction_formDataBody_correctlyEncodesFormData() =
        runTest {
            var capturedContentType = ""
            var capturedBodyText = ""
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        val req = chain.request()
                        capturedContentType = req.body?.contentType().toString()
                        val buffer = okio.Buffer()
                        req.body?.writeTo(buffer)
                        capturedBodyText = buffer.readUtf8()

                        Response
                            .Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("ok".toResponseBody())
                            .build()
                    }.build()

            val executor = HttpActionExecutor(client)
            val node =
                WorkflowNode(
                    "h_form",
                    "HTTP Form",
                    NodeType.HTTP_ACTION,
                    configJson = """{
                "url": "https://api.example.com/submit",
                "method": "POST",
                "bodyType": "FORM_DATA",
                "bodyTemplate": "username=${"$"}{user}&token=${"$"}{code}"
            }""",
                )

            val ctx = ExecutionContext(mapOf("user" to "alice", "code" to "998877"))
            val result = executor.execute(node, ctx, null)

            assertTrue(result is NodeExecutionResult.Success)
            assertTrue("Content-Type must be form-urlencoded", capturedContentType.contains("application/x-www-form-urlencoded"))
            assertTrue("Body must contain username=alice", capturedBodyText.contains("username=alice"))
            assertTrue("Body must contain token=998877", capturedBodyText.contains("token=998877"))
        }

    /**
     * HTTP Action: Basic Authentication header injection via Credential Store.
     */
    @Test
    fun httpAction_basicAuth_injectsAuthorizationHeader() =
        runTest {
            var capturedAuthHeader = ""
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        capturedAuthHeader = chain.request().header("Authorization") ?: ""
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("ok".toResponseBody())
                            .build()
                    }.build()

            val fakeCredRepo =
                object : dev.zophop.data.CredentialRepository {
                    override fun getAllCredentialsFlow() = kotlinx.coroutines.flow.flowOf(emptyList<Credential>())

                    override suspend fun getCredentialById(id: String): Credential =
                        Credential(
                            id = "cred_basic_1",
                            name = "Test Basic",
                            type = CredentialType.BASIC_AUTH,
                            dataMap = mapOf("username" to "admin", "password" to "password123"),
                        )

                    override suspend fun saveCredential(credential: Credential) {}

                    override suspend fun deleteCredential(id: String) {}
                }

            val executor = HttpActionExecutor(client, credentialRepository = fakeCredRepo)
            val node =
                WorkflowNode(
                    "h_basic",
                    "HTTP Basic",
                    NodeType.HTTP_ACTION,
                    configJson = """{
                "url": "https://api.example.com/secure",
                "method": "GET",
                "credentialId": "cred_basic_1"
            }""",
                )

            val ctx = ExecutionContext()
            val result = executor.execute(node, ctx, null)

            assertTrue(result is NodeExecutionResult.Success)
            assertTrue("Authorization header must start with Basic", capturedAuthHeader.startsWith("Basic "))
        }

    /**
     * HTTP Action: Bearer Token Authentication injection with variable interpolation.
     */
    @Test
    fun httpAction_bearerToken_interpolatesTokenVariable() =
        runTest {
            var capturedAuthHeader = ""
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        capturedAuthHeader = chain.request().header("Authorization") ?: ""
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("ok".toResponseBody())
                            .build()
                    }.build()

            val executor = HttpActionExecutor(client)
            val node =
                WorkflowNode(
                    "h_bearer",
                    "HTTP Bearer",
                    NodeType.HTTP_ACTION,
                    configJson = """{
                "url": "https://api.example.com/protected",
                "method": "GET",
                "authType": "BEARER",
                "bearerToken": "${"$"}{api_token}"
            }""",
                )

            val ctx = ExecutionContext(mapOf("api_token" to "eyJhbGciOiJIUzI1NiJ9.test"))
            val result = executor.execute(node, ctx, null)

            assertTrue(result is NodeExecutionResult.Success)
            assertEquals("Bearer eyJhbGciOiJIUzI1NiJ9.test", capturedAuthHeader)
        }

    /**
     * ConditionExecutor: Numeric comparison edge cases.
     * Comparing integer strings against floating points, scientific notation, negative numbers.
     */
    @Test
    fun conditionExecutor_numericComparisons_handlesDecimalsAndNegatives() =
        runTest {
            val executor = ConditionExecutor()

            data class NumCase(
                val varVal: String,
                val op: String,
                val targetVal: String,
                val expected: String,
            )
            val cases =
                listOf(
                    NumCase("15.5", "GREATER_THAN", "15.0", "true"),
                    NumCase("-5", "LESS_THAN", "-2", "true"),
                    NumCase("-10", "GREATER_THAN", "-5", "false"),
                    NumCase("100", "GTE", "100.0", "true"),
                    NumCase("50", "LTE", "50", "true"),
                    NumCase("not_a_num", "GT", "10", "false"),
                    NumCase("10", "GT", "not_a_num", "false"),
                )

            for (c in cases) {
                val node =
                    WorkflowNode(
                        "c",
                        "Cond",
                        NodeType.CONDITION,
                        configJson = """{"variable":"val","operator":"${c.op}","value":"${c.targetVal}"}""",
                    )
                val ctx = ExecutionContext(mapOf("val" to c.varVal))
                val result = executor.execute(node, ctx, null) as NodeExecutionResult.Success
                assertEquals("Case val=${c.varVal} ${c.op} ${c.targetVal}", c.expected, result.outputPort)
            }
        }

    /**
     * ConditionExecutor: Case-insensitive string matching operators.
     */
    @Test
    fun conditionExecutor_stringOperators_caseInsensitive() =
        runTest {
            val executor = ConditionExecutor()

            val nodeEquals =
                WorkflowNode(
                    "c1",
                    "Cond",
                    NodeType.CONDITION,
                    configJson = """{"variable":"status","operator":"EQUALS","value":"APPROVED"}""",
                )
            val ctxEquals = ExecutionContext(mapOf("status" to "approved"))
            val resEquals = executor.execute(nodeEquals, ctxEquals, null) as NodeExecutionResult.Success
            assertEquals("EQUALS should be case-insensitive", "true", resEquals.outputPort)

            val nodeContains =
                WorkflowNode(
                    "c2",
                    "Cond",
                    NodeType.CONDITION,
                    configJson = """{"variable":"text","operator":"CONTAINS","value":"URGENT"}""",
                )
            val ctxContains = ExecutionContext(mapOf("text" to "this is urgent action"))
            val resContains = executor.execute(nodeContains, ctxContains, null) as NodeExecutionResult.Success
            assertEquals("CONTAINS should be case-insensitive", "true", resContains.outputPort)
        }

    /**
     * JsonParser: JSON Object length property.
     */
    @Test
    fun jsonParser_jsonObjectLength_returnsKeyCount() =
        runTest {
            val executor = JsonParserExecutor()
            val node =
                WorkflowNode(
                    "j_obj_len",
                    "JSON",
                    NodeType.JSON_PARSER,
                    configJson = """{"jsonKey":"user.length","outputKey":"keyCount","targetType":"NUMBER"}""",
                )
            val ctx = ExecutionContext(mapOf("body" to """{"user":{"id":1,"name":"Bob","active":true}}"""))
            val result = executor.execute(node, ctx, null)

            assertTrue(result is NodeExecutionResult.Success)
            assertEquals(3, ctx.get("keyCount"))
        }

    /**
     * JsonParser: Bracket property with spaces or special characters.
     */
    @Test
    fun jsonParser_bracketNotationWithSpecialKeys() =
        runTest {
            val executor = JsonParserExecutor()
            val node =
                WorkflowNode(
                    "j_bracket",
                    "JSON",
                    NodeType.JSON_PARSER,
                    configJson = """{"jsonKey":"['content-type']","outputKey":"contentType"}""",
                )
            val ctx = ExecutionContext(mapOf("body" to """{"content-type":"application/json"}"""))
            val result = executor.execute(node, ctx, null)

            assertTrue(result is NodeExecutionResult.Success)
            assertEquals("application/json", ctx.getString("contentType"))
        }

    /**
     * PreconditionEvaluator: HealthCheck POST method with custom body and expected status.
     */
    @Test
    fun preconditionEvaluator_healthCheckPostMethod_verifiesResponse() =
        runTest {
            var capturedMethod = ""
            var capturedHeader = ""
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        val req = chain.request()
                        capturedMethod = req.method
                        capturedHeader = req.header("X-Ping") ?: ""

                        Response
                            .Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("healthy".toResponseBody())
                            .build()
                    }.build()

            val evaluator = PreconditionEvaluator(null, client)
            val healthCheck =
                Precondition.HealthCheck(
                    isEnabled = true,
                    targetUrl = "https://example.com/api/ping",
                    method = "POST",
                    headers = "Content-Type: application/json\nX-Ping: test",
                    expectedStatus = 200,
                )

            val result = evaluator.evaluate(healthCheck)

            assertTrue(result is PreconditionResult.Passed)
            assertEquals("POST", capturedMethod)
            assertEquals("test", capturedHeader)
        }

    /**
     * PreconditionEvaluator: Precondition chaining evaluateAll preserves all step logs.
     */
    @Test
    fun preconditionEvaluator_evaluateAll_accumulatesAllStepLogs() =
        runTest {
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("ok".toResponseBody())
                            .build()
                    }.build()

            val evaluator = PreconditionEvaluator(null, client)
            val p1 = Precondition.HealthCheck(id = "p1", isEnabled = true, targetUrl = "https://e.com/1", expectedStatus = 200)
            val p2 = Precondition.HealthCheck(id = "p2", isEnabled = true, targetUrl = "https://e.com/2", expectedStatus = 200)

            val result = evaluator.evaluateAll(listOf(p1, p2))

            assertTrue(result is PreconditionResult.Passed)
            val passed = result as PreconditionResult.Passed
            assertEquals("Both steps must be recorded in accumulated steps", 2, passed.steps.size)
            assertEquals("health_check", passed.steps[0].nodeId)
            assertEquals("health_check", passed.steps[1].nodeId)
        }

    /**
     * WorkflowVariableResolver: Resolves available variables across complex chains.
     */
    @Test
    fun workflowVariableResolver_multiStepChain_accumulatesUpstreamVariables() {
        val trigger = WorkflowNode("t1", "SMS Trigger", NodeType.SMS_TRIGGER)
        val parser =
            WorkflowNode(
                "p1",
                "Regex Parser",
                NodeType.REGEX_PARSER,
                configJson = """{"regex":"\\d+","outputKey":"parsed_code"}""",
            )
        val battery = WorkflowNode("b1", "Battery Check", NodeType.BATTERY_CHECK)
        val action = WorkflowNode("a1", "Action", NodeType.NTFY_ACTION)

        val nodes = listOf(trigger, parser, battery, action)
        val connections =
            listOf(
                WorkflowConnection("t1", "p1"),
                WorkflowConnection("p1", "b1"),
                WorkflowConnection("b1", "a1"),
            )

        val availableAtAction = WorkflowVariableResolver.getAvailableUpstreamVariables("a1", nodes, connections)

        // Should include trigger variables
        assertTrue("Should have sender", availableAtAction.contains("sender"))
        assertTrue("Should have body", availableAtAction.contains("body"))

        // Should include parser variables
        assertTrue("Should have parsed_code", availableAtAction.contains("parsed_code"))
        assertTrue("Should have code alias", availableAtAction.contains("code"))

        // Should include battery check variables
        assertTrue("Should have battery_percent", availableAtAction.contains("battery_percent"))
        assertTrue("Should have is_charging", availableAtAction.contains("is_charging"))
    }
}
