package com.wwmm.app

import android.app.Application
import com.wwmm.app.core.RootShell

class WwmmApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // 初始化 libsu 默认 shell，后续所有 RootShell.run 都复用这一条 su 会话
        RootShell.init()
        container = AppContainer(this)
    }
}
