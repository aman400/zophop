package dev.zophop.ui.preconditions

import dev.zophop.core.ui.preconditions.convertLegacyPreconditionToChain
import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.ui.workflows.WorkflowUiHelper

internal fun convertLegacyToNodesAndConns(
    precondition: PreconditionEntity?,
): Pair<List<WorkflowNode>, List<WorkflowConnection>> =
    convertLegacyPreconditionToChain(
        precondition = precondition,
        defaultConfigProvider = { nodeType -> WorkflowUiHelper.getDefaultConfigForType(nodeType) },
    )
