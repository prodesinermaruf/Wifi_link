package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.PublicOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.model.NetworkDiagnosticsInfo
import com.example.core.model.SpeedEndpointConfig
import com.example.ui.components.StatusBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStatusColors

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

@Composable
fun NetworkInfoScreen(
    diagnostics: NetworkDiagnosticsInfo,
    speedTestBaseUrl: String,
    onRefreshNetwork: () -> Unit,
    onSetSpeedTestBaseUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColors = LocalStatusColors.current
    var endpointDraft by remember(speedTestBaseUrl) { mutableStateOf(speedTestBaseUrl) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Network Information",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.testTag("network_info_title"),
                    )
                    Text(
                        text = "Live ConnectivityManager & interface telemetry",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onRefreshNetwork,
                    modifier = Modifier.testTag("refresh_network_info_button"),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh network telemetry")
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, statusColors.hairlineBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (diagnostics.isInternetAvailable) Icons.Filled.Public else Icons.Filled.PublicOff,
                            contentDescription = null,
                            tint = if (diagnostics.isInternetAvailable) statusColors.healthy else statusColors.danger,
                            modifier = Modifier.size(18.dp),
                        )
                        Text("Internet Connectivity", style = MaterialTheme.typography.titleSmall)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusBadge(
                            text = when {
                                diagnostics.isValidatedInternet -> "Validated Internet"
                                diagnostics.isInternetAvailable -> "Internet Present"
                                else -> "Offline"
                            },
                            textColor = if (diagnostics.isInternetAvailable) statusColors.healthy else statusColors.danger,
                            containerColor = if (diagnostics.isInternetAvailable) statusColors.healthyContainer else statusColors.dangerContainer,
                        )
                        StatusBadge(
                            text = if (diagnostics.isMetered) "Metered" else "Unmetered",
                            textColor = if (diagnostics.isMetered) statusColors.warning else MaterialTheme.colorScheme.primary,
                            containerColor = if (diagnostics.isMetered) statusColors.warningContainer else MaterialTheme.colorScheme.primaryContainer,
                        )
                    }

                    InfoLine("Active Transport", diagnostics.transportLabel)
                    InfoLine("Local IPv4", diagnostics.localIpv4 ?: "Unavailable")
                    InfoLine("Interface", diagnostics.interfaceName ?: "None")
                    InfoLine(
                        "Link Down / Up",
                        "${diagnostics.linkDownstreamKbps?.let { "${it / 1000} Mbps" } ?: "--"} / ${diagnostics.linkUpstreamKbps?.let { "${it / 1000} Mbps" } ?: "--"}",
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, statusColors.hairlineBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Filled.Dns, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text("DNS Resolvers", style = MaterialTheme.typography.titleSmall)
                    }
                    if (diagnostics.dnsServers.isEmpty()) {
                        Text(
                            text = "No active DNS servers reported by the current network.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        diagnostics.dnsServers.forEachIndexed { idx, dns ->
                            InfoLine("DNS ${idx + 1}", dns)
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, statusColors.hairlineBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Filled.Router, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text("Speed Test Server Endpoint", style = MaterialTheme.typography.titleSmall)
                    }
                    OutlinedTextField(
                        value = endpointDraft,
                        onValueChange = { endpointDraft = it },
                        label = { Text("Measurement Base URL (HTTPS/HTTP)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = {
                                endpointDraft = SpeedEndpointConfig.DEFAULT_SPEED_TEST_BASE_URL
                                onSetSpeedTestBaseUrl(SpeedEndpointConfig.DEFAULT_SPEED_TEST_BASE_URL)
                            },
                        ) {
                            Text("Reset Default")
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { onSetSpeedTestBaseUrl(endpointDraft) },
                            enabled = (endpointDraft.startsWith("https://") || endpointDraft.startsWith("http://")) &&
                                endpointDraft.trim().trimEnd('/') != speedTestBaseUrl,
                        ) {
                            Text("Save Server")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = JetBrainsMonoFontFamily,
        )
    }
}
