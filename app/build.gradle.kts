import java.util.Properties

plugins { id("com.android.application") }

val local = Properties().apply {
    rootProject.file("local.properties").inputStream().use { load(it) }
}

android {
    namespace = "com.vela.browser"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.vela.browser"
        minSdk = 27
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
    }
    signingConfigs {
        create("release") {
            storeFile = rootProject.file("signing/vela-release.p12")
            storePassword = local.getProperty("releasePassword")
            keyAlias = "vela"
            keyPassword = storePassword
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
androidComponents.beforeVariants(androidComponents.selector().withBuildType("debug")) { it.enable = false }
androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) {
    it.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // Pure-Java QR encoder/decoder; no Google Play Services or camera library required.
    implementation("com.google.zxing:core:3.5.4")
}
