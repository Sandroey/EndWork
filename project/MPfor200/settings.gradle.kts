pluginManagement {
    repositories {
        maven {
            url = uri("https://maven.aliyun.com/repository/google")
        }

        maven {
            url = uri("https://maven.aliyun.com/repository/gradle-plugin")
        }

        maven {
            url = uri("https://mirrors.cloud.tencent.com/gradle-plugin-portal/")
        }

        google()
        gradlePluginPortal()
        mavenCentral()
    }
}
dependencyResolutionManagement {

    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)

    repositories {

        maven {
            url = uri("https://maven.aliyun.com/repository/google")
        }

        maven {
            url = uri("https://maven.aliyun.com/repository/public")
        }

        mavenCentral()

        google()

        maven {
            url = uri("https://jitpack.io")
        }
    }
}

rootProject.name = "MPfor200"

include(":app")
include(":core")