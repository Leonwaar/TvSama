package fr.nekotv.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate

/** Les autorités du système et la liste livrée s'ajoutent à celles du Java embarqué, sans en retirer. */
class SystemTrustTest {
    private val jdk = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
        File(System.getProperty("java.home"), "lib/security/cacerts").inputStream().use { load(it, null) }
    }

    @Test fun laListeLivreeSeLitEtComplete() {
        val text = File("../app/src/main/res/raw/extra_roots.crt").readText()
        val bundled = SystemTrust.parsePem(text)
        assertTrue("liste Mozilla lisible : ${bundled.size}", bundled.size >= 100)
        assertTrue(bundled.any { it.subjectX500Principal.name.contains("ISRG Root X2") })
        val merged = SystemTrust.merged(jdk, bundled)
        val jdkCount = jdk.aliases().toList().size
        assertTrue(merged.aliases().toList().size >= jdkCount)
        // Aucune autorité de Java n'est perdue.
        jdk.aliases().toList().forEach { assertTrue(it, merged.getCertificate(it) != null) }
    }

    @Test fun unBlocAbimeNEmpecheQueLesAutres() {
        val one = jdk.getCertificate(jdk.aliases().nextElement()) as X509Certificate
        val pem = "-----BEGIN CERTIFICATE-----\n" + java.util.Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(one.encoded) + "\n-----END CERTIFICATE-----"
        val parsed = SystemTrust.parsePem("commentaire\n-----BEGIN CERTIFICATE-----\nabime\n-----END CERTIFICATE-----\n$pem\n")
        assertEquals(listOf(one), parsed)
    }

    @Test fun leMagasinFusionneSertAuxConnexions() {
        val dir = java.nio.file.Files.createTempDirectory("confiance").toFile()
        val previous = System.getProperty("javax.net.ssl.trustStore")
        try {
            SystemTrust.install(dir)
            val file = File(dir, "confiance.p12")
            assertTrue(file.isFile)
            assertEquals(file.absolutePath, System.getProperty("javax.net.ssl.trustStore"))
            val store = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, "tvsama".toCharArray()) } }
            assertTrue(store.size() >= jdk.size())
            val tmf = javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
            assertTrue((tmf.trustManagers.single() as javax.net.ssl.X509TrustManager).acceptedIssuers.size >= jdk.size())
        } finally {
            if (previous == null) listOf("javax.net.ssl.trustStore", "javax.net.ssl.trustStoreType", "javax.net.ssl.trustStorePassword").forEach(System::clearProperty)
            else System.setProperty("javax.net.ssl.trustStore", previous)
        }
    }
}
