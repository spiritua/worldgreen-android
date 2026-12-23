package com.worldgreen.app.ui.scrollnudge

import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import com.worldgreen.app.domain.Block

/**
 * Relève ce que le bouton de défilement ne doit pas recouvrir : éléments cliquables, champs et lignes de texte réellement
 * dessinées, d'après l'arbre sémantique (celui de TalkBack). Seule la bande [from]..[to] (px) du côté du bouton est lue.
 */
internal fun scanBlocks(view: View, from: Float, to: Float, active: NudgeTarget?): List<Block>? {
    val root = (view as? RootForTest)?.semanticsOwner?.unmergedRootSemanticsNode ?: return null
    val out = ArrayList<Block>(48)
    val gallery = active?.takeIf { it.weight >= NudgeWeight.GALLERY.w }?.bounds
    fun visit(n: SemanticsNode) {
        val b = n.boundsInRoot
        if (b.width > 0f && b.height > 0f && b.left < to && b.right > from) {
            val c = n.config
            val touch = c.getOrNull(SemanticsActions.OnClick) != null || c.getOrNull(SemanticsActions.SetText) != null ||
                c.getOrNull(SemanticsActions.OnLongClick) != null || c.getOrNull(SemanticsActions.SetProgress) != null
            // Le carrousel que le bouton pilote est lui-même une grande surface cliquable : le bouton a le droit d'être dessus.
            if (touch && !(gallery != null && b.width > .8f * root.size.width && gallery.holds(b))) {
                // Zone de toucher réelle : au moins 48 dp, donc souvent plus grande que ce qui est dessiné (puces, croix).
                val z = n.touchBoundsInRoot
                out += Block(minOf(b.left, z.left), minOf(b.top, z.top), maxOf(b.right, z.right), maxOf(b.bottom, z.bottom))
            }
            else if (!c.getOrNull(SemanticsProperties.Text).isNullOrEmpty()) lines(n, b, out)
        }
        n.children.forEach(::visit)
    }
    visit(root)
    return out
}

private fun Rect.holds(o: Rect) = o.left >= left - 2f && o.right <= right + 2f && o.top >= top - 2f && o.bottom <= bottom + 2f

/** Largeur réelle de chaque ligne : un texte court dans une case large ne bloque pas toute la largeur. */
private fun lines(n: SemanticsNode, b: Rect, out: MutableList<Block>) {
    val got = ArrayList<TextLayoutResult>(1)
    n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(got)
    val t = got.firstOrNull()
    if (t == null) { out += Block(b.left, b.top, b.right, b.bottom); return }
    val o = n.positionInRoot
    for (i in 0 until t.lineCount) {
        val r = Rect(o.x + t.getLineLeft(i), o.y + t.getLineTop(i), o.x + t.getLineRight(i), o.y + t.getLineBottom(i)).intersect(b)
        if (r.width > 0f && r.height > 0f) out += Block(r.left, r.top, r.right, r.bottom)
    }
}
