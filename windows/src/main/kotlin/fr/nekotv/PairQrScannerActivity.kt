package fr.nekotv

import androidx.fragment.app.FragmentActivity

/** Bureau : pas de caméra. Le PC affiche le QR de liaison (écran de réception), il ne le scanne pas. */
class PairQrScannerActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(android.app.Activity.RESULT_CANCELED)
        finish()
    }

    companion object {
        const val EXTRA_QR_VALUE = "extra_qr_value"
    }
}
