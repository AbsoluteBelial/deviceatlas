import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 版本号单一来源（scripts/release.ps1 同步读取此处）
val atlasVersionCode = 5
val atlasVersionName = "2.2.0"
val atlasLegacyApplicationId = "com.atlas.deviceinfo"
val atlasPlayApplicationId = "io.github.absolutebelial.deviceatlas"
val atlasPreviewApplicationId = "com.example.deviceatlas.preview"
val atlasDistribution = providers.gradleProperty("atlasDistribution").orElse("apk").get()
require(atlasDistribution in setOf("apk", "play", "play-preview")) { "Invalid atlasDistribution" }
val playBuild = atlasDistribution != "apk"
val packageName = when (atlasDistribution) {
    "play" -> atlasPlayApplicationId
    "play-preview" -> atlasPreviewApplicationId
    else -> atlasLegacyApplicationId
}
val privacyPolicyUrl = when (atlasDistribution) {
    "play" -> providers.gradleProperty("ATLAS_PLAY_PRIVACY_POLICY_URL")
        .orElse(providers.environmentVariable("ATLAS_PLAY_PRIVACY_POLICY_URL"))
        .orElse("https://absolutebelial.github.io/$atlasPlayApplicationId/privacy-policy.html").get()
    "play-preview" -> "https://example.invalid/deviceatlas-privacy"
    else -> ""
}

fun signingValue(name: String): String? = providers.gradleProperty(name)
    .orElse(providers.environmentVariable(name)).orNull?.takeIf { it.isNotBlank() }

if (playBuild) {
    require(Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+").matches(packageName)
        && packageName != atlasLegacyApplicationId
        && (atlasDistribution == "play-preview" || packageName != atlasPreviewApplicationId)) {
        "Set the confirmed atlasPlayApplicationId before building a Play release."
    }
    val policyUri = runCatching { URI(privacyPolicyUrl) }.getOrNull()
    require(policyUri?.scheme == "https" && policyUri.host != null && policyUri.userInfo == null
        && (atlasDistribution == "play-preview" || !policyUri.host.endsWith(".invalid", ignoreCase = true))) {
        "Set ATLAS_PLAY_PRIVACY_POLICY_URL to the public HTTPS privacy policy URL."
    }
    layout.buildDirectory.set(layout.projectDirectory.dir("build/$atlasDistribution"))
}

androidComponents.beforeVariants { variant ->
    // Play configuration is only used for release artifacts.
    if (playBuild && variant.buildType != "release") variant.enable = false
}

android {
    namespace = "com.atlas.deviceinfo"
    compileSdk = 36

    defaultConfig {
        applicationId = packageName
        minSdk = 29
        targetSdk = 36
        versionCode = atlasVersionCode
        versionName = atlasVersionName
        buildConfigField("boolean", "PLAY_DISTRIBUTION", playBuild.toString())
        buildConfigField("String", "PRIVACY_POLICY_URL",
            "\"" + privacyPolicyUrl.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        create("release") {
            val prefix = when (atlasDistribution) {
                "play" -> "ATLAS_PLAY_"
                "play-preview" -> "ATLAS_PREVIEW_"
                else -> "ATLAS_"
            }
            val ks = signingValue("${prefix}STORE_FILE")?.let { file(it) }
            val password = signingValue("${prefix}STORE_PASSWORD")
            val alias = signingValue("${prefix}KEY_ALIAS")
            val keySecret = signingValue("${prefix}KEY_PASSWORD")
            if (playBuild) {
                require(ks?.isFile == true && password != null && alias != null && keySecret != null) {
                    "Configure all four ${prefix} signing properties and a readable keystore."
                }
            }
            if (ks?.isFile == true) {
                storeFile = ks
                storePassword = password
                keyAlias = alias
                keyPassword = keySecret
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    if (playBuild) {
        sourceSets.getByName("release").manifest.srcFile("src/play/AndroidManifest.xml")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val relCfg = signingConfigs.findByName("release")
            if (relCfg?.storeFile?.exists() == true) {
                signingConfig = relCfg
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/*.version",
                "/META-INF/CHANGES",
                "/META-INF/versions/9/previous-compilation-data.bin",
                "META-INF/com/android/build/gradle/app-metadata.properties",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json"
            )
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

tasks.matching { it.name == "bundleRelease" }.configureEach {
    doFirst {
        check(playBuild) { "Use -PatlasDistribution=play or play-preview to build a signed AAB." }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.05.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.activity:activity-compose:1.10.1")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Official Shizuku API for non-root privileged telemetry
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    // JVM unit tests (parser fixtures & contracts)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
