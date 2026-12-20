// App Lampião para Android: as telas (assets/www) num WebView, servidas de dentro do app, e o núcleo em Kotlin.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.leocoradi.lampiao"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.leocoradi.lampiao"
        minSdk = 26
        targetSdk = 36
        // Número da execução do Actions (cresce a cada compilação): o app compara com o lançamento mais novo.
        versionCode = System.getenv("LAMPIAO_VERSAO")?.toIntOrNull() ?: 1
        versionName = "0.2.$versionCode"
        // IA no celular (llama.cpp): ARM de 64 bits (quase todo celular de 2017 em diante) e x86 de 64 bits
        // (tablets e Chromebooks com Intel, e o emulador do teste no Actions).
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }

    packaging {
        // O llama.cpp carrega as variantes da CPU de uma pasta: as bibliotecas precisam sair do APK na instalação.
        jniLibs.useLegacyPackaging = true
    }

    // Chave do projeto (CI, segredo LAMPIAO_CHAVE). Sem ela, a de depuração: instala, mas não atualiza por cima.
    val chave = System.getenv("LAMPIAO_CHAVE_ARQUIVO")?.let(::file)?.takeIf { it.isFile }
    signingConfigs {
        if (chave != null) create("projeto") {
            storeFile = chave
            storePassword = System.getenv("LAMPIAO_CHAVE_SENHA")
            keyAlias = "lampiao"
            keyPassword = System.getenv("LAMPIAO_CHAVE_SENHA")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (chave != null) "projeto" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }

    androidResources {
        // .pbf (fontes do mapa) e .woff2 já são comprimidos; o resto o APK comprime.
        noCompress += listOf("woff2", "png")
    }
}

dependencies {
    implementation(project(":nucleo"))
    implementation("com.github.luben:zstd-jni:1.5.7-6@aar")
    implementation("androidx.webkit:webkit:1.12.1")
}

// Estilo, logos e mapa do painel do PC, e as bibliotecas do mapa conferidas por hash (preparar-web.sh).
val prepararWeb by tasks.registering(Exec::class) {
    description = "Junta nas telas do app o que vem do painel e as bibliotecas do mapa."
    workingDir = rootDir
    commandLine("bash", "preparar-web.sh")
    inputs.file(rootDir.resolve("preparar-web.sh"))
    inputs.file(rootDir.resolve("../painel/painel.css"))
    inputs.file(rootDir.resolve("../painel/mapas/mapas.js"))
    outputs.dir(layout.projectDirectory.dir("src/main/assets/www/mapas/arquivos"))
    outputs.dir(layout.projectDirectory.dir("src/main/assets/www/fontes"))
}
tasks.named("preBuild") { dependsOn(prepararWeb) }
