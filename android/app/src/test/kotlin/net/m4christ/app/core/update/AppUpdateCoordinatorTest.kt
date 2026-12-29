package net.m4christ.app.core.update

import android.content.Context
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppUpdateCoordinatorTest {

  private class FakeAppUpdateChannel(
    private val onCheck: suspend () -> UpdateCheckResult
  ) : AppUpdateChannel {
    val checkCallCount = AtomicInteger(0)
    override val downloadedUpdateReady: StateFlow<Boolean> = MutableStateFlow(false)

    override suspend fun checkForUpdate(
      currentVersionCode: Int,
      currentVersionName: String
    ): UpdateCheckResult {
      checkCallCount.incrementAndGet()
      return onCheck()
    }

    override fun triggerUpdate(context: Context, update: AvailableAppUpdate): Boolean = true

    override fun completeDownloadedUpdate(): Boolean = false
  }

  @Test
  fun `startStartupCheckInBackground returns immediately without waiting and emits update once downloaded`() =
    runTest {
      val testDispatcher = StandardTestDispatcher(testScheduler)
      val pendingNetworkResponse = CompletableDeferred<UpdateCheckResult>()
      val channel = FakeAppUpdateChannel { pendingNetworkResponse.await() }
      val coordinator = AppUpdateCoordinator(
        updateChannel = channel,
        persistDismissedUpdate = { _, _ -> },
        backgroundDispatcher = testDispatcher
      )

      // Fire-and-forget startup check returns immediately without blocking caller
      coordinator.startStartupCheckInBackground()
      assertNull(coordinator.availableUpdate.value)
      assertFalse(coordinator.isChecking.value)

      // Background coroutine starts downloading version info; app remains unblocked
      runCurrent()
      assertEquals(1, channel.checkCallCount.get())
      assertNull(coordinator.availableUpdate.value)

      // Repeated startup calls within the same session do not trigger duplicate checks
      coordinator.startStartupCheckInBackground()
      runCurrent()
      assertEquals(1, channel.checkCallCount.get())

      // Once version info finishes downloading with a new version, state updates as before
      val expectedUpdate = AvailableAppUpdate(
        latestVersionCode = 8,
        latestVersionName = "1.1.0",
        minSupportedVersionCode = 2,
        urgency = UpdateUrgency.OPTIONAL,
        releaseNotesZhCn = "• 后台版本检查优化"
      )
      pendingNetworkResponse.complete(UpdateCheckResult.UpdateAvailable(expectedUpdate))
      advanceUntilIdle()

      assertEquals(expectedUpdate, coordinator.availableUpdate.value)
    }

  @Test
  fun `when version info is unavailable or throws error startup check bypasses silently`() =
    runTest {
      val testDispatcher = StandardTestDispatcher(testScheduler)

      // Case 1: Channel returns Unavailable
      val unavailableChannel = FakeAppUpdateChannel { UpdateCheckResult.Unavailable }
      val unavailableCoordinator = AppUpdateCoordinator(
        updateChannel = unavailableChannel,
        persistDismissedUpdate = { _, _ -> },
        backgroundDispatcher = testDispatcher
      )
      unavailableCoordinator.startStartupCheckInBackground()
      advanceUntilIdle()
      assertEquals(1, unavailableChannel.checkCallCount.get())
      assertNull(unavailableCoordinator.availableUpdate.value)

      // Case 2: Channel throws unexpected IOException -> safely mapped to Unavailable and bypassed
      val throwingChannel = FakeAppUpdateChannel { throw IOException("Network unreachable") }
      val throwingCoordinator = AppUpdateCoordinator(
        updateChannel = throwingChannel,
        persistDismissedUpdate = { _, _ -> },
        backgroundDispatcher = testDispatcher
      )
      throwingCoordinator.startStartupCheckInBackground()
      advanceUntilIdle()
      assertEquals(1, throwingChannel.checkCallCount.get())
      assertNull(throwingCoordinator.availableUpdate.value)
    }

  @Test
  fun `checkManually joins in-flight background startup check without duplicating network request`() =
    runTest {
      val testDispatcher = StandardTestDispatcher(testScheduler)
      val pendingNetworkResponse = CompletableDeferred<UpdateCheckResult>()
      val channel = FakeAppUpdateChannel { pendingNetworkResponse.await() }
      val coordinator = AppUpdateCoordinator(
        updateChannel = channel,
        persistDismissedUpdate = { _, _ -> },
        backgroundDispatcher = testDispatcher
      )

      coordinator.startStartupCheckInBackground()
      runCurrent()
      assertEquals(1, channel.checkCallCount.get())

      val manualDeferred = async(testDispatcher) {
        coordinator.checkManually()
      }
      runCurrent()
      // Joined existing background check instead of issuing a second HTTP download
      assertEquals(1, channel.checkCallCount.get())

      val requiredUpdate = AvailableAppUpdate(
        latestVersionCode = 9,
        latestVersionName = "1.2.0",
        minSupportedVersionCode = 9,
        urgency = UpdateUrgency.REQUIRED
      )
      pendingNetworkResponse.complete(UpdateCheckResult.UpdateAvailable(requiredUpdate))
      advanceUntilIdle()

      assertEquals(UpdateCheckResult.UpdateAvailable(requiredUpdate), manualDeferred.await())
      assertEquals(requiredUpdate, coordinator.availableUpdate.value)
      assertFalse(coordinator.isChecking.value)
    }
}
