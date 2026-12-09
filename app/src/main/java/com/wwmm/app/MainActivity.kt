package com.wwmm.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.wwmm.app.ui.components.GlassBottomBar
import com.wwmm.app.ui.components.defaultBottomNavItems
import com.wwmm.app.ui.list.ModListScreen
import com.wwmm.app.ui.log.LogScreen
import com.wwmm.app.ui.settings.SettingsScreen
import com.wwmm.app.ui.setup.SetupScreen
import com.wwmm.app.ui.theme.WWMMTheme

object Routes {
    const val SETUP = "setup"
    const val LIST = "list"
    const val SETTINGS = "settings"
    const val LOG = "log"
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as WwmmApp).container
        // 已配置过路径就直接进主页，否则走初始设置
        val configured = container.configStore.config.sourceDir.isNotBlank() &&
            container.configStore.config.targetDir.isNotBlank()
        setContent {
            // 订阅配置流：设置页切换主题模式后这里重组，主题立即生效
            val config by container.configStore.configFlow.collectAsState()
            WWMMTheme(themeMode = config.themeMode) {
                AppRoot(startOnSetup = !configured)
            }
        }
    }
}

@Composable
private fun AppRoot(startOnSetup: Boolean) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    Scaffold(
        bottomBar = {
            // 初始设置页不显示底栏；配置完成后在主页/日志/设置三个顶级路由间切换
            if (currentRoute != Routes.SETUP) {
                GlassBottomBar(
                    currentRoute = currentRoute ?: Routes.LIST,
                    items = defaultBottomNavItems(),
                    onSelect = { route ->
                        nav.navigate(route) {
                            // 顶级路由互切：清回主页栈，保留各自状态，不重复入栈
                            popUpTo(Routes.LIST) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
        },
    ) { pad ->
        NavHost(
            navController = nav,
            startDestination = if (startOnSetup) Routes.SETUP else Routes.LIST,
            modifier = Modifier.padding(pad),
        ) {
            composable(Routes.SETUP) {
                SetupScreen(
                    onSetupDone = {
                        nav.navigate(Routes.LIST) { popUpTo(Routes.SETUP) { inclusive = true } }
                    }
                )
            }
            composable(Routes.LIST) {
                ModListScreen(
                    onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                    onNeedSetup = { nav.navigate(Routes.SETUP) { launchSingleTop = true } },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = { nav.popBackStack() },
                    onNeedSetup = { nav.navigate(Routes.SETUP) { launchSingleTop = true } },
                    onOpenLog = { nav.navigate(Routes.LOG) },
                )
            }
            composable(Routes.LOG) {
                LogScreen(onBack = { nav.popBackStack() })
            }
        }
    }
}
