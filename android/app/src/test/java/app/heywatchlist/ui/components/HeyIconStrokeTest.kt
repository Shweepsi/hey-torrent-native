package app.heywatchlist.ui.components

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trait des icônes : le même à l'écran quelle que soit la taille (`docs/DESIGN.md`, « Finition »). */
class HeyIconStrokeTest {
    // Toutes les icônes de HeyIcons, lues par leurs accesseurs publics : une nouvelle icône est
    // vérifiée d'office. Pas `declaredMethods` : les initialiseurs privés de `by lazy` y figurent aussi.
    private val icons: List<ImageVector> = HeyIcons::class.java.methods
        .filter { it.returnType == ImageVector::class.java && it.parameterCount == 0 }
        .map { it.invoke(HeyIcons) as ImageVector }

    private val sizes = listOf(12.dp, 16.dp, 20.dp, 24.dp, 32.dp)

    private fun ImageVector.paths(): List<VectorPath> = root.flatten()

    private fun VectorGroup.flatten(): List<VectorPath> = flatMap { node ->
        if (node is VectorGroup) node.flatten() else listOfNotNull(node as? VectorPath)
    }

    @Test
    fun strokeMeasuresTheSameAtEverySize() {
        assertTrue("icônes trouvées", icons.size > 10)
        for (icon in icons) {
            for (size in sizes) {
                for (path in icon.withStrokeAt(size).paths().filter { it.stroke != null }) {
                    val onScreen = path.strokeLineWidth * size.value / icon.viewportWidth
                    assertEquals("${icon.name} en $size", ICON_STROKE.value, onScreen, 0.001f)
                }
            }
        }
    }

    @Test
    fun drawingIsUnchanged() {
        for (icon in icons) {
            val before = icon.paths()
            val after = icon.withStrokeAt(16.dp).paths()
            assertEquals(icon.name, before.map { it.pathData }, after.map { it.pathData })
            assertEquals(icon.name, before.map { it.fill }, after.map { it.fill })
            // Les formes pleines gardent leur trait (aucun).
            before.zip(after).filter { it.first.stroke == null }.forEach { (old, new) ->
                assertEquals(icon.name, old.strokeLineWidth, new.strokeLineWidth)
            }
        }
    }
}
