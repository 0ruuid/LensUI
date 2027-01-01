import io.izzel.taboolib.gradle.*
import java.util.zip.ZipFile

plugins {
    java
    id("io.izzel.taboolib") version "3.0.5"
    kotlin("jvm") version "2.3.21"
}

group = "com.hiusers.mc.lensui"
version = file("src/main/resources/lens-version.txt").readText().trim()

taboolib {
    generateDescriptor.set(false) // Declare platform support, commands and permissions in plugin.yml.
    // BukkitUtil already includes chat and i18n. The Kether convenience bundle
    // also installs the version-gated scoreboard NMS stack, which LensUI doesn't use.
    env { install(Bukkit, Basic, BukkitUtil, "minecraft-kether") }
    version { taboolib = "6.5.0-79ce4d8" }
}

repositories {
    mavenCentral()
    maven("https://repo.codemc.io/repository/maven-releases/") { content { includeGroup("com.github.retrooper") } }
    maven("https://repo.hiusers.com/releases") { content { includeGroup("com.hiusers.xerr") } }
}

// CI and clean checkouts use the published API, never a server download or EULA.
// Keep the local installation option for offline development.
val paperHome = providers.gradleProperty("paperHome").orElse(providers.environmentVariable("PAPER_HOME"))
    .orNull?.let(::file)
allprojects {
    val paperLibraries = configurations.create("paperLibraries") {
        isCanBeConsumed = false
        isCanBeResolved = true
    }
    if (paperHome == null) {
        repositories.maven("https://repo.papermc.io/repository/maven-public/") {
            content { includeGroup("io.papermc.paper") }
            metadataSources { artifact() }
        }
        dependencies.add(paperLibraries.name, "io.papermc.paper:paper-api:26.2.build.135-stable@jar")
        dependencies.add(paperLibraries.name, "net.kyori:adventure-api:5.2.0")
        dependencies.add(paperLibraries.name, "com.google.code.gson:gson:2.14.0")
    } else {
        dependencies.add(paperLibraries.name, fileTree(paperHome.resolve("libraries")) { include("**/*.jar") })
    }
}

// Keep CLI and HTML preview code off the Paper classpath. The tools use the
// same internal parser as the plugin without making it part of the public API.
val authoring = sourceSets.create("authoring")
kotlin.target.compilations {
    val tools = getByName("authoring")
    tools.associateWith(getByName("main"))
    getByName("test").associateWith(tools)
}

dependencies {
    compileOnly("com.hiusers.xerr:xerr-api:2.6.0") { isTransitive = false }
    // PacketEvents is supplied by the server on all platforms. Do not embed a second provider.
    for (module in listOf("api", "spigot")) {
        compileOnly("com.github.retrooper:packetevents-$module:2.15.1") { isTransitive = false }
    }

    compileOnly(files(configurations["paperLibraries"]))
    val gson = paperHome?.let { fileTree(it.resolve("libraries/com/google/code/gson/gson")) { include("**/*.jar") } }
        ?: "com.google.code.gson:gson:2.14.0"
    add(authoring.implementationConfigurationName, gson)
    testImplementation(gson)
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
}

kotlin {
    jvmToolchain(21)
    // The plugin supplies the public types at runtime, including internal provider access.
    sourceSets.main { kotlin.srcDir("api/src/main/kotlin") }
}
tasks.compileKotlin {
    if (paperHome != null) doFirst {
        require(paperHome.resolve("versions/26.2/paper-26.2.jar").isFile) { "Expected a Paper 26.2 directory" }
    }
}
tasks.test {
    useJUnitPlatform()
    inputs.dir("src/test/fixtures")
    outputs.dirs(layout.buildDirectory.dir("verification/scene"), layout.buildDirectory.dir("verification/shaders"),
        layout.buildDirectory.dir("verification/client"))
    outputs.dir(layout.buildDirectory.dir("verification/render"))
    inputs.dir("pack")
    inputs.dir(".agents/skills/lensui-design/assets/library")
    inputs.file(".agents/skills/lensui-design/assets/journey.json")
    inputs.files(".agents/skills/lensui-design/assets/patterns.json", ".agents/skills/lensui-design/assets/auction.json")
}
tasks.withType<Zip>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
tasks.jar {
    manifest.attributes["paperweight-mappings-namespace"] = "mojang"
    from(listOf("LICENSE", "THIRD_PARTY.md")) { into("META-INF") }
}
tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("plugin.yml") { expand("version" to project.version) }
}

val lensPack by tasks.registering(Zip::class) {
    description = "Package the base shader resources without server artwork"
    from("pack") { include("assets/**", "pack.mcmeta"); exclude("**/.DS_Store") }
    from("LICENSE")
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    archiveFileName.set("LensUI-26.2.zip")
}
val packFile = lensPack.flatMap { it.archiveFile }

fun JavaExec.lensTool() {
    classpath = authoring.runtimeClasspath
    mainClass.set("com.hiusers.mc.lensui.authoring.LensCliKt")
    systemProperty("java.awt.headless", "true")
}

fun JavaExec.screenTool(operation: String) {
    lensTool()
    group = "verification"
    doFirst {
        val input = requireNotNull(providers.gradleProperty("screen").orNull) { "Set -Pscreen=<JSON file or directory>" }
        args(operation, file(input), providers.gradleProperty("art").orNull?.let { file(it).absolutePath }.orEmpty(),
            layout.buildDirectory.dir("previews").get().asFile, providers.gradleProperty("strict").getOrElse("false"))
    }
}
tasks.register<JavaExec>("validateLensUi") { screenTool("validate") }
tasks.register<JavaExec>("previewLensUi") { screenTool("preview") }

// Ship official screens as ordinary self-contained packs; never mix them into the base shader ZIP.
val officialPacks = listOf("augments","profile","skills").associateWith { id ->
    tasks.register<Zip>("${id}Pack") {
        from("LICENSE")
        from("official/$id") { include("manifest.json", "shared.json", "screens/*.json", "components/*.json", "assets/**/*.png", "assets/**/*.ttf") }
        destinationDirectory.set(layout.buildDirectory.dir("libs"))
        archiveFileName.set("$id.zip")
    }
}
tasks.test {
    officialPacks.forEach { (id, task) ->
        inputs.file(task.flatMap { it.archiveFile })
        systemProperty("lens.$id", task.get().archiveFile.get().asFile.absolutePath)
    }
}
sourceSets.main { resources.exclude("art/**", "screens/**", "screen.json") }
tasks.processResources {
    dependsOn(lensPack)
    from(packFile)
    from(officialPacks.values) { into("official") }
}

fun JavaExec.packageTool(operation: String) {
    lensTool()
    group = "verification"
    doFirst {
        args(operation, file(providers.gradleProperty("uiPack").get()),
            providers.gradleProperty("uiPackDependencies").orNull?.let { file(it).absolutePath }.orEmpty(),
            layout.buildDirectory.dir("previews").get().asFile,
            providers.gradleProperty("strict").getOrElse("false"))
    }
}

tasks.register<JavaExec>("validateLensUiPack") {
    description = "Validate a LensUI UI package directory or ZIP (-PuiPack)"
    packageTool("validate-pack")
}
tasks.register<JavaExec>("previewLensUiPack") {
    description = "Render a LensUI UI package directory or ZIP (-PuiPack)"
    packageTool("preview-pack")
}

val lensSkill by tasks.registering(Zip::class) {
    group = "distribution"
    description = "Package the LensUI design skill, delivery tools and official references"
    from("LICENSE") { into("lensui-design") }
    from(".agents/skills/lensui-design") { into("lensui-design"); exclude("**/__pycache__/**", "**/.DS_Store") }
    // Reuse the exact three shipped packages as editable references.
    from("official") {
        into("lensui-design/official")
        include("README.md")
        officialPacks.keys.forEach { id -> include("$id/**") }
        exclude("**/.DS_Store")
    }
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    archiveFileName.set("lensui-design.zip")
}
tasks.assemble { dependsOn(lensSkill) }

// Check what Paper actually receives: the TabooLib jar, not just compileKotlin's output.
val verifyLensDistribution by tasks.registering {
    group = "verification"
    dependsOn(tasks.jar, lensPack, lensSkill)
    val plugin = tasks.jar.flatMap { it.archiveFile }
    val skill = lensSkill.flatMap { it.archiveFile }
    inputs.files(plugin, packFile, skill, officialPacks.values, file("LICENSE"), file("THIRD_PARTY.md"))
    inputs.dir("pack")
    doLast {
        val license = project.file("LICENSE").readBytes()
        fun verifyLicense(archive: ZipFile, path: String) {
            val entry = checkNotNull(archive.getEntry(path)) { "Missing license: $path" }
            check(archive.getInputStream(entry).use { it.readBytes() }.contentEquals(license))
        }
        ZipFile(plugin.get().asFile).use { jar ->
            verifyLicense(jar, "META-INF/LICENSE")
            checkNotNull(jar.getEntry("META-INF/THIRD_PARTY.md"))
            check(jar.entries().asSequence().none { it.name.startsWith("com/hiusers/mc/lensui/authoring/") })
            fun bytes(name: String): ByteArray {
                val entry = requireNotNull(jar.getEntry(name)) { "Missing plugin resource: $name" }
                return jar.getInputStream(entry).use { it.readBytes() }
            }
            check(bytes("LensUI-26.2.zip").contentEquals(packFile.get().asFile.readBytes())) { "Embedded pack differs from distribution" }
            val embedded = jar.entries().asSequence().filterNot { it.isDirectory }
                .map { it.name }.filter { it.startsWith("official/") }.toSet()
            check(embedded == officialPacks.keys.map { "official/$it.zip" }.toSet()) { "Unexpected official packages: $embedded" }
            for ((id,task) in officialPacks) {
                check(bytes("official/$id.zip").contentEquals(task.get().archiveFile.get().asFile.readBytes()))
            }
            for (file in listOf("pixel.ttf","pixel-ofl.txt")) {
                val path = "lensui/fonts/$file"
                check(bytes(path).contentEquals(project.file("src/main/resources/$path").readBytes())) { "Missing or altered font asset: $path" }
            }
            val descriptor = bytes("plugin.yml").decodeToString().lineSequence().toList()
            check("version: '${project.version}'" in descriptor && "depend: [packetevents]" in descriptor &&
                "softdepend: [PlaceholderAPI, Xerr, ViaVersion]" in descriptor && "folia-supported: true" in descriptor)
            check(bytes("lens-version.txt").decodeToString().trim() == project.version.toString())
            check(jar.entries().asSequence().none {
                it.name == "screen.json" || it.name.startsWith("screens/") || it.name.startsWith("art/")
            }) { "Example screens and art must remain outside the engine JAR" }
            for (api in listOf("LensUI", "LensSession", "LensActionEvent", "LensOptions", "LensState", "LensLoadState", "LensCloseReason", "LensOpenResult", "LensOpenFailure", "LensOverlay", "LensOverlays", "LensOverlayOptions", "LensOverlayResult")) {
                val body = bytes("com/hiusers/mc/lensui/$api.class").toString(Charsets.ISO_8859_1)
                check("taboolib/common/platform/Plugin" !in body && "kotlin/jvm/functions/Function" !in body) {
                    "$api must not expose a plugin superclass or Kotlin function type"
                }
            }
            val modules = bytes("META-INF/taboolib/manifest.properties").decodeToString()
                .lineSequence().first { it.startsWith("modules=") }.substringAfter('=').split(',')
            check("minecraft-kether" in modules && "bukkit-util" in modules)
            check(modules.none { it.startsWith("bukkit-nms") }) { "LensUI uses PacketEvents, not TabooLib NMS" }
            check(modules.none { it.startsWith("script-") }) { "LensUI only supports Kether" }
            check(jar.entries().asSequence().none { it.name.startsWith("com/hiusers/xerr/") }) { "Xerr API must be supplied by Xerr" }
            check(jar.entries().asSequence().none {
                it.name.startsWith("com/github/retrooper/packetevents/") ||
                    it.name.startsWith("io/github/retrooper/packetevents/")
            }) { "PacketEvents must be supplied by the server plugin" }
            val classes = jar.entries().asSequence().map { it.name }.filter { it.startsWith("com/hiusers/mc/lensui/") && it.endsWith(".class") }
            for (name in classes) {
                val body = bytes(name).toString(Charsets.ISO_8859_1)
                check("kotlin/coroutines/jvm/internal/SpillingKt" !in body) {
                    "$name uses SpillingKt, absent from the current TabooLib Kotlin runtime"
                }
                check("com/hiusers/xerr/" !in body || name.endsWith("/integration/XerrShaderApi.class") ||
                    name.endsWith("/integration/XerrShaderApi\$Companion.class")) { "Unexpected Xerr link in $name" }
            }
        }
        ZipFile(packFile.get().asFile).use { zip ->
            verifyLicense(zip, "LICENSE")
            val source = file("pack")
            for (file in source.walkTopDown().filter { it.isFile && !it.name.startsWith('.') }) {
                val name = file.relativeTo(source).invariantSeparatorsPath
                val entry = checkNotNull(zip.getEntry(name)) { "Missing standalone pack file: $name" }
                check(zip.getInputStream(entry).use { it.readBytes() }.contentEquals(file.readBytes())) {
                    "Standalone pack file differs from source: $name"
                }
            }
        }
        ZipFile(skill.get().asFile).use { zip ->
            val root = "lensui-design/"
            verifyLicense(zip, root + "LICENSE")
            for (file in listOf("SKILL.md", "agents/openai.yaml", "scripts/check.py", "scripts/schema.py", "scripts/catalog.py",
                "references/component.schema.json", "references/library.md", "references/presentation.md",
                "assets/patterns.json", "assets/auction.json", "assets/journey.json", "references/screen.schema.json",
                "references/overlays.md", "references/api.md", "references/data-sources.md", "references/events.md", "references/lifecycle.md",
                "references/incremental-updates.md", "references/performance.md", "references/pagination.md", "references/folia.md",
                "references/pack.schema.json", "references/bindings.md", "references/ore.md", "references/styles.md",
                "references/runtime.md", "references/kether.md", "references/packs.md", "references/acceptance.md")) {
                checkNotNull(zip.getEntry(root + file)) { "Missing skill file: $file" }
            }
            val expected = mutableSetOf("official/README.md")
            for ((id, task) in officialPacks) {
                ZipFile(task.get().archiveFile.get().asFile).use { pack ->
                    verifyLicense(pack, "LICENSE")
                    val entries = pack.entries().asSequence().filterNot { it.isDirectory }.toList()
                    check(entries.filter { it.name.startsWith("screens/") }.map { it.name } == listOf("screens/main.json"))
                    for (entry in entries) {
                        if (entry.name == "LICENSE") continue
                        val path = "official/$id/${entry.name}"
                        expected.add(path)
                        val copy = checkNotNull(zip.getEntry(root + path)) { "Missing skill resource: $path" }
                        check(zip.getInputStream(copy).use { it.readBytes() }.contentEquals(pack.getInputStream(entry).use { it.readBytes() }))
                    }
                }
            }
            val bundled = zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name.removePrefix(root) }
                .filter { it.startsWith("official/") || it.startsWith("examples/") }.toSet()
            check(bundled == expected) { "Skill package inventory differs from official packages" }
        }
    }
}
tasks.check { dependsOn(verifyLensDistribution) }

// Verify a Java consumer against the published API JAR, without the implementation classpath.
val verifyApi by tasks.registering(JavaCompile::class) {
    dependsOn(":api:jar")
    source("src/test/consumer")
    classpath = files("api/build/libs/lensui-api-${project.version}.jar") +
        configurations["paperLibraries"]
    destinationDirectory.set(layout.buildDirectory.dir("verification/consumer"))
    options.compilerArgs.add("-proc:none")
    javaCompiler.set(javaToolchains.compilerFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    options.release.set(21)
}
tasks.check { dependsOn(verifyApi) }
