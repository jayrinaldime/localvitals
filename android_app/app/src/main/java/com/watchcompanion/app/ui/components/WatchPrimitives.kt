package com.watchcompanion.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.watchcompanion.app.R
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals

private val CardCornerRadius = 24.dp
private val LightCardShadowElevation = 2.dp
private val PillCornerRadius = 999.dp

/**
 * Primary tonal container matching `ui_design.md` (`24dp` radius, subtle `1dp` hairline,
 * and gentle ambient shadow in Light mode).
 */
@Composable
fun WatchCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    containerColor: Color = WatchTheme.colors.bgSurface,
    borderColor: Color = WatchTheme.colors.borderSubtle,
    cornerRadius: Dp = CardCornerRadius,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = WatchTheme.colors
    val shape = RoundedCornerShape(cornerRadius)
    val shadowElevation = if (colors.isDark) 0.dp else LightCardShadowElevation
    val border = BorderStroke(1.dp, borderColor)

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            contentColor = colors.textPrimary,
            shadowElevation = shadowElevation,
            border = border
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            contentColor = colors.textPrimary,
            shadowElevation = shadowElevation,
            border = border
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    }
}

/**
 * Compact elevated pill badge with optional leading status/accent dot.
 */
@Composable
fun MetricPill(
    label: String,
    modifier: Modifier = Modifier,
    accentColor: Color = WatchTheme.colors.metricEnergy,
    showDot: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    val colors = WatchTheme.colors
    val shape = RoundedCornerShape(PillCornerRadius)
    val border = BorderStroke(1.dp, colors.borderSubtle)

    val innerContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.tabularNumerals(),
                color = colors.textPrimary,
                maxLines = 1
            )
        }
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = colors.bgElevated,
            contentColor = colors.textPrimary,
            border = border
        ) {
            innerContent()
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = colors.bgElevated,
            contentColor = colors.textPrimary,
            border = border
        ) {
            innerContent()
        }
    }
}

/**
 * Quiet uppercase section label used above grouped cards (`GETTING STARTED`, `SERVER & SYNC`, etc.).
 */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    val colors = WatchTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.textMuted
        )
        if (trailing != null) {
            trailing()
        }
    }
}

/**
 * Honest empty-value placeholder (`—`) enforcing the zero-fabricated-metrics guarantee
 * whenever telemetry is absent.
 */
@Composable
fun EmptyMetricValue(
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.headlineMedium,
    unit: String? = null
) {
    val colors = WatchTheme.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Bottom
    ) {
        Text(
            text = stringResource(R.string.empty_metric_placeholder),
            style = style.tabularNumerals(),
            color = colors.textMuted
        )
        if (!unit.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = unit,
                style = MaterialTheme.typography.labelMedium,
                color = colors.textMuted,
                modifier = Modifier.padding(bottom = 3.dp)
            )
        }
    }
}
