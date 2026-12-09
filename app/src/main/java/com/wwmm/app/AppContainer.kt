package com.wwmm.app

import android.content.Context
import com.wwmm.app.data.ConfigStore
import com.wwmm.app.repo.ModRepository

/**
 * 手动依赖容器：项目规模不大，用单例容器代替 Hilt，保持简单。
 */
class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    /** 应用配置（sourceDir / targetDir / linkMode） */
    val configStore: ConfigStore = ConfigStore(appContext)

    /** 核心业务仓库 */
    val repository: ModRepository = ModRepository(appContext, configStore)
}
