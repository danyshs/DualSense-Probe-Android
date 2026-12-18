import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

fun loadVersionProperties(): Properties {
    val file = rootProject.file("version.properties")
    check(file.isFile) { "Missing version.properties at ${file.absolutePath}" }
    return Properties().apply { file.inputStream().use(::load) }
}

val versionProps = loadVersionProperties()
val appVersionName = versionProps.getProperty("VERSION_NAME")?.trim().orEmpty()
val appVersionCode = versionProps.getProperty("VERSION_CODE")?.trim()?.toIntOrNull() ?: 0
check(appVersionName.isNotEmpty()) { "VERSION_NAME must be set in version.properties" }
check(appVersionCode > 0) { "VERSION_CODE must be > 0 in version.properties" }

val keystorePath = System.getenv("RELEASE_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
val keystorePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
val keyAliasValue = System.getenv("RELEASE_KEY_ALIAS")?.takeIf { it.isNotBlank() }
val keyPasswordValue = System.getenv("RELEASE_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
val hasReleaseSigning = listOf(
    keystorePath,
    keystorePassword,
    keyAliasValue,
    keyPasswordValue,
).all { it != null }

// the short commit of the tree being built, for the log header; "unknown" outside a git checkout
// no git binary: the build still runs, stamped "unknown"; Gradle's exec failure type is internal,
// so there is no public narrower type to catch
@Suppress("TooGenericExceptionCaught")
fun gitCommit(): String = try {
    val out = providers.exec {
        commandLine("git", "rev-parse", "--short", "HEAD")
        isIgnoreExitValue = true
    }
    out.standardOutput.asText.get().trim().ifEmpty { "unknown" }
} catch (expected: Exception) {
    "unknown"
}

android {
    namespace = "dev.dsprobe.app"
    compileSdk = 35

    // 16 KB pages: r28 links arm64 at max-page-size 16384, clearing the Play
    // 16 KB compatibility complaint; probe-2's gradle pins the same version
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "dev.dsprobe.app"
        minSdk = 31
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "GIT_COMMIT", "\"${gitCommit()}\"")
        ndk {
            // the pad work is arm64; no other abi has been built or tested
            abiFilters += "arm64-v8a"
        }
    }

    // usbfs isochronous audio lives in iso.c; the rest of the app is Kotlin
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(checkNotNull(keystorePath))
                storePassword = checkNotNull(keystorePassword)
                keyAlias = checkNotNull(keyAliasValue)
                keyPassword = checkNotNull(keyPasswordValue)
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // the pad's report fixtures are the single copy: the mapper and writer tests read them too
    sourceSets["test"].resources.srcDir("../pad/src/test/resources")

    lint {
        warningsAsErrors = true
        abortOnError = true
        checkDependencies = false
        // each disabled check has its reason; none is turned off to hide a finding in our own code
        disable += "OldTargetApi" // target 35 is the newest platform AGP 8.4.2 builds against
        // AGP 8.4.2 is the cached one; moving it is its own change
        disable += "AndroidGradlePluginVersion"
        // Jetpack pins stay at what AGP 8.4.2 accepts (see libs.versions.toml)
        disable += "GradleDependency"
        disable += "LockedOrientationActivity" // the design locks the app to portrait
        disable += "DiscouragedApi" // same portrait lock, reported a second time
        // the native audio loop is built for the Pixel's arm64-v8a only; no x86 pad exists to test
        disable += "ChromeOsAbiSupport"
    }
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    implementation(project(":pad"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)

    testImplementation(libs.junit)
}

tasks.withType<Test>().configureEach {
    // a gate prints what it measured
    addTestListener(object : TestListener {
        override fun beforeSuite(suite: TestDescriptor) {}
        override fun beforeTest(testDescriptor: TestDescriptor) {}
        override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) {}
        override fun afterSuite(suite: TestDescriptor, result: TestResult) {
            if (suite.parent != null) return
            println(
                "app tests: ${result.testCount} run, ${result.failedTestCount} failed, " +
                    "${result.skippedTestCount} skipped",
            )
            check(result.testCount > 0) { "no tests ran" }
        }
    })
}
