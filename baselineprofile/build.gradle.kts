plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
}

// Android Studio also sets this plugin flag when targeting a selected device.
val useConnected = providers.gradleProperty("androidx.baselineprofile.forceonlyconnecteddevices").isPresent

android {
    namespace = "remix.myplayer.baselineprofile"
    compileSdk = 36

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    defaultConfig {
        minSdk = 28
        targetSdk = 36

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["seedProfileMedia"] = (!useConnected).toString()
    }

    targetProjectPath = ":app"

    testOptions.managedDevices.localDevices {
        create("pixel6Api34") {
            device = "Pixel 6"
            sdkVersion = 34
            systemImageSource = "aosp"
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("normal") { dimension = "distribution" }
        create("foss") { dimension = "distribution" }
        create("google") { dimension = "distribution" }
    }
}

baselineProfile {
    managedDevices += "pixel6Api34"
    useConnectedDevices = false
}

dependencies {
    implementation(project(":taglib"))
    implementation(libs.androidx.junit)
    implementation(libs.androidx.espresso.core)
    implementation(libs.androidx.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.rules)
}

androidComponents {
    onVariants { v ->
        val artifactsLoader = v.artifacts.getBuiltArtifactsLoader()
        v.instrumentationRunnerArguments.put(
            "targetAppId",
            v.testedApks.map { artifactsLoader.load(it)?.applicationId ?: "remix.myplayer"}
        )
    }
}
