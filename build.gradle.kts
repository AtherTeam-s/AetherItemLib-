import org.gradle.jvm.tasks.Jar
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    base
    kotlin("jvm") version "2.1.20" apply false
    id("io.izzel.taboolib") version "2.0.23" apply false
}

allprojects {
    group = "io.github.acatnight.aetheritem"
    version = "1.2.2"

    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
        maven("https://repo.tabooproject.org/repository/releases/")
        maven("https://jitpack.io")
    }
}

subprojects {
    apply(plugin = "org.jetbrains.kotlin.jvm")

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        sourceCompatibility = "21"
        targetCompatibility = "21"
    }

    tasks.withType<KotlinCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            freeCompilerArgs.add("-Xjsr305=strict")
        }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
    }
}

tasks.register<Jar>("packagePluginJar") {
    group = "build"
    description = "Bundles AetherItemLib into a single drop-in Paper plugin JAR."
    archiveBaseName.set("AetherItemLib")
    archiveVersion.set("1.2.2")
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE

    val platform = project(":item-platform-paper")
    dependsOn(":item-platform-paper:jar", ":item-platform-paper:taboolibMainTask")
    from(zipTree(platform.tasks.named<Jar>("jar").get().archiveFile)) {
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
    }
}
