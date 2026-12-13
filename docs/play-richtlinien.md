# Rosenweg Telefon und die Google-Play-Richtlinien

Stand: 12.12.2026. Regel (Stefan): alles muss die Prüfung von Google Play bestehen. Heute gibt es
Rosenweg Telefon nicht im Play Store; diese Liste ist die Vorlage für den Tag, an dem es dort
erscheint, und für jede Änderung an Berechtigungen. Vorbild: `clock-rosenweg/docs/play-richtlinien.md`.

Die Angaben zu Play-Regeln hier sind **nicht** frisch an den offiziellen Seiten geprüft. Vor dem
Einreichen die Seiten lesen, mindestens:

- Anrufprotokoll und SMS: <https://support.google.com/googleplay/android-developer/answer/10208820>
- Typen von Vordergrund-Diensten: <https://developer.android.com/develop/background-work/services/fgs/service-types>
- Play-Erklärung der Vordergrund-Dienste: <https://support.google.com/googleplay/android-developer/answer/13392821>
- Vollbild-Benachrichtigungen ab Android 14: <https://source.android.com/docs/core/permissions/fsi-limits>
- Genaue Wecker: <https://developer.android.com/develop/background-work/services/alarms/schedule>

## Zwei Fassungen aus einem Quellcode

| | foss | gplay (Play Store) |
|---|---|---|
| Wer | geteilte Telefone (Katalog der Anlage) und eigene Handys (APK von /apps) | eigene Handys aus dem Play Store |
| Betriebsart | geteilt, wenn Rosenweg Gerät da ist, sonst privat | **immer privat** (`PersoenlichesKonto.playFassung`, `Receiver.telecomErlaubt`) |
| Telefon-Integration | auf geteilten Telefonen voll (Standard-Telefon-App, Anrufkonto, Adressbuch) | keine |
| Rosenweg Updater | ja | nein (`REQUEST_INSTALL_PACKAGES` gibt es nicht) |

Google prüft das **Manifest** der hochgeladenen Datei, nicht das Verhalten zur Laufzeit. Darum
streicht `app/src/gplay/AndroidManifest.xml` mit `tools:node="remove"` alles, was nur die
geteilten Telefone brauchen. An der Funktion auf dem privaten Handy ändert das nichts: diese
Teile schaltet die foss-Fassung dort ohnehin ab.

| Gestrichen in gplay | Warum |
|---|---|
| `READ_CALL_LOG`, `WRITE_CALL_LOG` | Play erlaubt sie nur der Standard-Telefon-App; privat ist Rosenweg Telefon das bewusst nicht |
| `READ_CONTACTS`, `WRITE_CONTACTS`, `READ_SYNC_SETTINGS` | Kontakte kommen privat nur aus Rosenweg Kontakte (Signatur-Recht `ch.rosenweg4303.permission.KONTAKTE`) |
| `CALL_PHONE`, `CALL_PRIVILEGED`, `ANSWER_PHONE_CALLS`, `READ_PHONE_STATE`, `CONFIGURE_PHONE_ACCOUNT` | Mobilfunk-Telefonie und Anrufkonto nur auf geteilten Telefonen; Notrufe öffnen die Telefon-App des Handys per „Wählen“ (ohne Recht) |
| `REQUEST_INSTALL_PACKAGES` | Selbst-Installation ist in Play verboten; Updater ausgeschlossen (`build.gradle.kts`) |
| Aliase `DialpadActivity.System`, `DialerActivity.System`, `MainActivity.Anrufliste` | DIAL/CALL/tel:-Eingänge = Rolle Standard-Telefon-App |
| `CallService`, `SimpleCallScreeningService`, `SipConnectionService` | Telecom (Anruffenster des Systems, Anrufsperre, Anrufkonto) |
| `RosenwegSipEmpfaenger` | Meldungen von Rosenweg Gerät (geteilte Telefone) |

## Was bleibt und zu erklären ist

| Berechtigung / Baustein | Wofür | Play |
|---|---|---|
| Vordergrunddienst `RegisterService`, Typ `microphone\|phoneCall` (`FOREGROUND_SERVICE_PHONE_CALL`, `FOREGROUND_SERVICE_MICROPHONE`) | Registrierung an der Anlage halten, damit Rosenweg-Anrufe ankommen; Gespräch mit Mikrofon | in der Play Console erklären, mit Video (Anruf auf die Rosenweg-Nummer bei geschlossener App kommt an) |
| `MANAGE_OWN_CALLS` | Android 14+ verlangt es für den Typ `phoneCall`, wenn die App nicht Standard-Telefon-App ist | normales Recht |
| `USE_FULL_SCREEN_INTENT` | eingehender Rosenweg-Anruf als Vollbild über dem Sperrbildschirm | ab Android 14 nur für Anruf- und Wecker-Apps: in der Play Console „Anrufe“ wählen |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | sonst beendet Android die Registrierung, Anrufe gehen verloren | für VoIP-Apps zulässig, begründen |
| `SCHEDULE_EXACT_ALARM` | Sipdroid erneuert die Registrierung per `setExactAndAllowWhileIdle` | **offen:** prüfen, ob es ohne geht (inexakter Wecker) oder ob die Begründung reicht |
| `SYSTEM_ALERT_WINDOW` | aus Fossify | prüfen, ob privat überhaupt nötig; sonst streichen |
| `RECORD_AUDIO`, `POST_NOTIFICATIONS`, `BLUETOOTH_CONNECT` | Gespräch, Anruf-Benachrichtigung, Headset | Laufzeit-Abfrage |
| `CAMERA` | QR-Code der Anmeldung (aus `cloud` und zxing) | Laufzeit-Abfrage, nur beim Scannen |
| `NFC` | Anmeldung per NFC (aus `anmeldeschirm`) | normales Recht |
| `org.fossify.android.permission.WRITE_GLOBAL_SETTINGS` | eigenes Recht von Fossify Commons | keine Erklärung |
| `ch.rosenweg4303.permission.KONTAKTE`, `…ANLAGE` | eigene Signatur-Rechte | keine Erklärung |

## Offen vor einer Play-Einreichung

1. Play-Seiten oben lesen und diese Liste bestätigen.
2. `SCHEDULE_EXACT_ALARM` und `SYSTEM_ALERT_WINDOW` klären (siehe oben).
3. Bei jeder Änderung an Rechten oder Bibliotheken das zusammengeführte Manifest prüfen
   (`app/build/intermediates/merged_manifest/gplayRelease/processGplayReleaseMainManifest/AndroidManifest.xml`):
   keine der gestrichenen Rechte/Bausteine darf darin stehen, auch nicht aus Bibliotheken.
   Zuletzt geprüft 12.12.2026 (1.13.0): sauber, Liste oben vollständig.
4. Video für den Vordergrunddienst, Datensicherheit (Anrufliste der Anlage, SIP-Zugang).
