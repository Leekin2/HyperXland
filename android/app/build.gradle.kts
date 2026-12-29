import java.util.Properties
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

abstract class SyncLicenseAssetsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val noticeFile: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val licensesDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val fs: FileSystemOperations

    @TaskAction
    fun sync() {
        val out = outputDir.get().asFile
        fs.sync {
            from(noticeFile)
            from(licensesDir) { into("LICENSES") }
            into(out)
        }
    }
}

val buildTime = providers.gradleProperty("buildTime")
    .orElse(providers.environmentVariable("BUILD_TIME"))
    .getOrElse("dev")
val appVersionName = providers.gradleProperty("appVersionName").get()
val appVersionCode = providers.gradleProperty("appVersionCode").map(String::toInt).get()
val projectRepo = providers.gradleProperty("projectRepo").getOrElse("")
val nativeTapBuild = providers.gradleProperty("nativeTapBuild").getOrElse("")
require(nativeTapBuild.isEmpty() || nativeTapBuild.matches(Regex("[0-9a-f]{64}"))) {
    "nativeTapBuild must be the source_sha256 from the HyperSpectrum native build manifest"
}

plugins {
    // 版本在根 build.gradle.kts（libs.versions.toml）统一声明
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val repoRoot = rootProject.projectDir.parentFile

android {
    namespace = "io.github.leekin2.xhyperisland"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    ndkVersion = "28.2.13676358"

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    packaging {
        resources {
            merges += "META-INF/xposed/*"
            excludes += "**"
        }
        jniLibs {
            // LSPosed loads a module's libraries straight from the APK, which only works when they are not compressed.
            useLegacyPackaging = false
        }
    }

    signingConfigs {
        create("release") {
            // 优先从环境变量读取（GitHub Actions 使用）
            val keystorePath = System.getenv("KEYSTORE_PATH") ?: ""
            val keystorePassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
            val keyAlias = System.getenv("KEY_ALIAS") ?: ""
            val keyPassword = System.getenv("KEY_PASSWORD") ?: ""

            if (keystorePath.isNotEmpty()) {
                // 使用环境变量配置
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                this.keyAlias = keyAlias
                this.keyPassword = keyPassword
            } else {
                // 回退到 keystore.properties 文件
                val propsFile = rootProject.file("keystore.properties")
                val props = Properties()
                if (propsFile.exists()) props.load(propsFile.inputStream())
                storeFile     = props.getProperty("storeFile")?.let { file(it) }
                storePassword = props.getProperty("storePassword") ?: ""
                this.keyAlias      = props.getProperty("keyAlias") ?: ""
                this.keyPassword   = props.getProperty("keyPassword") ?: ""
            }
        }
    }

    defaultConfig {
        applicationId = "io.github.leekin2.xhyperisland"
        minSdk = 33
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("boolean", "LAB", "false")
        buildConfigField("String", "BUILD_TIME", "\"$buildTime\"")
        buildConfigField("String", "PROJECT_REPO", "\"$projectRepo\"")
        buildConfigField("String", "NATIVE_TAP_BUILD", "\"$nativeTapBuild\"")

        ndk {
            // HyperOS phones are arm64. -Pabi=x86_64 is for looking at the app on an emulator that cannot run arm64 code.
            abiFilters += providers.gradleProperty("abi").getOrElse("arm64-v8a")
        }
    }

    buildTypes {
        release {
            val releaseSigning = signingConfigs.getByName("release")
            signingConfig = if (releaseSigning.storeFile != null && releaseSigning.storeFile!!.exists()) {
                releaseSigning
            } else {
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            buildConfigField("boolean", "LAB", "true")
        }
        // Shrunk exactly like the release, but testable on the virtual phone. Never handed out.
        create("releaseLab") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("boolean", "LAB", "true")
            proguardFile("proguard-lab.pro")
            matchingFallbacks += "release"
        }
        create("releaseFast") {
            initWith(getByName("release"))
            isMinifyEnabled = false
            isShrinkResources = false
            matchingFallbacks += "release"
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

}

androidComponents {
    onVariants { variant ->
        val taskName = "sync${variant.name.replaceFirstChar(Char::uppercase)}LicenseAssets"
        val syncTask = tasks.register<SyncLicenseAssetsTask>(taskName) {
            noticeFile.set(repoRoot.resolve("NOTICE"))
            licensesDir.set(repoRoot.resolve("LICENSES"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(syncTask, SyncLicenseAssetsTask::outputDir)
    }
    onVariants(selector().withBuildType("releaseFast")) { variant ->
        variant.packaging.dex.useLegacyPackaging.set(true)
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
    }
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.libxposed.api)
    testImplementation("org.json:json:20240303")
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigationevent)
    implementation(libs.jetbrains.compose.foundation)
    implementation(libs.bundles.miuix)
    implementation(libs.iconics.core)
    // 需要 @aar 后缀强制按 AAR 解析，版本目录不支持该后缀，故只复用版本号
    implementation(libs.community.material.typeface)
    implementation(libs.androidx.graphics.shapes)
    implementation(libs.hyperisland.kit)
    implementation(libs.dexkit)
    compileOnly(libs.libxposed.api)
    implementation(libs.libxposed.service)
}
