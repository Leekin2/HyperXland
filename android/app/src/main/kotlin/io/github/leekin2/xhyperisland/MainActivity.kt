package io.github.leekin2.xhyperisland

import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.leekin2.xhyperisland.compose.component.AppModalHost
import io.github.leekin2.xhyperisland.compose.component.StartupSplashOverlay
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.navigation.HyperIslandApp
import io.github.leekin2.xhyperisland.compose.page.onboarding.KEY_ONBOARDING_COMPLETED
import io.github.leekin2.xhyperisland.compose.page.onboarding.OnboardingPage
import io.github.leekin2.xhyperisland.compose.page.onboarding.RecommendedSetup
import io.github.leekin2.xhyperisland.compose.page.settings.StatusReportPage
import io.github.leekin2.xhyperisland.compose.service.TestNotificationService
import io.github.leekin2.xhyperisland.compose.theme.HyperIslandTheme
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay

/** 纯 Android/Compose 应用入口；保留原类名以兼容系统设置入口和外部显式 Intent。 */
class MainActivity : ComponentActivity() {
    private val backgroundTasksStarted = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = FlutterPrefsRepository(this)
        window.clearFlags(
            WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
                WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION,
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        val systemInDarkTheme =
            resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        val useDarkSystemBars = when (prefs.getString("pref_theme_mode", "system")) {
            "light" -> false
            "dark" -> true
            else -> systemInDarkTheme
        }
        val systemBarStyle = if (useDarkSystemBars) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(
            statusBarStyle = systemBarStyle,
            navigationBarStyle = systemBarStyle,
        )
        setContent {
            val repository = remember { FlutterPrefsRepository(this) }
            var onboardingCompleted by remember {
                val existingSetup = RecommendedSetup.hasExistingUserSetup(repository)
                if (existingSetup && !repository.getBoolean(KEY_ONBOARDING_COMPLETED, false)) {
                    repository.putBoolean(KEY_ONBOARDING_COMPLETED, true)
                }
                mutableStateOf(existingSetup)
            }
            var showOnboardingStatusReport by remember { mutableStateOf(false) }
            // 启动遮罩：壁纸解码完成（onShellReady）且至少展示 SPLASH_MIN_SHOW_MS 之后淡出。
            // 只有冷启动（没有恢复状态）才显示；配置变更 / 进程恢复重建时不该闪一下启动页。
            val showStartupSplash = savedInstanceState == null
            var shellReady by remember { mutableStateOf(!showStartupSplash) }
            var splashMinElapsed by remember { mutableStateOf(!showStartupSplash) }
            LaunchedEffect(Unit) {
                delay(SPLASH_MIN_SHOW_MS)
                splashMinElapsed = true
            }
            LaunchedEffect(Unit) {
                // 壁纸解码抛非 IOException 时 busy 会一直是 true，兜底放行，别把用户卡在启动页。
                delay(SPLASH_MAX_WAIT_MS)
                shellReady = true
            }
            HyperIslandTheme(
                repository = repository,
                onShellReady = { shellReady = true },
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AppModalHost {
                        if (!onboardingCompleted) {
                            if (showOnboardingStatusReport) {
                                StatusReportPage(
                                    prefs = repository,
                                    onBack = { showOnboardingStatusReport = false },
                                )
                            } else {
                                OnboardingPage(
                                    prefs = repository,
                                    showCloseButton = false,
                                    onOpenStatusReport = { showOnboardingStatusReport = true },
                                    onFinished = { onboardingCompleted = true },
                                )
                            }
                        } else {
                            HyperIslandApp(prefs = repository)
                        }
                    }
                    StartupSplashOverlay(visible = !(shellReady && splashMinElapsed))
                }
            }
        }

        startBackgroundTasks(prefs)
    }

    private fun startBackgroundTasks(prefs: FlutterPrefsRepository) {
        if (!backgroundTasksStarted.compareAndSet(false, true)) return
        Thread {
            val xposedReady = XposedPrefsSyncApp.awaitReady()
            if (xposedReady && prefs.getBoolean("pref_show_welcome", false)) {
                TestNotificationService.sendWelcome(applicationContext)
            }
        }.start()
    }

    private companion object {
        /** 启动遮罩最短展示时长：壁纸已就绪时也不至于一闪而过。 */
        const val SPLASH_MIN_SHOW_MS = 300L

        /** 启动遮罩最长停留时间：壁纸迟迟不就绪也要放行。 */
        const val SPLASH_MAX_WAIT_MS = 1200L
    }
}
