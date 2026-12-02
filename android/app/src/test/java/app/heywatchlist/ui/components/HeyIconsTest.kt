package app.heywatchlist.ui.components

import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeyIconsTest {
    @Test
    fun theBrainIsTheMaterialGlyphOnItsOwnGrid() {
        val brain = HeyIcons.Brain
        assertEquals(960f, brain.viewportWidth, 0f)
        assertEquals(960f, brain.viewportHeight, 0f)
        // Un seul tracé plein, fait de trois contours fermés : le cerveau et ses deux plis.
        val path = brain.root.single() as VectorPath
        assertEquals(3, path.pathData.count { it == PathNode.Close })
        assertTrue(path.pathData.any { it is PathNode.QuadTo })
    }
}
