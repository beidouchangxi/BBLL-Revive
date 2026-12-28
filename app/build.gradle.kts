import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.w3c.dom.Element

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "tv.bbll.revive"
    compileSdk = 35

    defaultConfig {
        applicationId = "tv.bbll.revive"
        minSdk = 21
        targetSdk = 35
        versionCode = 23
        versionName = "rv3.1.0"
        vectorDrawables.useSupportLibrary = true
    }

    val keystorePropsFile = rootProject.file("../tools/release-keystore/keystore.properties")
    val hasReleaseKeystore = keystorePropsFile.exists()
    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                val props = Properties().apply { keystorePropsFile.inputStream().use { load(it) } }
                storeFile = file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        buildConfig = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

abstract class GenerateScaledDimensTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val inputDimens: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val sourceFile = inputDimens.get().asFile
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(sourceFile)
        val dimenNodes = doc.getElementsByTagName("dimen")
        val entries = mutableListOf<Pair<String, String>>()
        for (i in 0 until dimenNodes.length) {
            val el = dimenNodes.item(i) as? Element ?: continue
            val name = el.getAttribute("name")
            val value = el.textContent.trim()
            if (name.isNotEmpty() && value.isNotEmpty()) {
                entries += name to value
            }
        }

        val rootOut = outputDir.get().asFile
        val mdpiFile = rootOut.resolve("values-mdpi/dimens.xml").apply { parentFile.mkdirs() }
        val xhdpiFile = rootOut.resolve("values-xhdpi/dimens.xml").apply { parentFile.mkdirs() }

        val mdpiLines = buildString {
            appendLine("<?xml version='1.0' encoding='utf-8'?>")
            appendLine("<resources>")
            appendLine("    <!-- Auto-generated from values/dimens.xml: 1280/1920 scale for low-density (mdpi/tvdpi) TVs -->")
            for ((name, raw) in entries) {
                val scaled = if (raw.endsWith("px")) {
                    val px = raw.removeSuffix("px").toDouble()
                    val v = maxOf(1.0, px * 1280.0 / 1920.0)
                    val formatted = BigDecimal.valueOf(v)
                        .setScale(2, RoundingMode.HALF_UP)
                        .stripTrailingZeros()
                        .toPlainString()
                    "${formatted}px"
                } else {
                    raw
                }
                appendLine("    <dimen name=\"$name\">$scaled</dimen>")
            }
            appendLine("</resources>")
        }

        val xhdpiLines = buildString {
            appendLine("<?xml version='1.0' encoding='utf-8'?>")
            appendLine("<resources>")
            appendLine("    <!-- Auto-generated from values/dimens.xml: pin 1080p metrics so hdpi/xhdpi+ stay unchanged -->")
            for ((name, raw) in entries) {
                appendLine("    <dimen name=\"$name\">$raw</dimen>")
            }
            appendLine("</resources>")
        }

        mdpiFile.writeText(mdpiLines)
        xhdpiFile.writeText(xhdpiLines)
    }
}

androidComponents {
    onVariants { variant ->
        val taskName = "generate${variant.name.replaceFirstChar { it.uppercase() }}ScaledDimens"
        val taskProvider = tasks.register<GenerateScaledDimensTask>(taskName) {
            inputDimens.set(layout.projectDirectory.file("src/main/res/values/dimens.xml"))
        }
        variant.sources.res?.addGeneratedSourceDirectory(taskProvider, GenerateScaledDimensTask::outputDir)
    }
}

dependencies {
    // Core AndroidX (aligned with original APK META-INF versions; activity-ktx &
    // lifecycle-viewmodel-ktx pin transitive versions to the local offline cache)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("androidx.fragment:fragment-ktx:1.8.3")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("androidx.recyclerview:recyclerview:1.3.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.5")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // Media3 ExoPlayer
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.4.1")

    // Networking & Serialization
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.retrofit2:converter-scalars:2.11.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("com.github.franmontiel:PersistentCookieJar:v1.0.1")

    // DI, Image Loading, QR Code
    implementation("io.insert-koin:koin-android:3.5.6")
    implementation("com.github.bumptech.glide:glide:4.16.0")
    implementation("com.google.zxing:core:3.5.3")

    // Danmaku (Kuaishou AkDanmaku)
    implementation("com.kuaishou:akdanmaku:1.0.3")

    // Unit Testing
    testImplementation("junit:junit:4.13.2")
}
