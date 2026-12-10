plugins {
    id("fabric-loom") version "1.20.1"
    java
}

base { archivesName.set("blazehost-fabric-1.21.1") }

java {
    toolchain { languageVersion.set(JavaLanguageVersion.of(21)) }
}

dependencies {
    minecraft("com.mojang:minecraft:1.21.1")
    mappings(loom.officialMojangMappings())
    modImplementation("net.fabricmc:fabric-loader:0.16.9")
    modImplementation("net.fabricmc.fabric-api:fabric-api:0.116.17+1.21.1")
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
    filesMatching("fabric.mod.json") { expand(props) }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(21)
    options.encoding = "UTF-8"
}
