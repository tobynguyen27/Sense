import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.loom)
    alias(libs.plugins.kotlin)
    alias(libs.plugins.spotless)
    idea
    `maven-publish`
}

val runNumber: String =
    if (System.getenv("GITHUB_RUN_NUMBER") == null) "9999" else System.getenv("GITHUB_RUN_NUMBER")
val isRelease = project.hasProperty("release")

val minecraft_version = project.findProperty("minecraft_version")
val loader_version = project.findProperty("loader_version")

val mod_id = project.findProperty("mod_id") as String
val mod_name = project.findProperty("mod_name") as String
val mod_version = project.findProperty("mod_version") as String
val mod_description = project.findProperty("mod_description") as String
val mod_license = project.findProperty("mod_license") as String
val maven_group = project.findProperty("maven_group") as String

version = if (isRelease) mod_version else "$mod_version-build.$runNumber"

group = maven_group

base.archivesName = mod_id

repositories {
    val urls = setOf("https://maven.parchmentmc.org", "https://maven.terraformersmc.com")

    urls.forEach { maven { url = uri(it) } }

    mavenCentral()
}

dependencies {
    minecraft(libs.minecraft)
    mappings(
        loom.layered {
            officialMojangMappings()
            parchment("org.parchmentmc.data:parchment-1.18.2:2022.11.06@zip")
        },
    )

    modImplementation(libs.fabric.loader)
    modImplementation(libs.fabric.api)
    modImplementation(libs.fabric.kotlin)
    modApi(libs.energy)

    modLocalRuntime(libs.modmenu) { exclude(group = "net.fabricmc") }
}

tasks.processResources {
    val replaceProperties =
        hashMapOf(
            "loader_version" to loader_version,
            "minecraft_version" to minecraft_version,
            "mod_id" to mod_id,
            "mod_name" to mod_name,
            "mod_license" to mod_license,
            "mod_version" to mod_version,
            "mod_description" to mod_description,
        )

    inputs.properties(replaceProperties)

    filesMatching(setOf("fabric.mod.json")) { expand(replaceProperties) }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

java {
    withSourcesJar()

    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.jar {
    val projectName = project.name
    inputs.property("projectName", projectName)

    from("LICENSE") {
        rename { "${it}_$projectName" }
    }
}

spotless {
    encoding("UTF-8")

    kotlin {
        ktfmt().kotlinlangStyle().configure {
            it.setMaxWidth(100)
            it.setBlockIndent(4)
            it.setContinuationIndent(4)
            it.setRemoveUnusedImports(true)
        }
        endWithNewline()
        toggleOffOn()
    }

    kotlinGradle {
        target("*.gradle.kts")
        ktfmt().kotlinlangStyle()
    }

    java {
        importOrder()
        removeUnusedImports()
        palantirJavaFormat()
    }

    json {
        target("src/*/resources/**/*.json")
        targetExclude("src/generated/resources/**")

        biome("2.3.11")
            .downloadDir(File(rootDir, ".gradle/biome").absolutePath)
            .configPath(File(rootDir, "spotless/biome.json").absolutePath)

        endWithNewline()
    }
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            groupId = project.group.toString()
            artifactId = mod_id
            version = project.version.toString()

            from(components["java"])
        }
    }

    repositories {
        maven {
            val targetRepo = if (isRelease) "releases" else "snapshots"
            url = uri("https://maven.tobyngn.com/$targetRepo")

            credentials {
                username = System.getenv("MAVEN_USERNAME")
                password = System.getenv("MAVEN_PASSWORD")
            }
        }
    }
}

idea {
    module {
        isDownloadSources = true
        isDownloadJavadoc = true
    }
}
