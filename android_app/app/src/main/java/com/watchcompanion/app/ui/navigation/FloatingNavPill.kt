package com.watchcompanion.app.ui.navigation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.MonitorWeight
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.ui.theme.WatchTheme
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur

private val PillShape = RoundedCornerShape(28.dp)

/**
 * Floating translucent frosted bottom navigation pill positioned above the Android gesture bar.
 * Uses Haze (`dev.chrisbanes.haze`) for live backdrop blur with a clean semi-transparent
 * tonal Surface fallback.
 */
@Composable
fun FloatingNavPill(
    selectedTab: TopLevelTab,
    onSelectTab: (TopLevelTab) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    val colors = WatchTheme.colors
    val containerColor = if (hazeState != null) {
        colors.bgSurface.copy(alpha = if (colors.isDark) 0.72f else 0.80f)
    } else {
        colors.bgSurface.copy(alpha = if (colors.isDark) 0.94f else 0.96f)
    }

    val blurModifier = if (hazeState != null) {
        val blurStyle = HazeBlurStyle {
            blurRadius(20.dp)
            backgroundColor(colors.bgSurface)
        }
        Modifier.hazeBlur(
            input = HazeInput.Sources(state = hazeState),
            style = blurStyle
        )
    } else {
        Modifier
    }

    val pillWidthModifier = if (TopLevelTab.entries.size <= 2) {
        Modifier.widthIn(min = 200.dp, max = 260.dp)
    } else {
        Modifier.fillMaxWidth()
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = pillWidthModifier
                .clip(PillShape)
                .then(blurModifier)
                .testTag("floating_nav_pill"),
            shape = PillShape,
            color = containerColor,
            contentColor = colors.textPrimary,
            shadowElevation = if (colors.isDark) 0.dp else 6.dp,
            border = BorderStroke(1.dp, colors.borderSubtle)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TopLevelTab.entries.forEach { tab ->
                    NavPillItem(
                        tab = tab,
                        selected = tab == selectedTab,
                        onClick = { onSelectTab(tab) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun NavPillItem(tab: TopLevelTab, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    val tint = if (selected) colors.metricEnergy else colors.textSecondary
    val interactionSource = remember { MutableInteractionSource() }
    val label = stringResource(tab.labelRes)

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .semantics { this.selected = selected }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .padding(vertical = 6.dp)
            .testTag("nav_tab_${tab.name.lowercase()}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = tab.icon(selected = selected),
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = tint,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun TopLevelTab.icon(selected: Boolean): ImageVector = when (this) {
    TopLevelTab.TODAY -> if (selected) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder
    TopLevelTab.WORKOUT -> if (selected) Icons.Rounded.FitnessCenter else Icons.Outlined.FitnessCenter
    TopLevelTab.DIET -> if (selected) Icons.Rounded.Restaurant else Icons.Outlined.Restaurant
    TopLevelTab.NOTES -> if (selected) Icons.Rounded.EditNote else Icons.Outlined.EditNote
    TopLevelTab.BODY -> if (selected) Icons.Rounded.MonitorWeight else Icons.Outlined.MonitorWeight
}
