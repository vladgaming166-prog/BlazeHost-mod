plugins {
    id("net.neoforged.moddev") version "2.0.107"
    java
}

base {
    archivesName.set("blazehost-neoforge-26.3")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

neoForge {
    version = "26.3.0.119"
}

dependencies {
    implementation(project(":core"))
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
    filesMatching("META-INF/neoforge.mods.toml") {
        expand(props)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
    options.encoding = "UTF-8"
}
