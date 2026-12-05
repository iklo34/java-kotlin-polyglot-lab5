plugins {
    java
    application
    alias(libs.plugins.kotlin.jvm) // kotlin("jvm"), версія — з Version Catalog
}

group = "ua.kpi.comsys"
version = "1.0.0"

repositories {
    mavenCentral()
}

kotlin {
    // Один toolchain JDK 25 для Java і Kotlin: обидва компілятори генерують байткод Java 25 (major 69)
    jvmToolchain(25)

    compilerOptions {
        // Анотації JSpecify (@NullMarked/@Nullable) — помилки компіляції, а не попередження
        freeCompilerArgs.add("-Xjspecify-annotations=strict")
    }
}

dependencies {
    implementation(libs.jspecify)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.jdk8)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

application {
    mainClass = "ua.kpi.comsys.java.HybridApp"
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
    }
}

// Перевіряє, що всі .class файли main (Java і Kotlin) мають major version 69 = Java 25.
// Те саме, що `javap -v ... | grep "major version"`, але без потреби мати javap 25 у PATH.
val verifyBytecodeVersion by tasks.registering {
    group = "verification"
    description = "Checks that all main classes are compiled to Java 25 bytecode (major version 69)."

    val classDirs = sourceSets.main.get().output.classesDirs
    dependsOn(tasks.classes)
    inputs.files(classDirs)

    doLast {
        val classFiles = classDirs.asFileTree.matching { include("**/*.class") }.files
        if (classFiles.isEmpty()) {
            throw GradleException("No compiled classes found")
        }
        classFiles.sortedBy { it.path }.forEach { file ->
            val header = file.inputStream().use { it.readNBytes(8) }
            val major = ((header[6].toInt() and 0xFF) shl 8) or (header[7].toInt() and 0xFF)
            if (major != 69) {
                throw GradleException("${file.name}: major version $major, expected 69 (Java 25)")
            }
        }
        println("OK: ${classFiles.size} classes, major version 69 (Java 25)")
    }
}

tasks.check {
    dependsOn(verifyBytecodeVersion)
}
