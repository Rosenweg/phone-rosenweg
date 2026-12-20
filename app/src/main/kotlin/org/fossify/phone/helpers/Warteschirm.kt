package org.fossify.phone.helpers

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import ch.rosenweg4303.anmeldeschirm.AnmeldeOberflaeche

/**
 * Rosenweg (Grundsatz Stefan 6.12.2026): dauert der Abgleich der Einstellungen mit der Anlage
 * laenger als einen Augenblick, steht solange dieser Bildschirm ueber der App - im Aussehen des
 * Anmeldeschirms (dieselben Bausteine: [AnmeldeOberflaeche]).
 */
object Warteschirm {
    private const val RAND_DP = 32f
    private const val LOGO_DP = 120f
    private const val TITEL_SP = 22f
    private const val TITEL_OBEN_DP = 20f
    private const val TITEL_UNTEN_DP = 12f

    /** Ab wann der Wartebildschirm erscheint, und wie lange er hoechstens steht (Anlage haengt). */
    private const val ANZEIGE_NACH_MS = 350L
    private const val ANZEIGE_HOECHSTENS_MS = 10_000L

    private val hand = Handler(Looper.getMainLooper())

    /**
     * Einstellungen abgleichen und sichtbar machen: ist der Abgleich nach einem Augenblick nicht
     * fertig, liegt solange der Wartebildschirm ueber der App - niemand bedient sie mit den
     * Einstellungen der vorherigen Person oder mit einem halben Stand. Ohne Rosenweg Geraet
     * (privates Handy) gibt es nichts abzugleichen und keine Anzeige.
     */
    fun abgleichen(a: Activity, uebernommen: () -> Unit) {
        if (!Betriebsart.geteilt(a)) {
            AnlageEinstellungen.abgleichen(a, uebernommen = uebernommen)
            return
        }
        var dialog: Dialog? = null
        var durch = false
        val zeigen = Runnable {
            if (!durch && !a.isFinishing && !a.isDestroyed) dialog = bauen(a).also { runCatching { it.show() } }
        }
        val schliessen = Runnable {
            durch = true
            hand.removeCallbacks(zeigen)
            runCatching { dialog?.dismiss() }
            dialog = null
        }
        hand.postDelayed(zeigen, ANZEIGE_NACH_MS)
        hand.postDelayed(schliessen, ANZEIGE_HOECHSTENS_MS)
        AnlageEinstellungen.abgleichen(a, fertig = {
            hand.removeCallbacks(schliessen)
            schliessen.run()
        }, uebernommen = uebernommen)
    }

    fun bauen(a: Activity, titel: String = "Rosenweg Telefon"): Dialog {
        val o = AnmeldeOberflaeche
        val blau = Color.parseColor(AnmeldeOberflaeche.BLAU)
        val logo = o.dp(a, LOGO_DP)
        val rand = o.dp(a, RAND_DP)
        val zeile = o.schrittZeile(a, "Deine Einstellungen werden geladen")
        o.schrittStand(zeile, AnmeldeOberflaeche.LAEUFT, null)
        val spalte = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(blau)
            setPadding(rand, rand, rand, rand)
            addView(o.logo(a), LinearLayout.LayoutParams(logo, logo))
            addView(o.text(a, TITEL_SP, Color.WHITE, true).apply {
                text = titel
                gravity = Gravity.CENTER
                setPadding(0, o.dp(a, TITEL_OBEN_DP), 0, o.dp(a, TITEL_UNTEN_DP))
            })
            addView(zeile, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        return Dialog(a, android.R.style.Theme_Material_NoActionBar_Fullscreen).apply {
            setContentView(spalte)
            setCancelable(false)
            window?.setBackgroundDrawable(ColorDrawable(blau))
        }
    }
}
