package dev.zophop.domain.engine.plugin

import dev.zophop.data.CredentialRepository
import dev.zophop.domain.engine.HttpHeaderUtils
import dev.zophop.domain.engine.executors.ConditionExecutor
import dev.zophop.domain.engine.executors.CronTriggerExecutor
import dev.zophop.domain.engine.executors.HttpActionExecutor
import dev.zophop.domain.engine.executors.JsonParserExecutor
import dev.zophop.domain.engine.executors.ManualTriggerExecutor
import dev.zophop.domain.engine.executors.MessageSinkExecutor
import dev.zophop.domain.engine.executors.RegexParserExecutor
import dev.zophop.domain.engine.executors.TemplateFormatterExecutor
import dev.zophop.domain.engine.platformPostNotificationsPermissions
import dev.zophop.domain.engine.tryCreateAndroidCoreExecutor
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ConfigFieldSpec
import dev.zophop.plugin.api.CredentialSpec
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.HttpCredentialAdapter
import dev.zophop.plugin.api.HttpHeaderConfigHelper
import dev.zophop.plugin.api.NodeCategory
import dev.zophop.plugin.api.NodeExecutor
import dev.zophop.plugin.api.NodePluginManifest
import dev.zophop.plugin.api.NodePluginModule
import dev.zophop.plugin.api.RegexSafety
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

object CoreEngineNodesModule : NodePluginModule {
    override val moduleId: String = "core-engine-nodes"

    const val MANUAL_TRIGGER = "MANUAL_TRIGGER"
    const val CRON_TRIGGER = "CRON_TRIGGER"
    const val PARSE_NOTIFICATION = "PARSE_NOTIFICATION"
    const val REGEX_PARSER = "REGEX_PARSER"
    const val JSON_PARSER = "JSON_PARSER"
    const val TEMPLATE_FORMATTER = "TEMPLATE_FORMATTER"
    const val CONDITION = "CONDITION"
    const val HTTP_ACTION = "HTTP_ACTION"
    const val SEND_NOTIFICATION_ACTION = "SEND_NOTIFICATION_ACTION"
    const val MESSAGE_SINK_ACTION = "MESSAGE_SINK_ACTION"
    const val COMPANION_NOTIFICATION_ACTION = "COMPANION_NOTIFICATION_ACTION"

    // Condition Checks (Hardware, Network & Sensors)
    const val VPN_CHECK = "VPN_CHECK"
    const val GPS_CHECK = "GPS_CHECK"
    const val INTERNET_CHECK = "INTERNET_CHECK"
    const val BLUETOOTH_CHECK = "BLUETOOTH_CHECK"
    const val SIM_CHECK = "SIM_CHECK"
    const val BATTERY_CHECK = "BATTERY_CHECK"

    override fun createExecutor(
        typeId: String,
        okHttpClient: OkHttpClient,
        credentialRepository: Any?,
    ): NodeExecutor? {
        val credRepo = credentialRepository as? CredentialRepository
        return when {
            typeId == MANUAL_TRIGGER || typeId.endsWith(".$MANUAL_TRIGGER") -> ManualTriggerExecutor()
            typeId == CRON_TRIGGER || typeId.endsWith(".$CRON_TRIGGER") -> CronTriggerExecutor()
            typeId == PARSE_NOTIFICATION ||
                typeId.endsWith(".$PARSE_NOTIFICATION") ||
                typeId == REGEX_PARSER ||
                typeId.endsWith(".$REGEX_PARSER") -> RegexParserExecutor()
            typeId == JSON_PARSER || typeId.endsWith(".$JSON_PARSER") -> JsonParserExecutor()
            typeId == TEMPLATE_FORMATTER || typeId.endsWith(".$TEMPLATE_FORMATTER") -> TemplateFormatterExecutor()
            typeId == CONDITION || typeId.endsWith(".$CONDITION") -> ConditionExecutor()
            typeId == HTTP_ACTION || typeId.endsWith(".$HTTP_ACTION") -> HttpActionExecutor(okHttpClient, credRepo)
            typeId == MESSAGE_SINK_ACTION || typeId.endsWith(".$MESSAGE_SINK_ACTION") -> MessageSinkExecutor()
            else -> tryCreateAndroidCoreExecutor(typeId)
        }
    }

    override fun getManifests(): List<NodePluginManifest> =
        listOf(
            // 1. Manual Trigger Node
            NodePluginManifest(
                typeId = MANUAL_TRIGGER,
                displayName = "Manual Action Trigger",
                description = "Triggers manually on-demand with test simulation payloads",
                category = NodeCategory.TRIGGER,
                iconResName = "ic_node_manual_trigger",
                outputVariables = listOf("body", "text", "timestamp"),
                defaultConfigJson = """{"testBody":"{\"status\":\"success\",\"message\":\"Manual test execution\"}"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.CodeTemplateField(
                            key = "testBody",
                            label = "Simulated Event Body",
                            minLines = 3,
                        ),
                    ),
            ),
            // 2. Cron Schedule Trigger
            NodePluginManifest(
                typeId = CRON_TRIGGER,
                displayName = "Cron Schedule Trigger",
                description = "Triggers workflow automatically on a scheduled interval or cron expression",
                category = NodeCategory.TRIGGER,
                iconResName = "ic_node_cron_trigger",
                outputVariables = listOf("body", "text", "sender", "timestamp"),
                defaultConfigJson = """{"cronExpression":"every 30m"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "cronExpression",
                            label = "Schedule Interval / Cron Expression",
                            placeholder = "every 30m, hourly, or 0 8 * * *",
                            tooltip = "Frequency of scheduled execution (e.g. 'every 15m', 'hourly', 'daily', or cron format)",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "testPayload",
                            label = "Simulated Cron Payload",
                            placeholder = "Scheduled execution triggered",
                            singleLine = true,
                            isTestField = true,
                        ),
                    ),
            ),
            // 3. Parse Notification
            NodePluginManifest(
                typeId = PARSE_NOTIFICATION,
                displayName = "Parse Notification",
                description = "Extracts text fields from incoming app notifications",
                category = NodeCategory.EXTRACTION,
                iconResName = "ic_node_parse_notification",
                outputVariables = listOf("code", "otp"),
                defaultConfigJson = """{"regex":"\\b\\d{6}\\b","outputKey":"code"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "regex",
                            label = "Regular Expression Pattern",
                            placeholder = """\b\d{6}\b""",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "outputKey",
                            label = "Output Variable Name",
                            placeholder = "code",
                            singleLine = true,
                        ),
                    ),
            ),
            // 4. Regex Parser
            NodePluginManifest(
                typeId = REGEX_PARSER,
                displayName = "Regex Parser",
                description = "Extracts fields using regular expressions",
                category = NodeCategory.EXTRACTION,
                iconResName = "ic_node_regex_parser",
                outputVariables = listOf("code", "otp"),
                defaultConfigJson = """{"regex":"\\b\\d{6}\\b","outputKey":"code"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "regex",
                            label = "Regular Expression Pattern",
                            placeholder = """\b\d{6}\b""",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "outputKey",
                            label = "Output Variable Name",
                            placeholder = "code",
                            singleLine = true,
                        ),
                    ),
            ),
            // 5. JSON Parser
            NodePluginManifest(
                typeId = JSON_PARSER,
                displayName = "JSON Parser",
                description = "Parses JSON payloads supporting nested paths, array indexing, wildcards, recursive search, and type conversions",
                category = NodeCategory.EXTRACTION,
                iconResName = "ic_node_json_parser",
                outputVariables = listOf("json_output", "code", "otp"),
                defaultConfigJson = """{"jsonKey":"data.status","outputKey":"parsedStatus","targetType":"AUTO"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "jsonKey",
                            label = "JSON Field Path / Query",
                            placeholder = "data.status, items[0].name, ..otp",
                            tooltip = "JSON property path. Supports nested keys, array indexing [0], negative index [-1], wildcards [*], or recursive search ..key",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "outputKey",
                            label = "Output Variable Name",
                            placeholder = "parsedStatus",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "inputVariable",
                            label = "Input Variable (Optional)",
                            placeholder = "http_response",
                            tooltip = "Variable containing JSON to parse. Defaults to http_response or body.",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "targetType",
                            label = "Target Type",
                            tooltip = "Expected data type to cast or extract",
                            options =
                                listOf(
                                    "AUTO" to "AUTO (Automatic / Inferred)",
                                    "STRING" to "STRING (Text)",
                                    "NUMBER" to "NUMBER (Integer / Number)",
                                    "DOUBLE" to "DOUBLE (Floating Point)",
                                    "BOOLEAN" to "BOOLEAN (True / False)",
                                    "JSON_STRING" to "JSON_STRING (Raw JSON String)",
                                    "COUNT" to "COUNT (Array Size / Length)",
                                    "ARRAY" to "ARRAY (JSON Array)",
                                ),
                        ),
                        ConfigFieldSpec.TextField(
                            key = "defaultValue",
                            label = "Default Fallback Value",
                            placeholder = "N/A",
                            singleLine = true,
                        ),
                    ),
            ),
            // 6. Template Formatter
            NodePluginManifest(
                typeId = TEMPLATE_FORMATTER,
                displayName = "Template Formatter",
                description = "Formats custom message templates using variables",
                category = NodeCategory.EXTRACTION,
                iconResName = "ic_node_template_formatter",
                outputVariables = listOf("formatted_payload", "payload"),
                defaultConfigJson = """{"template":"${'$'}{body}"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.CodeTemplateField(
                            key = "template",
                            label = "Message Template",
                            tooltip = "Use \${variable} placeholders",
                            minLines = 3,
                        ),
                    ),
            ),
            // 7. Condition Evaluator
            NodePluginManifest(
                typeId = CONDITION,
                displayName = "Condition Evaluator",
                description = "Evaluates conditional logic before proceeding",
                category = NodeCategory.LOGIC,
                iconResName = "ic_node_condition",
                outputVariables = emptyList(),
                defaultConfigJson = """{"variable":"status","operator":"EQUALS","value":"active"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "variable",
                            label = "Variable Name",
                            placeholder = "code",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "operator",
                            label = "Comparison Operator",
                            options =
                                listOf(
                                    "EQUALS" to "Equals",
                                    "NOT_EQUALS" to "Does Not Equal",
                                    "CONTAINS" to "Contains",
                                    "REGEX_MATCH" to "Regex Match",
                                ),
                        ),
                        ConfigFieldSpec.TextField(
                            key = "value",
                            label = "Target Value",
                            singleLine = true,
                        ),
                    ),
            ),
            // 8. HTTP Webhook Action
            NodePluginManifest(
                typeId = HTTP_ACTION,
                displayName = "HTTP Webhook Action",
                description = "Sends an HTTP POST/GET request to a target server",
                category = NodeCategory.ACTION,
                iconResName = "ic_node_http_action",
                outputVariables = listOf("http_response", "http_status"),
                supportsCredentials = true,
                defaultConfigJson = """{"url":"https://example.com/health","method":"GET"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "url",
                            label = "Target Webhook URL",
                            placeholder = "https://api.example.com/webhook",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "method",
                            label = "HTTP Method",
                            options =
                                listOf(
                                    "POST" to "POST",
                                    "GET" to "GET",
                                    "PUT" to "PUT",
                                    "PATCH" to "PATCH",
                                    "DELETE" to "DELETE",
                                    "HEAD" to "HEAD",
                                ),
                        ),
                        ConfigFieldSpec.CodeTemplateField(
                            key = "queryParams",
                            label = "Query Parameters",
                            tooltip = "Key-value query parameters appended to the URL (e.g. limit=10&page=1)",
                            minLines = 2,
                        ),
                        ConfigFieldSpec.CodeTemplateField(
                            key = "headers",
                            label = "HTTP Headers",
                            minLines = 2,
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "bodyType",
                            label = "Body Type",
                            options =
                                listOf(
                                    "JSON" to "JSON (application/json)",
                                    "FORM_DATA" to "Form Data (x-www-form-urlencoded)",
                                    "RAW" to "Raw Text (text/plain)",
                                    "NONE" to "None (No Body)",
                                ),
                        ),
                        ConfigFieldSpec.CodeTemplateField(
                            key = "bodyTemplate",
                            label = "Body Template / Payload",
                            minLines = 3,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "expectedStatus",
                            label = "Expected HTTP Status (Optional)",
                            placeholder = "200",
                            tooltip = "Expected response status code (defaults to 200, accepting any 2xx response).",
                            singleLine = true,
                        ),
                    ),
            ),
            // 9. Send Notification Action
            NodePluginManifest(
                typeId = SEND_NOTIFICATION_ACTION,
                displayName = "Send System Notification",
                description = "Displays a system notification on device",
                category = NodeCategory.ACTION,
                iconResName = "ic_node_send_notification",
                requiredPermissions = platformPostNotificationsPermissions(),
                outputVariables = emptyList(),
                defaultConfigJson = """{"title":"ZopHop Notification","body":"${'$'}{body}"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.CodeTemplateField(
                            key = "title",
                            label = "Notification Title",
                            tooltip = "Use \${variable} placeholders",
                            minLines = 1,
                            singleLine = true,
                        ),
                        ConfigFieldSpec.CodeTemplateField(
                            key = "body",
                            label = "Notification Content",
                            minLines = 2,
                            singleLine = false,
                        ),
                    ),
            ),
            // 9a-2. Send Notification to Companion Device(s)
            NodePluginManifest(
                typeId = COMPANION_NOTIFICATION_ACTION,
                displayName = "Notify Companion",
                description = "Sends a live notification to linked Desktop companion device(s)",
                category = NodeCategory.ACTION,
                iconResName = "ic_node_send_notification",
                outputVariables = listOf("companion_status", "companion_target_count", "companion_targets"),
                defaultConfigJson = """{"targetPeerId":"ALL","title":"ZopHop Alert","body":"${'$'}{body}","otpCode":"","playSound":"true"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "targetPeerId",
                            label = "Target Companion Device",
                            placeholder = "ALL",
                            tooltip = "Choose a linked Desktop companion or ALL to notify every linked device",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.CodeTemplateField(
                            key = "title",
                            label = "Notification Title",
                            tooltip = "Use \${variable} placeholders",
                            minLines = 1,
                            singleLine = true,
                        ),
                        ConfigFieldSpec.CodeTemplateField(
                            key = "body",
                            label = "Notification Content",
                            tooltip = "Supports \${body}, \${sender}, \${code}, etc.",
                            minLines = 2,
                            singleLine = false,
                        ),
                        ConfigFieldSpec.CodeTemplateField(
                            key = "otpCode",
                            label = "OTP / Code (Optional)",
                            tooltip = "Optional pre-extracted OTP (e.g. \${code}). Desktop also auto-detects OTPs from the body.",
                            minLines = 1,
                            singleLine = true,
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "playSound",
                            label = "Play Chime on Desktop",
                            options =
                                listOf(
                                    "true" to "Enabled",
                                    "false" to "Silent",
                                ),
                        ),
                    ),
            ),
            // 9b. Message Sink (Save to Chats)
            NodePluginManifest(
                typeId = MESSAGE_SINK_ACTION,
                displayName = "Message Sink",
                description = "Stores incoming or formatted messages locally as organized chat threads",
                category = NodeCategory.ACTION,
                iconResName = "ic_node_message_sink",
                outputVariables = listOf("chat_id", "chat_title", "chat_message_id", "chat_saved_at"),
                defaultConfigJson = """{"chatTitle":"${'$'}{sender}","chatThread":"","senderName":"${'$'}{sender}","messageBody":"${'$'}{body}","sourceLabel":"${'$'}{topic}","direction":"INCOMING","notifyMode":"NONE","notificationTitle":""}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "chatTitle",
                            label = "Chat / Conversation Name",
                            placeholder = "\${sender} or Server Alerts",
                            tooltip = "Conversation title shown in the Chats tab. Supports \${sender}, \${peer_name}, \${topic}, etc.",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "chatThread",
                            label = "Thread Grouping Key (Optional)",
                            placeholder = "\${sender}",
                            tooltip = "Messages sharing the same thread key are grouped into one chat. Defaults to Chat Name or sender.",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "senderName",
                            label = "Sender Display Name (Optional)",
                            placeholder = "\${sender}",
                            tooltip = "Sender label displayed on the message bubble. Defaults to \${sender} or workflow name.",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.CodeTemplateField(
                            key = "messageBody",
                            label = "Message Body",
                            tooltip = "Message content to store in the chat. Supports \${body}, \${code}, \${formatted_payload}, etc.",
                            minLines = 3,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "sourceLabel",
                            label = "Topic / Tag (Optional)",
                            placeholder = "\${topic}",
                            tooltip = "Optional topic or tag label stored with the message",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "direction",
                            label = "Message Direction",
                            tooltip = "Choose whether stored messages render as incoming (left) or outgoing (right) chat bubbles.",
                            options =
                                listOf(
                                    "INCOMING" to "Incoming (Left Bubble)",
                                    "OUTGOING" to "Outgoing (Right Bubble)",
                                ),
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "notifyMode",
                            label = "Chat Notification",
                            tooltip = "Controls whether storing a message posts an Android conversation notification that opens this chat thread.",
                            options =
                                listOf(
                                    "NONE" to "Off (Store Silently)",
                                    "HIGH" to "Alert Notification (Sound & Heads-up)",
                                    "SILENT" to "Silent Notification (No Sound)",
                                ),
                        ),
                        ConfigFieldSpec.TextField(
                            key = "notificationTitle",
                            label = "Notification Title (Optional)",
                            placeholder = "\${chat_title}",
                            tooltip = "Custom notification title when Chat Notification is enabled. Defaults to Chat / Conversation Name.",
                            singleLine = true,
                        ),
                    ),
            ),
            // 10. VPN Condition Check
            NodePluginManifest(
                typeId = VPN_CHECK,
                displayName = "VPN Condition Check",
                description = "Inspects VPN tunnel state (WireGuard, Tailscale, OpenVPN, tun), exposes connection variables, and verifies connection requirements",
                category = NodeCategory.LOGIC,
                iconResName = "ic_node_vpn",
                outputVariables = listOf("vpn_connected", "vpn_interface", "vpn_type"),
                defaultConfigJson = """{"requireConnected":"true"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.DropdownField(
                            key = "requireConnected",
                            label = "VPN Connection Requirement",
                            options =
                                listOf(
                                    "true" to "Require VPN Connected",
                                    "false" to "Don't Require (Inspect & Expose Variables)",
                                ),
                        ),
                        ConfigFieldSpec.TextField(
                            key = "requiredInterface",
                            label = "Required Interface Filter (Optional)",
                            placeholder = "tun, wg, or tailscale",
                            singleLine = true,
                        ),
                    ),
            ),
            // 11. GPS / Location Condition Check
            NodePluginManifest(
                typeId = GPS_CHECK,
                displayName = "GPS / Location Condition Check",
                description = "Checks if device Location / GPS hardware is enabled, captures coordinates, exposes location variables, and validates state",
                category = NodeCategory.LOGIC,
                iconResName = "ic_node_gps",
                requiredPermissions =
                    listOf(
                        "android.permission.ACCESS_FINE_LOCATION",
                        "android.permission.ACCESS_COARSE_LOCATION",
                    ),
                outputVariables = listOf("gps_enabled", "latitude", "longitude", "accuracy", "maps_url", "location_provider"),
                defaultConfigJson = """{"requireGpsEnabled":"true","fetchCoordinates":"true","requireHighAccuracy":"true"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.DropdownField(
                            key = "requireGpsEnabled",
                            label = "GPS Hardware Requirement",
                            options =
                                listOf(
                                    "true" to "Require Location / GPS Enabled",
                                    "false" to "Don't Require (Inspect & Expose Variables)",
                                ),
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "fetchCoordinates",
                            label = "Fetch Coordinates",
                            options =
                                listOf(
                                    "true" to "Fetch Current Coordinates (Latitude, Longitude)",
                                    "false" to "Status Only",
                                ),
                        ),
                    ),
            ),
            // 12. Internet & Network Condition Check
            NodePluginManifest(
                typeId = INTERNET_CHECK,
                displayName = "Internet & Network Condition Check",
                description = "Inspects active Internet connectivity and network transport (Wi-Fi, Cellular, Ethernet), exposes variables, and validates requirements",
                category = NodeCategory.LOGIC,
                iconResName = "ic_node_internet",
                requiredPermissions =
                    listOf(
                        "android.permission.ACCESS_NETWORK_STATE",
                    ),
                outputVariables = listOf("internet_connected", "network_type", "is_metered"),
                defaultConfigJson = """{"requireInternet":"true","requireConnected":"true","requiredNetworkType":"ANY"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.DropdownField(
                            key = "requireInternet",
                            label = "Internet Connection Requirement",
                            options =
                                listOf(
                                    "true" to "Require Active Connection",
                                    "false" to "Don't Require (Inspect Only)",
                                ),
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "requiredNetworkType",
                            label = "Required Transport Type",
                            options =
                                listOf(
                                    "ANY" to "Any Internet Connection",
                                    "WIFI" to "Wi-Fi Only",
                                    "CELLULAR" to "Cellular Only",
                                ),
                        ),
                    ),
            ),
            // 13. Bluetooth Condition Check
            NodePluginManifest(
                typeId = BLUETOOTH_CHECK,
                displayName = "Bluetooth Condition Check",
                description = "Inspects Bluetooth power status (on/off), connected accessories/devices, exposes device variables, and validates state",
                category = NodeCategory.LOGIC,
                iconResName = "ic_node_bluetooth",
                requiredPermissions =
                    listOf(
                        "android.permission.BLUETOOTH",
                        "android.permission.BLUETOOTH_CONNECT",
                    ),
                outputVariables =
                    listOf(
                        "bluetooth_enabled",
                        "bluetooth_connected",
                        "connected_device_name",
                        "connected_device_address",
                        "bonded_device_count",
                    ),
                defaultConfigJson = """{"requireBluetoothEnabled":"true","requireConnected":"false"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.DropdownField(
                            key = "requireBluetoothEnabled",
                            label = "Bluetooth Power Requirement",
                            options =
                                listOf(
                                    "true" to "Require Bluetooth On",
                                    "false" to "Don't Require (Inspect Only)",
                                ),
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "requireConnected",
                            label = "Connected Device Requirement",
                            options =
                                listOf(
                                    "false" to "Don't Require",
                                    "true" to "Require Connected Device",
                                ),
                        ),
                        ConfigFieldSpec.TextField(
                            key = "targetDeviceName",
                            label = "Target Device Name Filter (Optional)",
                            placeholder = "Car Audio, AirPods, Headset",
                            singleLine = true,
                        ),
                    ),
            ),
            // 14. SIM Card Condition Check
            NodePluginManifest(
                typeId = SIM_CHECK,
                displayName = "SIM Card Condition Check",
                description = "Inspects SIM card ready status, carrier name, active subscriptions, exposes carrier variables, and validates requirements",
                category = NodeCategory.LOGIC,
                iconResName = "ic_node_sim",
                requiredPermissions =
                    listOf(
                        "android.permission.READ_PHONE_STATE",
                    ),
                outputVariables = listOf("sim_ready", "carrier_name", "sim_count", "is_roaming"),
                defaultConfigJson = """{"requireSimReady":"true"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.DropdownField(
                            key = "requireSimReady",
                            label = "SIM Ready Requirement",
                            options =
                                listOf(
                                    "true" to "Require Ready SIM Card",
                                    "false" to "Don't Require (Inspect Only)",
                                ),
                        ),
                        ConfigFieldSpec.TextField(
                            key = "requiredCarrier",
                            label = "Required Carrier Filter (Optional)",
                            placeholder = "Jio, Airtel, T-Mobile",
                            singleLine = true,
                        ),
                    ),
            ),
            // 15. Battery & Power Condition Check
            NodePluginManifest(
                typeId = BATTERY_CHECK,
                displayName = "Battery & Power Condition Check",
                description = "Inspects battery level percentage, charging status, exposes power variables, and validates battery requirements",
                category = NodeCategory.LOGIC,
                iconResName = "ic_node_battery",
                outputVariables = listOf("battery_percent", "is_charging", "charging_status"),
                defaultConfigJson = """{"minBatteryPercent":"15","requireCharging":"false"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "minBatteryPercent",
                            label = "Minimum Battery Level (%)",
                            placeholder = "15",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "requireCharging",
                            label = "Require Device Charging",
                            options =
                                listOf(
                                    "false" to "Don't Require Charging",
                                    "true" to "Require Charging",
                                ),
                        ),
                    ),
            ),
        )

    override fun getCredentialSpecs(): List<CredentialSpec> =
        listOf(
            CredentialSpec(
                typeId = CredentialType.BEARER_TOKEN,
                displayName = "Bearer Token (API Key)",
                description = "Encrypted API Bearer Token key",
                fields =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "token",
                            label = "Token / API Key",
                            singleLine = true,
                            isSecret = true,
                        ),
                    ),
            ),
            CredentialSpec(
                typeId = CredentialType.BASIC_AUTH,
                displayName = "Basic Auth (Username & Password)",
                description = "HTTP Basic Authentication credentials",
                fields =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "username",
                            label = "Username",
                            singleLine = true,
                        ),
                        ConfigFieldSpec.TextField(
                            key = "password",
                            label = "Password",
                            singleLine = true,
                            isSecret = true,
                        ),
                    ),
            ),
            CredentialSpec(
                typeId = CredentialType.HEADER_SET,
                displayName = "Custom Headers",
                description = "Custom HTTP headers string",
                fields =
                    listOf(
                        ConfigFieldSpec.CodeTemplateField(
                            key = "headers",
                            label = "Custom Headers (Key: Value)",
                            minLines = 3,
                        ),
                    ),
            ),
        )

    override fun validateConfig(
        typeId: String,
        configJson: String,
    ): String? {
        val config = parseJsonObjectSafe(configJson)
        return when {
            typeId.contains("SEND_SMS_ACTION", ignoreCase = true) -> validateSmsAction(config)
            typeId.contains("SEND_NOTIFICATION_ACTION", ignoreCase = true) -> validateNotificationAction(config)
            typeId.contains("COMPANION_NOTIFICATION_ACTION", ignoreCase = true) -> validateNotificationAction(config)
            typeId.contains("MESSAGE_SINK_ACTION", ignoreCase = true) -> validateMessageSinkAction(config)
            typeId.contains("HTTP_ACTION", ignoreCase = true) -> validateHttpAction(config)
            typeId.contains("REGEX_PARSER", ignoreCase = true) ||
                typeId.contains("PARSE_NOTIFICATION", ignoreCase = true) -> validateRegexParser(config)
            typeId.contains("JSON_PARSER", ignoreCase = true) -> validateJsonParser(config)
            typeId.contains("TEMPLATE_FORMATTER", ignoreCase = true) -> validateTemplateFormatter(config)
            typeId.contains("CONDITION", ignoreCase = true) -> validateCondition(config)
            typeId.contains("CRON_TRIGGER", ignoreCase = true) -> validateCronTrigger(config)
            else -> null
        }
    }

    private fun validateSmsAction(config: JsonObject): String? {
        val recipient = config.optString("recipient", "").trim()
        val body = config.optString("body", "").trim().ifEmpty { "\${body}" }
        return when {
            recipient.isBlank() -> "Recipient phone number cannot be blank."
            body.isBlank() -> "Message body cannot be blank."
            else -> null
        }
    }

    private fun validateNotificationAction(config: JsonObject): String? {
        val title = config.optString("title", "").trim().ifEmpty { "ZopHop Notification" }
        val body = config.optString("body", "").trim().ifEmpty { "\${body}" }
        return when {
            title.isBlank() -> "Notification title cannot be blank."
            body.isBlank() -> "Notification content body cannot be blank."
            else -> null
        }
    }

    private fun validateMessageSinkAction(config: JsonObject): String? {
        val messageBody =
            config.optString("messageBody", "").trim().ifEmpty {
                config.optString("body", "").trim().ifEmpty { "\${body}" }
            }
        return if (messageBody.isBlank()) "Message body cannot be blank." else null
    }

    private fun validateHttpAction(config: JsonObject): String? {
        val credentialId = config.optString("credentialId", "").trim()
        val url = config.optString("url", "").ifBlank { config.optString("serverUrl", "") }.trim()
        val expectedStatus = config.optString("expectedStatus", "").trim()
        val expectedCode = expectedStatus.toIntOrNull()
        return when {
            url.isBlank() && credentialId.isBlank() -> "HTTP URL cannot be blank."
            url.isNotBlank() &&
                !url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true) -> "HTTP URL must start with http:// or https://."
            expectedStatus.isNotBlank() && (expectedCode == null || expectedCode !in 100..599) ->
                "Expected HTTP status must be a valid status code (100-599)."
            else -> null
        }
    }

    private fun validateRegexParser(config: JsonObject): String? {
        val regex = config.optString("regex", "").trim().ifEmpty { "\\b\\d{6}\\b" }
        val outputKey = config.optString("outputKey", "").trim().ifEmpty { "code" }
        if (regex.isBlank()) return "Regular expression pattern cannot be blank."
        val safetyError = RegexSafety.validatePattern(regex)
        return when {
            safetyError != null -> "Invalid regular expression: $safetyError"
            outputKey.isBlank() -> "Output variable name cannot be blank."
            else -> null
        }
    }

    private fun validateJsonParser(config: JsonObject): String? {
        val jsonKey = config.optString("jsonKey", "").trim().ifEmpty { "data.status" }
        val outputKey = config.optString("outputKey", "").trim().ifEmpty { "parsedStatus" }
        return when {
            jsonKey.isBlank() -> "JSON path key cannot be blank."
            outputKey.isBlank() -> "Output variable name cannot be blank."
            else -> null
        }
    }

    private fun validateTemplateFormatter(config: JsonObject): String? {
        val template = config.optString("template", "").trim().ifEmpty { "\${body}" }
        return if (template.isBlank()) "Template text cannot be blank." else null
    }

    private fun validateCondition(config: JsonObject): String? {
        val variable = config.optString("variable", "").trim().ifEmpty { "status" }
        val operator = config.optString("operator", "").trim().ifEmpty { "EQUALS" }
        val value = config.optString("value", "")
        val isRegexOp = operator.equals("REGEX_MATCH", ignoreCase = true) ||
            operator.equals("NOT_REGEX_MATCH", ignoreCase = true)
        val regexError = if (isRegexOp && value.isNotBlank()) RegexSafety.validatePattern(value) else null
        return when {
            variable.isBlank() -> "Condition variable cannot be blank."
            operator.isBlank() -> "Condition operator must be selected."
            regexError != null -> "Invalid regular expression: $regexError"
            else -> null
        }
    }

    private fun validateCronTrigger(config: JsonObject): String? {
        val cronExpression = config.optString("cronExpression", "").trim().ifEmpty { "every 30m" }
        return if (cronExpression.isBlank()) "Schedule interval or cron expression cannot be blank." else null
    }

    override fun getHttpCredentialAdapters(): List<HttpCredentialAdapter> =
        listOf(
            BearerHttpCredentialAdapter,
            BasicAuthHttpCredentialAdapter,
            HeaderSetHttpCredentialAdapter,
        )
}

object BearerHttpCredentialAdapter : HttpCredentialAdapter {
    override val supportedCredentialType: String = CredentialType.BEARER_TOKEN

    override fun getSecretHeaderName(dataMap: Map<String, String>): String? =
        if (!dataMap["token"].isNullOrBlank()) "Authorization" else null

    override fun configureHttpNode(
        dataMap: Map<String, String>,
        currentConfig: Map<String, String>,
    ): Map<String, String> {
        val token = dataMap["token"]?.trim().orEmpty()
        return if (token.isNotBlank()) {
            mapOf("headers" to HttpHeaderConfigHelper.ensureHeaderPresent(currentConfig["headers"], "Authorization"))
        } else {
            emptyMap()
        }
    }

    override fun fillMissingHttpNodeConfig(
        dataMap: Map<String, String>,
        currentConfig: Map<String, String>,
    ): Map<String, String> {
        val token = dataMap["token"]?.trim().orEmpty()
        return if (token.isNotBlank() && currentConfig["headers"].isNullOrBlank()) {
            mapOf("headers" to "Authorization: ")
        } else {
            emptyMap()
        }
    }

    override fun applyToRequest(
        builder: Request.Builder,
        dataMap: Map<String, String>,
        context: ExecutionContext,
    ) {
        val token = context.interpolate(dataMap["token"] ?: "").trim()
        if (token.isNotBlank()) {
            builder.addHeader("Authorization", "Bearer $token")
        }
    }
}

object BasicAuthHttpCredentialAdapter : HttpCredentialAdapter {
    override val supportedCredentialType: String = CredentialType.BASIC_AUTH

    override fun getSecretHeaderName(dataMap: Map<String, String>): String? =
        if (!dataMap["username"].isNullOrBlank() || !dataMap["password"].isNullOrBlank()) "Authorization" else null

    override fun configureHttpNode(
        dataMap: Map<String, String>,
        currentConfig: Map<String, String>,
    ): Map<String, String> {
        val user = dataMap["username"]?.trim().orEmpty()
        val pass = dataMap["password"]?.trim().orEmpty()
        return if (user.isNotBlank() || pass.isNotBlank()) {
            mapOf("headers" to HttpHeaderConfigHelper.ensureHeaderPresent(currentConfig["headers"], "Authorization"))
        } else {
            emptyMap()
        }
    }

    override fun fillMissingHttpNodeConfig(
        dataMap: Map<String, String>,
        currentConfig: Map<String, String>,
    ): Map<String, String> {
        val user = dataMap["username"]?.trim().orEmpty()
        val pass = dataMap["password"]?.trim().orEmpty()
        return if ((user.isNotBlank() || pass.isNotBlank()) && currentConfig["headers"].isNullOrBlank()) {
            mapOf("headers" to "Authorization: ")
        } else {
            emptyMap()
        }
    }

    override fun applyToRequest(
        builder: Request.Builder,
        dataMap: Map<String, String>,
        context: ExecutionContext,
    ) {
        val user = context.interpolate(dataMap["username"] ?: "").trim()
        val pass = context.interpolate(dataMap["password"] ?: "").trim()
        val authHeader = okhttp3.Credentials.basic(user, pass)
        builder.addHeader("Authorization", authHeader)
    }
}

object HeaderSetHttpCredentialAdapter : HttpCredentialAdapter {
    override val supportedCredentialType: String = CredentialType.HEADER_SET

    override fun configureHttpNode(
        dataMap: Map<String, String>,
        currentConfig: Map<String, String>,
    ): Map<String, String> {
        val headers = dataMap["headers"]?.trim().orEmpty()
        return if (headers.isNotBlank()) {
            mapOf("headers" to headers)
        } else {
            emptyMap()
        }
    }

    override fun fillMissingHttpNodeConfig(
        dataMap: Map<String, String>,
        currentConfig: Map<String, String>,
    ): Map<String, String> {
        val headers = dataMap["headers"]?.trim().orEmpty()
        return if (headers.isNotBlank() && currentConfig["headers"].isNullOrBlank()) {
            mapOf("headers" to headers)
        } else {
            emptyMap()
        }
    }

    override fun applyToRequest(
        builder: Request.Builder,
        dataMap: Map<String, String>,
        context: ExecutionContext,
    ) {
        val headers = dataMap["headers"] ?: ""
        HttpHeaderUtils.parseHeaders(context.interpolate(headers)).forEach { (k, v) ->
            builder.addHeader(k, v)
        }
    }
}
