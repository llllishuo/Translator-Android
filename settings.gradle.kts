pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // 不限制仓库声明位置：本机 ~/.gradle/init.d 里配置了阿里云镜像，
    // 与 google()/mavenCentral() 并存，谁先命中用谁。
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "TongShengYi"
include(":app")
