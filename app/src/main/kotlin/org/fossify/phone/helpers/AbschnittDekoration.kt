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
    private val dichte = c.resources.displayMetrics.density
    private val hoehe = (36 * dichte).toInt()
    private val rand = 16 * dichte
    private val farbe = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = c.getProperPrimaryColor()
        textSize = 14 * c.resources.displayMetrics.scaledDensity
        typeface = Typeface.DEFAULT_BOLD
    }

    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        val pos = parent.getChildAdapterPosition(view)
        if (pos != RecyclerView.NO_POSITION && titel(pos) != null) outRect.top = hoehe
    }

    override fun onDraw(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        for (i in 0 until parent.childCount) {
            val v = parent.getChildAt(i)
            val pos = parent.getChildAdapterPosition(v)
            if (pos == RecyclerView.NO_POSITION) continue
            val t = titel(pos) ?: continue
            c.drawText(t, rand, v.top - hoehe / 3f, farbe)
        }
    }
}
