plugins {
    java
}

allprojects {
    group = "com.blazehost"
    version = providers.gradleProperty("mod_version").get()

    repositories {
        mavenCentral()
        maven("https://maven.fabricmc.net/")
        maven("https://maven.neoforged.net/releases")
        maven("https://maven.minecraftforge.net/")
        maven("https://libraries.minecraft.net/")
    }
}

subprojects {
    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
    }
    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        testLogging {
            events("passed", "skipped", "failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
}

tasks.register("testCoreAndRelay") {
    group = "verification"
    dependsOn(":core:test", ":relay:test")
}

tasks.register("printVersionMatrix") {
    group = "help"
    doLast {
        println(file("minecraft/versions.json").readText())
    }
}
