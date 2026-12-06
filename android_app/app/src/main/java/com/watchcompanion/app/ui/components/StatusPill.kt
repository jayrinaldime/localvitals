package com.watchcompanion.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.watchcompanion.app.ui.theme.WatchTheme
import java.io.File

/**
 * Top app bar shared across all 4 top-level screens: title and optional compact profile avatar/initials.
 */
@Composable
fun WatchTopBar(
    title: String,
    modifier: Modifier = Modifier,
    profileInitials: String? = null,
    profileAvatarFile: File? = null,
    onProfileClick: (() -> Unit)? = null
) {
    val colors = WatchTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!profileInitials.isNullOrBlank() || (profileAvatarFile != null && profileAvatarFile.exists())) {
                ProfileAvatarBadge(
                    initials = profileInitials.orEmpty(),
                    avatarFile = profileAvatarFile,
                    onClick = onProfileClick
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
                maxLines = 1,
                modifier = Modifier.testTag("top_bar_title")
            )
        }
    }
}

@Composable
private fun ProfileAvatarBadge(initials: String, avatarFile: File?, onClick: (() -> Unit)?) {
    val colors = WatchTheme.colors
    val content: @Composable () -> Unit = {
        Box(
            modifier = Modifier.size(32.dp),
            contentAlignment = Alignment.Center
        ) {
            if (avatarFile != null && avatarFile.exists()) {
                AsyncImage(
                    model = avatarFile,
                    contentDescription = initials,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = initials.take(2).uppercase(),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.metricEnergy
                )
            }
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
