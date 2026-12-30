package dev.zophop.domain.engine.executors

import android.content.Context
import android.os.Build
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextClassifier
import android.view.textclassifier.TextLinks
import dev.zophop.data.ChatDirection
import dev.zophop.domain.engine.ContextualAction
import dev.zophop.domain.engine.ContextualActionExtractor
import dev.zophop.domain.engine.ContextualActionType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

typealias ChatContextualActionType = ContextualActionType
typealias ChatContextualAction = ContextualAction

/**
 * Play-Services-free, 100% offline contextual action extractor combining deterministic
 * domain rules (via [ContextualActionExtractor]) with AOSP [TextClassifier].
 */
object ChatContextualActionEngine {
    private const val TEXT_CLASSIFIER_TIMEOUT_MS = 450L
    private const val MAX_OS_CLASSIFIER_TEXT_LENGTH = 512

    fun extractFastActions(
        body: String,
        sender: String = "",
        topic: String = "",
        workflowName: String = "",
        direction: String = ChatDirection.INCOMING,
        maxActions: Int = ContextualActionExtractor.MAX_CONTEXTUAL_ACTIONS_DEFAULT,
    ): List<ChatContextualAction> =
        ContextualActionExtractor.extractFastActions(
            body = body,
            sender = sender,
            topic = topic,
            workflowName = workflowName,
            direction = direction,
            maxActions = maxActions,
        )

    fun mayNeedOsClassifier(
        body: String,
        fastActions: List<ChatContextualAction>? = null,
    ): Boolean {
        val trimmed = body.trim()
        if (trimmed.length < ContextualActionExtractor.MIN_BODY_LENGTH ||
            trimmed.length > MAX_OS_CLASSIFIER_TEXT_LENGTH
        ) {
            return false
        }
        val hasMaps = fastActions?.any { it.type == ChatContextualActionType.OPEN_MAPS } == true
        val hasCalendar = fastActions?.any { it.type == ChatContextualActionType.ADD_CALENDAR_EVENT } == true
        val needsAddressLookup =
            !hasMaps &&
                trimmed.length >= ContextualActionExtractor.MIN_ADDRESS_LENGTH &&
                ((trimmed.any { it.isDigit() } && trimmed.contains(' ')) || trimmed.contains(','))
        val needsCalendarLookup = !hasCalendar && ContextualActionExtractor.EVENT_CUE_REGEX.containsMatchIn(trimmed)
        return needsAddressLookup || needsCalendarLookup
    }

    suspend fun extractContextualActions(
        context: Context,
        body: String,
        sender: String = "",
        topic: String = "",
        workflowName: String = "",
        direction: String = ChatDirection.INCOMING,
        maxActions: Int = ContextualActionExtractor.MAX_CONTEXTUAL_ACTIONS_DEFAULT,
    ): List<ChatContextualAction> =
        withContext(Dispatchers.Default) {
            val trimmed = body.trim()
            if (trimmed.length < ContextualActionExtractor.MIN_BODY_LENGTH) return@withContext emptyList()

            val urls = ContextualActionExtractor.extractUrls(trimmed)
            val fastActions =
                extractFastActions(
                    body = trimmed,
                    sender = sender,
                    topic = topic,
                    workflowName = workflowName,
                    direction = direction,
                    maxActions = maxActions,
                ).toMutableList()

            val hasMaps = fastActions.any { it.type == ChatContextualActionType.OPEN_MAPS }
            val hasCalendar = fastActions.any { it.type == ChatContextualActionType.ADD_CALENDAR_EVENT }
            val needsOsClassifier = mayNeedOsClassifier(trimmed, fastActions)
            val osEntities =
                if (needsOsClassifier && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    withTimeoutOrNull(TEXT_CLASSIFIER_TIMEOUT_MS.milliseconds) {
                        classifyWithOsTextClassifier(context, trimmed)
                    }
                } else {
                    null
                }

            if (osEntities != null) {
                if (!hasMaps && osEntities.addresses.isNotEmpty()) {
                    ContextualActionExtractor.extractMapsAction(
                        body = trimmed,
                        urls = urls,
                        classifierAddresses = osEntities.addresses,
                    )?.let(fastActions::add)
                }
                if (!hasCalendar &&
                    osEntities.dateTexts.isNotEmpty() &&
                    ContextualActionExtractor.EVENT_CUE_REGEX.containsMatchIn(trimmed)
                ) {
                    ContextualActionExtractor.buildCalendarAction(
                        body = trimmed,
                        dateSnippet = osEntities.dateTexts.first(),
                        beginMillis = ContextualActionExtractor.parseBestEffortMillis(osEntities.dateTexts.first()),
                    ).let(fastActions::add)
                }
            }

            ContextualActionExtractor.finalizeActions(fastActions, maxActions)
        }

    private data class OsClassifierEntities(
        val addresses: List<String> = emptyList(),
        val dateTexts: List<String> = emptyList(),
    )

    private fun classifyWithOsTextClassifier(
        context: Context,
        text: String,
    ): OsClassifierEntities {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return OsClassifierEntities()
        return runCatching {
            val manager =
                context.getSystemService(TextClassificationManager::class.java)
                    ?: return OsClassifierEntities()
            val classifier = manager.textClassifier
            val request =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val entityConfig =
                        TextClassifier.EntityConfig
                            .Builder()
                            .setIncludedTypes(
                                listOf(
                                    TextClassifier.TYPE_ADDRESS,
                                    TextClassifier.TYPE_DATE,
                                    TextClassifier.TYPE_DATE_TIME,
                                ),
                            ).build()
                    TextLinks.Request
                        .Builder(text)
                        .setEntityConfig(entityConfig)
                        .build()
                } else {
                    TextLinks.Request
                        .Builder(text)
                        .build()
                }
            val links = classifier.generateLinks(request)
            val addresses = mutableListOf<String>()
            val dates = mutableListOf<String>()
            for (link in links.links) {
                val start = link.start.coerceIn(0, text.length)
                val end = link.end.coerceIn(start, text.length)
                if (end <= start) continue
                val slice = text.substring(start, end).trim()
                if (slice.isBlank()) continue
                var bestType = ""
                var bestScore = -1f
                for (idx in 0 until link.entityCount) {
                    val entityType = link.getEntity(idx)
                    val score = link.getConfidenceScore(entityType)
                    if (score > bestScore) {
                        bestScore = score
                        bestType = entityType
                    }
                }
                when (bestType) {
                    TextClassifier.TYPE_ADDRESS -> addresses.add(slice)
                    TextClassifier.TYPE_DATE, TextClassifier.TYPE_DATE_TIME -> dates.add(slice)
                }
            }
            OsClassifierEntities(addresses = addresses, dateTexts = dates)
        }.getOrDefault(OsClassifierEntities())
    }
}
