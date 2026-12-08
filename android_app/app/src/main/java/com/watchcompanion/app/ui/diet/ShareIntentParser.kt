package com.watchcompanion.app.ui.diet

import android.content.Intent
import android.net.Uri
import android.os.Build

object ShareIntentParser {
    fun extractSharedImageUris(intent: Intent?): List<Uri> {
        val isHistory = intent == null || (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (isHistory) return emptyList()

        val streamUris = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(getParcelableUriExtra(intent, Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> getParcelableUriListExtra(intent, Intent.EXTRA_STREAM).orEmpty()
            else -> return emptyList()
        }
        val uris = streamUris.ifEmpty { extractFromClipData(intent) }
        return uris.distinct()
    }

    private fun extractFromClipData(intent: Intent?): List<Uri> {
        val clip = intent?.clipData ?: return emptyList()
        return (0 until clip.itemCount).mapNotNull { idx -> clip.getItemAt(idx)?.uri }
    }

    @Suppress("DEPRECATION")
    private fun getParcelableUriExtra(intent: Intent, key: String): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(key, Uri::class.java)
        } else {
            intent.getParcelableExtra(key)
        }

    @Suppress("DEPRECATION")
    private fun getParcelableUriListExtra(intent: Intent, key: String): List<Uri>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(key, Uri::class.java)
        } else {
            intent.getParcelableArrayListExtra(key)
        }
}
