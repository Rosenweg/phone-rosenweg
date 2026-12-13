package org.fossify.phone.helpers

import android.app.Activity
import android.content.Context
import android.telephony.PhoneNumberUtils
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.isNumberBlocked
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.trimToComparableNumber
import org.fossify.commons.models.BlockedNumber

/**
 * Rosenweg (Stefan 12.12.2026): Sperrliste fuer Rosenweg-Anrufe auf privaten Handys. Die Sperrliste
 * des Systems (BlockedNumberContract) darf nur die Standard-Telefon-App lesen - und das ist Rosenweg
 * Telefon privat bewusst nicht. Deshalb eine eigene Liste in der App, unabhaengig vom Handy: sie
 * sperrt nur Anrufe ueber die Rosenweg-Nummer, Mobilfunk-Anrufe regelt weiter das Handy.
 *
 * Eintraege wie bei Fossify: Nummer oder Muster mit * (z.B. +4161*).
 */
object EigeneSperrliste {
    private const val PREFS = "rosenweg_sperrliste"
    private const val NUMMERN = "nummern"
    private const val RAND_DP = 20

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun nummern(c: Context): List<String> = prefs(c).getStringSet(NUMMERN, emptySet()).orEmpty().sorted()

    /** Im Format der Fossify-Hilfsfunktionen (isNumberBlocked). */
    fun alle(c: Context): ArrayList<BlockedNumber> = ArrayList(nummern(c).mapIndexed { i, n ->
        val norm = PhoneNumberUtils.normalizeNumber(n).orEmpty().ifEmpty { n }
        BlockedNumber(i.toLong(), n, norm, norm.trimToComparableNumber())
    })

    fun gesperrt(c: Context, nummer: String): Boolean = nummer.isNotBlank() && c.isNumberBlocked(nummer, alle(c))

    @Synchronized
    fun hinzufuegen(c: Context, nummer: String) {
        val n = nummer.trim()
        if (n.isEmpty()) return
        prefs(c).edit().putStringSet(NUMMERN, nummern(c).toHashSet() + n).apply()
    }

    @Synchronized
    fun entfernen(c: Context, nummer: String) {
        prefs(c).edit().putStringSet(NUMMERN, nummern(c).toHashSet() - nummer).apply()
    }

    /** Einfache Verwaltung (Einstellungen): Liste, antippen = entsperren, "Nummer hinzufuegen". */
    fun verwalten(a: Activity) {
        val liste = nummern(a)
        val b = a.getAlertDialogBuilder()
            .setTitle("Gesperrte Nummern (Rosenweg-Anrufe)")
            .setPositiveButton("Nummer hinzufügen") { _, _ -> hinzufuegenDialog(a) }
            .setNegativeButton(org.fossify.commons.R.string.close, null)
        if (liste.isEmpty()) {
            b.setMessage("Keine Nummer gesperrt. Gesperrt wird nur, wer dich über deine Rosenweg-Nummer anruft – " +
                "Anrufe über die SIM regelt die Telefon-App des Handys.")
        } else {
            b.setItems(liste.toTypedArray()) { _, i ->
                val n = liste[i]
                a.getAlertDialogBuilder()
                    .setMessage("$n wieder zulassen?")
                    .setPositiveButton("Zulassen") { _, _ ->
                        entfernen(a, n)
                        verwalten(a)
                    }
                    .setNegativeButton(org.fossify.commons.R.string.cancel, null)
                    .show()
            }
        }
        b.show()
    }

    private fun hinzufuegenDialog(a: Activity) {
        val feld = EditText(a).apply {
            inputType = InputType.TYPE_CLASS_PHONE
            hint = "z. B. +41 61 123 45 67 oder +4161*"
        }
        val rand = (RAND_DP * a.resources.displayMetrics.density).toInt()
        val rahmen = FrameLayout(a).apply { setPadding(rand, rand / 2, rand, 0); addView(feld) }
        a.getAlertDialogBuilder()
            .setTitle("Nummer sperren")
            .setView(rahmen)
            .setPositiveButton(org.fossify.commons.R.string.block_number) { _, _ ->
                val n = feld.text.toString().trim()
                if (n.isNotEmpty()) {
                    hinzufuegen(a, n)
                    a.toast("$n gesperrt")
                }
                verwalten(a)
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .show()
    }
}
