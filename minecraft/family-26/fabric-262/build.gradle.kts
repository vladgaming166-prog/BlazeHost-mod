plugins {
    id("net.fabricmc.fabric-loom") version "1.19-SNAPSHOT"
    java
}

base {
    archivesName.set("blazehost-fabric-26.2")
}

java {
    toolchain { languageVersion.set(JavaLanguageVersion.of(25)) }
}

repositories {
    maven("https://maven.fabricmc.net/")
    mavenCentral()
}

dependencies {
    minecraft("com.mojang:minecraft:26.2")
    implementation("net.fabricmc:fabric-loader:0.20.1")
    implementation("net.fabricmc.fabric-api:fabric-api:0.161.1+26.2")
    implementation(project(":core"))
    include(project(":core"))
}

val filteredCommon = tasks.register<Sync>("filterCommonJava") {
    from(layout.projectDirectory.dir("../common/src/main/java")) {
        exclude("**/VanillaMcBridge.java")
        exclude("**/BlazeHostRuntime.java")
    }
    into(layout.buildDirectory.dir("generated/filteredCommon"))
}

sourceSets.named("main") {
    java {
        srcDir(filteredCommon)
        srcDir(layout.projectDirectory.dir("../fabric/src/main/java"))
        srcDir(layout.projectDirectory.dir("src/main/java"))
    }
    resources {
        srcDir(layout.projectDirectory.dir("../common/src/main/resources"))
    }
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("fabric.mod.json") { expand(props) }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
    options.encoding = "UTF-8"
}
