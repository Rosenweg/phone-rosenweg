package org.fossify.phone.helpers

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.toast
import org.fossify.phone.R

/**
 * Rosenweg 1.14: Konto an der Telefonanlage in den Einstellungen (vorher im Ueberlaufmenue).
 * Geteilte Telefone: Rosenweg Geraet meldet an, hier nur Anzeige.
 */
object TelefonKonto {
    /** Stand fuer die Zeile "Telefonanlage" in den Einstellungen. */
    fun stand(c: Context): String {
        if (PersoenlichesKonto.geraetDa(c)) return "Angemeldet über Rosenweg Gerät"
        PersoenlichesKonto.privatNummer(c)?.let { return "Deine Nummer $it · antippen zum Abmelden" }
        if (PersoenlichesKonto.manuellDa(c)) return "SIP-Konto von Hand eingerichtet"
        return "Nicht angemeldet · antippen zum Anmelden"
    }

    /** Antippen: anmelden (Anmeldeschirm) bzw. nach Rueckfrage abmelden. [fertig] im UI-Thread. */
    fun antippen(a: Activity, fertig: () -> Unit) {
        if (PersoenlichesKonto.geraetDa(a)) return
        val nummer = PersoenlichesKonto.privatNummer(a)
        if (nummer == null) {
            a.startActivity(Intent(a, ch.rosenweg4303.cloud.RosenwegAnmeldeSchirm::class.java))
            return
        }
        val frage = "Rosenweg Telefon abmelden? Deine Nummer $nummer klingelt dann nicht mehr auf diesem Handy."
        ConfirmationDialog(a, message = frage) {
            val app = a.applicationContext
            Thread {
                RosenwegAnmeldung.abmelden(app)
                a.runOnUiThread {
                    a.toast("Abgemeldet")
                    fertig()
                }
            }.start()
        }
    }

    fun sipKontoVonHand(a: Activity) {
        a.startActivity(Intent(a, org.sipdroid.sipua.ui.Settings::class.java))
    }

    fun sipdroidInfo(a: Activity) {
        val text = a.getString(org.sipdroid.sipua.R.string.sipdroid_about).replace("\\n", "\n") + SIPDROID_ROSENWEG
        AlertDialog.Builder(a)
            .setTitle(R.string.rosenweg_sipdroid_info)
            .setMessage(text)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private const val SIPDROID_ROSENWEG = "\n\n────────────\n" +
        "Rosenweg Telefon\n" +
        "Telefoniert mit dem SIP-Kern von Android SIP / Sipdroid (Kopie aus Rosenweg Gerät) " +
        "über das persönliche Konto der angemeldeten Person an der Rosenweg-Anlage.\n" +
        "Quellcode: github.com/Rosenweg · Übersicht: rosenweg4303.ch/apps.html"
}
