package com.example.ui.studio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AdminPanelProfile
import com.example.model.TabViewStyle
import com.example.ui.components.DynamicAppLogo
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.webview.WebPulseUiState

@Composable
fun AdminPanelsTab(
    uiState: WebPulseUiState,
    onTestEndpoint: (endpointUrl: String, apiKey: String, tenantId: String) -> Unit,
    onAddAndActivatePanel: (panelName: String, endpointUrl: String, apiKey: String, tenantId: String) -> Unit,
    onSwitchPanel: (AdminPanelProfile) -> Unit,
    onDeletePanel: (String) -> Unit,
    onToggleAutoSyncOnLaunch: (Boolean) -> Unit
) {
    var panelName by rememberSaveable { mutableStateOf("") }
    var endpointUrl by rememberSaveable(uiState.remoteEndpointUrl) {
        mutableStateOf(uiState.remoteEndpointUrl)
    }
    var tenantId by rememberSaveable(uiState.tenantId) {
        mutableStateOf(uiState.tenantId)
    }
    var apiKey by rememberSaveable(uiState.apiKey) {
        mutableStateOf(uiState.apiKey)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Card 1: Connect a New / Existing PHP Admin Panel
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.AddCircleOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "Connect Web Hosting Admin Panel",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Add one or multiple PHP Admin Panel URLs. This app adapts its logo, theme, tabs, categories, and layout exclusively from whichever panel is active.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedTextField(
                    value = panelName,
                    onValueChange = { panelName = it },
                    label = { Text("Panel Label (Optional)") },
                    placeholder = { Text("e.g. Main ISP Panel / Brand B Panel") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("panel_name_input")
                )

                OutlinedTextField(
                    value = endpointUrl,
                    onValueChange = { endpointUrl = it },
                    label = { Text("PHP Config Endpoint URL") },
                    placeholder = { Text("https://yourdomain.com/app-config.php") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("php_endpoint_url_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = tenantId,
                        onValueChange = { tenantId = it },
                        label = { Text("Tenant / Panel ID") },
                        placeholder = { Text("default / isp1") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("php_tenant_id_input")
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("X-App-Key") },
                        placeholder = { Text("Optional") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("php_api_key_input")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-sync & rebuild on app launch",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Checks active PHP hosting panel every time the app boots",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.autoSyncOnLaunch,
                        onCheckedChange = onToggleAutoSyncOnLaunch,
                        modifier = Modifier.testTag("auto_sync_launch_switch")
                    )
                }

                // Test Result Banner
                val test = uiState.endpointTest
                if (test.isTesting || test.success != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = when (test.success) {
                            true -> StatusSuccess.copy(alpha = 0.14f)
                            false -> StatusError.copy(alpha = 0.14f)
                            null -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            when {
                                test.isTesting -> CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                test.success == true -> Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = StatusSuccess
                                )
                                else -> Icon(
                                    Icons.Filled.ErrorOutline,
                                    contentDescription = null,
                                    tint = StatusError
                                )
                            }
                            Text(
                                text = if (test.isTesting) "Fetching live JSON from PHP hosting…" else test.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onTestEndpoint(endpointUrl, apiKey, tenantId) },
                        enabled = endpointUrl.isNotBlank() && !test.isTesting,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("test_php_endpoint_button")
                    ) {
                        Text("Test JSON")
                    }
                    Button(
                        onClick = {
                            onAddAndActivatePanel(panelName, endpointUrl, apiKey, tenantId)
                            panelName = ""
                        },
                        enabled = endpointUrl.isNotBlank() && !test.isTesting,
                        modifier = Modifier
                            .weight(1.4f)
                            .testTag("connect_and_reboot_button")
                    ) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Connect & Load Panel")
                    }
                }
            }
        }

        // Card 2: Multi-Admin Panel Switcher
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Hub,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Column {
                        Text(
                            text = "Connected Admin Panels (${uiState.adminPanels.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Switch between independent Admin Panels at any time. Each panel loads its own logo, colors, tabs, categories, and layout.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (uiState.adminPanels.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No remote PHP Admin Panels connected yet. Paste your hosted app-config.php URL above to bind this app to your panel.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    uiState.adminPanels.forEach { panel ->
                        val isActive = panel.id == uiState.activePanelId
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            },
                            border = if (isActive) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                DynamicAppLogo(
                                    logoUrl = panel.cachedLogoUrl,
                                    size = 44.dp,
                                    cornerRadius = 12.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = panel.cachedAppName.ifBlank { panel.panelName },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (isActive) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = StatusSuccess
                                            ) {
                                                Text(
                                                    text = "ACTIVE",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = panel.endpointUrl + if (panel.tenantId.isNotBlank()) " (tenant: ${panel.tenantId})" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (panel.cachedVersion.isNotBlank()) {
                                        Text(
                                            text = "v${panel.cachedVersion} • ${panel.cachedTabCount} tabs • ${TabViewStyle.displayLabel(panel.cachedTabViewStyle)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onSwitchPanel(panel) },
                                    modifier = Modifier.testTag("switch_panel_${panel.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.SwapHoriz,
                                        contentDescription = "Switch to ${panel.panelName}",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = { onDeletePanel(panel.id) },
                                    modifier = Modifier.testTag("delete_panel_${panel.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "Remove ${panel.panelName}",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}
