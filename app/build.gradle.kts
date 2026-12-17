import java.security.KeyStore
import java.security.MessageDigest
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi")
}

// Dedicated signing key for this app only. It lives in .local/ (gitignored) with
// a copy in 1Password. When that key is present it is required, and a different
// certificate still fails the build. When it is absent, debug and release fall
// back to the machine's default debug signing so a checkout can still build.
// See docs/SIGNING.md.
val keyRoot = rootProject.projectDir
val keystoreFile = keyRoot.resolve(".local/scriptlet.keystore")
val propsFile = keyRoot.resolve(".local/signing.properties")
val hasProjectKey = keystoreFile.isFile && propsFile.isFile
val signingProps = Properties()
if (hasProjectKey) {
    signingProps.apply { propsFile.inputStream().use { load(it) } }
    val expectedCertSha256 = "b9ed9c181b3d2cb9d9b5674391d907d8f890ee43ce33771f13361a6da2581ba7"
    val actualCertSha256 = KeyStore.getInstance("PKCS12").run {
        keystoreFile.inputStream().use { load(it, signingProps.getProperty("storePassword").toCharArray()) }
        val cert = getCertificate(signingProps.getProperty("keyAlias"))
            ?: throw GradleException("Refusing to build: signing key alias not found.")
        MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }
    }
    if (actualCertSha256 != expectedCertSha256) {
        throw GradleException("Refusing to build: signing certificate is $actualCertSha256, expected $expectedCertSha256.")
    }
}

android {
    namespace = "app.scriptlet"
    compileSdk = 36
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "app.scriptlet"
        minSdk = 26
        targetSdk = 36
        versionCode = 55
        versionName = "0.31.0"
    }

    signingConfigs {
        if (hasProjectKey) {
            create("persistent") {
                storeFile = keystoreFile
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            if (hasProjectKey) {
                signingConfig = signingConfigs.getByName("persistent")
            }
        }
        release {
            // Google Play requires optimized DEX above 10 MB from 2027-02-15.
            // proguard-rules.pro keeps the on-device AI classes untouched.
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (hasProjectKey) {
                signingConfigs.getByName("persistent")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Paparazzi 1.3.5's layoutlib cannot reflect Android 16's Build fields.
// Keep the app's compile SDK and use the Android 15 stub only in JVM tests.
val paparazziAndroidStub = androidComponents.sdkComponents.sdkDirectory.map { sdk ->
    val stub = sdk.file("platforms/android-35/android.jar").asFile
    check(stub.isFile) { "Install Android SDK Platform 35 to run Scriptlet's JVM tests." }
    stub
}
android.testOptions.unitTests.all { test ->
    test.classpath = test.classpath.filter { it.name != "android.jar" } + files(paparazziAndroidStub)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // Phase 2: home-screen widget via Glance
    implementation("androidx.glance:glance-appwidget:1.1.1")
    // 1.0.14 is the newest line whose AAR accepts compileSdk 36 (1.0.16+ needs 37)
    implementation("io.github.dokar3:quickjs-kt-android:1.0.14")
    // On-device AI (Gemini Nano via AICore) for the scripts' AI.generate().
    // Same version as the personal-color-check precedent. R8 must not touch
    // these classes: see proguard-rules.pro before changing this dependency.
    implementation("com.google.mlkit:genai-prompt:1.0.0")
    // JVM screenshot tests (see app/src/test): renders the real Compose
    // screens off-device so layout collapse / clipping is caught before
    // delivery. Goldens live in app/src/test/snapshots.
    testImplementation("app.cash.paparazzi:paparazzi:1.3.5")
    // The android.jar stub has no working org.json for plain JVM tests.
    testImplementation("org.json:json:20240303")
}
