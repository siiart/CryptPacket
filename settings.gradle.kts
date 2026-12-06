pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/")
        maven("https://maven.neoforged.net/releases")
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "cryptpacket"

include("core")
include("server")
include("bukkit")
include("bungee")
include("velocity")
include("fabric:common")
include("fabric:mc-26")
include("fabric:mc-1.21")
include("neoforge:mc-26")
include("neoforge:mc-1.21")
include("integration:client")
