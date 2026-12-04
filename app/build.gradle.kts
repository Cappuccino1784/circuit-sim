plugins {
    application
    id("org.openjfx.javafxplugin") version "0.1.0"
}

javafx {
    version = "25.0.5"
    modules("javafx.controls", "javafx.swing")
}

dependencies {
    implementation(project(":core"))
}

application {
    mainClass = "circuitsim.app.Launcher"
    applicationName = "CircuitSim"
    applicationDefaultJvmArgs = listOf("--enable-native-access=javafx.graphics")
}

// Native installer with a bundled runtime: ./gradlew :app:jpackage (builds for the current OS).
tasks.register<Exec>("jpackage") {
    group = "distribution"
    description = "Builds a native installer with jpackage for the current operating system."
    dependsOn("installDist")
    val launcher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
    val installDir = layout.buildDirectory.dir("install/CircuitSim/lib")
    val outDir = layout.buildDirectory.dir("jpackage")
    doFirst {
        val jpackage = launcher.get().metadata.installationPath.file("bin/jpackage").asFile
        outDir.get().asFile.deleteRecursively()
        commandLine(
            jpackage.absolutePath,
            "--name", "CircuitSim",
            "--app-version", "0.1.0",
            "--input", installDir.get().asFile.absolutePath,
            "--main-jar", "app-0.1.0.jar",
            "--main-class", "circuitsim.app.Launcher",
            "--dest", outDir.get().asFile.absolutePath,
        )
    }
}
