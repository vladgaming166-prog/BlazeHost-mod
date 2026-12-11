pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/")
        maven("https://maven.architectury.dev/")
        maven("https://maven.neoforged.net/releases")
        maven("https://maven.minecraftforge.net/")
        maven("https://repo.spongepowered.org/repository/maven-public/")
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "blazehost"

include("core")
include("relay")

val includeMinecraft = settings.providers.gradleProperty("includeMinecraft").orElse("false").get() == "true"
if (includeMinecraft) {
    fun mc(name: String, dir: String) {
        include(name)
        project(":$name").projectDir = file(dir)
    }
    val family = settings.providers.gradleProperty("minecraftFamily").orElse("26").get()
    if (family == "26" || family == "all") {
        mc("fabric-26.3", "minecraft/family-26/fabric")
        mc("fabric-26.2", "minecraft/family-26/fabric-262")
        mc("fabric-26.1.2", "minecraft/family-26/fabric-2612")
        mc("neoforge-26.3", "minecraft/family-26/neoforge")
    }
    if (family == "121" || family == "all") {
        mc("fabric-1.21.1", "minecraft/family-121/fabric")
        mc("fabric-1.21.11", "minecraft/family-121/fabric-12111")
        mc("neoforge-1.21.1", "minecraft/family-121/neoforge")
    }
    if (family == "120" || family == "all") {
        mc("fabric-1.20.1", "minecraft/family-120/fabric")
        mc("forge-1.20.1", "minecraft/family-120/forge")
    }
    if (family == "116" || family == "all") {
        mc("fabric-1.16.5", "minecraft/family-116/fabric")
        if (settings.providers.gradleProperty("includeForge").orElse("false").get() == "true") {
            mc("forge-1.16.5", "minecraft/family-116/forge")
        }
    }
}
