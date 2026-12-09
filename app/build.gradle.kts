import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.net.URI
import java.util.zip.ZipInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

val ciBuildNumber = providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.toIntOrNull()
val releaseStorePath = providers.environmentVariable("SIGNING_KEYSTORE_PATH").orNull
val releaseStorePassword = providers.environmentVariable("SIGNING_STORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("SIGNING_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("SIGNING_KEY_PASSWORD").orNull

android {
    namespace = "com.tubetv.browser"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.tubetv.browser"
        minSdk = 24
        targetSdk = 35
        versionCode = ciBuildNumber ?: 1
        versionName = if (ciBuildNumber != null) "1.0.$ciBuildNumber" else "1.0.0"

        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    signingConfigs {
        if (!releaseStorePath.isNullOrBlank() && file(releaseStorePath).exists()) {
            create("release") {
                storeFile = file(releaseStorePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        noCompress += listOf("wasm", "dat")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.geckoview)

    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.ui)
    implementation(libs.media3.datasource)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

val ublockVersion: String = providers.gradleProperty("ublockVersion").get()

val fetchUBlock by tasks.registering {
    group = "tubetv"
    description = "Downloads and patches uBlock Origin $ublockVersion for GeckoView"

    val version = ublockVersion
    val outDir = layout.projectDirectory.dir("src/main/assets/extensions/ublock").asFile
    val patchDir = layout.projectDirectory.dir("extension-patches/ublock").asFile
    val cacheFile = layout.buildDirectory.file("ublock/uBlock0_$version.firefox.xpi").get().asFile

    inputs.property("version", version)
    inputs.dir(patchDir)
    outputs.dir(outDir)

    doLast {
        if (!cacheFile.exists()) {
            cacheFile.parentFile.mkdirs()
            val url = "https://github.com/gorhill/uBlock/releases/download/$version/uBlock0_$version.firefox.signed.xpi"
            logger.lifecycle("Downloading uBlock Origin from $url")
            URI(url).toURL().openStream().use { input ->
                cacheFile.outputStream().use { input.copyTo(it) }
            }
        }

        outDir.deleteRecursively()
        outDir.mkdirs()
        ZipInputStream(cacheFile.inputStream().buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val target = outDir.resolve(entry.name).canonicalFile
                require(target.path.startsWith(outDir.canonicalPath)) { "Bad zip entry ${entry.name}" }
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                }
                entry = zip.nextEntry
            }
        }
        outDir.resolve("META-INF").deleteRecursively()
        outDir.resolve("assets/thirdparties/urlhaus-filter/urlhaus-filter-online.txt").delete()

        patchDir.copyRecursively(outDir.resolve("tvbridge"), overwrite = true)

        val bg = outDir.resolve("background.html")
        val html = bg.readText()
        if (!html.contains("tvbridge/bridge.js")) {
            bg.writeText(html.replace("</body>", "<script src=\"tvbridge/bridge.js\"></script>\n</body>"))
        }

        val manifestFile = outDir.resolve("manifest.json")
        @Suppress("UNCHECKED_CAST")
        val manifest = JsonSlurper().parse(manifestFile) as MutableMap<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val perms = (manifest["permissions"] as? MutableList<Any?>)
            ?: mutableListOf<Any?>().also { manifest["permissions"] = it }
        listOf("nativeMessaging", "geckoViewAddons").forEach {
            if (it !in perms) perms.add(it)
        }
        manifestFile.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(manifest)))
        logger.lifecycle("Bundled uBlock Origin $version into ${outDir.relativeTo(rootDir)}")
    }
}

tasks.named("preBuild") { dependsOn(fetchUBlock) }
