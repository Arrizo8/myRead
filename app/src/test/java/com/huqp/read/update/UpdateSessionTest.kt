package com.huqp.read.update

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class UpdateSessionTest {
    @get:Rule val cache = TemporaryFolder()
    private val release = UpdateRelease(2, "1.1", "https://updates.example/read.apk", 20, "a".repeat(64))

    private fun CoroutineScope.session(
        current: Long = 1,
        fetch: suspend () -> UpdateRelease = { release },
        download: suspend (UpdateRelease, (Long, Int) -> Unit) -> File = { _, _ -> cache.newFile() },
        verify: suspend (File, UpdateRelease) -> Unit = { _, _ -> },
        checked: () -> Unit = {},
    ) = UpdateSession(this, current, fetch, download, verify, checked)

    @Test fun automaticChecksRespectDailyIntervalAndClockReset() {
        val day = 86_400_000L
        assertTrue(shouldCheckForUpdates(day, 0))
        assertTrue(shouldCheckForUpdates(day, day + 500))
        assertFalse(shouldCheckForUpdates(2 * day - 1, day))
        assertTrue(shouldCheckForUpdates(2 * day, day))
    }

    @Test fun onlyStrictlyNewerReleasesAreOfferedAndSkippingOnlyAffectsAutomaticChecks() = runBlocking {
        for (code in listOf(2L, 3L)) {
            val sameOrOlder = session(current = code)
            sameOrOlder.check()
            yield()
            assertEquals(UpdateStep.Current, sameOrOlder.step.value)
        }
        val flow = session()
        flow.check(silent = true, skippedVersion = 2)
        yield()
        assertEquals(UpdateStep.Idle, flow.step.value)
        flow.check(skippedVersion = 2)
        yield()
        assertEquals(UpdateStep.Offer(release), flow.step.value)
        flow.dismiss()
        flow.check(silent = true, skippedVersion = 1)
        yield()
        assertEquals(UpdateStep.Offer(release), flow.step.value)
    }

    @Test fun manualCheckReusesSilentRequestAndCanRetryAfterFailure() = runBlocking {
        var requests = 0
        var successes = 0
        val flow = session(fetch = {
            if (++requests == 1) throw IOException("源不可用")
            release
        }, checked = { successes++ })
        flow.check(silent = true)
        flow.check()
        yield()
        assertEquals(UpdateStep.CheckFailed("源不可用"), flow.step.value)
        assertEquals(0, successes)
        flow.check()
        yield()
        assertEquals(UpdateStep.Offer(release), flow.step.value)
        assertEquals(2, requests)
        assertEquals(1, successes)
    }

    @Test fun lateProgressAfterCancellationCannotReviveOldDownload() = runBlocking {
        val never = CompletableDeferred<File>()
        lateinit var progress: (Long, Int) -> Unit
        val flow = session(download = { _, emit ->
            progress = emit
            emit(10, 1)
            never.await()
        })
        flow.check()
        yield()
        flow.download()
        yield()
        assertEquals(UpdateStep.Download(release, 10, 1), flow.step.value)
        flow.dismiss()
        progress(15, 1)
        yield()
        assertEquals(UpdateStep.Idle, flow.step.value)
    }

    @Test fun downloadAndVerificationFailuresCanRetryWithoutLosingTheRelease() = runBlocking {
        var attempts = 0
        val flow = session(download = { _, _ ->
            if (++attempts == 1) throw IOException("连接失败")
            cache.newFile()
        }, verify = { _, _ -> if (attempts == 2) error("签名不一致") })
        flow.check()
        yield()
        for (message in listOf("连接失败", "签名不一致")) {
            flow.download()
            yield()
            assertEquals(UpdateStep.Offer(release, message), flow.step.value)
            flow.install(true, false) { _, _ -> error("校验失败时不得安装") }
            assertTrue(flow.step.value is UpdateStep.Offer)
        }
        flow.download()
        yield()
        assertTrue(flow.step.value is UpdateStep.Ready)
    }

    @Test fun permissionRetryAndSystemFallbackUseTheSameVerifiedFile() = runBlocking {
        val flow = session()
        flow.check()
        yield()
        flow.download()
        yield()
        val apk = (flow.step.value as UpdateStep.Ready).apk
        flow.install(false, false) { _, _ -> error("未授权不应提交") }
        assertEquals(UpdateStep.Permission(apk, false), flow.step.value)
        flow.install(true, false) { _, _ -> throw IOException("系统已取消") }
        yield()
        assertEquals(UpdateStep.Ready(apk, "系统已取消"), flow.step.value)
        val calls = mutableListOf<Pair<VerifiedApk, Boolean>>()
        flow.install(true, true) { file, external -> calls += file to external }
        flow.install(true, false) { file, external -> calls += file to external }
        yield()
        assertEquals(listOf(apk to true), calls)
        assertEquals(UpdateStep.Idle, flow.step.value)
    }

    @Test fun invalidPayloadAtInstallTimeReturnsToDownload() = runBlocking {
        val flow = session()
        flow.check()
        yield()
        flow.download()
        yield()
        flow.install(true, false) { _, _ -> throw InvalidUpdateApk("文件已损坏") }
        yield()
        assertEquals(UpdateStep.Offer(release, "文件已损坏"), flow.step.value)
        flow.download()
        yield()
        assertTrue(flow.step.value is UpdateStep.Ready)
    }

    @Test fun hidingAndReopeningTheDialogDoesNotResubmitInstallation() = runBlocking {
        val flow = session()
        val confirmation = CompletableDeferred<Unit>()
        var submissions = 0
        flow.check()
        yield()
        flow.download()
        yield()
        flow.install(true, false) { _, _ -> submissions++; confirmation.await() }
        yield()
        flow.dismiss()
        assertEquals(UpdateStep.Installing(hidden = true), flow.step.value)
        flow.check()
        assertEquals(UpdateStep.Installing(), flow.step.value)
        flow.install(true, false) { _, _ -> submissions++ }
        confirmation.complete(Unit)
        yield()
        assertEquals(1, submissions)
        assertEquals(UpdateStep.Idle, flow.step.value)
    }
}
