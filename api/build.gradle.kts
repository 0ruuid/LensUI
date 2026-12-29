plugins {
    kotlin("jvm")
    `java-library`
    `maven-publish`
}

group = rootProject.group
version = rootProject.version
base.archivesName.set("lensui-api")
repositories { mavenCentral() }
dependencies {
    compileOnly(files(configurations["paperLibraries"]))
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
