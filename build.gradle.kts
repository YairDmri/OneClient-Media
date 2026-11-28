import net.ornithemc.ploceus.api.PloceusGradleExtensionApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("net.fabricmc.fabric-loom-remap") version "1.19-SNAPSHOT"
    id("ploceus") version "1.17.4"
    id("org.jetbrains.kotlin.jvm") version "2.4.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.20"
    id("org.jetbrains.compose") version "1.11.1"
}

version = "1.0.0+1.8.9"
group = "dev.oneclient"

base {
    archivesName = "oneclient-media"
}

configurations.configureEach {
    exclude(group = "org.lwjgl.lwjgl")
}

extensions.getByType<PloceusGradleExtensionApi>().apply {
    setIntermediaryGeneration(2)
}

repositories {
    fun strictMaven(url: String, alias: String, vararg groups: String) = exclusiveContent {
        forRepository { maven(url) { name = alias } }
        filter { groups.forEach(::includeGroup) }
    }

    mavenLocal()
    mavenCentral()
    google()
    maven("https://maven.ornithemc.net/releases") { name = "OrnitheMC" }
    maven("https://repo.polyfrost.org/releases") { name = "Polyfrost Releases" }
    maven("https://repo.polyfrost.org/snapshots") { name = "Polyfrost Snapshots" }
    maven("https://central.sonatype.com/repository/maven-snapshots") {
        name = "Sonatype Snapshots"
        content { includeGroup("net.kyori") }
    }
    maven("https://maven.cloverclient.com/releases") {
        content { includeGroup("pl.tomgirl") }
    }
    maven("https://redirector.kotlinlang.org/maven/compose-dev") { name = "Compose Dev" }
    strictMaven("https://maven.deftu.dev/releases", "Deftu", "dev.deftu")
    strictMaven("https://maven.terraformersmc.com/", "TerraformersMC", "com.terraformersmc")
    strictMaven("https://maven.fabricmc.net/", "FabricMC", "net.fabricmc")
    strictMaven("https://www.cursemaven.com", "CurseForge", "curse.maven")
    strictMaven("https://api.modrinth.com/maven", "Modrinth", "maven.modrinth")
}

dependencies {
    minecraft("com.mojang:minecraft:1.8.9")
    mappings(ploceus.layeredMappings {
        mappings("net.ornithemc:feather-gen2:1.8.9+build.2:v2") {
            containsUnpick()
        }
        mappings(file("mappings/feather-overrides.tiny"))
    })
    ploceus.dependOsl("0.22.2")

    modImplementation("net.fabricmc:fabric-loader:0.19.5")
    modImplementation("org.polyfrost.oneconfig:1.8.9-ornithe:1.9.3")
    modImplementation("org.polyfrost:polycompose-1.8.9-ornithe:3.0.9")
}

loom {
    fabricModJsonPath = file("src/main/resources/fabric.mod.json")

    runConfigs.all {
        preferGradleTask = true
        generateRunConfig = true
        runDirectory = file("run")
    }
    runConfigs.remove(runConfigs["server"])
}

java {
    targetCompatibility = JavaVersion.VERSION_25
    sourceCompatibility = JavaVersion.VERSION_25
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 25
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions.jvmTarget = JvmTarget.JVM_25
}

val smtcBridgeSource = file("bridge/smtc-bridge.cs")
val smtcBridgeOutputDir = layout.buildDirectory.dir("generated/smtc-bridge")
val smtcBridgeExe = smtcBridgeOutputDir.map { it.file("assets/oneclientmedia/bin/smtc-bridge.exe") }

val buildSmtcBridge = tasks.register("buildSmtcBridge") {
    inputs.file(smtcBridgeSource)
    outputs.file(smtcBridgeExe)

    doLast {
        val outFile = smtcBridgeExe.get().asFile
        outFile.parentFile.mkdirs()

        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        if (!isWindows) {
            if (outFile.exists()) {
                logger.lifecycle("Non-Windows host detected; using pre-generated smtc-bridge.exe at {}", outFile)
                return@doLast
            }
            throw GradleException("Building smtc-bridge.exe from bridge/smtc-bridge.cs requires Windows (.NET Framework csc.exe + Windows.winmd).")
        }

        val fxDir = file("C:/Windows/Microsoft.NET/Framework64/v4.0.30319")
        val csc = fxDir.resolve("csc.exe")
        val sysRuntime = fxDir.resolve("System.Runtime.dll")
        val winRuntime = fxDir.resolve("System.Runtime.WindowsRuntime.dll")
        if (!csc.isFile) {
            throw GradleException("Could not find csc.exe at ${csc.absolutePath}")
        }

        val unionMetadataDir = file("C:/Program Files (x86)/Windows Kits/10/UnionMetadata")
        val windowsWinmd = unionMetadataDir
            .listFiles { f -> f.isDirectory && f.name.firstOrNull()?.isDigit() == true }
            ?.sortedByDescending { it.name }
            ?.map { it.resolve("Windows.winmd") }
            ?.firstOrNull { it.isFile }

        val refs = mutableListOf(
            "/reference:${sysRuntime.absolutePath}",
            "/reference:${winRuntime.absolutePath}"
        )
        if (windowsWinmd != null) {
            refs.add("/reference:${windowsWinmd.absolutePath}")
        } else {
            val sysWinMd = file("C:/Windows/System32/WinMetadata")
            listOf("Windows.Foundation.winmd", "Windows.Media.winmd", "Windows.Storage.winmd").forEach { name ->
                val f = sysWinMd.resolve(name)
                if (!f.isFile) throw GradleException("Could not find Windows.winmd or ${f.absolutePath}")
                refs.add("/reference:${f.absolutePath}")
            }
        }

        val cmd = listOf(
            csc.absolutePath,
            "/nologo",
            "/optimize+",
            "/target:exe",
            "/out:${outFile.absolutePath}"
        ) + refs + listOf(smtcBridgeSource.absolutePath)

        val proc = ProcessBuilder(cmd)
            .redirectErrorStream(true)
            .start()
        val output = proc.inputStream.bufferedReader().readText()
        val exit = proc.waitFor()
        if (exit != 0) {
            throw GradleException("csc.exe failed (exit $exit):\n$output")
        }
    }
}

tasks.named<ProcessResources>("processResources") {
    dependsOn(buildSmtcBridge)
    from(smtcBridgeOutputDir)
}
