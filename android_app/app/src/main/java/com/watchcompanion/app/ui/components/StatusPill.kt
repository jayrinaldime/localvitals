package com.watchcompanion.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals

/**
 * Visual states for the persistent Top Status Pill defined in `ui_design.md`.
 */
sealed interface SyncStatusState {
    data class Home(val lastSyncedRelative: String) : SyncStatusState

    data class AwayVpn(val lastSyncedRelative: String = "") : SyncStatusState

    data class Offline(val pendingCount: Int) : SyncStatusState

    data object LocalOnly : SyncStatusState

    data object SyncingWatch : SyncStatusState

    data object SyncingServer : SyncStatusState
}

data class SyncStatusDetails(
    val statusState: SyncStatusState = SyncStatusState.LocalOnly,
    val connectionModeLabel: String = "Local Only (No server configured)",
    val lastWatchSyncLabel: String = "Never",
    val lastServerSyncLabel: String = "Never",
    val pendingCount: Int = 0
)

fun SyncStatusState.displayLabel(): String = when (this) {
    is SyncStatusState.Home -> "Home · Synced $lastSyncedRelative"
    is SyncStatusState.AwayVpn -> "Away · VPN Synced"
    is SyncStatusState.Offline -> "Offline · $pendingCount pending"
    SyncStatusState.LocalOnly -> "Local Only"
    SyncStatusState.SyncingWatch -> "Syncing watch via BLE…"
    SyncStatusState.SyncingServer -> "Syncing server…"
}

@Composable
fun StatusPill(statusState: SyncStatusState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    val accentColor = when (statusState) {
        is SyncStatusState.Home -> colors.metricHrv
        is SyncStatusState.AwayVpn -> colors.metricEnergy
        is SyncStatusState.Offline -> colors.metricSteps
        SyncStatusState.LocalOnly -> colors.textMuted
        SyncStatusState.SyncingWatch,
        SyncStatusState.SyncingServer
        -> colors.metricEnergy
    }
    val isHollowDot = statusState is SyncStatusState.LocalOnly
    val isSyncing = statusState is SyncStatusState.SyncingWatch || statusState is SyncStatusState.SyncingServer

    Surface(
        onClick = onClick,
        modifier = modifier.testTag("status_pill"),
        shape = RoundedCornerShape(999.dp),
        color = colors.bgElevated,
        contentColor = colors.textPrimary,
        border = BorderStroke(1.dp, colors.borderSubtle)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusIndicatorIcon(
                isSyncing = isSyncing,
                isHollowDot = isHollowDot,
                accentColor = accentColor
            )
            Spacer(modifier = Modifier.width(7.dp))
            Text(
                text = statusState.displayLabel(),
                style = MaterialTheme.typography.labelLarge.tabularNumerals(),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StatusIndicatorIcon(isSyncing: Boolean, isHollowDot: Boolean, accentColor: Color) {
    when {
        isSyncing -> {
            CircularProgressIndicator(
                modifier = Modifier.size(11.dp),
                strokeWidth = 1.8.dp,
                color = accentColor
            )
        }
        isHollowDot -> {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .border(width = 1.5.dp, color = accentColor, shape = CircleShape)
            )
        }
        else -> {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
        }
    }
}

/**
 * Top app bar shared across all 4 top-level screens: title, optional compact profile avatar/initials,
 * and the persistent tappable [StatusPill].
 */
@Composable
fun WatchTopBar(
    title: String,
    statusState: SyncStatusState,
    onStatusPillClick: () -> Unit,
    modifier: Modifier = Modifier,
    profileInitials: String? = null,
    onProfileClick: (() -> Unit)? = null
) {
    val colors = WatchTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!profileInitials.isNullOrBlank()) {
                ProfileAvatarBadge(
                    initials = profileInitials,
                    onClick = onProfileClick
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
                maxLines = 1
            )
        }
        StatusPill(
            statusState = statusState,
            onClick = onStatusPillClick
        )
    }
}

@Composable
private fun ProfileAvatarBadge(initials: String, onClick: (() -> Unit)?) {
    val colors = WatchTheme.colors
    val content: @Composable () -> Unit = {
        Box(
            modifier = Modifier.size(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials.take(2).uppercase(),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = colors.metricEnergy
            )
        }
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = colors.bgElevated,
            border = BorderStroke(1.dp, colors.borderSubtle),
            content = content
        )
    } else {
        Surface(
            shape = CircleShape,
            color = colors.bgElevated,
            border = BorderStroke(1.dp, colors.borderSubtle),
            content = content
        )
    }
}

/**
 * Modal bottom sheet opened when tapping the persistent [StatusPill].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncStatusBottomSheet(
    details: SyncStatusDetails,
    onDismiss: () -> Unit,
    onSyncNowClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier.testTag("sync_status_sheet"),
        sheetState = sheetState,
        containerColor = colors.bgElevated,
        contentColor = colors.textPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Sync Status",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )
            Text(
                text = details.statusState.displayLabel(),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary
            )
            HorizontalDivider(color = colors.borderSubtle)
            StatusDetailRow(label = "Connection Mode", value = details.connectionModeLabel)
            StatusDetailRow(label = "Last Watch Sync", value = details.lastWatchSyncLabel)
            StatusDetailRow(label = "Last Server Sync", value = details.lastServerSyncLabel)
            StatusDetailRow(
                label = "Pending Queue",
                value = if (details.pendingCount == 0) {
                    "0 local changes"
                } else {
                    "${details.pendingCount} pending"
                }
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onSyncNowClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("sync_now_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.metricEnergy,
                    contentColor = if (colors.isDark) colors.bgCanvas else Color.White
                )
            ) {
                Text(
                    text = "Sync Now",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

@Composable
private fun StatusDetailRow(label: String, value: String) {
    val colors = WatchTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium).tabularNumerals(),
            color = colors.textPrimary
        )
    }
}
