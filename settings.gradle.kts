pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        // Google GCS Maven Central 镜像优先：CI 共享 IP 易触发 repo.maven.apache.org 429，
        // Gradle 遇 429 会直接失败而不回退；镜像未同步的新包返回 404 时会自动回退到 mavenCentral()
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository {
                maven {
                    url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
                }
            }
            filter {
                includeModule("org.robolectric", "android-all-instrumented")
            }
        }
        google()
        // Google GCS Maven Central 镜像优先，避免 CI 触发 Maven Central 429；404 自动回退到 mavenCentral()
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
    }
}

rootProject.name = "goke"
include(":core")
include(":app")
// benchmark 模块可能被临时移除；存在才挂载，避免整个构建无法配置
if (file("benchmark").exists()) include(":benchmark")
// adapters 为私有协议适配器模块（半开源边界）；存在时自动挂载，缺失时自动回退至开源桩实现
if (file("adapters/build.gradle.kts").exists()) include(":adapters")
