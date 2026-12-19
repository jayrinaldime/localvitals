package com.watchcompanion.app.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.watchcompanion.app.R
import com.watchcompanion.app.data.remote.discovery.DiscoveredServer
import com.watchcompanion.app.data.remote.discovery.LanServerDiscovery
import com.watchcompanion.app.ui.theme.WatchTheme

/**
 * Compact 1-tap picker showing LocalVitals servers discovered on the local Wi-Fi network.
 * Automatically starts discovery while visible and stops on dispose / `ON_STOP`.
 */
@Composable
fun DiscoveredServersSection(
    onSelectServer: (DiscoveredServer) -> Unit,
    modifier: Modifier = Modifier,
    discovery: LanServerDiscovery? = null
) {
    if (discovery == null) return

    val colors = WatchTheme.colors
    val context = LocalContext.current

    fun hasLocalNetPermission(): Boolean {
        if (Build.VERSION.SDK_INT < 37) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_LOCAL_NETWORK
        ) == PackageManager.PERMISSION_GRANTED
    }

    var permissionGranted by remember { mutableStateOf(hasLocalNetPermission()) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = granted
        if (granted) {
            discovery.start()
        }
    }

    val servers by discovery.servers.collectAsStateWithLifecycle()
    val isSearching by discovery.isSearching.collectAsStateWithLifecycle()

    LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) {
        permissionGranted = hasLocalNetPermission()
        if (permissionGranted) {
            discovery.start()
        }
    }

    LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) {
        discovery.stop()
    }

    DisposableEffect(discovery) {
        onDispose {
            discovery.stop()
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.bgSurface,
        border = BorderStroke(1.dp, colors.borderSubtle),
        modifier = modifier
            .fillMaxWidth()
            .testTag("discovered_servers_section")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.WifiFind,
                    contentDescription = null,
                    tint = colors.borderFocus,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.discovery_section_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (isSearching) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = colors.borderFocus,
                        modifier = Modifier.size(16.dp)
                    )
                } else if (permissionGranted) {
                    IconButton(
                        onClick = { discovery.start() },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.discovery_scan_again),
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (!permissionGranted) {
                Text(
                    text = stringResource(R.string.discovery_permission_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
                OutlinedButton(
                    onClick = {
                        permissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.discovery_grant_permission))
                }
            } else if (servers.isEmpty()) {
                Text(
                    text = if (isSearching) {
                        stringResource(R.string.discovery_searching)
                    } else {
                        stringResource(R.string.discovery_empty)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    servers.forEach { server ->
                        DiscoveredServerRow(
                            server = server,
                            onClick = { onSelectServer(server) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoveredServerRow(server: DiscoveredServer, onClick: () -> Unit) {
    val colors = WatchTheme.colors
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = colors.bgElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("discovered_server_${server.host}_${server.port}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = server.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Text(
                    text = server.baseUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            if (server.authRequired) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.borderFocus.copy(alpha = 0.14f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = colors.borderFocus,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.discovery_token_required),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.borderFocus
                        )
                    }
                }
            }
        }
    }
}
