plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// AdMob-IDs des Karten-Scanners (öffentliche Kennungen). Überschreibbar per GitHub-Secrets ADMOB_APP_ID / ADMOB_BANNER_ID / ADMOB_INTER_ID.
val admobAppId: String =
    (project.findProperty("ADMOB_APP_ID") as String?)?.takeIf { it.isNotBlank() }
        ?: "ca-app-pub-7178658520690671~3952390007"
val admobBannerId: String =
    (project.findProperty("ADMOB_BANNER_ID") as String?)?.takeIf { it.isNotBlank() }
        ?: "ca-app-pub-7178658520690671/5511691711"
val admobNativeId: String =
    (project.findProperty("ADMOB_NATIVE_ID") as String?)?.takeIf { it.isNotBlank() }
        ?: "ca-app-pub-7178658520690671/3593221376"
val admobInterId: String =
    (project.findProperty("ADMOB_INTER_ID") as String?)?.takeIf { it.isNotBlank() }
        ?: "ca-app-pub-7178658520690671/5073899986"

// Testversion (TEST_BUILD=true): eigene App neben der Store-Version, mit Googles Test-Werbung.
val testBuild: Boolean = project.findProperty("TEST_BUILD") == "true"

val ksFile = project.findProperty("KEYSTORE_FILE") as String?
val ksPassword = project.findProperty("KEYSTORE_PASSWORD") as String?
val ksAlias = project.findProperty("KEY_ALIAS") as String?
val ksKeyPassword = project.findProperty("KEY_PASSWORD") as String?
val hasSigning = !ksFile.isNullOrBlank() && !ksPassword.isNullOrBlank() &&
    !ksAlias.isNullOrBlank() && !ksKeyPassword.isNullOrBlank()

android {
    namespace = "de.autoknigge.kartenscanner"
    compileSdk = 36

    defaultConfig {
        applicationId = if (testBuild) "de.autoknigge.kartenscanner.test" else "de.autoknigge.kartenscanner"
        minSdk = 29
        targetSdk = 36
        // Version zählt mit jedem Commit: 1.1, 1.2 … (Play Store verlangt steigende Codes).
        val commits = runCatching {
            providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
                .standardOutput.asText.get().trim().toInt()
        }.getOrDefault(0)
        versionCode = 1 + commits
        versionName = "1.$commits"

        manifestPlaceholders["appLabel"] = if (testBuild) "Karten-Scanner Test" else "Karten-Scanner"
        manifestPlaceholders["admobAppId"] = if (testBuild) "ca-app-pub-3940256099942544~3347511713" else admobAppId
        buildConfigField("String", "ADMOB_BANNER_ID", "\"${if (testBuild) "ca-app-pub-3940256099942544/9214589741" else admobBannerId}\"")
        buildConfigField("String", "ADMOB_INTER_ID", "\"${if (testBuild) "ca-app-pub-3940256099942544/1033173712" else admobInterId}\"")
        buildConfigField("String", "ADMOB_NATIVE_ID", "\"${if (testBuild) "ca-app-pub-3940256099942544/2247696110" else admobNativeId}\"")
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (hasSigning) {
            create("release") {
                storeFile = file(ksFile!!)
                storePassword = ksPassword
                keyAlias = ksAlias
                keyPassword = ksKeyPassword
            }
        }
    }

    // Symbole für native Bibliotheken mitliefern (Play Console: bessere Absturzberichte)
    buildTypes {
        release {
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.gms:play-services-ads:23.6.0")
    implementation("com.google.zxing:core:3.5.3")
    // Texterkennung für Visitenkarten (läuft auf dem Gerät, Modell ist in der App enthalten)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // QR-Code-Scanner von Google (eigene Kamera-Oberfläche, braucht keine Kameraberechtigung in der App)
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
}
