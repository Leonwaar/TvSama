import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

plugins {
    kotlin("jvm") version "2.2.10"
    kotlin("plugin.compose") version "2.2.10"
    kotlin("plugin.serialization") version "2.2.10"
    id("org.jetbrains.compose") version "1.9.3"
    id("com.google.devtools.ksp") version "2.2.10-2.0.2"
}

// Même version que l'application Android : une seule source de vérité.
val androidBuild = file("../app/build.gradle.kts").readText()
val appVersionName = Regex("versionName = \"v?([^\"]+)\"").find(androidBuild)!!.groupValues[1]
val appVersionCode = Regex("versionCode = (\\d+)").find(androidBuild)!!.groupValues[1].toInt()
version = appVersionName

// Clés : mêmes sources que les builds Android (gradle.properties de l'utilisateur, local.properties
// du projet) ; jamais écrites dans le dépôt, seulement dans le BuildConfig compilé.
val tmdbReadToken = providers.gradleProperty("tmdbReadToken")
    .orElse(providers.environmentVariable("TMDB_READ_TOKEN")).orElse("").get()
val updateRepository = providers.gradleProperty("updateRepository").orElse("Leonwaar/TvSama").get()
// Statistiques d'usage anonymes (UsageStats.kt) : adresse hors dépôt, vide = aucun envoi.
val statsEndpoint = providers.gradleProperty("statsEndpoint")
    .orElse(providers.environmentVariable("STATS_ENDPOINT")).orElse("").get().trim()
    .also { require(it.isEmpty() || Regex("https://[A-Za-z0-9._~:/?&=%-]+").matches(it)) { "statsEndpoint invalide (https://… attendu)" } }
val localProperties = Properties().apply {
    val f = file("../local.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}
fun localProperty(name: String) = localProperties.getProperty(name) ?: providers.environmentVariable(name).orNull ?: ""

kotlin {
    jvmToolchain(17)
    compilerOptions {
        freeCompilerArgs.addAll("-Xskip-prerelease-check", "-nowarn", "-Xjvm-default=all", "-Xannotation-default-target=param-property")
        optIn.addAll("kotlin.RequiresOptIn")
    }
}

// Sources partagées avec Android. Ce qui ne peut pas tourner sur un PC (caméra, Media3,
// Cast Android…) est remplacé par un fichier de même rôle dans src/main/kotlin.
val sharedApp = file("../app/src/main/java")
val streamflixSources = file("../streamflix/app/src/main/java")
val jsoupConverter = file("../streamflix/retrofit-jsoup-converter/src/main/java")
val desktopReplaced: List<String> = file("shared-excludes.txt").readLines()
    .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

val generatedDir = layout.buildDirectory.dir("generated/tvsama/kotlin")
val generatedResources = layout.buildDirectory.dir("generated/tvsama/resources")

// Copie filtrée des sources partagées : les exclusions ne touchent pas les remplacements du bureau,
// qui portent le même chemin dans src/main/kotlin.
val sharedSources by tasks.registering(Sync::class) {
    from(sharedApp)
    from(streamflixSources)
    from(jsoupConverter)
    into(layout.buildDirectory.dir("shared-src"))
    include("**/*.kt", "**/*.java")
    exclude(desktopReplaced)
    duplicatesStrategy = DuplicatesStrategy.FAIL
}

sourceSets {
    main {
        kotlin.srcDirs("src/main/kotlin", sharedSources)
        java.srcDirs("src/main/java", sharedSources)
    }
}

/**
 * R, BuildConfig et table des ressources, générés depuis les dossiers res/ Android : les deux
 * modules partagent une seule numérotation, l'application l'emportant sur StreamFlix (comme la
 * fusion des ressources Android).
 */
abstract class AndroidBridgeTask : DefaultTask() {
    @get:InputDirectory abstract val appRes: DirectoryProperty
    @get:InputDirectory abstract val streamflixRes: DirectoryProperty
    @get:Input abstract val buildValues: MapProperty<String, String>
    @get:OutputDirectory abstract val kotlinOut: DirectoryProperty
    @get:OutputDirectory abstract val resourcesOut: DirectoryProperty

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$")
    private fun jsonEsc(s: String) = buildString {
        for (c in s) when (c) {
            '"' -> append("\\\""); '\\' -> append("\\\\"); '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
            else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
        }
    }
    /** Texte d'une ressource <string> tel qu'Android le restitue. */
    private fun androidText(raw: String): String {
        var s = raw.trim()
        s = if (s.length >= 2 && s.startsWith("\"") && s.endsWith("\"")) s.substring(1, s.length - 1) else s.replace(Regex("\\s+"), " ")
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val n = s[i + 1]) {
                    'n' -> out.append('\n')
                    't' -> out.append('\t')
                    'u' -> { out.append(s.substring(i + 2, i + 6).toInt(16).toChar()); i += 4 }
                    else -> out.append(n)
                }
                i += 2; continue
            }
            if (c != '"') out.append(c)
            i++
        }
        return out.toString()
    }

    @TaskAction fun generate() {
        data class Res(val type: String, val name: String)
        val ids = linkedMapOf<Res, Int>()
        val counters = mutableMapOf<String, Int>()
        val typeBase = mapOf("anim" to 0x7f01, "animator" to 0x7f02, "array" to 0x7f03, "attr" to 0x7f04, "bool" to 0x7f05,
            "color" to 0x7f06, "dimen" to 0x7f07, "drawable" to 0x7f08, "font" to 0x7f09, "id" to 0x7f0a, "integer" to 0x7f0b,
            "navigation" to 0x7f0c, "layout" to 0x7f0d, "menu" to 0x7f0e, "mipmap" to 0x7f0f, "plurals" to 0x7f10,
            "raw" to 0x7f11, "string" to 0x7f12, "style" to 0x7f13, "xml" to 0x7f15)
        fun id(type: String, name: String): Int = ids.getOrPut(Res(type, name)) {
            val n = counters.merge(type, 1, Int::plus)!! - 1
            ((typeBase[type] ?: 0x7f16) shl 16) or n
        }
        val values = sortedMapOf<String, MutableMap<String, String>>()   // qualificatif → (type/nom → JSON)
        val files = sortedMapOf<String, String>()
        val fileRank = mutableMapOf<String, Int>()
        fun rank(qualifier: String): Int = when {
            qualifier.isEmpty() -> 100
            "xxxhdpi" in qualifier -> 90
            "xxhdpi" in qualifier -> 80
            "xhdpi" in qualifier -> 70
            "hdpi" in qualifier -> 60
            "anydpi" in qualifier -> 95
            "mdpi" in qualifier -> 50
            else -> 10
        }
        val factory = DocumentBuilderFactory.newInstance()
        // StreamFlix d'abord, l'application ensuite : elle remplace les ressources de même nom.
        for ((module, dir) in listOf("streamflix" to streamflixRes.get().asFile, "app" to appRes.get().asFile)) {
            dir.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }.forEach { folder ->
                val type = folder.name.substringBefore('-')
                val qualifier = folder.name.substringAfter('-', "")
                if (type == "values") {
                    val lang = when {
                        qualifier.isEmpty() -> ""
                        qualifier.matches(Regex("[a-z]{2}(-r[A-Z]{2})?")) -> qualifier.substringBefore("-r")
                        else -> return@forEach
                    }
                    val table = values.getOrPut(lang) { sortedMapOf() }
                    folder.listFiles().orEmpty().filter { it.extension == "xml" }.forEach { file ->
                        val root = factory.newDocumentBuilder().parse(file).documentElement
                        val nodes = root.childNodes
                        for (i in 0 until nodes.length) {
                            val e = nodes.item(i) as? Element ?: continue
                            val name = e.getAttribute("name").replace('.', '_')
                            if (name.isEmpty()) continue
                            val kind = if (e.tagName == "item") e.getAttribute("type").ifEmpty { "id" } else e.tagName
                            when (kind) {
                                "string" -> { id("string", name); table["string/$name"] = "\"" + jsonEsc(androidText(e.textContent)) + "\"" }
                                "color" -> {
                                    id("color", name)
                                    val v = e.textContent.trim()
                                    if (v.startsWith("#")) {
                                        var hex = v.substring(1)
                                        if (hex.length == 3 || hex.length == 4) hex = hex.map { "$it$it" }.joinToString("")
                                        if (hex.length == 6) hex = "ff$hex"
                                        hex.toLongOrNull(16)?.let { table["color/$name"] = it.toInt().toString() }
                                    } else if (v.startsWith("@color/")) table["color/$name"] = "\"@" + v.substring(7) + "\""
                                }
                                "dimen" -> { id("dimen", name); table["dimen/$name"] = "\"" + jsonEsc(e.textContent.trim()) + "\"" }
                                "integer" -> { id("integer", name); table["integer/$name"] = e.textContent.trim().toIntOrNull()?.toString() ?: "0" }
                                "bool" -> { id("bool", name); table["bool/$name"] = (e.textContent.trim() == "true").toString() }
                                "string-array", "array", "integer-array" -> {
                                    id("array", name)
                                    val items = e.getElementsByTagName("item")
                                    table["array/$name"] = (0 until items.length).joinToString(",", "[", "]") { "\"" + jsonEsc(androidText(items.item(it).textContent)) + "\"" }
                                }
                                "plurals" -> {
                                    id("plurals", name)
                                    val items = e.getElementsByTagName("item")
                                    table["plurals/$name"] = (0 until items.length).joinToString(",", "{", "}") {
                                        val item = items.item(it) as Element
                                        "\"" + item.getAttribute("quantity") + "\":\"" + jsonEsc(androidText(item.textContent)) + "\""
                                    }
                                }
                                "style" -> id("style", name)
                                "attr" -> id("attr", name)
                                "id" -> id("id", name)
                            }
                        }
                    }
                } else {
                    folder.listFiles().orEmpty().filter { it.isFile }.forEach { file ->
                        val name = file.name.substringBefore('.')
                        id(type, name)
                        val key = "$type/$name"
                        val r = rank(qualifier) + if (module == "app") 1000 else 0
                        if (r >= (fileRank[key] ?: -1)) { files[key] = "android-res/$module/${folder.name}/${file.name}"; fileRank[key] = r }
                        if (type == "layout" || type == "menu" || type == "navigation") {
                            Regex("@\\+id/([A-Za-z0-9_]+)").findAll(file.readText()).forEach { id("id", it.groupValues[1]) }
                        }
                    }
                }
            }
        }
        // <bitmap android:src="@drawable/x"> : l'image elle-même, lisible par Skia.
        files.entries.filter { it.value.endsWith(".xml") && it.key.startsWith("drawable/") }.forEach { entry ->
            val module = entry.value.removePrefix("android-res/").substringBefore('/')
            val source = (if (module == "app") appRes else streamflixRes).get().asFile.resolve(entry.value.substringAfter("android-res/$module/"))
            val text = source.takeIf { it.isFile }?.readText() ?: return@forEach
            if (!Regex("<bitmap\\b").containsMatchIn(text)) return@forEach
            Regex("android:src=\"@drawable/([A-Za-z0-9_]+)\"").find(text)?.groupValues?.get(1)?.let { target ->
                files["drawable/$target"]?.let { entry.setValue(it) }
            }
        }
        // Couleurs qui renvoient à d'autres couleurs.
        values.values.forEach { table -> table.entries.filter { it.value.startsWith("\"@") }.forEach { e ->
            val target = e.value.trim('"').substring(1)
            table[e.key] = table["color/$target"] ?: values[""]?.get("color/$target") ?: "0"
        } }

        val byType = ids.entries.groupBy({ it.key.type }, { it.key.name to it.value })
        fun rClass(pkg: String) = buildString {
            appendLine("package $pkg")
            appendLine()
            appendLine("@Suppress(\"ClassName\", \"unused\")")
            appendLine("object R {")
            byType.toSortedMap().forEach { (type, entries) ->
                appendLine("    object $type {")
                entries.forEach { (name, value) -> appendLine("        const val $name: Int = 0x${value.toString(16)}") }
                appendLine("    }")
            }
            appendLine("}")
        }
        val out = kotlinOut.get().asFile.apply { deleteRecursively(); mkdirs() }
        out.resolve("fr/nekotv").apply { mkdirs() }.resolve("R.kt").writeText(rClass("fr.nekotv"))
        out.resolve("com/streamflixreborn/streamflix").apply { mkdirs() }.resolve("R.kt").writeText(rClass("com.streamflixreborn.streamflix"))
        val v = buildValues.get()
        out.resolve("fr/nekotv/BuildConfig.kt").writeText("""
            |package fr.nekotv
            |
            |object BuildConfig {
            |    const val DEBUG = false
            |    const val APPLICATION_ID = "fr.nekotv"
            |    const val BUILD_TYPE = "release"
            |    const val VERSION_CODE = ${v["versionCode"]}
            |    const val VERSION_NAME = "${esc(v["versionName"]!!)}"
            |    const val BUILT_AT_MILLIS = ${v["builtAt"]}L
            |    const val UPDATE_REPOSITORY = "${esc(v["updateRepository"]!!)}"
            |    const val TMDB_READ_TOKEN = "${esc(v["tmdbReadToken"]!!)}"
            |    const val STATS_ENDPOINT = "${esc(v["statsEndpoint"]!!)}"
            |}
            |""".trimMargin())
        out.resolve("com/streamflixreborn/streamflix/BuildConfig.kt").writeText("""
            |package com.streamflixreborn.streamflix
            |
            |object BuildConfig {
            |    const val DEBUG = false
            |    const val APPLICATION_ID = "com.streamflixreborn.streamflix"
            |    const val BUILD_TYPE = "release"
            |    const val VERSION_CODE = 160
            |    const val VERSION_NAME = "1.7.231"
            |    const val STREAMFLIX_APPLICATION_ID = "fr.nekotv"
            |    const val APP_LAYOUT = "${esc(v["appLayout"]!!)}"
            |    const val TMDB_API_KEY = "${esc(v["tmdbApiKey"]!!)}"
            |    const val SUBDL_API_KEY = "${esc(v["subdlApiKey"]!!)}"
            |    const val RABBITSTREAM_SOURCE_API = "${esc(v["rabbitstreamSourceApi"]!!)}"
            |}
            |""".trimMargin())

        val res = resourcesOut.get().asFile.apply { deleteRecursively(); mkdirs() }.resolve("android-res").apply { mkdirs() }
        res.resolve("index.json").writeText(buildString {
            append("{\"ids\":{")
            append(ids.entries.joinToString(",") { "\"${it.value}\":\"${it.key.type}/${it.key.name}\"" })
            append("},\"values\":{")
            append(values.entries.joinToString(",") { (q, table) -> "\"$q\":{" + table.entries.joinToString(",") { "\"${it.key}\":${it.value}" } + "}" })
            append("},\"files\":{")
            append(files.entries.joinToString(",") { "\"${it.key}\":\"${jsonEsc(it.value)}\"" })
            append("}}")
        })
    }
}

val generateAndroidBridge by tasks.registering(AndroidBridgeTask::class) {
    appRes.set(file("../app/src/main/res"))
    streamflixRes.set(file("../streamflix/app/src/main/res"))
    buildValues.set(mapOf(
        "versionName" to "v$appVersionName",
        "versionCode" to appVersionCode.toString(),
        "builtAt" to (providers.gradleProperty("builtAt").orNull ?: System.currentTimeMillis().toString()),
        "updateRepository" to updateRepository,
        "tmdbReadToken" to tmdbReadToken,
        "statsEndpoint" to statsEndpoint,
        "appLayout" to localProperty("APP_LAYOUT"),
        "tmdbApiKey" to localProperty("TMDB_API_KEY"),
        "subdlApiKey" to localProperty("SUBDL_API_KEY"),
        "rabbitstreamSourceApi" to localProperty("RABBITSTREAM_SOURCE_API"),
    ))
    kotlinOut.set(generatedDir)
    resourcesOut.set(generatedResources)
}
sourceSets.main {
    kotlin.srcDir(generateAndroidBridge.map { it.kotlinOut })
    resources.srcDir(generateAndroidBridge.map { it.resourcesOut })
}

// Ressources Android (icônes vectorielles, images, fichiers bruts) et assets, copiés tels quels.
tasks.processResources {
    from("../streamflix/app/src/main/res") { into("android-res/streamflix"); exclude("values*/**") }
    from("../app/src/main/res") { into("android-res/app"); exclude("values*/**") }
    from("../streamflix/app/src/main/assets") { into("android-assets") }
    from("../app/src/main/assets") { into("android-assets") }
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
}

val roomVersion = "2.8.4"

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.desktop.windows_x64)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(compose.ui)
    implementation(compose.foundation)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.0")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.annotation:annotation-jvm:1.9.1")

    // Base de données : Room (même schéma et mêmes requêtes que sur Android) sur SQLite embarqué.
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.sqlite:sqlite-bundled:2.6.2")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Réseau et extraction : les mêmes bibliothèques que sur Android.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.retrofit2:converter-scalars:2.11.0")
    implementation("org.jsoup:jsoup:1.21.2")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.json:json:20250517")
    implementation("org.mozilla:rhino:1.8.0")
    implementation("dnsjava:dnsjava:3.6.3")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.google.zxing:core:3.5.1")
    implementation("org.java-websocket:Java-WebSocket:1.5.3")
    implementation("net.sf.kxml:kxml2:2.2.2")
    implementation("javax.inject:javax.inject:1")

    // Lecture : libVLC (fourni avec l'application Windows), torrents : libtorrent4j.
    implementation("uk.co.caprica:vlcj:4.12.1")
    implementation("org.libtorrent4j:libtorrent4j:2.1.0-39")
    // WebView : Chromium (JCEF). Les binaires natifs sont téléchargés à la première validation de site.
    implementation("me.friwi:jcefmaven:152.0.6")
    // Bibliothèque native de l'OS qui construit le paquet (Windows en CI, Linux pour les essais).
    val hostIsWindows = System.getProperty("os.name").lowercase().contains("win")
    runtimeOnly(if (hostIsWindows || project.hasProperty("windowsNatives")) "org.libtorrent4j:libtorrent4j-windows:2.1.0-39"
        else "org.libtorrent4j:libtorrent4j-linux:2.1.0-39")

    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}

ksp {
    arg("room.generateKotlin", "true")
}

compose.desktop {
    application {
        mainClass = "fr.nekotv.desktop.MainKt"
        jvmArgs("-Xmx1g", "-Dfile.encoding=UTF-8")
        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            packageName = "TvSama"
            packageVersion = appVersionName.substringBefore('-')
            description = "TvSama pour Windows"
            vendor = "TvSama"
            modules("java.net.http", "java.sql", "jdk.crypto.ec", "jdk.unsupported", "java.naming", "java.management", "jdk.management")
            windows {
                menu = true
                shortcut = true
                dirChooser = true
                upgradeUuid = "8f2c1b9e-6a4d-4d7e-9b3f-2a6c5e1d7b40"
                iconFile.set(layout.buildDirectory.file("windows/icon/tvsama.ico"))
            }
        }
    }
}

// Essai du navigateur intégré (télécharge Chromium au premier lancement) : ./gradlew -p windows webSmoke
tasks.register<JavaExec>("webSmoke") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("fr.nekotv.desktop.web.WebSmokeKt")
    systemProperty("tvsama.home", layout.buildDirectory.dir("web-smoke").get().asFile.absolutePath)
    System.getProperty("tvsama.web.args")?.let { systemProperty("tvsama.web.args", it) }
}

// Navigateur caché : aucune fenêtre à l'écran, affichage dans une fenêtre de validation : ./gradlew -p windows hiddenWebSmoke
tasks.register<JavaExec>("hiddenWebSmoke") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("fr.nekotv.desktop.web.HiddenWebSmokeKt")
    systemProperty("tvsama.home", layout.buildDirectory.dir("web-smoke").get().asFile.absolutePath)
    System.getProperty("tvsama.web.args")?.let { systemProperty("tvsama.web.args", it) }
}

// Rendu des symboles avec les polices embarquées, sans police système : ./gradlew -p windows fontSmoke
tasks.register<JavaExec>("fontSmoke") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("fr.nekotv.desktop.FontSmokeKt")
    val conf = layout.buildDirectory.file("font-smoke/fonts.conf").get().asFile
    doFirst { conf.parentFile.mkdirs(); conf.writeText("<?xml version=\"1.0\"?><fontconfig></fontconfig>") }
    environment("FONTCONFIG_FILE", conf.absolutePath)
    args(layout.buildDirectory.file("font-smoke/symbols.png").get().asFile.absolutePath)
}

// Télécommande : un téléphone simulé se jumelle avec une TV TvSama du réseau local.
tasks.register<JavaExec>("remoteSmoke") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("fr.nekotv.RemoteSmokeKt")
    val phone = layout.buildDirectory.dir("remote-phone").get().asFile
    systemProperty("tvsama.home", phone.absolutePath)
    val prefs = providers.gradleProperty("tvPrefs").orNull
    doFirst {
        phone.deleteRecursively(); phone.resolve("shared_prefs").mkdirs()
        // Le téléphone part de la même bibliothèque que la TV (un titre à lui envoyer).
        prefs?.let { File(it, "tvsama_library.json").copyTo(phone.resolve("shared_prefs/tvsama_library.json")) }
    }
    args(prefs ?: "", providers.gradleProperty("tvHost").orNull ?: "")
}

// ---- Paquet Windows (.exe) construit depuis Linux ou Windows ----
// Outils (hors dépôt), dans ../../outils/windows-dl ou -PwindowsTools=… :
//   jdk/<jdk-17 Windows>/  jmods et lanceur jpackage (sous Windows, le JDK de Gradle suffit) ;
//   vlc/vlc-3.0.x/         VLC Windows 64 bits décompressé ;
//   innosetup-*.exe        installé une fois dans wineprefix/ hors Windows (sous Windows : ISCC.exe
//                          dans le PATH ou -PinnoCompiler=…).
// Le JDK qui lance Gradle doit avoir la même version que les jmods Windows (contrainte de jlink).
val windowsTools = file(providers.gradleProperty("windowsTools").getOrElse("../../outils/windows-dl"))
val windowsBuild = layout.buildDirectory.dir("windows").get().asFile
val windowsImage = File(windowsBuild, "image/TvSama")
val hostWindows = System.getProperty("os.name").lowercase().contains("win")
// Sous Windows, le JDK qui lance Gradle convient (ses jmods sont ceux de Windows).
val windowsJdk get() = windowsTools.resolve("jdk").listFiles()?.firstOrNull { it.isDirectory }
    ?: File(System.getProperty("java.home")).takeIf { hostWindows && it.resolve("jmods/java.base.jmod").isFile }
    ?: error("JDK Windows absent de $windowsTools/jdk")
fun jdkTool(name: String) = File(System.getProperty("java.home"), "bin/" + if (hostWindows) "$name.exe" else name)
    .takeIf { it.isFile }?.absolutePath ?: name
val windowsVlc get() = windowsTools.resolve("vlc").listFiles()?.firstOrNull { it.isDirectory } ?: error("VLC Windows absent de $windowsTools/vlc")
val winePrefix = windowsTools.resolve("wineprefix")
fun ExecSpec.windowsTool(vararg command: String) {
    if (hostWindows) commandLine(*command) else {
        environment("WINEPREFIX", winePrefix.absolutePath)
        environment("WINEDEBUG", "-all")
        // Sans Mono/Gecko ni fenêtre sur l'écran de la session : Wine tourne sur un écran virtuel.
        environment("WINEDLLOVERRIDES", "mscoree,mshtml=")
        environment.remove("WAYLAND_DISPLAY")
        commandLine("xvfb-run", "-a", "wine", *command)
    }
}
fun winPath(file: File): String = if (hostWindows) file.absolutePath else "Z:" + file.absolutePath.replace('/', '\\')

val windowsNatives by configurations.creating
dependencies {
    windowsNatives("org.libtorrent4j:libtorrent4j-windows:2.1.0-39")
}

val windowsIcon by tasks.registering(JavaExec::class) {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("fr.nekotv.desktop.IconExport")
    val ico = File(windowsBuild, "icon/tvsama.ico")
    args(ico.absolutePath)
    outputs.file(ico)
}

val windowsRuntime by tasks.registering(Exec::class) {
    val output = File(windowsBuild, "runtime")
    outputs.dir(output)
    doFirst { output.deleteRecursively() }
    // Java pour Windows, réduit aux modules utilisés (jlink accepte les jmods d'un autre système).
    // jdk.crypto.mscapi : le magasin d'autorités de Windows (Windows-ROOT), voir SystemTrust.
    commandLine(jdkTool("jlink"), "--module-path", windowsJdk.resolve("jmods").absolutePath,
        "--add-modules", listOf("java.base", "jdk.crypto.mscapi", "java.desktop", "java.logging", "java.naming", "java.net.http", "java.prefs", "java.sql",
            "java.xml", "java.management", "java.scripting", "jdk.management", "jdk.unsupported", "jdk.crypto.ec", "jdk.crypto.cryptoki",
            "jdk.charsets", "jdk.localedata", "jdk.zipfs", "jdk.accessibility", "jdk.net", "java.security.jgss", "jdk.httpserver").joinToString(","),
        "--include-locales=fr,en", "--strip-debug", "--no-header-files", "--no-man-pages", "--compress=2", "--output", output.absolutePath)
    // Archive des classes de Java (CDS, bin/server/classes.jsa) : jlink ne la crée pas pour un autre
    // système. Sans elle, chaque lancement relit et vérifie les classes du JDK une à une (près d'une
    // seconde de démarrage sur un PC modeste). Créée par le Java de Windows lui-même (Wine hors Windows).
    doLast {
        project.exec { windowsTool(output.resolve("bin/java.exe").absolutePath, "-Xshare:dump"); isIgnoreExitValue = true }
        if (!output.resolve("bin/server/classes.jsa").isFile) logger.warn("Archive CDS absente : TvSama démarrera un peu plus lentement")
    }
}

/**
 * Icônes Material étendues (37 Mo) : seules les icônes que le code référence sont gardées, comme
 * le fait R8 sur Android. Une icône est une classe `…/icons/<style>/<Nom>Kt` sans autre dépendance.
 */
fun stripIcons(source: File, others: Collection<File>, target: File) {
    val pattern = Regex("androidx/compose/material/icons/[a-z]+/[A-Za-z0-9_]+Kt")
    val used = HashSet<String>()
    for (jar in others) ZipFile(jar).use { zip ->
        zip.entries().asSequence().filter { it.name.endsWith(".class") }.forEach { entry ->
            val text = String(zip.getInputStream(entry).readBytes(), Charsets.ISO_8859_1)
            pattern.findAll(text).forEach { used += it.value }
        }
    }
    ZipFile(source).use { zip ->
        ZipOutputStream(target.outputStream().buffered()).use { out ->
            zip.entries().asSequence().forEach { entry ->
                val name = entry.name
                // Classe d'icône : …/icons/<style>/<Nom>Kt.class ou l'une de ses classes internes (…Kt$…).
                val icon = pattern.matchAt(name, 0)?.value?.takeIf { name == "$it.class" || name.startsWith("$it$") }
                if (icon == null || icon in used) {
                    out.putNextEntry(ZipEntry(name))
                    zip.getInputStream(entry).copyTo(out)
                    out.closeEntry()
                }
            }
        }
    }
    logger.lifecycle("Icônes Material gardées : ${used.size} (${source.length() / 1_000_000} Mo → ${target.length() / 1_000_000} Mo)")
}

val windowsImageTask = tasks.register("windowsImage") {
    group = "distribution"
    description = "Application Windows prête à copier : build/windows/image/TvSama (TvSama.exe, app, runtime, vlc)."
    dependsOn(tasks.jar, windowsRuntime, windowsIcon)
    inputs.files(configurations.runtimeClasspath, windowsNatives, tasks.jar, file("packaging"))
    inputs.dir(windowsBuild.resolve("runtime"))
    outputs.dir(windowsImage)
    doLast {
        windowsImage.deleteRecursively()
        val app = windowsImage.resolve("app").apply { mkdirs() }
        val jars = (configurations.runtimeClasspath.get().files + windowsNatives.files)
            .filter { it.name.endsWith(".jar") && !it.name.contains("-linux") && !it.name.contains("-macos") } + tasks.jar.get().archiveFile.get().asFile
        jars.forEach { jar ->
            if (jar.name.startsWith("material-icons-extended")) stripIcons(jar, jars - jar, app.resolve(jar.name))
            else jar.copyTo(app.resolve(jar.name), overwrite = true)
        }
        windowsBuild.resolve("runtime").copyRecursively(windowsImage.resolve("runtime"), overwrite = true)
        // Lanceur jpackage (sans console) : lit app/TvSama.cfg et charge runtime\bin\server\jvm.dll.
        val jmods = windowsBuild.resolve("jpackage-jmod").apply { deleteRecursively() }
        project.exec { commandLine(jdkTool("jmod"), "extract", "--dir", jmods.absolutePath, windowsJdk.resolve("jmods/jdk.jpackage.jmod").absolutePath) }
        jmods.resolve("classes/jdk/jpackage/internal/resources/jpackageapplauncherw.exe").copyTo(windowsImage.resolve("TvSama.exe"))
        windowsBuild.resolve("icon/tvsama.ico").copyTo(windowsImage.resolve("TvSama.ico"))
        app.resolve("TvSama.cfg").writeText(buildString {
            appendLine("[Application]")
            appendLine("app.mainclass=fr.nekotv.desktop.MainKt")
            jars.sortedBy { if (it == tasks.jar.get().archiveFile.get().asFile) 0 else 1 }.forEach { appendLine("app.classpath=\$APPDIR\\${it.name}") }
            appendLine()
            appendLine("[JavaOptions]")
            appendLine("java-options=-Djpackage.app-version=$appVersionName")
            appendLine("java-options=-Xmx1g")
            appendLine("java-options=-XX:+UseSerialGC")
            // Le Direct3D de Java2D ne sert pas : Compose dessine avec le sien (Skia). Son initialisation
            // bloquait l'interface au lancement (2 s sans pilote graphique, sous une machine virtuelle).
            appendLine("java-options=-Dsun.java2d.d3d=false")
            appendLine("java-options=-Dfile.encoding=UTF-8")
            appendLine("java-options=-Dtvsama.vlc=\$APPDIR\\..\\vlc")
            appendLine("java-options=-Dcompose.application.resources.dir=\$APPDIR\\resources")
            appendLine("java-options=-Dcompose.application.configure.swing.globals=true")
        }.replace("\n", "\r\n"))
        // VLC sans ses interfaces, visualisations, sortie réseau ni scripts : seulement la lecture.
        val vlc = windowsImage.resolve("vlc")
        val dropped = setOf("gui", "visualization", "video_splitter", "control", "lua", "mux", "stream_out", "access_output",
            "services_discovery", "meta_engine", "keystore")
        windowsVlc.resolve("libvlc.dll").copyTo(vlc.resolve("libvlc.dll"))
        windowsVlc.resolve("libvlccore.dll").copyTo(vlc.resolve("libvlccore.dll"))
        windowsVlc.resolve("COPYING.txt").copyTo(vlc.resolve("COPYING.txt"))
        // Encodeurs, capture (écran, webcam, VNC/RDP), disques optiques, tuners et SRT : jamais utilisés par un lecteur de flux.
        val unused = setOf("x264", "x26410b", "x265", "twolame", "shine", "qsv", "schroedinger", "vnc", "access_srt", "rdp", "dshow",
            "screen", "dtv", "dcp", "dvdnav", "dvdread", "vcd", "cdda", "satip", "access_imem",
            "aribcam" /* TV japonaise, dépendance absente de la distribution */).map { "lib${it}_plugin.dll" }.toSet()
        windowsVlc.resolve("plugins").listFiles()!!.filter { it.isDirectory && it.name !in dropped }
            .forEach { dir -> dir.copyRecursively(vlc.resolve("plugins/${dir.name}")) }
        vlc.resolve("plugins").walkBottomUp().filter { it.name in unused }.forEach { it.delete() }
        // Cache des modules (plugins.dat) : sans lui, libVLC les relit tous à chaque lancement.
        val cacheGen = vlc.resolve("vlc-cache-gen.exe")
        windowsVlc.resolve("vlc-cache-gen.exe").copyTo(cacheGen)
        project.exec { windowsTool(cacheGen.absolutePath, winPath(vlc.resolve("plugins"))) }
        cacheGen.delete()
        check(vlc.resolve("plugins/plugins.dat").isFile) { "plugins.dat absent" }
        vlc.resolve("README.txt").writeText("libVLC ${windowsVlc.name.removePrefix("vlc-")} (VideoLAN, LGPL/GPL). Sources : https://www.videolan.org/vlc/download-sources.html\r\n")
        file("../LICENSE").takeIf { it.isFile }?.copyTo(windowsImage.resolve("LICENSE.txt"))
        file("../app/src/main/assets/licenses").takeIf { it.isDirectory }?.copyRecursively(windowsImage.resolve("licenses"))
        // Icône et version gravées dans TvSama.exe (outil Kotlin, sans Windows ni rcedit).
        project.javaexec {
            classpath = sourceSets["main"].runtimeClasspath
            mainClass.set("fr.nekotv.desktop.ExePatcher")
            args(windowsImage.resolve("TvSama.exe").absolutePath, windowsImage.resolve("TvSama.ico").absolutePath,
                appVersionName.substringBefore('-'), "TvSama")
        }
    }
}

val innoCompiler get() = winePrefix.resolve("drive_c/InnoSetup/ISCC.exe")

val windowsInnoSetup by tasks.registering(Exec::class) {
    description = "Installe Inno Setup dans le préfixe Wine de outils/windows-dl (une fois)."
    onlyIf { !hostWindows && !innoCompiler.isFile }
    // Sous Windows (CI), ISCC est déjà installé : on ne cherche l'installeur qu'en cas de besoin.
    doFirst {
        winePrefix.mkdirs()
        val setup = windowsTools.listFiles().orEmpty().firstOrNull { it.name.startsWith("innosetup-") && it.name.endsWith(".exe") }
            ?: error("Installeur d'Inno Setup (innosetup-*.exe) absent de $windowsTools")
        windowsTool(setup.absolutePath, "/VERYSILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/CURRENTUSER", "/DIR=C:\\InnoSetup")
    }
}

tasks.register<Exec>("windowsInstaller") {
    group = "distribution"
    description = "Installateur Windows : build/windows/TvSama-<version>-windows-setup.exe."
    dependsOn(windowsImageTask, windowsInnoSetup)
    inputs.dir(windowsImage)
    inputs.file(file("packaging/TvSama.iss"))
    val version = appVersionName.substringBefore('-')
    val numeric = Regex("\\d+").findAll(version).map { it.value }.toList().let { (it + listOf("0", "0", "0", "0")).take(4).joinToString(".") }
    windowsTool(providers.gradleProperty("innoCompiler").orNull ?: if (hostWindows) "ISCC.exe" else innoCompiler.absolutePath, "/Q",
        "/DAppVersion=$version", "/DAppVersionNumeric=$numeric",
        "/DImageDir=${winPath(windowsImage)}", "/DOutputDir=${winPath(windowsBuild)}", winPath(file("packaging/TvSama.iss")))
    outputs.file(File(windowsBuild, "TvSama-$version-windows-setup.exe"))
}

// Version portable : un zip du dossier de l'application, à décompresser une fois. TvSama.exe se
// lance ensuite sur place, sans rien extraire ; portable.txt garde les données dans data/.
tasks.register<Zip>("windowsPortable") {
    group = "distribution"
    description = "Version portable : build/windows/TvSama-<version>-windows-portable.zip."
    dependsOn(windowsImageTask)
    destinationDirectory.set(windowsBuild)
    archiveFileName.set("TvSama-${appVersionName.substringBefore('-')}-windows-portable.zip")
    from(windowsImage) { into("TvSama") }
    from(file("packaging/portable.txt")) {
        into("TvSama")
        filter { line -> line + "\r" }
    }
}

// ---- Version Linux portable : une AppImage (un seul fichier, sans installation) ----
// À construire sur la plus ancienne distribution visée (Ubuntu 22.04 en CI) : Java, libVLC et ses
// dépendances viennent de cette machine ; le reste (glibc, graphismes, son) vient du système.
val linuxTools = file(providers.gradleProperty("linuxTools").getOrElse("../../outils/linux-dl"))
val linuxBuild = layout.buildDirectory.dir("linux").get().asFile
val linuxAppDir = File(linuxBuild, "TvSama.AppDir")

val linuxRuntime by tasks.registering(Exec::class) {
    val output = File(linuxBuild, "runtime")
    outputs.dir(output)
    onlyIf { !hostWindows }
    doFirst { output.deleteRecursively() }
    commandLine(jdkTool("jlink"), "--module-path", File(System.getProperty("java.home"), "jmods").absolutePath,
        "--add-modules", listOf("java.base", "java.desktop", "java.logging", "java.naming", "java.net.http", "java.prefs", "java.sql",
            "java.xml", "java.management", "java.scripting", "jdk.management", "jdk.unsupported", "jdk.crypto.ec", "jdk.crypto.cryptoki",
            "jdk.charsets", "jdk.localedata", "jdk.zipfs", "jdk.accessibility", "jdk.net", "java.security.jgss", "jdk.httpserver").joinToString(","),
        // --generate-cds-archive : archive des classes de Java (voir windowsRuntime), même système ici.
        "--include-locales=fr,en", "--strip-debug", "--no-header-files", "--no-man-pages", "--compress=2", "--generate-cds-archive",
        "--output", output.absolutePath)
}

val linuxVlc by tasks.registering(Exec::class) {
    val output = File(linuxBuild, "vlc")
    inputs.file(file("packaging/linux/collect-vlc.sh"))
    outputs.dir(output)
    onlyIf { !hostWindows }
    commandLine("bash", file("packaging/linux/collect-vlc.sh").absolutePath, output.absolutePath)
}

val linuxImage = tasks.register("linuxImage") {
    group = "distribution"
    description = "Dossier de l'AppImage : build/linux/TvSama.AppDir (AppRun, app, runtime, vlc)."
    dependsOn(tasks.jar, linuxRuntime, linuxVlc, windowsIcon)
    inputs.files(configurations.runtimeClasspath, tasks.jar, file("packaging/linux"))
    outputs.dir(linuxAppDir)
    doLast {
        linuxAppDir.deleteRecursively()
        val app = linuxAppDir.resolve("app").apply { mkdirs() }
        val jars = configurations.runtimeClasspath.get().files
            .filter { it.name.endsWith(".jar") && !it.name.contains("-windows") && !it.name.contains("-macos") } + tasks.jar.get().archiveFile.get().asFile
        jars.forEach { jar ->
            if (jar.name.startsWith("material-icons-extended")) stripIcons(jar, jars - jar, app.resolve(jar.name))
            else jar.copyTo(app.resolve(jar.name), overwrite = true)
        }
        linuxBuild.resolve("runtime").copyRecursively(linuxAppDir.resolve("runtime"), overwrite = true)
        // cp -a : garde les dates des plugins, notées dans le cache plugins.dat de libVLC.
        project.exec { commandLine("cp", "-a", linuxBuild.resolve("vlc").absolutePath, linuxAppDir.resolve("vlc").absolutePath) }
        val appRun = linuxAppDir.resolve("AppRun")
        appRun.writeText(file("packaging/linux/AppRun").readText().replace("@VERSION@", appVersionName))
        file("packaging/linux/TvSama.desktop").copyTo(linuxAppDir.resolve("tvsama.desktop"))
        windowsBuild.resolve("icon/tvsama.png").copyTo(linuxAppDir.resolve("tvsama.png"))
        windowsBuild.resolve("icon/tvsama.png").copyTo(linuxAppDir.resolve(".DirIcon"))
        file("../LICENSE").takeIf { it.isFile }?.copyTo(linuxAppDir.resolve("LICENSE.txt"))
        file("../app/src/main/assets/licenses").takeIf { it.isDirectory }?.copyRecursively(linuxAppDir.resolve("licenses"))
        linuxAppDir.resolve("vlc/README.txt").writeText("libVLC (VideoLAN, LGPL/GPL). Sources : https://www.videolan.org/vlc/download-sources.html\n")
        // Droits d'exécution : lanceur, Java et ses outils internes (jspawnhelper).
        appRun.setExecutable(true, false)
        linuxAppDir.resolve("runtime/bin").listFiles()!!.forEach { it.setExecutable(true, false) }
        linuxAppDir.resolve("runtime/lib/jspawnhelper").takeIf { it.isFile }?.setExecutable(true, false)
    }
}

// Runtime AppImage de type 2 (statique, FUSE 3) : https://github.com/AppImage/type2-runtime
val appImageRuntime get() = linuxTools.resolve("runtime-x86_64").takeIf { it.isFile }
    ?: error("Runtime AppImage absent : téléchargez runtime-x86_64 de AppImage/type2-runtime dans $linuxTools")

tasks.register("linuxAppImage") {
    group = "distribution"
    description = "Version Linux portable : build/linux/TvSama-<version>-linux-x86_64.AppImage."
    dependsOn(linuxImage)
    val version = appVersionName.substringBefore('-')
    val output = File(linuxBuild, "TvSama-$version-linux-x86_64.AppImage")
    inputs.dir(linuxAppDir)
    outputs.file(output)
    doLast {
        val squash = File(linuxBuild, "TvSama.squashfs").apply { delete() }
        project.exec { commandLine("mksquashfs", linuxAppDir.absolutePath, squash.absolutePath, "-root-owned", "-noappend",
            "-comp", "zstd", "-Xcompression-level", "19", "-b", "1M", "-quiet") }
        output.outputStream().use { out ->
            appImageRuntime.inputStream().use { it.copyTo(out) }
            squash.inputStream().use { it.copyTo(out) }
        }
        squash.delete()
        output.setExecutable(true, false)
        logger.lifecycle("AppImage : ${output.path} (${output.length() / 1_000_000} Mo)")
    }
}

// Tests : données dans build/test-home, jamais dans celles de l'utilisateur.
tasks.named<Test>("test") {
    systemProperty("tvsama.home", layout.buildDirectory.dir("test-home").get().asFile.absolutePath)
}
