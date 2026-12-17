rootProject.name = "herald"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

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
        // The JetBrains Runtime's API (the desktop app's title bar, corners, window moves) and its Chromium's (JCEF),
        // published only here.
        // sherpa-onnx (on-phone speech-to-text, the `full` flavor only) publishes its Android library on its GitHub
        // releases alone. The release asset is pinned by version; nothing else is looked up there.
        exclusiveContent {
            forRepository {
                ivy("https://github.com/k2-fsa/sherpa-onnx/releases/download/") {
                    name = "sherpa-onnx releases"
                    patternLayout { artifact("v[revision]/[module]-static-link-onnxruntime-[revision].[ext]") }
                    metadataSources { artifact() }
                }
            }
            filter { includeModule("com.k2fsa.sherpa.onnx", "sherpa-onnx") }
        }
        exclusiveContent {
            forRepository { maven("https://packages.jetbrains.team/maven/p/ij/intellij-dependencies") }
            filter {
                includeModule("com.jetbrains", "jbr-api")
                includeModule("org.jetbrains.intellij.deps.jcef", "jcef")
            }
        }
    }
}

include(":androidApp")
include(":desktopApp")
include(":shared:core")
include(":shared:designsystem")
include(":shared:ui")
include(":shared:wearlink")
include(":wearApp")
