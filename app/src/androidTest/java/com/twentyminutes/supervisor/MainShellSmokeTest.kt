package com.twentyminutes.supervisor

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.twentyminutes.supervisor.monitoring.MonitorController
import com.twentyminutes.supervisor.monitoring.MonitorRuntime
import com.twentyminutes.supervisor.monitoring.PresentedReminder
import com.twentyminutes.supervisor.monitoring.ReminderCenter
import com.twentyminutes.supervisor.monitoring.ReminderNotifierChannels
import com.twentyminutes.supervisor.notifications.ReminderNotifier
import com.twentyminutes.supervisor.suggestions.ActionSuggestion
import com.twentyminutes.supervisor.suggestions.SuggestionSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainShellSmokeTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun mainTabsRenderAfterOnboardingDataExists() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val graph = context.appGraph
        runBlocking {
            graph.secureKeyStore.put("instrumentation-test-key")
            graph.settingsRepository.saveValidatedProvider(
                "https://example.invalid/v1",
                "test-model",
            )
            graph.settingsRepository.setGoals(listOf("准备考试", "", ""))
            graph.settingsRepository.completeOnboarding()
            graph.settingsRepository.setMonitoringEnabled(false)
            graph.settingsRepository.settings.first {
                it.onboardingComplete && !it.monitoringEnabled
            }
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForIdle()
            compose.onNodeWithText("监督已关闭").assertIsDisplayed()

            compose.onNodeWithText("时长").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("今日应用使用时长").assertIsDisplayed()

            compose.onNodeWithText("设置").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("提醒阈值").assertIsDisplayed()

            compose.onNodeWithText("应用").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("搜索应用").assertIsDisplayed()

            compose.onNodeWithText("历史").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("最近 30 天还没有提醒").assertIsDisplayed()
        }
    }

    @Test
    fun specialUseForegroundServiceStartsAndStaysHealthy() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val graph = context.appGraph
        // Pixel emulators allow instrumentation to grant these. Some OEM builds
        // reject UiAutomation grants; in that case the test relies on permissions
        // prepared through their system UI before the run.
        runCatching {
            instrumentation.uiAutomation.executeShellCommand(
                "appops set ${context.packageName} GET_USAGE_STATS allow",
            ).close()
        }
        runCatching {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }
        runBlocking {
            graph.secureKeyStore.put("instrumentation-test-key")
            graph.settingsRepository.saveValidatedProvider(
                "https://example.invalid/v1",
                "test-model",
            )
            graph.settingsRepository.completeOnboarding()
            graph.settingsRepository.settings.first { it.monitoringEnabled }
        }

        try {
            MonitorController.start(context).getOrThrow()
            val deadline = SystemClock.elapsedRealtime() + 8_000
            while (!MonitorRuntime.status.value.running && SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(100)
            }
            Thread.sleep(1_200)
            val status = MonitorRuntime.status.value
            assertTrue("监督服务没有启动：${status.lastError}", status.running)
            assertNull(status.lastError)
        } finally {
            MonitorController.stop(context)
        }
    }

    @Test
    fun notificationOpensDedicatedTimeArrangementScreen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val graph = context.appGraph
        runBlocking {
            graph.secureKeyStore.put("instrumentation-test-key")
            graph.settingsRepository.saveValidatedProvider(
                "https://example.invalid/v1",
                "test-model",
            )
            graph.settingsRepository.completeOnboarding()
            graph.settingsRepository.setMonitoringEnabled(false)
            graph.settingsRepository.settings.first {
                it.onboardingComplete && !it.monitoringEnabled
            }
        }
        ReminderCenter.set(
            PresentedReminder(
                notificationId = 3501,
                sessionId = 7,
                packageName = "test.social",
                appLabel = "测试应用",
                activeMinutes = 20,
                intervalMinutes = 20,
                shownAtEpochMillis = System.currentTimeMillis(),
                insight = "先决定这一刻要服务什么，再继续滑动。",
                actions = listOf(
                    ActionSuggestion("离开屏幕", "站起来喝水并看向远处。", 5),
                    ActionSuggestion("写下重点", "写下一件接下来最值得推进的事。", 15),
                ),
                source = SuggestionSource.AI,
                refreshCount = 0,
            ),
        )

        val intent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_LATEST_REMINDER, true)
        ActivityScenario.launch<MainActivity>(intent).use {
            compose.waitForIdle()
            compose.onNodeWithText("先停一下").assertIsDisplayed()
            compose.onNodeWithText("离开屏幕").assertIsDisplayed()
            compose.onNodeWithText("换一组安排").assertIsDisplayed()
            compose.onNodeWithText("这一轮先不再提醒").assertIsDisplayed()
            InstrumentationRegistry.getArguments().getString("visual_hold_ms")
                ?.toLongOrNull()
                ?.takeIf { it > 0 }
                ?.let(SystemClock::sleep)
        }
    }

    @Test
    fun reminderChannelSupportsHeadsUpVibrationWithManagedAlarmSound() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ReminderNotifier.createChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = requireNotNull(
            manager.getNotificationChannel(ReminderNotifierChannels.REMINDERS),
        )

        assertTrue(channel.importance >= NotificationManager.IMPORTANCE_HIGH)
        assertNull(channel.sound)
        assertTrue(channel.shouldVibrate())
    }

    @Test
    fun reminderPostsAsActiveHighPriorityNotification() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        runCatching {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notifier = ReminderNotifier(context)
        ReminderNotifier.createChannels(context)
        notifier.cancelReminder(ReminderNotifier.TEST_NOTIFICATION_ID)
        Thread.sleep(300)
        notifier.postTestNotification()

        val deadline = SystemClock.elapsedRealtime() + 3_000
        var posted = false
        while (!posted && SystemClock.elapsedRealtime() < deadline) {
            posted = manager.activeNotifications.any {
                it.id == ReminderNotifier.TEST_NOTIFICATION_ID
            }
            if (!posted) Thread.sleep(100)
        }
        assertTrue("测试提醒没有出现在系统通知中", posted)
        InstrumentationRegistry.getArguments().getString("visual_hold_ms")
            ?.toLongOrNull()
            ?.takeIf { it > 0 }
            ?.let(SystemClock::sleep)
        notifier.cancelReminder(ReminderNotifier.TEST_NOTIFICATION_ID)
    }
}
