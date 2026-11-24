package com.streamflixreborn.streamflix

import android.app.Application
import com.streamflixreborn.streamflix.utils.SourceAddresses
import com.streamflixreborn.streamflix.utils.UserPreferences

class StreamFlixApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        UserPreferences.setup(this)
        SourceAddresses.setup(this)
    }

    companion object {
        @JvmStatic
        lateinit var instance: StreamFlixApp
            private set
    }
}
