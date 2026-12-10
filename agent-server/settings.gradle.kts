pluginManagement {
    repositories {
        if (System.getenv("CI").equals("true", ignoreCase = true)) {
            mavenCentral()
            google()
            gradlePluginPortal()
        } else {
            maven("https://maven.aliyun.com/repository/central")
            maven("https://maven.aliyun.com/repository/public")
            mavenCentral()
            google()
            gradlePluginPortal()
        }
    }
}

rootProject.name = "agent-server"
