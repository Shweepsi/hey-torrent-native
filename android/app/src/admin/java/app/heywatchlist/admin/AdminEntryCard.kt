package app.heywatchlist.admin

import android.content.Intent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.heywatchlist.R
import app.heywatchlist.ui.components.HeyButton

/** Entrée de Réglages vers l'espace admin : le bouton seul, sans texte autour. */
@Composable
fun AdminEntryCard() {
    val context = LocalContext.current
    HeyButton(
        text = stringResource(R.string.admin_entry_open),
        onClick = { context.startActivity(Intent(context, AdminActivity::class.java)) },
        modifier = Modifier.fillMaxWidth(),
    )
}
