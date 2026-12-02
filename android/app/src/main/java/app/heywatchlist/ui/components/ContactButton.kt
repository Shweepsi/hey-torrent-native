package app.heywatchlist.ui.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.heywatchlist.R

/**
 * Bouton qui ouvre l'app d'e-mail du téléphone vers l'adresse de contact
 * donnée par le serveur, avec un objet (et un texte) déjà remplis. Rien n'est
 * envoyé sans la personne ; sans app d'e-mail, un court message le dit.
 */
@Composable
fun ContactButton(
    email: String,
    subject: String,
    text: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    kind: HeyButtonKind = HeyButtonKind.Secondary,
) {
    val context = LocalContext.current
    val unavailable = stringResource(R.string.contact_unavailable)
    HeyButton(
        text = text,
        onClick = {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email"))
                .putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
                .putExtra(Intent.EXTRA_SUBJECT, subject)
            body?.let { intent.putExtra(Intent.EXTRA_TEXT, it) }
            try {
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show()
            }
        },
        kind = kind,
        modifier = modifier,
    )
}
