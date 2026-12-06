package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.runtime.api.LaunchId
import com.zkwz.spatialstudio.runtime.api.SessionCtlMessage
import com.zkwz.spatialstudio.supervisor.LaunchOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class StoreLaunchesTest {
    @Test fun wineInitializationFailureNeedsExplicitConfirmationAndRetriesOnce() = runTest {
        val launches = StoreLaunches(this)
        val failure = StoreLaunchResult.Command(LaunchOutcome.Failed(
            com.zkwz.spatialstudio.runtime.api.ErrorCode.WINE_INITIALIZATION_FAILED, "wine_initialization_failed"))
        var retries = 0
        val completed = StoreLaunchResult.Command(LaunchOutcome.TimedOut(LaunchId("wine-app")))
        launches.submit(key = "wine.desktop", retryWine = {
            launches.submit(key = "wine.desktop", reinitializingWine = true) { retries++; completed }
        }) { failure }.await()
        val request = launches.wineRecovery.value!!
        assertEquals(StoreWineRecovery.Phase.CONFIRMATION, request.phase)
        assertEquals(0, retries)
        launches.confirmWineRecovery(request.request)
        launches.confirmWineRecovery(request.request)
        runCurrent()
        assertEquals(1, retries)
        assertNull(launches.wineRecovery.value)
    }

    @Test fun normalLaunchFailureNeverOffersWineReinitialization() = runTest {
        val launches = StoreLaunches(this)
        launches.submit(retryWine = { error("must not retry") }) {
            StoreLaunchResult.Command(LaunchOutcome.Failed(com.zkwz.spatialstudio.runtime.api.ErrorCode.GUEST_CMD_LAUNCH_FAILED, "generic"))
        }.await()
        assertNull(launches.wineRecovery.value)
    }

    @Test fun configuredNoticeExpiresWhileLaunchKeepsRunning() = runTest {
        val launches = StoreLaunches(this)
        val response = CompletableDeferred<StoreLaunchResult>()
        val notice = "该应用启动等待时间较长，请耐心等待。"
        val task = launches.submit(key = "slow.desktop", launchNotice = notice) { response.await() }
        assertEquals(notice, launches.feedback.value!!.message)
        assertTrue(launches.feedback.value!!.running)
        advanceTimeBy(4_999)
        assertEquals(notice, launches.feedback.value!!.message)
        advanceTimeBy(1)
        runCurrent()
        assertNull(launches.feedback.value)
        assertEquals(setOf("slow.desktop"), launches.starting.value)
        assertFalse(task.isCompleted)
        response.complete(StoreLaunchResult.Command(LaunchOutcome.TimedOut(LaunchId("slow"))))
        task.await()
        assertNull(launches.feedback.value)
    }

    @Test fun earlyLaunchResultKeepsTheOriginalNoticeDeadline() = runTest {
        val launches = StoreLaunches(this)
        val response = CompletableDeferred<StoreLaunchResult>()
        val task = launches.submit(launchNotice = "耐心等待") { response.await() }
        advanceTimeBy(4_000)
        response.complete(StoreLaunchResult.Command(LaunchOutcome.TimedOut(LaunchId("slow"))))
        task.await()
        assertEquals("耐心等待", launches.feedback.value!!.message)
        assertFalse(launches.feedback.value!!.running)
        advanceTimeBy(1_000)
        runCurrent()
        assertNull(launches.feedback.value)
    }

    @Test fun failureAfterNoticeExpiresStillAppears() = runTest {
        val launches = StoreLaunches(this)
        val response = CompletableDeferred<StoreLaunchResult>()
        val task = launches.submit(launchNotice = "耐心等待") { response.await() }
        advanceTimeBy(5_000)
        runCurrent()
        assertNull(launches.feedback.value)
        response.complete(StoreLaunchResult.Rejected(StoreLaunchResult.Reason.GPU))
        task.await()
        assertEquals("无法准备图形环境，请重试", launches.feedback.value!!.message)
        assertEquals(3500L, launches.feedback.value!!.dismissAfterMillis)
    }

    @Test fun actualFailureReplacesConfiguredNoticeAndNormalAppsKeepNormalFeedback() = runTest {
        val launches = StoreLaunches(this)
        launches.submit(launchNotice = "耐心等待") { StoreLaunchResult.Rejected(StoreLaunchResult.Reason.GPU) }.await()
        assertEquals("无法准备图形环境，请重试", launches.feedback.value!!.message)
        assertEquals(3500L, launches.feedback.value!!.dismissAfterMillis)
        launches.submit { StoreLaunchResult.Command(LaunchOutcome.TimedOut(LaunchId("normal"))) }.await()
        assertEquals("启动请求已发送，请在运行中查看窗口", launches.feedback.value!!.message)
        assertEquals(3500L, launches.feedback.value!!.dismissAfterMillis)
    }

    @Test fun oldSlowLaunchResultCannotReplaceAnotherApplicationsFeedback() = runTest {
        val launches = StoreLaunches(this)
        val old = CompletableDeferred<StoreLaunchResult>()
        val first = launches.submit(key = "first.desktop", launchNotice = "旧应用等待提示") { old.await() }
        advanceTimeBy(1_000)
        launches.submit(key = "second.desktop", launchNotice = "新应用等待提示") {
            StoreLaunchResult.Command(LaunchOutcome.TimedOut(LaunchId("second")))
        }.await()
        val current = launches.feedback.value
        advanceTimeBy(4_000)
        runCurrent()
        assertEquals("新应用等待提示", launches.feedback.value!!.message)
        old.complete(StoreLaunchResult.Rejected(StoreLaunchResult.Reason.GPU))
        first.await()
        assertEquals(current, launches.feedback.value)
    }
    @Test fun feedbackMarksPendingUntilLaunchResultAndOldDismissCannotClearLatest() = runTest {
        val launches = StoreLaunches(this)
        val response = CompletableDeferred<StoreLaunchResult>()
        val task = launches.submit { response.await() }
        val pending = launches.feedback.value!!
        assertTrue(pending.running)
        response.complete(StoreLaunchResult.Command(LaunchOutcome.NotRunning))
        task.await()
        assertFalse(launches.feedback.value!!.running)
        val next = launches.submit { StoreLaunchResult.Command(LaunchOutcome.NotRunning) }
        next.await()
        launches.dismiss(pending.request)
        assertNotNull(launches.feedback.value)
    }

    @Test fun windowFailureFeedbackDoesNotReleaseLaunchOrGetOverwrittenByItsLateResult() = runTest {
        val launches = StoreLaunches(this)
        val response = CompletableDeferred<StoreLaunchResult>()
        val task = launches.submit(key = "editor.desktop") { response.await() }
        val oldToken = launches.feedback.value!!.request
        launches.notify("无法显示窗口，请稍后重试")
        val failure = launches.feedback.value!!
        assertFalse(failure.running)
        assertTrue("editor.desktop" in launches.starting.value)
        response.complete(StoreLaunchResult.Command(LaunchOutcome.NotRunning))
        task.await(); runCurrent()
        assertEquals(failure, launches.feedback.value)
        assertTrue(launches.starting.value.isEmpty())
        launches.dismiss(oldToken)
        assertEquals(failure, launches.feedback.value)
        launches.dismiss(failure.request)
        assertNull(launches.feedback.value)
    }

    @Test fun sameEntryIsBlockedSynchronouslyAcrossPagesUntilCompletion() = runTest {
        val launches = StoreLaunches(this)
        val response = CompletableDeferred<StoreLaunchResult>()
        var calls = 0; var duplicateRelease = 0
        val task = launches.submit(key = "gimp.desktop") { calls++; response.await() }
        assertEquals(setOf("gimp.desktop"), launches.starting.value)
        val duplicate = launches.submit(key = "gimp.desktop", lease = AutoCloseable { duplicateRelease++ }) {
            fail("duplicate must not execute"); StoreLaunchResult.Command(LaunchOutcome.NotRunning)
        }
        assertEquals(StoreLaunchResult.Rejected(StoreLaunchResult.Reason.BUSY), duplicate.await())
        assertEquals(1, duplicateRelease)
        launches.dismiss(launches.feedback.value!!.request)
        assertTrue("dismissing feedback must not re-enable the button", "gimp.desktop" in launches.starting.value)
        val other = launches.submit(key = "mpv.desktop") { StoreLaunchResult.Command(LaunchOutcome.NotRunning) }
        other.await(); runCurrent()
        assertEquals(setOf("gimp.desktop"), launches.starting.value)
        response.complete(StoreLaunchResult.Command(LaunchOutcome.NotRunning)); task.await(); runCurrent()
        assertEquals(1, calls); assertTrue(launches.starting.value.isEmpty())
        launches.submit(key = "gimp.desktop") { calls++; StoreLaunchResult.Command(LaunchOutcome.NotRunning) }.await()
        runCurrent(); assertEquals(2, calls); assertTrue(launches.starting.value.isEmpty())
    }

    @Test fun cancellationAndFailureAlwaysRestoreLaunchAvailability() = runTest {
        val launches = StoreLaunches(this)
        val queued = launches.submit(key = "queued") { fail("must not dispatch"); StoreLaunchResult.Command(LaunchOutcome.NotRunning) }
        queued.cancel(); runCurrent(); assertTrue(launches.starting.value.isEmpty())
        val active = launches.submit(key = "active") { CompletableDeferred<StoreLaunchResult>().await() }
        runCurrent(); active.cancel(); runCurrent(); assertTrue(launches.starting.value.isEmpty())
        launches.submit(key = "failure") { error("failure") }.await()
        runCurrent(); assertTrue(launches.starting.value.isEmpty())
    }

    @Test fun queuedCancellationReleasesReservationWithoutStartingWork() = runTest {
        val launches = StoreLaunches(this)
        var releases = 0; var called = false
        val task = launches.submit(lease = AutoCloseable { releases++ }) {
            called = true
            StoreLaunchResult.Rejected(StoreLaunchResult.Reason.SESSION)
        }
        assertEquals(0, releases)
        task.cancel(); runCurrent()
        assertFalse(called); assertEquals(1, releases)
    }

    @Test fun reservationSurvivesSuspensionAndClosesAfterResult() = runTest {
        val launches = StoreLaunches(this)
        val response = CompletableDeferred<StoreLaunchResult>()
        var releases = 0
        val task = launches.submit(lease = AutoCloseable { releases++ }) { response.await() }
        runCurrent(); assertEquals(0, releases)
        response.complete(StoreLaunchResult.Rejected(StoreLaunchResult.Reason.SESSION))
        task.await(); runCurrent()
        assertEquals(1, releases)
    }

    @Test fun exceptionAndActiveCancellationReleaseReservations() = runTest {
        val launches = StoreLaunches(this)
        var releases = 0
        val failed = launches.submit(lease = AutoCloseable { releases++ }) { error("unavailable") }
        failed.await(); runCurrent(); assertEquals(1, releases)
        val response = CompletableDeferred<StoreLaunchResult>()
        val cancelled = launches.submit(lease = AutoCloseable { releases++ }) { response.await() }
        runCurrent(); cancelled.cancel(); runCurrent()
        assertEquals(2, releases)
    }

    @Test fun lateResultDoesNotReplaceNewClickOrLoseEitherIdentity() = runTest {
        val launches = StoreLaunches(this)
        val first = CompletableDeferred<StoreLaunchResult>()
        val a = launches.submit { first.await() }
        val bResult = StoreLaunchResult.Command(LaunchOutcome.TimedOut(LaunchId("launch-b")))
        val b = launches.submit { bResult }
        runCurrent()
        val feedback = launches.feedback.value
        val aResult = StoreLaunchResult.Command(LaunchOutcome.TimedOut(LaunchId("launch-a")))
        first.complete(aResult)
        assertEquals(aResult, a.await())
        assertEquals(bResult, b.await())
        assertEquals(feedback, launches.feedback.value)
        launches.dismiss(feedback!!.request - 1)
        assertEquals(feedback, launches.feedback.value)
        launches.dismiss(feedback.request)
        assertNull(launches.feedback.value)
    }

    @Test fun dismissWhilePreparingDoesNotResurrectFeedback() = runTest {
        val launches = StoreLaunches(this)
        val done = CompletableDeferred<StoreLaunchResult>()
        val result = launches.submit { done.await() }
        launches.dismiss(launches.feedback.value!!.request)
        done.complete(StoreLaunchResult.Rejected(StoreLaunchResult.Reason.GPU))
        assertEquals(StoreLaunchResult.Rejected(StoreLaunchResult.Reason.GPU), result.await())
        assertNull(launches.feedback.value)
    }

    @Test fun failuresAreGenericAndCancellationPropagates() = runTest {
        val launches = StoreLaunches(this)
        val failed = launches.submit { error("private path and arbitrary content") }.await()
        assertEquals(StoreLaunchResult.Rejected(StoreLaunchResult.Reason.UNAVAILABLE), failed)
        assertFalse(launches.feedback.value!!.message.contains("private"))
        val cancelled = launches.submit { throw CancellationException("stop") }
        runCurrent()
        assertTrue(cancelled.isCancelled)
        assertNull(launches.feedback.value)
    }

    @Test fun cancellationBeforeDispatchClearsOnlyOwnedFeedback() = runTest {
        val launches = StoreLaunches(this)
        val first = launches.submit { fail("must not run"); StoreLaunchResult.Command(LaunchOutcome.NotRunning) }
        first.cancel()
        runCurrent()
        assertNull(launches.feedback.value)
        val old = launches.submit { CompletableDeferred<StoreLaunchResult>().await() }
        val latest = launches.submit { StoreLaunchResult.Command(LaunchOutcome.NotRunning) }
        old.cancel()
        latest.await()
        assertNotNull(launches.feedback.value)
    }

    @Test fun failedPreparationNeverLaunchesAndStopsAtItsStage() = runTest {
        for (stage in listOf("session", "provision", "gpu")) {
            val calls = mutableListOf<String>()
            suspend fun check(name: String): Boolean { calls += name; return name != stage }
            val result = prepareStoreLaunch(false, { check("session") }, { check("provision") },
                { check("gpu") }, { fail("must not launch"); LaunchOutcome.NotRunning })
            assertEquals(StoreLaunchResult.Rejected(StoreLaunchResult.Reason.valueOf(stage.uppercase())), result)
            assertEquals(stage, calls.last())
        }
    }

    @Test fun offlineTerminalDoesNotRequestSigningKeysOrAwaitGpu() = runTest {
        val command = LaunchOutcome.TimedOut(LaunchId("launch-terminal"))
        val result = prepareStoreLaunch(true, { true }, { true },
            { fail("terminal must not await GPU"); false }, { command })
        assertEquals(StoreLaunchResult.Command(command), result)
    }

    @Test fun commandResultsPreserveUnknownExitAndSessionCloseWithoutClaimingWindowSuccess() = runTest {
        val launches = StoreLaunches(this)
        val outcomes = listOf(
            LaunchOutcome.TimedOut(LaunchId("launch-unknown")) to "启动请求已发送，请在运行中查看窗口",
            LaunchOutcome.Completed(SessionCtlMessage.Exit(6, "launch-reused-or-exited", 4, 0, null)) to
                "启动命令已结束，请在运行中确认窗口",
            LaunchOutcome.Completed(SessionCtlMessage.Exit(6, "launch-failed", 5, 127, null)) to
                "启动命令异常退出，请检查运行时状态",
            LaunchOutcome.SessionClosed(LaunchId("launch-closed")) to "启动期间 Linux 会话已关闭",
        )
        for ((outcome, message) in outcomes) {
            val result = launches.submit {
                prepareStoreLaunch(false, { true }, { true }, { true }, { outcome })
            }.await()
            assertEquals(StoreLaunchResult.Command(outcome), result)
            assertEquals(message, launches.feedback.value!!.message)
        }
    }
}
