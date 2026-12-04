import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile
import org.springframework.boot.gradle.tasks.bundling.BootJar

abstract class AppJarArgumentProvider : CommandLineArgumentProvider {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val appJar: RegularFileProperty

    override fun asArguments(): Iterable<String> = listOf(appJar.get().asFile.absolutePath)
}

plugins {
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.dependency.management)
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.ktlint)
}

group = "no.nav.syfo"
version = "0.0.1-SNAPSHOT"

extra["tomcat.version"] = "11.0.25"

java {
    sourceCompatibility = JavaVersion.VERSION_25
}

repositories {
    mavenCentral()
    maven {
        url = uri("https://github-package-registry-mirror.gc.nav.no/cached/maven-release")
    }
}

extra["kotlin-coroutines.version"] = libs.versions.kotlinx.coroutines.get()

// Spring dependency management would align ktlint's embedded Kotlin compiler with the project's
// Kotlin version, which ktlint cannot parse with. Keep the Kotlin versions ktlint itself requests.
configurations.matching { it.name.startsWith("ktlint") }.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin" && requested.version != null) {
            useVersion(requested.version!!)
        }
    }
}

dependencies {
    constraints {
        implementation(libs.lz4.java) {
            because("GHSA-mcr4-qmvw-px4g, GHSA-gm45-99xc-r7wv, GHSA-343h-94h5-c4wr, GHSA-48mj-8f7c-7qfm")
        }
        implementation(libs.snappy.java) {
            because("GHSA-gwq9-9ffj-mvrv, GHSA-q233-g92q-qxp6, GHSA-xqrx-qh46-34m7")
        }
    }

    implementation("org.springframework.boot:spring-boot-starter")
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-webflux")
    developmentOnly("org.springframework.boot:spring-boot-devtools")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("org.springframework.boot:spring-boot-starter-kafka")
    implementation("tools.jackson.module:jackson-module-kotlin")
    implementation(libs.token.client.spring)
    implementation(libs.token.validation.spring)

    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    implementation(libs.logstash.logback.encoder)
    runtimeOnly("org.postgresql:postgresql")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation(libs.mockk)
    testImplementation(libs.kotest.runner.junit5)
    testImplementation(libs.kotest.runner.junit5.jvm)
    testImplementation(libs.kotest.assertions.core)
    testImplementation(libs.kotest.property)
    testImplementation(libs.kotest.extensions.spring)
    testImplementation("org.springframework.kafka:spring-kafka-test")
    testImplementation(libs.embedded.postgres)
    testImplementation(platform(libs.embedded.postgres.binaries.bom))
    testImplementation(libs.token.validation.spring.test)
    testImplementation(libs.springmockk)
    testCompileOnly(libs.kotlinx.coroutines.reactor)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    runtimeOnly(libs.kotlinx.coroutines.core)
    runtimeOnly(libs.kotlinx.coroutines.reactor)
}

tasks {
    val bootJarTask = named<BootJar>("bootJar") {
        this.archiveFileName.set("app.jar")
    }

    val verifyCoroutineRuntime =
        register<JavaExec>("verifyCoroutineRuntime") {
            group = "verification"
            description = "Verifies the packaged coroutine runtime and its cancellation ABI."
            dependsOn(bootJarTask, named("testClasses"))
            classpath = files(sourceSets["test"].output, configurations["runtimeClasspath"])
            mainClass.set("no.nav.syfo.CoroutineRuntimeVerifier")
            argumentProviders.add(
                objects.newInstance<AppJarArgumentProvider>().apply {
                    appJar.set(bootJarTask.flatMap { it.archiveFile })
                },
            )
        }

    withType<KotlinJvmCompile>().configureEach {
        compilerOptions {
            freeCompilerArgs.add("-Xjsr305=strict")
            jvmTarget.set(JvmTarget.JVM_25)
        }
    }

    named<Jar>("jar") {
        enabled = false
    }

    withType<Test> {
        useJUnitPlatform()
    }

    named("check") {
        dependsOn("ktlintCheck", verifyCoroutineRuntime)
    }
}
