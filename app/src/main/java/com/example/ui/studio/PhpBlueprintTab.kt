package com.example.ui.studio

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PhpBlueprintTemplates
import com.example.model.RemoteAppConfig
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun PhpBlueprintTab(
    activeConfig: RemoteAppConfig,
    onCopiedMessage: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val liveJson = remember(activeConfig) { PhpBlueprintTemplates.formatConfigJson(activeConfig) }
    val phpStarter = remember { PhpBlueprintTemplates.generateStarterPhpCode() }
    val adminPanelPrompt = remember(activeConfig) {
        PhpBlueprintTemplates.generateAdminPanelBuilderPrompt(activeConfig)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Card 1: Copy Ready Prompt to Generate PHP Hosting Admin Panel
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "PHP Hosting Admin Panel Spec",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Text(
                    text = "Copy this complete specification prompt to generate your hosted PHP Admin Panel software. Once uploaded to your website hosting, every tab, menu, color, URL, or logo you save will automatically update this Android app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(adminPanelPrompt))
                        onCopiedMessage("Copied PHP Admin Panel specification prompt")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("copy_admin_prompt_button")
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.action_copy_prompt))
                }
            }
        }

        // Card 2: Starter app-config.php Endpoint
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Text("Starter app-config.php", style = MaterialTheme.typography.titleMedium)
                    }
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(phpStarter))
                            onCopiedMessage("Copied app-config.php starter code")
                        },
                        modifier = Modifier.testTag("copy_php_starter_button")
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy PHP")
                    }
                }
                CodeBlockPreview(code = phpStarter)
            }
        }

        // Card 3: Live Active JSON Contract
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.DataObject, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Live Active JSON", style = MaterialTheme.typography.titleMedium)
                    }
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(liveJson))
                            onCopiedMessage("Copied live configuration JSON")
                        },
                        modifier = Modifier.testTag("copy_live_json_button")
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy JSON")
                    }
                }
                Text(
                    text = "Any changes made in Live Builder are reflected here automatically. Save this as app-config.json on your PHP server.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                CodeBlockPreview(code = liveJson)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun CodeBlockPreview(code: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF0D1117),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = code,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFE2E8F0),
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(14.dp)
        )
    }
}
