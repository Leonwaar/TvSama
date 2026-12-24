package com.streamflixreborn.streamflix.fragments.player.settings

import android.graphics.Color
import androidx.media3.ui.CaptionStyleCompat
import com.streamflixreborn.streamflix.R

/** Bureau : seules les valeurs par défaut des sous-titres sont utilisées (UserPreferences). */
class PlayerSettingsView {
    object Settings {
        object Subtitle {
            object Style {
                val DEFAULT = CaptionStyleCompat(
                    Color.WHITE,
                    Color.argb(128, 0, 0, 0),
                    Color.TRANSPARENT,
                    CaptionStyleCompat.EDGE_TYPE_NONE,
                    Color.BLACK,
                    null
                )

                class TextSize(val stringId: Int, val value: Float) {
                    companion object {
                        val DEFAULT = TextSize(R.string.player_settings_caption_style_text_size_1, 1F)
                    }
                }
            }
        }
    }
}
