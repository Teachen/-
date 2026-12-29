package com.twentyminutes.supervisor

import android.Manifest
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
}
