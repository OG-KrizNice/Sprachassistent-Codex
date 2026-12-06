# Shelby · Sprachassistent

Android-App für deutsche Offline-Transkription, lokale KI-Auswertung und Tagesnotizen. Die App zeichnet Sprache auf, transkribiert sie mit Vosk und kann mit Gemma Tageszusammenfassungen und Korrekturvorschläge erzeugen. Das deutsche Sprachmodell und das KI-Modell werden separat in den Einstellungen geladen. Die Auswertung läuft auf dem Gerät.

- **Tage** öffnet die Zusammenfassung von heute. Wischen oder die Datumstasten blättern durch vergangene Tage.
- **Übersicht** bündelt Aufnahme, manuelle Texteingabe und das Tagesarchiv.
- **Gedächtnis** macht aus Tagesnotizen und Transkripten Vorschläge für Aufgaben, Erinnerungen, Merkpunkte und Aktivitäten. Übernommene Einträge lassen sich abhaken, ausblenden und wieder einblenden. Termine können an die Android-Kalender-App übergeben werden.
- **Darstellung** bietet 45 mitgelieferte Paletten in Hell und Dunkel auf Basis der [Canva-Palettenübersicht](https://www.canva.com/de_de/lernen/schoene-farbpaletten-und-farbkombinationen/). Eigene Designs lassen sich weiterhin importieren.

![App-Vorschau mit Startseite, Tageszusammenfassung und zwei Beispielaufnahmen](docs/sprachassistent-vorschau.gif)

Die Vorschau zeigt mit Beispieldaten, wie du von der Tageskarte zur Zusammenfassung, zu deinen Notizen und zu den Aufnahmen gelangst.

## Android installieren und aktualisieren

Die [GitHub Releases](https://github.com/OG-KrizNice/Sprachassistent-Codex/releases) sind der Download-Kanal für Android. Unter **Einstellungen → App-Updates** zeigt die App ihre Version. **Auf Updates prüfen** zeigt neuere Releases an. Den APK-Download öffnet die App im Browser, die Installation bestätigt man über Android.

Ab 0.2.5 haben öffentliche APKs die dauerhafte App-ID `de.kriz.sprachassistent.app` und ein festes Signierzertifikat. Die erste Installation läuft parallel zu 0.2.4 und den bisherigen Test-APKs. Die ältere Installation enthält weiterhin ihre lokalen Daten. Weitere Updates für die dauerhafte App-ID werden über die neue App installiert und behalten deren Daten.

## Aus dem Quellcode bauen

JDK 17 oder 21 und Android SDK 36 installieren. Das Repository in Android Studio öffnen oder mit dem Gradle Wrapper `:app:assembleDebug` ausführen. Für ein signiertes `:app:assembleRelease` setzen Maintainer `SPRACHASSISTENT_RELEASE_KEYSTORE` auf den privaten PKCS#12-Keystore und `SPRACHASSISTENT_RELEASE_PASSWORD` auf dessen Passwort. Der Build gleicht das Zertifikat mit dem dauerhaften Release-Zertifikat ab. Schlüssel und Passwort gehören in die private Sicherung.

## Release-Kanal

- **Android** verwendet stabile GitHub-Releases mit Tags wie `v0.2.5` und dem APK-Namen `Sprachassistent-Lokal-KI-0.2.5-Android-Stable.apk`. Version und `versionCode` bei jedem Update erhöhen.
- **Windows** ist als Portierung vorgesehen. Ihre Updateprüfung kann denselben Release-Kanal mit einem eigenen Windows-Installationspaket nutzen.
- **iOS** ist als Portierung vorgesehen. Installation und Aktualisierung laufen für diese Portierung über TestFlight oder den App Store.

## Änderungen in 0.2.5

- Die Startseite bündelt Aufnahmen nach Tagen. Jede Tageskarte öffnet Aufnahmen, Notizen und die Tageszusammenfassung.
- Feste App-ID und Signatur für zukünftige Android-Updates.

## Änderungen in 0.2.4

- Updateprüfung und Versionsanzeige in den Android-Einstellungen.
- Die Umrechnung auf 16 kHz filtert hohe Frequenzen vor dem Heruntersampeln. Dadurch entstehen weniger digitale Störanteile im Sprachsignal.

## Oberflächensprache, Texteingabe und Designs

- Unter **Einstellungen → Sprache** stehen Deutsch (Vorgabe), Englisch, vereinfachtes Chinesisch, Hindi, Spanisch, Arabisch, Französisch, Bengalisch, Portugiesisch, Indonesisch und zusätzlich Russisch zur Auswahl. Arabisch spiegelt die Oberfläche. Die Sprachauswahl erweitert das lokale Transkriptionsmodell nicht: Die Offline-Spracherkennung bleibt Deutsch. Technische Diagnosen sowie bestehende Einträge und KI-Inhalte werden nicht nachträglich übersetzt.
- **Text eingeben** auf der Startseite bzw. **Text hinzufügen** in der Tagesansicht speichert getippten Text in den Tagesnotizen, auch ohne Mikrofonberechtigung. Bestehende Notizen werden ergänzt. Text kann in die lokale Tageszusammenfassung einfließen.
- Unter **Darstellung → Design importieren** lassen sich lokale Theme-Dateien des Design-Editors auswählen oder wieder entfernen.
- **App-Updates** kann optional beim Öffnen, höchstens einmal am Tag, nach stabilen Android-Releases bei GitHub suchen. Die Voreinstellung ist aus. Der Check installiert nichts. Ein Download startet nur nach Auswahl durch den Nutzer.
- Zum Aktualisieren die bestehende, gleich signierte Release-App installiert lassen und die neue APK als Update öffnen.
