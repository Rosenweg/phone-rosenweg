package org.fossify.phone.helpers

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.extensions.getProperPrimaryColor

/**
 * Rosenweg 1.14: Abschnittstitel in einer Liste ("Rosenweg", "Meine Kontakte"), ohne den Adapter
 * aus Fossify anzufassen. [titel] liefert fuer eine Position den Titel, wenn dort ein neuer
 * Abschnitt beginnt, sonst null.
 */
class AbschnittDekoration(c: Context, private val titel: (Int) -> String?) : RecyclerView.ItemDecoration() {
    private companion object {
        const val HOEHE_DP = 36
        const val RAND_DP = 16f
        const val SCHRIFT_SP = 14f
        const val GRUNDLINIE_ANTEIL = 3f
    }

    private val dichte = c.resources.displayMetrics.density
    private val hoehe = (HOEHE_DP * dichte).toInt()
    private val rand = RAND_DP * dichte
    private val farbe = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = c.getProperPrimaryColor()
        textSize = android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_SP, SCHRIFT_SP, c.resources.displayMetrics
        )
        typeface = Typeface.DEFAULT_BOLD
    }

    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        val pos = parent.getChildAdapterPosition(view)
        if (pos != RecyclerView.NO_POSITION && titel(pos) != null) outRect.top = hoehe
    }

    override fun onDraw(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        for (i in 0 until parent.childCount) {
            val v = parent.getChildAt(i)
            val pos = parent.getChildAdapterPosition(v).takeIf { it != RecyclerView.NO_POSITION }
            val t = pos?.let(titel) ?: continue
            c.drawText(t, rand, v.top - hoehe / GRUNDLINIE_ANTEIL, farbe)
        }
    }
}

/**
 * Titel fuer den Kontakte-Tab: "Rosenweg" vor dem ersten Eintrag des Verzeichnisses, "Meine Kontakte"
 * vor dem ersten eigenen Kontakt danach - nur wenn beides in der Liste steht.
 */
fun kontakteAbschnitt(liste: List<org.fossify.commons.models.contacts.Contact>, pos: Int): String? {
    val k = liste.getOrNull(pos) ?: return null
    val rosenweg = RosenwegVerzeichnis.istRosenweg(k)
    val neu = liste.getOrNull(pos - 1)?.let { RosenwegVerzeichnis.istRosenweg(it) != rosenweg } ?: true
    return when {
        !neu || liste.none { RosenwegVerzeichnis.istRosenweg(it) } -> null
        rosenweg -> "Rosenweg"
        else -> "Meine Kontakte"
    }
}
