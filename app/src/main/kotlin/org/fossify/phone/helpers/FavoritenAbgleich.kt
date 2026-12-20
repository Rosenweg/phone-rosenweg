package org.fossify.phone.helpers

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.util.Log
import ch.rosenweg4303.cloud.Ablage
import ch.rosenweg4303.cloud.Hochladen
import ch.rosenweg4303.cloud.NextcloudFehler
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.contacts.Contact
import org.fossify.phone.extensions.config
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Rosenweg 1.14 (Entscheid Stefan 20.12.2026): Favoriten gehoeren der Person und liegen in ihrer
 * Nextcloud - auf jedem Telefon gleich, auch auf geteilten.
 *
 * - Eigene Kontakte (Nextcloud): der Stern im vCard (X-ROSENWEG-FAVORIT). Privat setzt ihn Rosenweg
 *   Kontakte ueber seinen Provider (call "favorit_setzen"), geteilt das Android-Adressbuch (STARRED),
 *   das Rosenweg Kontakte mit der Nextcloud abgleicht.
 * - Rosenweg-Nummern (Verzeichnis der Anlage) und die Kurzwahl: eigene Datei
 *   Persönlich/.rosenweg/ch.rosenweg4303.phone.favoriten.json. Es gilt die zuletzt geaenderte
 *   Fassung. Die Anlage gleicht diese Schluessel nicht mehr ab (AnlageEinstellungen).
 */
@Suppress("TooGenericExceptionCaught", "TooManyFunctions")
object FavoritenAbgleich {
    private const val TAG = "RosenwegFavoriten"
    private const val PREFS = "rosenweg_favoriten"
    private const val LISTE = "liste"
    private const val GEAENDERT = "geaendert"
    private const val VERZOEGERUNG_MS = 3000L
    private const val NICHT_GEFUNDEN = 404
    private const val KONTAKTE_PROVIDER = "content://ch.rosenweg4303.commons.contactsprovider"

    /** Kontoname des Rosenweg-Verzeichnisses im Adressbuch geteilter Telefone (Rosenweg Geraet). */
    private const val GERAET_KONTO = "Rosenweg"

    private val hand = Handler(Looper.getMainLooper())
    private var hoerer: SharedPreferences.OnSharedPreferenceChangeListener? = null // stark halten
    /** Zuletzt aus der Nextcloud uebernommene Kurzwahl: deren Meldung im Hoerer ist keine Aenderung. */
    @Volatile private var kurzwahlUebernommen: String? = null

    data class Eintrag(val nummer: String, val name: String)

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun datei(c: Context) = "${Hochladen.PERSOENLICH}/.rosenweg/${c.packageName}.favoriten.json"

    private fun norm(n: String) = n.filter { it.isDigit() || it == '+' }

    /** Rosenweg-Nummer (kein eigener Kontakt)? Privat: Verzeichnis der App; geteilt: Konto von Rosenweg Geraet. */
    fun istRosenwegNummer(c: Context, k: Contact) =
        RosenwegVerzeichnis.istRosenweg(k) || (Betriebsart.geteilt(c) && k.source == GERAET_KONTO)

    fun liste(c: Context): List<Eintrag> = try {
        val a = JSONArray(prefs(c).getString(LISTE, "[]"))
        (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)
                ?.let { Eintrag(it.optString("nummer"), it.optString("name")) }
                ?.takeIf { it.nummer.isNotEmpty() }
        }
    } catch (e: org.json.JSONException) {
        Log.w(TAG, "Liste kaputt", e)
        emptyList()
    }

    fun istFavorit(c: Context, k: Contact): Boolean =
        if (istRosenwegNummer(c, k)) {
            val n = k.phoneNumbers.map { norm(it.value) }.toSet()
            liste(c).any { norm(it.nummer) in n }
        } else {
            k.starred == 1
        }

    /**
     * Stern umschalten. [fertig] auf dem UI-Thread, wenn sich etwas geaendert hat (Listen neu laden).
     * Privat ohne Rosenweg Kontakte: Aufforderung zur Installation (eigene Kontakte).
     */
    fun umschalten(a: Activity, k: Contact, fertig: () -> Unit) {
        val neu = !istFavorit(a, k)
        if (istRosenwegNummer(a, k)) {
            val nummer = k.phoneNumbers.firstOrNull()?.value ?: return
            val ohne = liste(a).filterNot { e -> k.phoneNumbers.any { norm(it.value) == norm(e.nummer) } }
            speichern(a, if (neu) ohne + Eintrag(nummer, k.getNameToDisplay()) else ohne)
            fertig()
            return
        }
        if (Betriebsart.privat(a) && NurNextcloud.auffordernFallsNoetig(a)) return
        val app = a.applicationContext
        Thread {
            val ok = if (Betriebsart.privat(app)) sternPrivat(app, k, neu) else sternGeteilt(app, k, neu)
            if (ok) a.runOnUiThread(fertig)
        }.start()
    }

    private fun sternPrivat(c: Context, k: Contact, neu: Boolean): Boolean = try {
        val extras = Bundle().apply { putBoolean("favorit", neu) }
        c.contentResolver.call(Uri.parse(KONTAKTE_PROVIDER), "favorit_setzen", k.rawId.toString(), extras)
            ?.getBoolean("ok") == true
    } catch (e: Exception) {
        // aeltere Rosenweg Kontakte ohne favorit_setzen
        Log.w(TAG, "Stern in Rosenweg Kontakte: ${e.javaClass.simpleName}")
        false
    }

    private fun sternGeteilt(c: Context, k: Contact, neu: Boolean): Boolean = try {
        val v = ContentValues().apply { put(ContactsContract.Contacts.STARRED, if (neu) 1 else 0) }
        val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, k.contactId.toString())
        c.contentResolver.update(uri, v, null, null) > 0
    } catch (e: Exception) {
        Log.w(TAG, "Stern im Adressbuch: ${e.javaClass.simpleName}")
        false
    }

    /** Favoriten-Tab: Rosenweg-Nummern der Liste als Eintraege (Name aus [bekannte], sonst gespeichert). */
    fun rosenwegFavoriten(c: Context, bekannte: List<Contact>): List<Contact> =
        liste(c).mapIndexed { i, e ->
            bekannte.firstOrNull { k -> istRosenwegNummer(c, k) && hatNummer(k, e.nummer) }
                ?.copy(starred = 1)
                ?: Contact(
                    id = -2_000_000 - i, contactId = -2_000_000 - i, firstName = e.name.ifEmpty { e.nummer },
                    phoneNumbers = arrayListOf(
                        PhoneNumber(e.nummer, Phone.TYPE_CUSTOM, "Rosenweg", norm(e.nummer), true)
                    ),
                    source = RosenwegVerzeichnis.QUELLE, starred = 1,
                )
        }

    private fun hatNummer(k: Contact, nummer: String) = k.phoneNumbers.any { norm(it.value) == norm(nummer) }

    private fun speichern(c: Context, l: List<Eintrag>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("nummer", it.nummer).put("name", it.name)) }
        prefs(c).edit().putString(LISTE, a.toString()).putLong(GEAENDERT, System.currentTimeMillis()).apply()
        spaeterSenden(c)
    }

    private val senden = Runnable { }
    private fun spaeterSenden(c: Context) {
        val app = c.applicationContext
        hand.removeCallbacksAndMessages(senden)
        val wann = android.os.SystemClock.uptimeMillis() + VERZOEGERUNG_MS
        hand.postAtTime({ Thread { hochladen(app) }.start() }, senden, wann)
    }

    /**
     * Beim Start und nach dem Anmelden: mit der Nextcloud abgleichen. [uebernommen] auf dem
     * UI-Thread, wenn die Fassung aus der Nextcloud uebernommen wurde.
     */
    fun abgleichen(c: Context, uebernommen: (() -> Unit)? = null) {
        val app = c.applicationContext
        kurzwahlBeobachten(app)
        Thread {
            try {
                if (holen(app) && uebernommen != null) hand.post(uebernommen)
            } catch (e: Exception) {
                Log.w(TAG, "Abgleich: ${e.javaClass.simpleName}")
            }
        }.start()
    }

    /** Kurzwahl (Fossify "speed_dial" in Prefs) reist mit: Aenderung merken und hochladen. */
    private fun kurzwahlBeobachten(app: Context) {
        if (hoerer != null) return
        hoerer = SharedPreferences.OnSharedPreferenceChangeListener { p, k ->
            if (k != SPEED_DIAL || p.getString(k, null) == kurzwahlUebernommen) return@OnSharedPreferenceChangeListener
            prefs(app).edit().putLong(GEAENDERT, System.currentTimeMillis()).apply()
            spaeterSenden(app)
        }
        app.getSharedPreferences("Prefs", Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(hoerer)
    }

    /** @return true, wenn die Fassung aus der Nextcloud uebernommen wurde */
    private fun holen(c: Context): Boolean {
        val dav = Ablage.webDav(c) ?: return false
        val tmp = File(c.cacheDir, "rosenweg-favoriten.json")
        try {
            dav.herunterladen(datei(c), tmp)
        } catch (e: NextcloudFehler) {
            if (e.code == NICHT_GEFUNDEN) {
                if (prefs(c).getLong(GEAENDERT, 0L) > 0L || c.config.speedDial.isNotEmpty()) hochladen(c)
                return false
            }
            throw e
        }
        val j = JSONObject(tmp.readText())
        tmp.delete()
        val oben = j.optLong(GEAENDERT, 0L)
        val lokal = prefs(c).getLong(GEAENDERT, 0L)
        if (oben <= lokal) {
            if (oben < lokal) hochladen(c)
            return false
        }
        prefs(c).edit().putString(LISTE, (j.optJSONArray("favoriten") ?: JSONArray()).toString())
            .putLong(GEAENDERT, oben).commit()
        if (j.has("kurzwahl")) {
            kurzwahlUebernommen = j.optString("kurzwahl")
            c.config.speedDial = j.optString("kurzwahl")
        }
        Log.i(TAG, "Favoriten aus der Nextcloud uebernommen")
        return true
    }

    private fun hochladen(c: Context) {
        try {
            val dav = Ablage.webDav(c) ?: return
            var geaendert = prefs(c).getLong(GEAENDERT, 0L)
            if (geaendert == 0L) {
                geaendert = System.currentTimeMillis()
                prefs(c).edit().putLong(GEAENDERT, geaendert).apply()
            }
            val inhalt = JSONObject()
                .put("app", c.packageName)
                .put(GEAENDERT, geaendert)
                .put("favoriten", JSONArray(prefs(c).getString(LISTE, "[]")))
                .put("kurzwahl", c.config.speedDial)
                .toString(1).toByteArray()
            val pfad = datei(c)
            dav.ordnerSicherstellen(pfad.substringBeforeLast('/'))
            dav.hochladen(pfad, { inhalt.inputStream() }, inhalt.size.toLong(), "application/json")
        } catch (e: Exception) {
            Log.w(TAG, "Hochladen: ${e.javaClass.simpleName}") // naechste Aenderung/naechster Start
        }
    }
}
