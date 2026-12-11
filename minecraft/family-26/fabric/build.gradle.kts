plugins {
    id("net.fabricmc.fabric-loom") version "1.19-SNAPSHOT"
    java
}

base {
    archivesName.set("blazehost-fabric-26.3")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
    withSourcesJar()
}

repositories {
    maven("https://maven.fabricmc.net/")
    mavenCentral()
}

dependencies {
    minecraft("com.mojang:minecraft:26.3")
    implementation("net.fabricmc:fabric-loader:0.20.1")
    implementation("net.fabricmc.fabric-api:fabric-api:0.169.0+26.3")
    implementation(project(":core"))
    include(project(":core"))
}

sourceSets {
    named("main") {
        java {
            srcDir(layout.projectDirectory.dir("../common/src/main/java"))
        }
        resources {
            srcDir(layout.projectDirectory.dir("../common/src/main/resources"))
        }
    }
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("fabric.mod.json") {
        expand(props)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
    options.encoding = "UTF-8"
}
