plugins {
    id("fabric-loom") version "1.20.1"
    java
}

base { archivesName.set("blazehost-fabric-1.21.11") }

java {
    toolchain { languageVersion.set(JavaLanguageVersion.of(21)) }
}

dependencies {
    minecraft("com.mojang:minecraft:1.21.11")
    mappings(loom.officialMojangMappings())
    modImplementation("net.fabricmc:fabric-loader:0.17.3")
    modImplementation("net.fabricmc.fabric-api:fabric-api:0.141.7+1.21.11")
    implementation(project(":core"))
    include(project(":core"))
}

val adaptedCommon = tasks.register<Copy>("adaptFamily26Java") {
    from(layout.projectDirectory.dir("../../family-26/common/src/main/java"))
    into(layout.buildDirectory.dir("generated/adaptedCommon"))
    filteringCharset = "UTF-8"
    filter { line: String ->
        line.replace("minecraft.gui.setScreen(", "minecraft.setScreen(")
            .replace("minecraft.gui.screen()", "minecraft.screen")
            .replace("minecraft.gui.toastManager()", "minecraft.getToastManager()")
            .replace("InputConstants.Type.KEYBOARD", "InputConstants.Type.KEYSYM")
            .replace("private String version = \"26.3\";", "private String version = \"1.21.11\";")
            .replace(
                "server.publishServer(MinecraftServer.MultiplayerScope.LAN, commands, port)",
                "server.publishServer(net.minecraft.world.level.GameType.SURVIVAL, commands, port)"
            )
            .replace("server.unpublishServer();", "/* unpublishServer is 26.2+ */")
            .replace(
                "minecraft.player.sendSystemMessage(Component.literal(CHAT_QUEUE.removeFirst()));",
                "minecraft.player.displayClientMessage(Component.literal(CHAT_QUEUE.removeFirst()), false);"
            )
    }
}

sourceSets.named("main") {
    java {
        srcDir(adaptedCommon)
        srcDir(layout.projectDirectory.dir("../fabric/src/main/java"))
    }
    resources {
        srcDir(layout.projectDirectory.dir("../../family-26/common/src/main/resources"))
    }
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
