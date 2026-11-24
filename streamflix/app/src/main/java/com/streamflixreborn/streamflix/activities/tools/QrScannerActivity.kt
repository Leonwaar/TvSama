package com.streamflixreborn.streamflix.activities.tools

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class QrScannerActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED, Intent())
        finish()
    }

    companion object {
        const val EXTRA_QR_VALUE = "extra_qr_value"
    }
}
