import groovy.json.JsonSlurper
import java.io.ByteArrayOutputStream
import java.util.Properties

plugins {
    id("com.android.application")
}

// Release signing: keystore.properties (storeFile, storePassword, keyAlias, keyPassword) lives in the project root
// and is never published. Without it the build falls back to the debug key.
val ksProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.reader(Charsets.UTF_8).use { load(it) }
}

// Р СћР В°Р В±Р В»Р С‘РЎвЂ Р В° Р С—Р ВµРЎР‚Р ВµР Р†Р С•Р Т‘Р С•Р Р† Р С—Р С‘РЎв‚¬Р ВµРЎвЂљРЎРѓРЎРЏ Р Р† translations.json Р С”Р В°Р С” [РЎР‚РЎС“РЎРѓРЎРѓР С”Р С‘Р в„–, Р В°Р Р…Р С–Р В»Р С‘Р в„–РЎРѓР С”Р С‘Р в„–, РЎС“Р С”РЎР‚Р В°Р С‘Р Р…РЎРѓР С”Р С‘Р в„–], Р В° Р Р† APK РЎС“Р ВµР В·Р В¶Р В°Р ВµРЎвЂљ Р В±Р ВµР В· РЎР‚РЎС“РЎРѓРЎРѓР С”Р С‘РЎвЂ¦ РЎвЂћРЎР‚Р В°Р В·:
// Р Р†Р СР ВµРЎРѓРЎвЂљР С• Р Р…Р С‘РЎвЂ¦ РЎвЂљРЎР‚РЎвЂРЎвЂ¦Р В±Р В°Р в„–РЎвЂљР Р…РЎвЂ№Р Вµ Р С”Р В»РЎР‹РЎвЂЎР С‘ (Р СР В»Р В°Р Т‘РЎв‚¬Р С‘Р Вµ Р В±Р В°Р в„–РЎвЂљРЎвЂ№ String.hashCode), РЎвЂЎР С‘РЎвЂљР В°Р ВµРЎвЂљ РЎРЊРЎвЂљР С• L.java.
abstract class PackWords : DefaultTask() {
    @get:InputFile abstract val table: RegularFileProperty
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction fun pack() {
        val rows = (JsonSlurper().parse(table.get().asFile, "UTF-8") as List<*>).map { row -> (row as List<*>).map { it as String } }
        val keys = rows.map { it[0].hashCode() and 0xFFFFFF }
        check(keys.toSet().size == rows.size) { "translations.json: РЎвЂћРЎР‚Р В°Р В·Р В° Р В·Р В°Р С—Р С‘РЎРѓР В°Р Р…Р В° Р Т‘Р Р†Р В°Р В¶Р Т‘РЎвЂ№ Р С‘Р В»Р С‘ РЎС“ Р Т‘Р Р†РЎС“РЎвЂ¦ РЎвЂћРЎР‚Р В°Р В· РЎРѓР С•Р Р†Р С—Р В°Р В» Р С”Р В»РЎР‹РЎвЂЎ" }
        val bytes = ByteArrayOutputStream()
        bytes.write(rows.size shr 8)
        bytes.write(rows.size)
        keys.forEach { bytes.write(it shr 16); bytes.write(it shr 8); bytes.write(it) }
        val words = rows.map { it[1] } + rows.map { if (it[2] == it[0]) "" else it[2] }
        bytes.write(words.joinToString("\u0000").toByteArray(Charsets.UTF_8))
        output.get().file("words").asFile.writeBytes(bytes.toByteArray())
    }
}

androidComponents {
    onVariants { variant ->
        val words = tasks.register<PackWords>("pack${variant.name.replaceFirstChar { it.uppercase() }}Words") {
            table.set(layout.projectDirectory.file("translations.json"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(words, PackWords::output)
    }
}

android {
    namespace = "com.simpletvlauncher"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.simpletvlauncher"
        minSdk = 23
        vectorDrawables.generatedDensities()
        targetSdk = 34
        versionCode = 158
        versionName = "2.3.1"
    }

    signingConfigs {
        if (ksProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = file(ksProps.getProperty("storeFile"))
                storePassword = ksProps.getProperty("storePassword")
                keyAlias = ksProps.getProperty("keyAlias")
                keyPassword = ksProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug") }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    packaging {
        resources {
            excludes += setOf("kotlin/**", "META-INF/*.version", "META-INF/com/android/build/gradle/**", "META-INF/version-control-info.textproto", "DebugProbesKt.bin")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
