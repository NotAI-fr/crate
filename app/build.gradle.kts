import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// The signing key lives outside the repository. CRATE_KEYSTORE_PROPERTIES points to a file with
// storeFile, storePassword, keyAlias and keyPassword. Without it, release builds are unsigned.
val signingFile = providers.environmentVariable("CRATE_KEYSTORE_PROPERTIES").orNull?.let(::File)
val signing = signingFile?.let { file -> Properties().apply { file.inputStream().use(::load) } }

android {
    namespace = "app.crate.player"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // TagLib comes with code for each kind of processor. x86_64 is for simulated phones.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        // Can't change after the first install without becoming a different app.
        applicationId = "app.crate.player"
        minSdk = 31
        targetSdk = 37
        versionCode = 92
        versionName = "0.99.10"
    }

    signingConfigs {
        if (signing != null) {
            create("release") {
                storeFile = signingFile!!.resolveSibling(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        // This is a personal app that isn't published on Google Play.
        disable += "ScopedStorage"
    }
}

/** Crate shows the same text as CHANGELOG.md after an update. */
abstract class CopyChangelog : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val changelog: RegularFileProperty

    @get:OutputDirectory
    abstract val folder: DirectoryProperty

    @TaskAction
    fun copy() {
        changelog.get().asFile.copyTo(folder.file("changelog.md").get().asFile, overwrite = true)
    }
}

androidComponents {
    onVariants { variant ->
        val copy = tasks.register<CopyChangelog>("copy${variant.name.replaceFirstChar(Char::uppercase)}Changelog") {
            changelog = rootProject.layout.projectDirectory.file("CHANGELOG.md")
        }
        variant.sources.assets?.addGeneratedSourceDirectory(copy, CopyChangelog::folder)
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.process)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.taglib)
    implementation(libs.reorderable)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.media3.test.utils)
    testImplementation(libs.media3.test.utils.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
