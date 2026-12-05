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
        // Xposed API 82（api.xposed.info 仍在服务，若返回 502 见 README 的离线方案）
        maven("https://api.xposed.info/")
    }
}

rootProject.name = "SubsysFixModule"
include(":app")
