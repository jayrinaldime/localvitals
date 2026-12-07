package com.watchcompanion.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.watchcompanion.app.R
import com.watchcompanion.app.ui.theme.WatchTheme
import java.io.File

/**
 * Top app bar shared across all top-level daily screens: title on the left and a tappable
 * top-right Profile Avatar (with optional low-battery indicator dot) that opens Settings.
 */
@Composable
fun WatchTopBar(
    title: String,
    modifier: Modifier = Modifier,
    profileInitials: String? = null,
    profileAvatarFile: File? = null,
    showLowBatteryBadge: Boolean = false,
    onProfileClick: (() -> Unit)? = null
) {
    val colors = WatchTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = colors.textPrimary,
            maxLines = 1,
            modifier = Modifier.testTag("top_bar_title")
        )
        ProfileAvatarBadge(
            initials = profileInitials.orEmpty(),
            avatarFile = profileAvatarFile,
            showLowBatteryBadge = showLowBatteryBadge,
            onClick = onProfileClick
        )
    }
}

@Composable
private fun ProfileAvatarBadge(
    initials: String,
    avatarFile: File?,
    showLowBatteryBadge: Boolean,
    onClick: (() -> Unit)?
) {
    val colors = WatchTheme.colors
    val cdOpenSettings = stringResource(R.string.cd_open_profile_settings)
    val touchModifier = if (onClick != null) {
        Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .semantics { contentDescription = cdOpenSettings }
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("top_bar_profile_avatar")
    } else {
        Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .testTag("top_bar_profile_avatar")
    }

    Box(
        modifier = touchModifier,
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.size(36.dp),
            shape = CircleShape,
            color = colors.bgElevated,
            border = BorderStroke(1.dp, colors.borderSubtle)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                when {
                    avatarFile != null && avatarFile.exists() -> AsyncImage(
                        model = avatarFile,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    initials.isNotBlank() -> Text(
                        text = initials.take(2).uppercase(),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.metricEnergy
                    )
                    else -> Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        if (showLowBatteryBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 5.dp, end = 5.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(colors.bgCanvas)
                    .padding(1.5.dp)
                    .clip(CircleShape)
                    .background(colors.metricHr)
                    .testTag("top_bar_low_battery_dot")
            )
        }
    }
}
