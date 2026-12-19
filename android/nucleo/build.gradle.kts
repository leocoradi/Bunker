// Núcleo do app: sem Android. Leitura de ZIM, recorte de .pmtiles, downloads conferidos, locais do mapa e escolhas.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Bytecode Java 17, o que o Android aceita; compila com o JDK que estiver instalado.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    // Clusters dos .zim: zstd (os novos) e xz (os antigos). No app entra a versão Android do zstd-jni (aar).
    compileOnly("com.github.luben:zstd-jni:1.5.7-6")
    implementation("org.tukaani:xz:1.10")
    // org.json já vem no Android; aqui só para compilar e testar.
    compileOnly("org.json:json:20250517")
    testImplementation("com.github.luben:zstd-jni:1.5.7-6")
    testImplementation("org.json:json:20250517")
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    // Dados de teste fora do repositório (arquivos .zim e .pmtiles de exemplo): caminho por variável.
    environment("LAMPIAO_TESTE_DADOS", System.getenv("LAMPIAO_TESTE_DADOS") ?: "")
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
