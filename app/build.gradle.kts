plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Robolectric's Android runtime comes through Gradle (and its CI cache) instead of a download at test time, which
// Maven Central sometimes refuses to CI runners. One jar per SDK the tests run on (targetSdk 35 only).
val robolectricRuntime: Configuration by configurations.creating
val robolectricJars = tasks.register<Copy>("robolectricJars") {
    from(robolectricRuntime)
    into(layout.buildDirectory.dir("robolectric-jars"))
}

// Signing settings come from HEYGENDA_* environment variables; ALONDRA1_* (names before AL1-SPEC-0017) still work.
fun signingEnv(name: String): String? = System.getenv("HEYGENDA_$name") ?: System.getenv("ALONDRA1_$name")

android {
    namespace = "com.alondra1.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.alondra1.app"
        minSdk = 29 // Android 10
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "com.alondra1.app.InstrumentedTestRunner"
        // Fixed cloud API address. Empty (release) = signed discovery of the flavor's environment.
        // Debug builds use the local development server; override with -PapiBaseUrl=...
        buildConfigField("String", "API_BASE_URL", "\"${project.findProperty("apiBaseUrl") ?: ""}\"")
    }

    signingConfigs {
        // Release signing only from CI secrets / local properties; keys are never committed.
        create("release") {
            val store = signingEnv("KEYSTORE_FILE")
            if (store != null) {
                storeFile = file(store)
                storePassword = signingEnv("KEYSTORE_PASSWORD")
                keyAlias = signingEnv("KEY_ALIAS")
                keyPassword = signingEnv("KEY_PASSWORD")
            }
        }
        // The Dev app's own stable key (CI secret), so a newer Dev APK installs over the previous one and keeps its data.
        // Never the prod key; without it, local dev builds use the debug key as before.
        create("dev") {
            val store = signingEnv("DEV_KEYSTORE_FILE")
            if (store != null) {
                storeFile = file(store)
                storeType = "pkcs12"
                storePassword = signingEnv("DEV_KEYSTORE_PASSWORD")
                keyAlias = "alondra1-dev"
                keyPassword = signingEnv("DEV_KEYSTORE_PASSWORD")
            }
        }
    }

    // One app, two environments (completion spec v1.1 §8.3): separate application ids, names, endpoints and discovery
    // keys. The prod flavor trusts only prod; a dev build cannot reach prod (BuildEnvironment.allowsAddress).
    flavorDimensions += "environment"
    productFlavors {
        create("prod") {
            dimension = "environment"
            resValue("string", "app_name", "Hey Genda")
            // Shared-list invitation links (§3.3): the Web app's host (App Links) and the app's own scheme.
            manifestPlaceholders["webHost"] = "app.heygenda.com"
            manifestPlaceholders["linkScheme"] = "heygenda"
            buildConfigField("String", "WEB_HOST", "\"app.heygenda.com\"")
            buildConfigField("String", "LINK_SCHEME", "\"heygenda\"")
            buildConfigField("String", "ENVIRONMENT", "\"prod\"")
            // No public support channel yet in prod: Settings shows no feedback link.
            buildConfigField("String", "FEEDBACK_URL", "\"\"")
            buildConfigField("String", "API_ORIGIN", "\"https://api.heygenda.com\"")
            buildConfigField("String", "WEBSITE_ORIGIN", "\"https://heygenda.com\"")
            buildConfigField("String", "DISCOVERY_PRIMARY", "\"https://config.heygenda.com/manifest.json\"")
            buildConfigField("String", "DISCOVERY_MIRROR", "\"https://config2.heygenda.com/manifest.json\"")
            // Public keys of the prod discovery signer (heygenda-infra discovery/trust/prod.json); empty until created.
            buildConfigField("String", "DISCOVERY_TRUST", "\"{\\\"keys\\\": []}\"")
        }
        create("dev") {
            dimension = "environment"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            resValue("string", "app_name", "Hey Genda Dev")
            manifestPlaceholders["webHost"] = "app.alondra1.dev"
            manifestPlaceholders["linkScheme"] = "alondra1-dev"
            buildConfigField("String", "WEB_HOST", "\"app.alondra1.dev\"")
            buildConfigField("String", "LINK_SCHEME", "\"alondra1-dev\"")
            if (signingEnv("DEV_KEYSTORE_FILE") != null) signingConfig = signingConfigs.getByName("dev")
            buildConfigField("String", "ENVIRONMENT", "\"dev\"")
            // Testers' feedback: the public issue form of heygenda-www (owner decision 2026-11-26).
            buildConfigField("String", "FEEDBACK_URL", "\"https://github.com/alondrauno/heygenda-www/issues/new/choose\"")
            buildConfigField("String", "API_ORIGIN", "\"https://api.alondra1.dev\"")
            buildConfigField("String", "WEBSITE_ORIGIN", "\"https://alondra1.dev\"")
            buildConfigField("String", "DISCOVERY_PRIMARY", "\"https://config.alondra1.dev/manifest.json\"")
            buildConfigField("String", "DISCOVERY_MIRROR", "\"https://config2.alondra1.dev/manifest.json\"")
            // Public keys of the dev discovery signer (heygenda-infra discovery/trust/dev.json).
            buildConfigField("String", "DISCOVERY_TRUST", "\"{\\\"keys\\\":[{\\\"key_id\\\":\\\"dev-2026-1\\\",\\\"environment\\\":\\\"dev\\\",\\\"public_key\\\":\\\"9866fABqc4F5q2wLZ2WgMZ0KF5AUZwXepQo5KYqGCSw=\\\"}]}\"")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signingEnv("KEYSTORE_FILE") != null) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            // Local dev server (heygenda-backend: go run ./cmd/devserver) as seen from the emulator.
            buildConfigField("String", "API_BASE_URL", "\"${project.findProperty("apiBaseUrl") ?: "http://10.0.2.2:8080"}\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("robolectric.logging.enabled", "false")
            it.dependsOn(robolectricJars)
            it.systemProperty("robolectric.offline", "true")
            it.systemProperty("robolectric.dependency.dir", layout.buildDirectory.dir("robolectric-jars").get().asFile.absolutePath)
            it.maxHeapSize = "2g"
            it.forkEvery = 40
        }
    }
    lint {
        abortOnError = true
        warningsAsErrors = false
        checkDependencies = true
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi", "Typos")
    }
    sourceSets {
        // Room schema JSON files are committed; debug assets carry them for the migration tests (debug builds only).
        getByName("debug").assets.srcDir("$projectDir/schemas")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.webkit)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.window.size)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.security.crypto)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    robolectricRuntime("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
