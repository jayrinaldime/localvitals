package com.watchcompanion.app.ui.diet

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShareIntentParserTest {
    @Test
    fun `extractSharedImageUris ignores Recents replay flag`() {
        val uri = Uri.parse("content://media/external/images/1")
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        }
        assertTrue(ShareIntentParser.extractSharedImageUris(intent).isEmpty())
    }

    @Test
    fun `extractSharedImageUris reads ACTION_SEND, ACTION_SEND_MULTIPLE, and clipData fallback`() {
        val u1 = Uri.parse("content://media/external/images/1")
        val u2 = Uri.parse("content://media/external/images/2")

        val single = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, u1)
        }
        assertEquals(listOf(u1), ShareIntentParser.extractSharedImageUris(single))

        val multi = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(u1, u2))
        }
        assertEquals(listOf(u1, u2), ShareIntentParser.extractSharedImageUris(multi))

        val clipOnly = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            clipData = ClipData.newRawUri("img", u2)
        }
        assertEquals(listOf(u2), ShareIntentParser.extractSharedImageUris(clipOnly))
    }
}
