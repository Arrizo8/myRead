package com.huqp.read.update

import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** 在设备上核对实际解析到的证书和清单声明，不发起安装，也不联网。 */
@RunWith(AndroidJUnit4::class)
class ApkPreflightTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun packageManagerRecognizesInstalledArchiveAndRejectsSameVersion() {
        val (current, candidate) = app.packageManager.readUpdateIdentities(
            app.packageName, app.applicationInfo.sourceDir,
        )
        assertEquals(app.packageName, candidate.packageName)
        assertTrue(current.signers.isNotEmpty())
        assertEquals(current.signers, candidate.signers)
        assertEquals(current.versionCode, candidate.versionCode)
        verifyUpdateIdentity(current.copy(versionCode = current.versionCode - 1), candidate, current.versionCode)
        val result = runCatching { verifyUpdateIdentity(current, candidate, current.versionCode) }
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Suppress("DEPRECATION")
    @Test fun installerCallbackIsPrivateAndFallbackCanShareOnlyUpdateCache() {
        val authority = "${app.packageName}.update.files"
        val pm = app.packageManager
        val receiver = pm.getReceiverInfo(ComponentName(app, UpdateInstallReceiver::class.java), 0)
        assertFalse(receiver.exported)
        val provider = requireNotNull(pm.resolveContentProvider(authority, PackageManager.GET_META_DATA))
        assertFalse(provider.exported)
        assertTrue(provider.grantUriPermissions)
        val inside = File(app.cacheDir, "updates/test.apk")
        assertEquals("content", FileProvider.getUriForFile(app, authority, inside).scheme)
        val outside = File(app.cacheDir, "unrelated.apk")
        val result = runCatching { FileProvider.getUriForFile(app, authority, outside) }
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }
}
