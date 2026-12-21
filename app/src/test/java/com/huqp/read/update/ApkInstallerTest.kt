package com.huqp.read.update

import android.content.pm.PackageInstaller
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkInstallerTest {
    private val installed = ApkIdentity("com.huqp.read", 12, setOf("release"))
    private val candidate = installed.copy(versionCode = 13)

    @Test
    fun acceptsNewerReleaseWithMatchingIdentity() {
        verifyUpdateIdentity(installed, candidate, 13)
    }

    @Test
    fun rejectsOtherAppsAndWrongOrNonIncreasingVersions() {
        rejected(candidate.copy(packageName = "other.app"), 13, "包名")
        rejected(candidate, 14, "清单")
        rejected(installed, 12, "不高于")
        rejected(candidate.copy(versionCode = 11), 11, "不高于")
    }

    @Test
    fun rejectsMissingOrDifferentSigningCertificates() {
        rejected(candidate.copy(signers = emptySet()), 13, "签名")
        rejected(candidate.copy(signers = setOf("debug")), 13, "签名")
        assertThrows(IllegalArgumentException::class.java) {
            verifyUpdateIdentity(installed.copy(signers = emptySet()), candidate, 13)
        }
    }

    @Test
    fun acceptsForwardRotationButRejectsAnOldSignerOrDivergingLineage() {
        val rotated = candidate.copy(signers = setOf("new"), signingHistory = setOf("release", "new"))
        verifyUpdateIdentity(installed, rotated, 13)
        val old = candidate.copy(versionCode = 14)
        assertThrows(IllegalArgumentException::class.java) { verifyUpdateIdentity(rotated, old, 14) }
        val fork = old.copy(signers = setOf("fork"), signingHistory = setOf("release", "fork"))
        assertThrows(IllegalArgumentException::class.java) { verifyUpdateIdentity(rotated, fork, 14) }
    }

    @Test
    fun multipleSignersRequireExactSet() {
        val multi = installed.copy(signers = setOf("a", "b"))
        verifyUpdateIdentity(multi, candidate.copy(signers = setOf("b", "a")), 13)
        assertThrows(IllegalArgumentException::class.java) {
            verifyUpdateIdentity(multi, candidate.copy(signers = setOf("a", "c")), 13)
        }
    }

    @Test
    fun mapsAndroidInstallResultsToActionableMessages() {
        val examples = mapOf(
            PackageInstaller.STATUS_FAILURE_ABORTED to "取消",
            PackageInstaller.STATUS_FAILURE_STORAGE to "空间",
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE to "兼容",
            PackageInstaller.STATUS_FAILURE_BLOCKED to "阻止",
            PackageInstaller.STATUS_FAILURE_INVALID to "无效",
            PackageInstaller.STATUS_FAILURE_CONFLICT to "冲突",
            PackageInstaller.STATUS_FAILURE_TIMEOUT to "超时",
        )
        examples.forEach { (status, reason) -> assertTrue(installFailureMessage(status, null).contains(reason)) }
        assertTrue(installFailureMessage(PackageInstaller.STATUS_FAILURE, "OEM error").contains("OEM error"))
    }

    private fun rejected(archive: ApkIdentity, expected: Long, reason: String) {
        val error = assertThrows(IllegalArgumentException::class.java) {
            verifyUpdateIdentity(installed, archive, expected)
        }
        assertTrue(error.message.orEmpty().contains(reason))
    }
}
