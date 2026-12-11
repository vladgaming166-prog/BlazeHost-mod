plugins {
    id("net.fabricmc.fabric-loom") version "1.19-SNAPSHOT"
    java
}

base {
    archivesName.set("blazehost-fabric-26.1.2")
}

java {
    toolchain { languageVersion.set(JavaLanguageVersion.of(25)) }
}

repositories {
    maven("https://maven.fabricmc.net/")
    mavenCentral()
}

dependencies {
    minecraft("com.mojang:minecraft:26.1.2")
    implementation("net.fabricmc:fabric-loader:0.20.1")
    implementation("net.fabricmc.fabric-api:fabric-api:0.155.4+26.1.2")
    implementation(project(":core"))
    include(project(":core"))
}

val adaptedCommon = tasks.register<Copy>("adaptFamily26Java") {
    from(layout.projectDirectory.dir("../common/src/main/java"))
    into(layout.buildDirectory.dir("generated/adaptedCommon"))
    filteringCharset = "UTF-8"
    filter { line: String ->
        line.replace("minecraft.gui.setScreen(", "minecraft.setScreen(")
            .replace("minecraft.gui.screen()", "minecraft.screen")
            .replace("minecraft.gui.toastManager()", "minecraft.getToastManager()")
            .replace("InputConstants.Type.KEYBOARD", "InputConstants.Type.KEYSYM")
            .replace(
                "server.publishServer(MinecraftServer.MultiplayerScope.LAN, commands, port)",
                "server.publishServer(net.minecraft.world.level.GameType.SURVIVAL, commands, port)"
            )
            .replace("server.unpublishServer();", "/* unpublishServer is 26.2+ */")
    }
}

sourceSets.named("main") {
    java {
        srcDir(adaptedCommon)
        srcDir(layout.projectDirectory.dir("../fabric/src/main/java"))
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
