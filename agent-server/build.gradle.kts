import java.util.zip.ZipFile

plugins {
    kotlin("jvm") version "2.3.10"
    kotlin("plugin.serialization") version "2.3.10"
    application
}

group = "com.atride.asm"
version = "1.1.0"

repositories {
    if (System.getenv("CI").equals("true", ignoreCase = true)) {
        mavenCentral()
    } else {
        maven("https://maven.aliyun.com/repository/central")
        maven("https://maven.aliyun.com/repository/public")
        mavenCentral()
    }
}

val koogVersion = "1.4.0"
val ktorVersion = "3.3.3"

dependencies {
    // JetBrains Koog Agent Runtime (modular stable 1.4.0)
    implementation("ai.koog:agents-core:$koogVersion")
    implementation("ai.koog:agents-tools:$koogVersion")
    implementation("ai.koog:agents-features-event-handler:$koogVersion")
    implementation("ai.koog:agents-features-trace:$koogVersion")
    implementation("ai.koog:prompt-executor-model:$koogVersion")
    implementation("ai.koog:prompt-executor-openai-client:$koogVersion")

    // Ktor Server (CIO engine, aligned with Koog's Ktor 3.3.3)
    implementation("io.ktor:ktor-server-core-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-cio-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-content-negotiation-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-status-pages-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-call-logging-jvm:$ktorVersion")
    implementation("io.ktor:ktor-serialization-kotlinx-json-jvm:$ktorVersion")

    // Ktor Client (OkHttp engine for rock-solid Eastmoney & DeepSeek TLS/HTTP2 compatibility)
    implementation("io.ktor:ktor-client-core-jvm:$ktorVersion")
    implementation("io.ktor:ktor-client-okhttp-jvm:$ktorVersion")
    implementation("io.ktor:ktor-client-content-negotiation-jvm:$ktorVersion")

    // 纯 Java 嵌入式 H2 数据库（零原生 .so/.dll 依赖，Android Termux ARM64 / Windows / Linux 通用）
    implementation("com.h2database:h2:2.3.232")
    implementation("ch.qos.logback:logback-classic:1.5.16")

    // Testing
    testImplementation(kotlin("test-junit"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("com.atride.asm.server.ApplicationKt")
}

val mergeServicesDir = layout.buildDirectory.dir("tmp/merged-services")

val mergeServiceFiles = tasks.register("mergeServiceFiles") {
    dependsOn(configurations.runtimeClasspath)
    outputs.dir(mergeServicesDir)
    doLast {
        val outDir = mergeServicesDir.get().asFile
        outDir.deleteRecursively()
        val services = linkedMapOf<String, LinkedHashSet<String>>()
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith(".jar") }
            .forEach { jarFile ->
                ZipFile(jarFile).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (!entry.isDirectory && entry.name.startsWith("META-INF/services/")) {
                            val set = services.getOrPut(entry.name) { linkedSetOf() }
                            zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).useLines { lines ->
                                lines.map { it.trim() }
                                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                                    .forEach { set.add(it) }
                            }
                        }
                    }
                }
            }
        services.forEach { (relPath, impls) ->
            val target = File(outDir, relPath)
            target.parentFile.mkdirs()
            target.writeText(impls.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
        }
    }
}

tasks.register<Jar>("fatJar") {
    group = "distribution"
    description = "Builds a single executable JAR for Termux / standalone JVM deployment."
    archiveBaseName.set("agent-server")
    archiveClassifier.set("all")
    archiveVersion.set("")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes["Main-Class"] = "com.atride.asm.server.ApplicationKt"
    }
    dependsOn(configurations.runtimeClasspath, mergeServiceFiles)
    from(sourceSets.main.get().output)
    from(mergeServicesDir)
    from({
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith(".jar") }
            .map { zipTree(it) }
    }) {
        exclude(
            "META-INF/*.SF",
            "META-INF/*.DSA",
            "META-INF/*.RSA",
            "META-INF/MANIFEST.MF",
            "META-INF/services/**"
        )
    }
}

tasks.withType<Test> {
    useJUnit()
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
    }
}
