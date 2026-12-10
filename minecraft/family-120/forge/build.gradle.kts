plugins {
    id("dev.architectury.loom") version "1.11.454"
    java
}

base { archivesName.set("blazehost-forge-1.20.1") }
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }

loom {
    forge {
        mixinConfig("blazehost.mixins.json")
    }
}

dependencies {
    minecraft("com.mojang:minecraft:1.20.1")
    mappings(loom.officialMojangMappings())
    add("forge", "net.minecraftforge:forge:1.20.1-47.3.0")
    implementation(project(":core"))
    include(project(":core"))
}

sourceSets.named("main") {
    java.srcDir(layout.projectDirectory.dir("../common/src/main/java"))
    resources.srcDir(layout.projectDirectory.dir("../common/src/main/resources"))
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("META-INF/mods.toml") { expand(props) }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
    options.encoding = "UTF-8"
}
