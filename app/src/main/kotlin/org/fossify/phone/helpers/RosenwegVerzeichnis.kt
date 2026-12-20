package org.fossify.phone.helpers

import android.app.Activity
import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.util.Base64
import android.util.Log
import androidx.appcompat.app.AlertDialog
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.contacts.Contact
import org.fossify.commons.models.contacts.Organization
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Rosenweg 1.14 (Plan telefon-app-ueberarbeitung, Abschnitt 3): Rosenweg-Verzeichnis (Bewohner mit
 * 3HHWWP, Dienste, Verwaltung) auf privaten Handys im Kontakte-Tab, Abschnitt "Rosenweg" oben.
 * Quelle: GET /api/telefon/kontakte der Anlage mit dem eigenen Zugang (HTTP-Basic), gleiche
 * Nummernsicht wie die geteilten Telefone. Kopie in filesDir, geladen wird nur bei neuer Version.
 * Geteilte Telefone: nicht hier - Rosenweg Geraet schreibt das Verzeichnis ins Adressbuch.
 */
// Netz und Dateien: ohne Ergebnis gilt "nichts Neues", die alte Kopie bleibt (wie NurNextcloud).
@Suppress("TooGenericExceptionCaught", "SwallowedException")
object RosenwegVerzeichnis {
    private const val TAG = "RosenwegVerzeichnis"
    private const val ANLAGE = "https://pbx.rosenweg4303.ch"
    private const val DATEI = "rosenweg_verzeichnis.json"
    private const val MIN_ABSTAND_MS = 10 * 60 * 1000L
    private const val VERBINDEN_MS = 8000
    private const val LESEN_MS = 15000
    private const val OK = 200

    /** Quelle der Eintraege (Contact.source); so erkennen Liste, Klick und Favoriten sie. */
    const val QUELLE = "rosenweg-verzeichnis"

    /** Ids weit weg von Adressbuch und Rosenweg Kontakte (die sind positiv). */
    private const val ID_BASIS = -1_000_000

    @Volatile private var zuletztGeholt = 0L

    fun aktiv(c: Context): Boolean = Betriebsart.privat(c) && PersoenlichesKonto.privatZugang(c) != null

    fun istRosenweg(k: Contact) = k.source == QUELLE

    /** Eintraege aus der Kopie (blockierend, schnell). Leer ohne Anmeldung. */
    fun kontakte(c: Context): ArrayList<Contact> {
        if (!aktiv(c)) return ArrayList()
        val text = try {
            File(c.filesDir, DATEI).takeIf { it.exists() }?.readText()
        } catch (e: java.io.IOException) {
            Log.i(TAG, "Kopie lesen: ${e.javaClass.simpleName}")
            null
        } ?: return ArrayList()
        return try {
            umwandeln(JSONObject(text).optJSONArray("kontakte") ?: JSONArray())
        } catch (e: org.json.JSONException) {
            Log.w(TAG, "Kopie kaputt", e)
            ArrayList()
        }
    }

    /**
     * Bei der Anlage nachsehen (blockierend, nicht im UI-Thread). true = neue Fassung gespeichert.
     * Hoechstens alle 10 Minuten, ausser [immer].
     */
    fun aktualisieren(c: Context, immer: Boolean = false): Boolean {
        if (!aktiv(c)) return false
        val jetzt = System.currentTimeMillis()
        if (!immer && jetzt - zuletztGeholt < MIN_ABSTAND_MS) return false
        zuletztGeholt = jetzt
        val zugang = PersoenlichesKonto.privatZugang(c) ?: return false
        val datei = File(c.filesDir, DATEI)
        val alteVersion = try {
            if (datei.exists()) JSONObject(datei.readText()).optString("version") else ""
        } catch (e: Exception) {
            ""
        }
        val url = "$ANLAGE/api/telefon/kontakte" + if (alteVersion.isNotEmpty()) "?version=$alteVersion" else ""
        val v = URL(url).openConnection() as HttpURLConnection
        return try {
            v.connectTimeout = VERBINDEN_MS
            v.readTimeout = LESEN_MS
            v.setRequestProperty("Accept", "application/json")
            val basic = Base64.encodeToString("${zugang.first}:${zugang.second}".toByteArray(), Base64.NO_WRAP)
            v.setRequestProperty("Authorization", "Basic $basic")
            // 304 = unveraendert (ETag/version), sonst Fehler: alte Kopie bleibt
            val text = if (v.responseCode == OK) v.inputStream.bufferedReader().use { it.readText() } else null
            val neu = text?.let { JSONObject(it) }
                ?.takeIf { !it.optBoolean("unveraendert") && it.optJSONArray("kontakte") != null }
            if (neu == null) {
                Log.i(TAG, "Verzeichnis: ${v.responseCode}")
                false
            } else {
                val tmp = File(c.filesDir, "$DATEI.neu")
                tmp.writeText(text)
                tmp.renameTo(datei)
            }
        } catch (e: Exception) {
            Log.i(TAG, "Verzeichnis: ${e.javaClass.simpleName}")
            false
        } finally {
            v.disconnect()
        }
    }

    /** Beim Abmelden: Kopie weg (gehoert zur angemeldeten Person). */
    fun vergessen(c: Context) {
        File(c.filesDir, DATEI).delete()
        zuletztGeholt = 0L
    }

    private fun umwandeln(liste: JSONArray): ArrayList<Contact> {
        val aus = ArrayList<Contact>()
        for (i in 0 until liste.length()) {
            val k = liste.optJSONObject(i)
            val nummern = k?.let { nummern(it.optJSONArray("nummern") ?: JSONArray()) }.orEmpty()
            if (k == null || nummern.isEmpty()) continue
            val name = k.optString("name").trim()
            val org = k.optString("org").trim()
            val id = ID_BASIS - i
            aus.add(
                Contact(
                    id = id, contactId = id, firstName = name.ifEmpty { org },
                    phoneNumbers = ArrayList(nummern), source = QUELLE, organization = Organization(org, ""),
                )
            )
        }
        aus.sort()
        return aus
    }

    private fun nummern(n: JSONArray): List<PhoneNumber> = (0 until n.length()).mapNotNull { j ->
        val e = n.optJSONObject(j)
        val nr = e?.optString("nummer")?.trim().orEmpty()
        if (nr.isEmpty()) return@mapNotNull null
        val typ = e?.optString("typ").orEmpty()
        val label = if (typ == "rosenweg") "Rosenweg" else typ
        PhoneNumber(nr, Phone.TYPE_CUSTOM, label, nr.filter { it.isDigit() || it == '+' }, j == 0)
    }

    /** Details eines Eintrags (es gibt keine Kontakt-App dafuer): Name, Nummern, Anrufen. */
    fun zeigen(a: Activity, k: Contact, anrufen: (String) -> Unit) {
        val nummern = k.phoneNumbers.map { it.value }
        val zeilen = k.phoneNumbers.map { "${it.label}: ${it.value}" }.toTypedArray()
        AlertDialog.Builder(a)
            .setTitle(k.getNameToDisplay())
            .setItems(zeilen) { _, i -> anrufen(nummern[i]) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
