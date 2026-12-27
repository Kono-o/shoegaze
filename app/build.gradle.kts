import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.shoegaze"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "app.shoegaze"
        minSdk = 26
        targetSdk = 36
        // Major, minor, patch, then a spare digit, so 0.0.1 is 10.
        versionName = providers.gradleProperty("shoegaze.version").getOrElse("0.0.1")
        versionCode = versionName!!.split('.').map(String::toInt).let { (a, b, c) -> (a * 10000 + b * 100 + c) * 10 }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Where updates come from. CI points this at a local file to try a whole update out.
        val feed = providers.gradleProperty("shoegaze.feed")
        buildConfigField("String", "FEED", "\"${feed.getOrElse("https://api.github.com/repos/Kono-o/shoegaze/releases/latest")}\"")
        buildConfigField("String", "TRUSTED", "\"${if (feed.isPresent) "http://127.0.0.1" else "https://github.com/Kono-o/shoegaze/releases/download/"}\"")
        manifestPlaceholders["cleartext"] = feed.isPresent.toString()
    }
    // The key lives outside the repo. Without it a release build comes out unsigned.
    val keys = file(providers.gradleProperty("shoegaze.signing").getOrElse("${System.getProperty("user.home")}/.config/shoegaze/signing.properties"))
    val key = keys.takeIf { it.exists() }?.let { f -> Properties().apply { f.inputStream().use(::load) } }
    if (key != null) signingConfigs.create("release") {
        storeFile = file(key.getProperty("storeFile")); storePassword = key.getProperty("storePassword"); keyAlias = key.getProperty("keyAlias"); keyPassword = key.getProperty("keyPassword")
    }
    buildTypes {
        release {
            if (key != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The browser lab and the app read the very same engine files.
    sourceSets["main"].assets.directories.add("../engine")
    sourceSets["androidTest"].assets.directories.add("../lab/sample")
    androidResources { ignoreAssetsPattern = "!fixtures:!.git:!*~" }
    buildFeatures { compose = true; buildConfig = true }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "768m"
                it.maxParallelForks = 2
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("shoegaze.root", rootDir.path)
                it.systemProperty("roborazzi.test.record", "true")
            }
        }
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.extensions)
    implementation(libs.zxing)
    implementation(libs.exifinterface)
    implementation(libs.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.test.junit4)
    debugImplementation(libs.compose.test.manifest)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test.junit4)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.rules)
    androidTestImplementation(libs.test.junit)
    androidTestImplementation(libs.uiautomator)
}
