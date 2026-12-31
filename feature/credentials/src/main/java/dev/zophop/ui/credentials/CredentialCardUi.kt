@file:Suppress("MatchingDeclarationName")

package dev.zophop.ui.credentials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType

private val CredentialCardShape = RoundedCornerShape(14.dp)
private val CredentialIconShape = RoundedCornerShape(10.dp)
private val CredentialBannerShape = RoundedCornerShape(8.dp)
private val CredentialBadgeShape = RoundedCornerShape(4.dp)

@Composable
fun BiometricSecuritySuggestionBanner(
    onEnableClick: () -> Unit,
    onDismissClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        colors =
            CardDefaults.outlinedCardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Enhance Vault Security",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                IconButton(
                    onClick = onDismissClick,
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss Suggestion",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Text(
                text = "Require Biometrics or Device Credentials (PIN, Pattern, Password) to reveal secret passwords & tokens in your Vault.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Button(
                    onClick = onEnableClick,
                    modifier = Modifier.heightIn(min = 34.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Enable Biometric Lock", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CredentialCardItem(
    credential: Credential,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    linkedWorkflowCount: Int = 0,
    linkedPreconditionCount: Int = 0,
    isMissingPlugin: Boolean = false,
    isP2pActionBusy: Boolean = false,
    onP2pPing: () -> Unit = {},
    onP2pHello: () -> Unit = {},
    onP2pRotateSecret: () -> Unit = {},
    onP2pRepair: () -> Unit = {},
    onP2pDeliveryPolicy: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    OutlinedCard(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onEdit),
        shape = CredentialCardShape,
        colors = CardDefaults.outlinedCardColors(containerColor = cs.surface),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(36.dp)
                                .background(cs.primaryContainer.copy(alpha = 0.7f), CredentialIconShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Column {
                        Text(
                            text = credential.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = credential.type.replace("_", " "),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            fontSize = 11.sp,
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete",
                            tint = cs.error,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (isMissingPlugin) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(cs.tertiaryContainer.copy(alpha = 0.65f), CredentialBannerShape)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = cs.tertiary,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Plugin not installed (${credential.type})",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onTertiaryContainer,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isMissingPlugin) {
                    Row(
                        modifier =
                            Modifier
                                .background(cs.tertiaryContainer, CredentialBadgeShape)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = cs.onTertiaryContainer, modifier = Modifier.size(11.dp))
                        Text(
                            text = "Missing Plugin",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onTertiaryContainer,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                val wfBg = if (linkedWorkflowCount > 0) cs.primaryContainer.copy(alpha = 0.8f) else cs.surfaceContainerLow
                val wfFg = if (linkedWorkflowCount > 0) cs.onPrimaryContainer else cs.onSurfaceVariant
                Row(
                    modifier =
                        Modifier
                            .background(wfBg, CredentialBadgeShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Default.AccountTree, contentDescription = null, tint = wfFg, modifier = Modifier.size(11.dp))
                    Text(
                        text =
                            if (linkedWorkflowCount > 0) {
                                "$linkedWorkflowCount Workflow${if (linkedWorkflowCount > 1) "s" else ""}"
                            } else {
                                "No Workflows"
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = wfFg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                val pcBg = if (linkedPreconditionCount > 0) cs.secondaryContainer.copy(alpha = 0.8f) else cs.surfaceContainerLow
                val pcFg = if (linkedPreconditionCount > 0) cs.onSecondaryContainer else cs.onSurfaceVariant
                Row(
                    modifier =
                        Modifier
                            .background(pcBg, CredentialBadgeShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, tint = pcFg, modifier = Modifier.size(11.dp))
                    Text(
                        text =
                            if (linkedPreconditionCount > 0) {
                                "$linkedPreconditionCount Precondition${if (linkedPreconditionCount > 1) "s" else ""}"
                            } else {
                                "No Preconditions"
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = pcFg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (credential.type == CredentialType.P2P_PEER) {
                val username = credential.dataMap["username"].orEmpty().trim()
                if (username.isNotBlank()) {
                    Text(
                        text = "@$username",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val ep = credential.dataMap["primaryEndpoint"].orEmpty().ifBlank { credential.dataMap["fallbackEndpoint"].orEmpty() }
                val kv = credential.dataMap["keyVersion"].orEmpty().ifBlank { "1" }
                if (ep.isNotBlank()) {
                    Text(
                        text = "Endpoint: $ep (v$kv)",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    OutlinedButton(onClick = onP2pPing, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.heightIn(min = 30.dp)) {
                        Text("Ping", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = onP2pHello, enabled = !isP2pActionBusy, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.heightIn(min = 30.dp)) {
                        if (isP2pActionBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.8.dp)
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text("Hello", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = onP2pRotateSecret, enabled = !isP2pActionBusy, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.heightIn(min = 30.dp)) {
                        Text("Rotate Secret", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = onP2pRepair, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.heightIn(min = 30.dp)) {
                        Text("Re-pair QR", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = onP2pDeliveryPolicy, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.heightIn(min = 30.dp)) {
                        Text("Queue Rules", fontSize = 11.sp)
                    }
                }
            }
        }
    }
}
