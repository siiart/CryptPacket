pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/")
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "cryptpacket"

include("core")
include("velocity")
include("fabric:common")
include("fabric:mc-26")
include("fabric:mc-1.21")
include("integration:client")
