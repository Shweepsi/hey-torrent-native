package app.heywatchlist.ui.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.heywatchlist.R

/**
 * Ouvre l'app d'e-mail du téléphone vers l'adresse de contact donnée par le
 * serveur, avec un objet (et un texte) déjà remplis. Rien n'est envoyé sans la
 * personne ; sans app d'e-mail, un court message le dit.
 */
@Composable
fun rememberContact(email: String, subject: String, body: String? = null): () -> Unit {
    val context = LocalContext.current
    val unavailable = stringResource(R.string.contact_unavailable)
    return remember(context, email, subject, body, unavailable) {
        {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email"))
                .putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
                .putExtra(Intent.EXTRA_SUBJECT, subject)
            body?.let { intent.putExtra(Intent.EXTRA_TEXT, it) }
            try {
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/** Bouton qui écrit à l'adresse de contact ([rememberContact]). */
@Composable
fun ContactButton(
    email: String,
    subject: String,
    text: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    kind: HeyButtonKind = HeyButtonKind.Secondary,
) {
    HeyButton(text = text, onClick = rememberContact(email, subject, body), kind = kind, modifier = modifier)
}
