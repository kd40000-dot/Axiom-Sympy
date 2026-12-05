plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    id("com.chaquo.python")
}

val axiomChannel = providers.gradleProperty("axiomChannel").orElse("production").get()
require(axiomChannel in setOf("development", "production")) { "Invalid Axiom channel" }
val developmentChannel = axiomChannel == "development"

android {
    namespace = "com.vishaltelangre.nerdcalci"
    compileSdk = 36

    defaultConfig {
        applicationId = if (developmentChannel) "io.github.kd40000_dot.axiom.dev" else "io.github.kd40000_dot.axiom"
        manifestPlaceholders["axiomAppLabel"] = if (developmentChannel) "Axiom Dev" else "Axiom"
        minSdk = 24
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        targetSdk = 36
        versionCode = 16
        versionName = "0.1.0-alpha.16"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ksp {
            arg("room.schemaLocation", "$projectDir/schemas")
        }

    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.testLogging {
                events("failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
            // Register community-submissions directory as an input to invalidate unit test cache
            // when community calcis are added, modified, or removed.
            it.inputs.dir(rootProject.file("community-submissions"))
                .withPropertyName("communitySubmissions")
                .withPathSensitivity(PathSensitivity.RELATIVE)

            // Register fastlane changelogs directory to invalidate unit test cache when changelogs change.
            it.inputs.dir(rootProject.file("fastlane/metadata/android/en-US/changelogs"))
                .withPropertyName("fastlaneChangelogs")
                .withPathSensitivity(PathSensitivity.RELATIVE)
        }
    }

    // Disable dependency metadata for F-Droid compatibility
    // See: https://forum.f-droid.org/t/build-fails-with-found-extra-signing-block/29220
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // Debug builds are intentionally separate from the permanent production identity.
    testBuildType = providers.gradleProperty("axiomTestBuildType").orElse("debug").get()
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["axiomAppLabel"] = if (developmentChannel) "Axiom Dev Debug" else "Axiom Debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            testProguardFiles("proguard-android-test-rules.pro")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }

    sourceSets {
        getByName("androidTest") {
            assets.setSrcDirs(listOf(file("$projectDir/schemas")))
        }
    }
}

chaquopy {
    defaultConfig {
        version = "3.10"
        pip {
            options("--find-links", file("build/mathics-wheelhouse").absolutePath)
            install("-r", "requirements-mathics.txt")
        }
        extractPackages("mathics", "mathics_scanner")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    // Shared by the app and AndroidJUnitRunner; keep its public entry points in release.
    implementation("androidx.tracing:tracing:1.2.0")
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation("androidx.compose.material:material-icons-extended")

    // Room (Local database)
    implementation("androidx.room:room-runtime:2.7.0")
    ksp("androidx.room:room-compiler:2.7.0")
    implementation("androidx.room:room-ktx:2.7.0")

    // Navigation
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Markdown rendering for Help Screen
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:ext-tables:4.6.2")
    // Native offline mathematical typesetting (GPL-2.0-or-later).
    implementation("ru.noties:jlatexmath-android:0.2.0")
    implementation("ru.noties:jlatexmath-android-font-greek:0.2.0")

    testImplementation(libs.junit)
    implementation(libs.json)
    testImplementation("io.mockk:mockk:1.13.8")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    // Required by AndroidX tracing when the release instrumentation APK is shrunk.
    androidTestImplementation("com.google.errorprone:error_prone_annotations:2.36.0")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation("androidx.room:room-testing:2.7.0")
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// Automatically bundle the documentation from the project root into APK assets
// so that the HelpScreen and ChangelogScreen can render them dynamically
tasks.register<Copy>("copyReferenceDocsToAssets") {
    from("$rootDir/REFERENCE.md")
    into("$projectDir/src/main/assets")
}
tasks.register<Copy>("copyChangelogToAssets") {
    from("$rootDir/CHANGELOG.md")
    into("$projectDir/src/main/assets")
}
tasks.named("preBuild") {
    dependsOn("copyReferenceDocsToAssets", "copyChangelogToAssets")
}
