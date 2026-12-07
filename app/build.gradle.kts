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
    val jarTask = tasks.named<org.gradle.jvm.tasks.Jar>("jar")
    val appVer = project.version.toString()
    val isWindows = System.getProperty("os.name").lowercase().contains("win")
    doFirst {
        val binName = if (isWindows) "bin/jpackage.exe" else "bin/jpackage"
        val jpackage = launcher.get().metadata.installationPath.file(binName).asFile
        outDir.get().asFile.deleteRecursively()
        commandLine(
            jpackage.absolutePath,
            "--name", "CircuitSim",
            "--app-version", appVer,
            "--input", installDir.get().asFile.absolutePath,
            "--main-jar", jarTask.get().archiveFileName.get(),
            "--main-class", "circuitsim.app.Launcher",
            "--java-options", "--enable-native-access=javafx.graphics,ALL-UNNAMED",
            "--dest", outDir.get().asFile.absolutePath,
        )
    }
}
