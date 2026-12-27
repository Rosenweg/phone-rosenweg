package org.fossify.phone.helpers

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.util.Log
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.helpers.ContactsHelper
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.SMT_PRIVATE
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.contacts.Contact

/**
 * Rosenweg (Stefan 27.11.2026: "Telefon und Kontakte das gleiche, nix Lokales auf privaten
 * Smartphones"): auf privaten Handys (ohne Rosenweg Geraet) zeigt Rosenweg Telefon nur die
 * Kontakte aus der Rosenweg-Nextcloud - keine Google-, Samsung-, SIM- oder sonstigen
 * Telefonbuch-Kontakte des Handys, auch nicht als Name in der Anrufliste oder beim Anruf.
 *
 * Stefan 12.12.2026: auf privaten Handys verbindet sich nichts mit dem Telefon, auch nicht das
 * Adressbuch. Rosenweg Kontakte (ch.rosenweg4303.contacts) gleicht die Nextcloud per CardDAV in seine
 * EIGENE Ablage ab (nicht ins Android-Adressbuch); Rosenweg Telefon liest sie nur ueber dessen
 * Provider (MyContactsContentProvider, Signatur-Berechtigung ch.rosenweg4303.permission.KONTAKTE).
 * Kein READ_CONTACTS, kein zweiter Abgleich in Telefon. Ohne Rosenweg Kontakte bleibt die
 * Kontaktliste leer, mit Hinweis - waehlen per Nummer geht trotzdem.
 *
 * Geteilte Telefone (mit Rosenweg Geraet): unveraendert, alle Quellen wie bisher.
 * Das Telefonbuch des Handys wird nie gelesen und nie veraendert.
 */
// Systemaufrufe (Adressbuch, PackageManager, startActivity) koennen vieles werfen; hier zaehlt
// nur: ohne Ergebnis gilt "nichts da", die App bleibt bedienbar.
@Suppress("TooManyFunctions", "TooGenericExceptionCaught", "SwallowedException")
object NurNextcloud {
    private const val TAG = "RosenwegNurNextcloud"

    /** Konto von Rosenweg Kontakte fuer die Nextcloud-Adressbuecher (RosenwegNextcloud.KONTOTYP dort). */
    const val KONTOTYP = "ch.rosenweg4303.contacts.nextcloud"

    /** Status von Rosenweg Kontakte (ab der Fassung mit eigener Ablage): Spalte "verbunden" 0/1. */
    private val STATUS_URI: Uri = Uri.parse("content://ch.rosenweg4303.commons.contactsprovider/status")
    const val KONTAKTE_APP = "ch.rosenweg4303.contacts"
    const val APPS_SEITE = "https://rosenweg4303.ch/apps.html"

    /** Nur Nextcloud-Kontakte zeigen? = privates Handy. */
    fun aktiv(c: Context): Boolean = Betriebsart.privat(c)

    /** Kann die App Kontakte lesen? Privat ueber Rosenweg Kontakte (ohne READ_CONTACTS), geteilt mit dem Recht. */
    fun darfLesen(c: Context): Boolean = aktiv(c) || c.hasPermission(PERMISSION_READ_CONTACTS)

    /** Kontakte aus Fossifys eigenem Speicher ("Telefonspeicher, fuer andere Apps unsichtbar") zeigen? */
    fun lokaleZeigen(c: Context, ignoriert: Set<String>): Boolean = !aktiv(c) && SMT_PRIVATE !in ignoriert

    /**
     * Wie ContactsHelper.getContacts(showOnlyContactsWithNumbers = true), auf privaten Handys aber
     * nur Kontakte des Nextcloud-Kontos. [callback] im UI-Thread (wie bei ContactsHelper).
     */
    fun kontakte(c: Context, getAll: Boolean = false, callback: (ArrayList<Contact>) -> Unit) {
        if (!aktiv(c)) {
            ContactsHelper(c).getContacts(getAll = getAll, showOnlyContactsWithNumbers = true, callback = callback)
            return
        }
        ensureBackgroundThread {
            val alle = kontakteSync(c)
            Handler(Looper.getMainLooper()).post { callback(alle) }
        }
    }

    /**
     * Privat: Kontakte aus Rosenweg Kontakte (Provider), sortiert, Favoriten markiert. Blockierend.
     * Ohne Rosenweg Kontakte oder ohne Berechtigung: leer.
     */
    fun kontakteSync(c: Context): ArrayList<Contact> {
        val alle = try {
            MyContactsContentProvider.getContacts(
                c, c.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
            )
        } catch (e: Exception) {
            Log.w(TAG, "Kontakte: ${e.javaClass.simpleName}")
            ArrayList()
        }
        val favoriten = try {
            MyContactsContentProvider.getContacts(
                c, c.getMyContactsCursor(favoritesOnly = true, withPhoneNumbersOnly = true)
            )
                .map { it.id }.toHashSet()
        } catch (e: Exception) {
            emptySet()
        }
        alle.forEach { if (it.id in favoriten) it.starred = 1 }
        Contact.sorting = c.baseConfig.sorting
        Contact.startWithSurname = c.baseConfig.startNameWithSurname
        alle.sort()
        return alle
    }

    /** Privat: nur die Kontakte aus Rosenweg Kontakte (Quelle SMT_PRIVATE). Blockierend. */
    fun filtern(c: Context, kontakte: MutableList<Contact>) {
        if (!aktiv(c)) return
        kontakte.retainAll { it.source == SMT_PRIVATE }
    }

    enum class Zustand {
        /** Rosenweg Kontakte ist nicht installiert. */
        KEINE_APP,

        /** Rosenweg Kontakte da, aber (noch) keine Nextcloud-Adressbuecher abgeglichen. */
        NICHT_VERBUNDEN,

        /** Nextcloud-Konto da (die Liste ist leer, weil es keine Kontakte mit Nummer gibt). */
        VERBUNDEN,
    }

    /** Fuer den leeren Zustand. Blockierend (Abfrage im Adressbuch). */
    fun zustand(c: Context): Zustand {
        if (!kontakteAppDa(c)) return Zustand.KEINE_APP
        val verbunden = try {
            c.contentResolver.query(STATUS_URI, null, null, null, null)
                ?.use { it.moveToFirst() && it.getInt(0) == 1 } == true
        } catch (e: Exception) {
            // aeltere Rosenweg Kontakte (ohne eigene Ablage) oder fremde Signatur
            false
        }
        return if (verbunden) Zustand.VERBUNDEN else Zustand.NICHT_VERBUNDEN
    }

    fun kontakteAppDa(c: Context): Boolean = try {
        c.packageManager.getPackageInfo(KONTAKTE_APP, 0)
        true
    } catch (e: Exception) {
        false
    }

    /** Erklaerung fuer eine leere Kontaktliste auf dem privaten Handy. */
    fun leerText(z: Zustand): String = when (z) {
        Zustand.KEINE_APP -> "Hier erscheinen Ihre Kontakte aus der Rosenweg-Nextcloud – nicht das Telefonbuch " +
            "des Handys. Dafür braucht es die App Rosenweg Kontakte. Wählen per Nummer geht auch ohne."
        Zustand.NICHT_VERBUNDEN -> "Hier erscheinen Ihre Kontakte aus der Rosenweg-Nextcloud – nicht das " +
            "Telefonbuch des Handys. Öffnen Sie Rosenweg Kontakte und melden Sie sich dort an, dann sind sie auch hier."
        Zustand.VERBUNDEN -> "In Ihren Adressbüchern der Rosenweg-Nextcloud gibt es noch keine Kontakte mit " +
            "Telefonnummer. Das Telefonbuch des Handys wird hier nicht angezeigt."
    }

    /** Knopf unter dem Text. */
    fun leerKnopf(z: Zustand): String = when (z) {
        Zustand.KEINE_APP -> "Rosenweg Kontakte holen"
        Zustand.NICHT_VERBUNDEN -> "Rosenweg Kontakte öffnen"
        Zustand.VERBUNDEN -> "Neuer Kontakt"
    }

    /** Knopf ausfuehren. */
    fun leerAktion(a: Activity, z: Zustand) {
        try {
            when (z) {
                Zustand.KEINE_APP -> kontakteAppHolen(a)
                Zustand.NICHT_VERBUNDEN ->
                    a.packageManager.getLaunchIntentForPackage(KONTAKTE_APP)?.let { a.startActivity(it) }
                Zustand.VERBUNDEN -> a.startActivity(neuerKontakt(a))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Aktion: ${e.javaClass.simpleName}")
        }
    }

    /**
     * Rosenweg 1.14 (Entscheid Stefan 20.12.2026): Fuer eigene Kontakte zu Rosenweg Kontakte
     * auffordern. Play-Fassung: Play-Eintrag; sonst die Apps-Seite (Installation dort, danach
     * haelt der Rosenweg Updater die App aktuell).
     */
    fun kontakteAppHolen(a: Activity) {
        val ziel = if (PersoenlichesKonto.playFassung(a)) "market://details?id=$KONTAKTE_APP" else APPS_SEITE
        try {
            a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ziel)))
        } catch (e: Exception) {
            Log.w(TAG, "Rosenweg Kontakte holen: ${e.javaClass.simpleName}")
            val web = "https://play.google.com/store/apps/details?id=$KONTAKTE_APP"
            a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web)))
        }
    }

    /** Text der Aufforderung oben im Kontakte-Tab (privat, Rosenweg Kontakte fehlt). */
    const val HOLEN_TEXT =
        "Für Ihre eigenen Kontakte brauchen Sie die App Rosenweg Kontakte. Antippen zum Installieren."

    /**
     * Fehlt Rosenweg Kontakte? Dann Aufforderung statt Aktion (Neuer Kontakt, Stern auf einem
     * eigenen Kontakt). true = Aufforderung gezeigt, Aufrufer bricht ab.
     */
    fun auffordernFallsNoetig(a: Activity): Boolean {
        if (!aktiv(a) || kontakteAppDa(a)) return false
        androidx.appcompat.app.AlertDialog.Builder(a)
            .setTitle("Rosenweg Kontakte")
            .setMessage("Eigene Kontakte und ihre Favoriten verwaltet die App Rosenweg Kontakte. Jetzt installieren?")
            .setPositiveButton("Installieren") { _, _ -> kontakteAppHolen(a) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        return true
    }

    /**
     * Neuer Kontakt: auf privaten Handys direkt in Rosenweg Kontakte (speichert nur in die Nextcloud),
     * nicht in die Kontakte-App des Handys.
     */
    fun neuerKontakt(c: Context): Intent =
        nachRosenwegKontakte(c, Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI))

    /** Fuer "Nummer zu Kontakt hinzufuegen" u.ae.: privat in Rosenweg Kontakte lenken (falls installiert). */
    fun nachRosenwegKontakte(c: Context, i: Intent): Intent {
        if (aktiv(c) && kontakteAppDa(c)) i.`package` = KONTAKTE_APP
        return i
    }
}
