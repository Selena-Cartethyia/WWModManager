pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // libsu 通过 JitPack 分发
        maven("https://jitpack.io")
        // 经典 Xposed API（de.robv.android.xposed:api）通过官方仓库分发；LSPosed 运行时原生兼容
        maven("https://api.xposed.info/")
    }
}

rootProject.name = "WWModManager"
include(":app")
