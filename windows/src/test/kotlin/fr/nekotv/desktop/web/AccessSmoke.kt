package fr.nekotv.desktop.web

import android.desktop.DesktopRuntime
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import fi.iki.elonen.NanoHTTPD

/**
 * Fenêtre de validation d'un site (SourceAccess) sur une page locale : la page s'affiche dans la
 * boîte, et « J'ai validé · réessayer » relit la page puis relance la recherche (onRetry).
 * Aucun site extérieur n'est contacté.
 */
fun main() {
    val server = object : NanoHTTPD("127.0.0.1", 0) {
        override fun serve(session: IHTTPSession): Response = newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8",
            """<html><head><title>Vérification</title></head><body style="background:#2a6;color:#fff;font:32px sans-serif;padding:40px">
            <h1>Page locale de vérification</h1><p>Contenu affiché par Chromium dans TvSama.</p></body></html>""")
    }.apply { start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) }
    JcefWeb.install()
    application {
        var open by remember { mutableStateOf(true) }
        Window(onCloseRequest = ::exitApplication, title = "Essai validation", state = rememberWindowState(size = DpSize(1280.dp, 800.dp))) {
            // Comme la fenêtre de l'application : polices de repli enregistrées à la racine seulement.
            val fonts = androidx.compose.ui.platform.LocalFontFamilyResolver.current
            remember(fonts) { fr.nekotv.AppFont.registerFallbacks(fonts) }
            CompositionLocalProvider(LocalContext provides DesktopRuntime.application()) {
                fr.nekotv.SamaTheme {
                    if (open) fr.nekotv.SourceAccess("Site local", "http://127.0.0.1:${server.listeningPort}/",
                        onClose = { System.err.println("ESSAI fermé"); open = false; exitApplication() },
                        onRetry = { System.err.println("ESSAI réessai demandé"); open = false; exitApplication() })
                }
            }
        }
    }
    server.stop()
}
