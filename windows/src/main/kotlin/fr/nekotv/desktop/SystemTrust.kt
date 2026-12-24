package fr.nekotv.desktop

import android.desktop.Paths
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * Autorités de confiance HTTPS du bureau.
 *
 * Le Java livré avec TvSama a sa propre liste d'autorités, figée le jour de la version. Dans
 * quelques années, des sites passeront à des autorités plus récentes et cette liste ne les
 * connaîtra pas. On y ajoute donc celles du système (Windows ou la distribution Linux les met à
 * jour) et la liste Mozilla livrée avec l'application (res/raw/extra_roots.crt). Rien n'est retiré :
 * une autorité reconnue par Java le reste.
 *
 * Le magasin fusionné est écrit dans lib/confiance.p12 et désigné par javax.net.ssl.trustStore,
 * avant toute connexion : OkHttp, HttpURLConnection et le téléchargement des mises à jour l'utilisent.
 * Il n'est réécrit que si l'une des sources a changé.
 */
internal object SystemTrust {
    private const val PASSWORD = "tvsama"
    private val LINUX_BUNDLES = listOf("/etc/ssl/certs/ca-certificates.crt", "/etc/pki/tls/certs/ca-bundle.crt",
        "/etc/ssl/ca-bundle.pem", "/etc/pki/ca-trust/extracted/pem/tls-ca-bundle.pem", "/etc/ssl/cert.pem")
    const val BUNDLED = "android-res/app/raw/extra_roots.crt"

    fun install(dir: File = Paths.dir("lib")) {
        if (!System.getProperty("javax.net.ssl.trustStore").isNullOrEmpty()) return
        runCatching {
            val target = File(dir, "confiance.p12")
            val stamp = File(dir, "confiance.empreinte")
            val inputs = fingerprint()
            if (!target.isFile || !stamp.isFile || stamp.readText() != inputs) {
                val store = merged(jdkStore(), systemCertificates() + bundledCertificates())
                val partial = File(target.path + ".part")
                partial.outputStream().use { store.store(it, PASSWORD.toCharArray()) }
                if (!partial.renameTo(target)) { partial.copyTo(target, overwrite = true); partial.delete() }
                stamp.writeText(inputs)
            }
            System.setProperty("javax.net.ssl.trustStore", target.absolutePath)
            System.setProperty("javax.net.ssl.trustStoreType", "PKCS12")
            System.setProperty("javax.net.ssl.trustStorePassword", PASSWORD)
        }.onFailure { android.util.Log.w("TvSamaTrust", "Autorités du système non ajoutées : $it") }
    }

    /** Les sources du magasin : taille et date de chacune (la version du Java comprise). */
    private fun fingerprint(): String = buildString {
        append(fr.nekotv.BuildConfig.VERSION_NAME).append('|') // la liste livrée change avec la version
        append(System.getProperty("java.version")).append('|')
        append(File(System.getProperty("java.home"), "lib/security/cacerts").let { "${it.length()}:${it.lastModified()}" }).append('|')
        if (Paths.isWindows()) append("windows").append('|')
        LINUX_BUNDLES.map(::File).firstOrNull { it.isFile }?.let { append("${it.path}:${it.length()}:${it.lastModified()}") }
        // Windows : le magasin du système n'a pas de fichier ; il est relu une fois par jour.
        if (Paths.isWindows()) append('|').append(System.currentTimeMillis() / 86_400_000L)
    }

    private fun jdkStore(): KeyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
        File(System.getProperty("java.home"), "lib/security/cacerts").inputStream().use { load(it, null) }
    }

    /** Toutes les entrées de [base], plus chaque certificat de [extra] absent de [base]. */
    fun merged(base: KeyStore, extra: List<X509Certificate>): KeyStore {
        val store = KeyStore.getInstance("PKCS12").apply { load(null, null) }
        val known = HashSet<String>()
        for (alias in base.aliases()) {
            val cert = base.getCertificate(alias) as? X509Certificate ?: continue
            if (known.add(digest(cert))) store.setCertificateEntry(alias, cert)
        }
        for (cert in extra) {
            val id = digest(cert)
            if (known.add(id)) store.setCertificateEntry("ajout-$id", cert)
        }
        return store
    }

    private fun digest(cert: X509Certificate) =
        MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }.take(32)

    private fun systemCertificates(): List<X509Certificate> = runCatching {
        if (Paths.isWindows()) {
            val store = KeyStore.getInstance("Windows-ROOT").apply { load(null, null) }
            store.aliases().toList().mapNotNull { store.getCertificate(it) as? X509Certificate }
        } else LINUX_BUNDLES.map(::File).firstOrNull { it.isFile }?.readText()?.let(::parsePem).orEmpty()
    }.getOrDefault(emptyList())

    private fun bundledCertificates(): List<X509Certificate> = runCatching {
        SystemTrust::class.java.classLoader.getResourceAsStream(BUNDLED)?.use { parsePem(it.readBytes().decodeToString()) }.orEmpty()
    }.getOrDefault(emptyList())

    /** Blocs PEM d'un fichier ; un bloc illisible est ignoré, pas le fichier entier. */
    fun parsePem(text: String): List<X509Certificate> {
        val factory = CertificateFactory.getInstance("X.509")
        return Regex("-----BEGIN CERTIFICATE-----[\\s\\S]+?-----END CERTIFICATE-----").findAll(text).mapNotNull { block ->
            runCatching { factory.generateCertificate(block.value.byteInputStream()) as X509Certificate }.getOrNull()
        }.toList()
    }
}
