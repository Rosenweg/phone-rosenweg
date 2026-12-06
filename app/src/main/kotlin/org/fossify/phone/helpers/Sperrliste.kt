package org.fossify.phone.helpers

import android.content.ContentValues
import android.content.Context
import android.provider.BlockedNumberContract.BlockedNumbers
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * Rosenweg (Stefan 6.12.2026): die gesperrten Nummern gehoeren der Person, nicht dem geteilten
 * Telefon. Sie liegen in Android selbst (BlockedNumberContract) und reisen als Menge
 * [SCHLUESSEL] in den Einstellungen auf der Anlage mit (siehe [AnlageEinstellungen]).
 * Lesen und Schreiben darf nur die Standard-Telefon-App - auf privaten Handys ist Rosenweg
 * Telefon das nicht, dort gibt es hier nichts zu tun ([lesen] liefert null).
 */
object Sperrliste {
    private const val TAG = "RosenwegSperrliste"

    /** Schluessel in den Werten auf der Anlage (keine Pref der App). */
    const val SCHLUESSEL = "rosenweg_gesperrte_nummern"

    fun lesen(ctx: Context): Set<String>? = try {
        val nummern = LinkedHashSet<String>()
        val zeiger = ctx.contentResolver.query(
            BlockedNumbers.CONTENT_URI, arrayOf(BlockedNumbers.COLUMN_ORIGINAL_NUMBER), null, null, null
        )
        zeiger?.use { c ->
            while (c.moveToNext()) nummern.add(c.getString(0).orEmpty())
        }
        nummern.filterTo(LinkedHashSet()) { it.isNotBlank() }
    } catch (e: SecurityException) {
        Log.i(TAG, "keine Sperrliste (nicht Standard-Telefon-App): $e")
        null
    } catch (e: UnsupportedOperationException) {
        Log.i(TAG, "keine Sperrliste auf diesem Geraet: $e")
        null
    }

    /** Sperrliste des Telefons genau auf [soll] bringen. */
    fun setzen(ctx: Context, soll: Set<String>) {
        val ist = lesen(ctx) ?: return
        val spalte = BlockedNumbers.COLUMN_ORIGINAL_NUMBER
        try {
            for (n in ist - soll) ctx.contentResolver.delete(BlockedNumbers.CONTENT_URI, "$spalte = ?", arrayOf(n))
            for (n in soll - ist) {
                ctx.contentResolver.insert(BlockedNumbers.CONTENT_URI, ContentValues().apply { put(spalte, n) })
            }
            if (ist != soll) Log.i(TAG, "${soll.size} Nummern gesperrt (vorher ${ist.size})")
        } catch (e: SecurityException) {
            Log.w(TAG, "setzen: $e")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "setzen: $e")
        }
    }

    /** Sperrliste aus den Werten der Anlage; fehlt der Eintrag, ist sie leer. */
    fun ausWerten(werte: JSONObject): Set<String> {
        val a = werte.optJSONObject(SCHLUESSEL)?.optJSONArray("v") ?: return emptySet()
        return (0 until a.length()).map { a.getString(it) }.toSet()
    }

    /** Sperrliste des Telefons in die Werte fuer die Anlage legen. */
    fun inWerte(ctx: Context, werte: JSONObject) {
        val nummern = lesen(ctx) ?: return
        werte.put(SCHLUESSEL, JSONObject().put("t", "m").put("v", JSONArray(nummern.toList())))
    }
}
