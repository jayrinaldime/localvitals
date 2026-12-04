package com.watchcompanion.app.data.local

import android.graphics.Bitmap
import com.watchcompanion.app.testutil.TestCoroutineDispatchers
import java.io.File
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AvatarStorageTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun saveReadRenameDelete_managesAvatarFilesUnderAvatarsDir() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val avatarsDir = File(tempFolder.root, "avatars")
        val storage = AvatarStorage(
            avatarsDir = avatarsDir,
            dispatchers = TestCoroutineDispatchers(dispatcher)
        )
        val fakeWebpBytes = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x10, 0x00, 0x00, 0x00)

        assertNull(storage.getAvatarFile(-1L))

        val saved = storage.saveAvatarBytes(-1L, fakeWebpBytes)
        assertEquals(File(avatarsDir, "user_-1.webp"), saved)
        assertEquals("avatars/user_-1.webp", storage.relativePathFor(-1L))
        assertArrayEquals(fakeWebpBytes, storage.getAvatarFile(-1L)?.readBytes())

        val renamed = storage.renameAvatar(fromUserId = -1L, toUserId = 42L)
        assertNotNull(renamed)
        assertNull(storage.getAvatarFile(-1L))
        assertEquals(File(avatarsDir, "user_42.webp"), storage.getAvatarFile(42L))
        assertArrayEquals(fakeWebpBytes, storage.getAvatarFile(42L)?.readBytes())

        assertTrue(storage.deleteAvatar(42L))
        assertNull(storage.getAvatarFile(42L))
    }

    @Test
    fun centerCropAndScale_producesSquare256x256BitmapAndSavesWebpFile() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val avatarsDir = File(tempFolder.root, "avatars_bitmap")
        val storage = AvatarStorage(
            avatarsDir = avatarsDir,
            dispatchers = TestCoroutineDispatchers(dispatcher)
        )
        val source = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)

        val cropped = AvatarStorage.centerCropAndScale(source, AvatarStorage.AVATAR_SIZE_PX)
        assertEquals(256, cropped.width)
        assertEquals(256, cropped.height)

        val file = storage.saveBitmapAsAvatar(userId = 7L, bitmap = source)
        assertTrue(file.exists())
        assertEquals("user_7.webp", file.name)
    }
}
