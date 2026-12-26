plugins {
    kotlin("jvm")
    `java-library`
    `maven-publish`
}

group = rootProject.group
version = rootProject.version
base.archivesName.set("lensui-api")
repositories { mavenCentral() }
val paper = rootProject.file(providers.gradleProperty("paperHome").orElse(providers.environmentVariable("PAPER_HOME")).getOrElse("paper"))
dependencies {
    compileOnly(fileTree(paper.resolve("libraries")) { include("**/*.jar") })
}
kotlin { jvmToolchain(21) }
java { withSourcesJar() }
tasks.withType<Jar>().configureEach {
    from(rootProject.file("LICENSE")) { into("META-INF") }
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
publishing {
    publications.create<MavenPublication>("api") {
        artifactId = "lensui-api"
        from(components["java"])
    }
}
