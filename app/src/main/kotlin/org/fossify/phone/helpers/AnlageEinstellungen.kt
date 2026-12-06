package org.fossify.phone.helpers

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * Rosenweg (Regel 7): die Einstellungen von Rosenweg Telefon gehoeren der Person
 * und liegen auf der Telefonanlage (/api/telefon/einstellungen).
 *
 * Der Weg fuehrt ueber die Geraete-App (AnlageProvider.call, nur Rosenweg-Signatur),
 * die mit der Sitzung der angemeldeten Person fragt. Ohne Geraete-App oder ohne
 * Anmeldung passiert nichts. Logik wie ch.rosenweg4303.cloud.Einstellungen:
 * - beim Start: ist die Fassung auf der Anlage neuer, wird sie uebernommen, sonst
 *   die hiesige hochgeladen (es gilt die zuletzt geaenderte Fassung);
 * - jede Aenderung geht kurz danach hoch;
 * - Geraetebezogenes bleibt auf dem Geraet.
 *
 * Grundsatz (Stefan 6.12.2026): ALLE Einstellungen gehoeren ins Backend, auch solche, die
 * nicht in den Prefs der App liegen. Darum geht die Sperrliste (gesperrte Nummern) mit: sie
 * liegt in Android selbst (BlockedNumberContract), blieb sonst am geteilten Telefon fuer die
 * naechste Person stehen und fehlte der Person am naechsten Telefon. Sie reist als Menge
 * [SPERRLISTE] in denselben Werten mit; beim Abmelden wird sie am Telefon geleert.
 *
 * Dauert der Abgleich laenger als einen Augenblick, zeigt [abgleichenMitAnzeige] solange einen
 * Wartebildschirm im Aussehen des Anmeldeschirms.
 */
object AnlageEinstellungen {
    private const val TAG = "AnlageEinstellungen"
    private val ANLAGE = Uri.parse("content://${AnlageVerlauf.AUTHORITY}")
    private const val STAND = "rosenweg_anlage_einstellungen"
    private const val LOKAL_GEAENDERT = "lokal_geaendert"
    private const val VERZOEGERUNG_MS = 3000L
    /** Schluessel der Sperrliste in den Werten auf der Anlage (keine Pref der App). */
    const val SPERRLISTE = "rosenweg_gesperrte_nummern"
    /** Ab wann der Wartebildschirm erscheint, und wie lange er hoechstens steht. */
    private const val ANZEIGE_NACH_MS = 350L
    private const val ANZEIGE_HOECHSTENS_MS = 10_000L

    private val hand = Handler(Looper.getMainLooper())
    private var hoerer: SharedPreferences.OnSharedPreferenceChangeListener? = null // stark halten
    @Volatile private var uebernehmeGerade = false
    private var sperrBeobachter: android.database.ContentObserver? = null
    private var sendeLauf: Runnable? = null

    private val GERAET = listOf(
        "widget", "last_", "_last", "app_run_count", "was_", "tree_uri", "sd_card", "otg",
        "internal_storage", "folder", "path", "uri", "app_id", "first_", "initial", "version",
        "sideload", "rate", "donat", "hint", "shown", "_count", "password", "pin", "token", "secret",
        "sim", "contact_source", // SIM-Zuordnung und Kontaktkonten gehoeren zum Geraet
        "speed_dial", // 1.14: Kurzwahl reist mit den Favoriten ueber die Nextcloud (FavoritenAbgleich)
    )

    fun istGeraetebezogen(schluessel: String): Boolean {
        val k = schluessel.lowercase()
        return GERAET.any { k.contains(it) }
    }

    /** Beim Start aufrufen. [uebernommen] laeuft auf dem Haupt-Thread (z.B. recreate()). */
    fun abgleichen(ctx: Context, uebernommen: (() -> Unit)? = null) = abgleichen(ctx, uebernommen, null)

    /** [fertig] laeuft immer auf dem Haupt-Thread, sobald der Abgleich durch ist (auch nach Fehlern). */
    private fun abgleichen(ctx: Context, uebernommen: (() -> Unit)?, fertig: ((Boolean) -> Unit)?) {
        val app = ctx.applicationContext
        val prefs = app.getSharedPreferences("Prefs", Context.MODE_PRIVATE)
        beobachten(app, prefs)
        Thread {
            var neu = false
            try {
                neu = holen(app, prefs)
            } catch (e: Exception) {
                Log.w(TAG, "Abgleich: $e")
            }
            hand.post {
                fertig?.invoke(neu)
                if (neu) uebernommen?.invoke()
            }
        }.start()
    }

    /**
     * Wie [abgleichen], aber sichtbar: ist der Abgleich nach einem Augenblick nicht fertig, liegt
     * solange ein Wartebildschirm (Aussehen des Anmeldeschirms) ueber der App - niemand bedient
     * die App mit den Einstellungen der vorherigen Person oder mit einem halben Stand.
     * Ohne Rosenweg Geraet (privates Handy) gibt es nichts abzugleichen und keine Anzeige.
     */
    fun abgleichenMitAnzeige(a: android.app.Activity, uebernommen: (() -> Unit)? = null) {
        if (!Betriebsart.geteilt(a)) {
            abgleichen(a, uebernommen)
            return
        }
        var dialog: android.app.Dialog? = null
        var durch = false
        val zeigen = Runnable {
            if (durch || a.isFinishing || a.isDestroyed) return@Runnable
            dialog = warteschirm(a).also { runCatching { it.show() } }
        }
        val schliessen = Runnable {
            durch = true
            hand.removeCallbacks(zeigen)
            runCatching { dialog?.dismiss() }
            dialog = null
        }
        hand.postDelayed(zeigen, ANZEIGE_NACH_MS)
        hand.postDelayed(schliessen, ANZEIGE_HOECHSTENS_MS)   // Anlage haengt: App trotzdem freigeben
        abgleichen(a, uebernommen) {
            hand.removeCallbacks(schliessen)
            schliessen.run()
        }
    }

    private fun warteschirm(a: android.app.Activity): android.app.Dialog {
        val o = ch.rosenweg4303.anmeldeschirm.AnmeldeOberflaeche
        val blau = android.graphics.Color.parseColor(ch.rosenweg4303.anmeldeschirm.AnmeldeOberflaeche.BLAU)
        val spalte = android.widget.LinearLayout(a).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setBackgroundColor(blau)
            val r = o.dp(a, 32f)
            setPadding(r, r, r, r)
            addView(o.logo(a), android.widget.LinearLayout.LayoutParams(o.dp(a, 120f), o.dp(a, 120f)))
            addView(o.text(a, 22f, android.graphics.Color.WHITE, true).apply {
                text = "Rosenweg Telefon"
                gravity = android.view.Gravity.CENTER
                setPadding(0, o.dp(a, 20f), 0, o.dp(a, 12f))
            })
            val zeile = o.schrittZeile(a, "Deine Einstellungen werden geladen")
            o.schrittStand(zeile, ch.rosenweg4303.anmeldeschirm.AnmeldeOberflaeche.LAEUFT, null)
            addView(zeile, android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return android.app.Dialog(a, android.R.style.Theme_Material_NoActionBar_Fullscreen).apply {
            setContentView(spalte)
            setCancelable(false)
            window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(blau))
        }
    }

    private fun stand(ctx: Context) = ctx.getSharedPreferences(STAND, Context.MODE_PRIVATE)

    /** null: keine Geraete-App, keine Anmeldung oder Fehler */
    private fun rufen(ctx: Context, methode: String, extras: Bundle?): Bundle? = try {
        ctx.contentResolver.call(ANLAGE, methode, ctx.packageName, extras)
            ?.takeIf { !it.containsKey("fehler") && !it.isEmpty }
    } catch (e: Exception) { // SecurityException / IllegalArgumentException ohne Geraete-App
        Log.i(TAG, "$methode: $e")
        null
    }

    private fun holen(ctx: Context, prefs: SharedPreferences): Boolean {
        val b = rufen(ctx, "einstellungen_holen", null) ?: return false
        val oben = b.getLong("geaendert", 0L)
        val lokal = stand(ctx).getLong(LOKAL_GEAENDERT, 0L)
        if (oben <= lokal || oben == 0L) {
            if (oben < lokal || oben == 0L) senden(ctx, prefs)
            return false
        }
        val werte = JSONObject(b.getString("werte") ?: "{}")
        uebernehmen(prefs, werte)
        val gesperrt = werte.optJSONObject(SPERRLISTE)?.optJSONArray("v")
        sperrlisteSetzen(ctx, if (gesperrt == null) emptySet() else (0 until gesperrt.length()).map { gesperrt.getString(it) }.toSet())
        stand(ctx).edit().putLong(LOKAL_GEAENDERT, oben).apply()
        Log.i(TAG, "Einstellungen von der Anlage uebernommen")
        return true
    }

    private fun uebernehmen(prefs: SharedPreferences, werte: JSONObject) {
        uebernehmeGerade = true
        try {
            val e = prefs.edit()
            prefs.all.keys.filter { !istGeraetebezogen(it) && !werte.has(it) }.forEach { e.remove(it) }
            for (k in werte.keys()) {
                if (istGeraetebezogen(k) || k == SPERRLISTE) continue
                val w = werte.getJSONObject(k)
                when (w.getString("t")) {
                    "b" -> e.putBoolean(k, w.getBoolean("v"))
                    "i" -> e.putInt(k, w.getInt("v"))
                    "l" -> e.putLong(k, w.getLong("v"))
                    "f" -> e.putFloat(k, w.getDouble("v").toFloat())
                    "s" -> e.putString(k, w.getString("v"))
                    "m" -> {
                        val a = w.getJSONArray("v")
                        e.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet())
                    }
                }
            }
            e.commit()
        } finally {
            uebernehmeGerade = false
        }
    }

    // ─── Sperrliste (gesperrte Nummern, liegt in Android) ─────────────────────

    private fun sperrlisteLesen(ctx: Context): Set<String>? = try {
        val l = LinkedHashSet<String>()
        ctx.contentResolver.query(
            android.provider.BlockedNumberContract.BlockedNumbers.CONTENT_URI,
            arrayOf(android.provider.BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER), null, null, null
        )?.use { c -> while (c.moveToNext()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { l.add(it) } }
        l
    } catch (e: Exception) {   // nicht Standard-Telefon-App (privates Handy): keine Sperrliste
        null
    }

    /** Sperrliste des Telefons genau auf [soll] bringen. */
    private fun sperrlisteSetzen(ctx: Context, soll: Set<String>) {
        val ist = sperrlisteLesen(ctx) ?: return
        val uri = android.provider.BlockedNumberContract.BlockedNumbers.CONTENT_URI
        val spalte = android.provider.BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER
        uebernehmeGerade = true
        try {
            for (n in ist - soll) ctx.contentResolver.delete(uri, "$spalte = ?", arrayOf(n))
            for (n in soll - ist) {
                ctx.contentResolver.insert(uri, android.content.ContentValues().apply { put(spalte, n) })
            }
            if (ist != soll) Log.i(TAG, "Sperrliste: ${soll.size} Nummern (vorher ${ist.size})")
        } catch (e: Exception) {
            Log.w(TAG, "Sperrliste setzen: ${e.javaClass.simpleName}")
        } finally {
            // der Beobachter meldet die eigenen Aenderungen leicht verzoegert
            hand.postDelayed({ uebernehmeGerade = false }, 1000)
        }
    }

    /** Beim Abmelden: die Sperrliste gehoert der Person und bleibt nicht am geteilten Telefon. */
    fun sperrlisteLeeren(ctx: Context) {
        val app = ctx.applicationContext
        uebernehmeGerade = true                 // kein Hochladen der geleerten Liste
        sendeLauf?.let { hand.removeCallbacks(it) }
        stand(app).edit().remove(LOKAL_GEAENDERT).apply()
        Thread { sperrlisteSetzen(app, emptySet()) }.start()
    }

    private fun beobachten(ctx: Context, prefs: SharedPreferences) {
        if (hoerer != null) return
        val senden = Runnable { Thread { senden(ctx, prefs) }.start() }
        sendeLauf = senden
        hoerer = SharedPreferences.OnSharedPreferenceChangeListener { _, k ->
            if (uebernehmeGerade || k == null || istGeraetebezogen(k)) return@OnSharedPreferenceChangeListener
            stand(ctx).edit().putLong(LOKAL_GEAENDERT, System.currentTimeMillis()).apply()
            hand.removeCallbacks(senden)
            hand.postDelayed(senden, VERZOEGERUNG_MS)
        }
        prefs.registerOnSharedPreferenceChangeListener(hoerer)
        if (sperrBeobachter == null) {
            try {
                val b = object : android.database.ContentObserver(hand) {
                    override fun onChange(selbst: Boolean) {
                        if (uebernehmeGerade) return
                        stand(ctx).edit().putLong(LOKAL_GEAENDERT, System.currentTimeMillis()).apply()
                        hand.removeCallbacks(senden)
                        hand.postDelayed(senden, VERZOEGERUNG_MS)
                    }
                }
                ctx.contentResolver.registerContentObserver(
                    android.provider.BlockedNumberContract.BlockedNumbers.CONTENT_URI, true, b)
                sperrBeobachter = b
            } catch (e: Exception) {
                Log.i(TAG, "Sperrliste beobachten: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun senden(ctx: Context, prefs: SharedPreferences) {
        var geaendert = stand(ctx).getLong(LOKAL_GEAENDERT, 0L)
        if (geaendert == 0L) {
            geaendert = System.currentTimeMillis()
            stand(ctx).edit().putLong(LOKAL_GEAENDERT, geaendert).apply()
        }
        val werte = JSONObject()
        for ((k, v) in prefs.all) {
            if (istGeraetebezogen(k) || v == null) continue
            werte.put(k, when (v) {
                is Boolean -> JSONObject().put("t", "b").put("v", v)
                is Int -> JSONObject().put("t", "i").put("v", v)
                is Long -> JSONObject().put("t", "l").put("v", v)
                is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                is String -> JSONObject().put("t", "s").put("v", v)
                is Set<*> -> JSONObject().put("t", "m").put("v", JSONArray(v.map { it.toString() }))
                else -> continue
            })
        }
        sperrlisteLesen(ctx)?.let { werte.put(SPERRLISTE, JSONObject().put("t", "m").put("v", JSONArray(it.toList()))) }
        val b = rufen(ctx, "einstellungen_senden", Bundle().apply {
            putLong("geaendert", geaendert)
            putString("werte", werte.toString())
        })
        if (b == null) Log.w(TAG, "Senden fehlgeschlagen, naechste Aenderung oder naechster Start versucht es wieder")
    }
}
