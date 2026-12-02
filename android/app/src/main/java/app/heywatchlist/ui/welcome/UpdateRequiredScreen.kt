package app.heywatchlist.ui.welcome

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.heywatchlist.R
import app.heywatchlist.ui.components.GlassSurface
import app.heywatchlist.ui.components.HeyButton
import app.heywatchlist.ui.components.HeyText
import app.heywatchlist.ui.theme.HeyTheme

/**
 * Le serveur n'accepte plus cette version de l'app : seul cet écran
 * s'affiche, avec le lien vers la fiche Google Play. L'édition admin, qui
 * n'est pas sur le store, dit seulement d'où vient la nouvelle version.
 */
@Composable
fun UpdateRequiredScreen(posters: List<String>) {
    val context = LocalContext.current
    val fromStore = booleanResource(R.bool.update_from_store)
    WelcomeLayout(posters = posters) {
        HeyText(
            text = stringResource(R.string.app_name),
            style = HeyTheme.typography.headline,
            color = HeyTheme.colors.onBackgroundMuted,
            modifier = Modifier.semantics { heading() },
        )
        GlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                HeyText(text = stringResource(R.string.update_title), style = HeyTheme.typography.title)
                HeyText(text = stringResource(R.string.update_body), color = HeyTheme.colors.onBackgroundMuted)
                if (fromStore) {
                    HeyButton(
                        text = stringResource(R.string.update_open),
                        onClick = {
                            val id = context.packageName
                            // L'app Play Store, sinon sa page web.
                            listOf("market://details?id=$id", "https://play.google.com/store/apps/details?id=$id").any { url ->
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    true
                                } catch (_: ActivityNotFoundException) {
                                    false
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
