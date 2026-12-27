package app.heywatchlist

import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import app.heywatchlist.ui.AppRoot
import app.heywatchlist.ui.theme.HeyTheme
import app.heywatchlist.ui.theme.isNight
import app.heywatchlist.ui.theme.transparentBars

/** Activité unique : l'interface est entièrement en Compose. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Un changement de thème du téléphone recrée l'activité : les barres suivent.
        val bars = transparentBars(dark = resources.configuration.isNight)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        super.onCreate(savedInstanceState)
        // Avant Android 12, pas d'écran de lancement du système : le fond de la fenêtre suffit.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) fadeOutSplash()
        setContent {
            HeyTheme {
                AppRoot()
            }
        }
    }

    // Lancement : pas d'icône (l'app s'ouvre en un instant) ; le fond du lancement, qui est celui de
    // l'app, s'efface en fondu pendant que l'écran se lève dessous (AppRoot). Sans animations
    // système, il disparaît net.
    @RequiresApi(Build.VERSION_CODES.S)
    private fun fadeOutSplash() {
        splashScreen.setOnExitAnimationListener { splash ->
            val scale = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            if (scale == 0f) {
                splash.remove()
            } else {
                splash.animate()
                    .alpha(0f)
                    .setDuration(SPLASH_EXIT_MILLIS)
                    .withEndAction { splash.remove() }
                    .start()
            }
        }
    }
}

private const val SPLASH_EXIT_MILLIS = 320L
