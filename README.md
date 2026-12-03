# Sprachassistent

Android-App für deutsche Offline-Transkription, lokale KI-Auswertung und Tagesnotizen. Die App zeichnet Sprache auf, transkribiert sie mit Vosk und kann mit Gemma Tageszusammenfassungen und Korrekturvorschläge erzeugen. Das deutsche Sprachmodell und das KI-Modell werden separat in den Einstellungen geladen. Die Auswertung läuft auf dem Gerät.

## Android installieren und aktualisieren

Die [GitHub Releases](https://github.com/OG-KrizNice/Sprachassistent-Codex/releases) sind der Download-Kanal für Android-Testversionen. Ab 0.2.4 zeigt **Einstellungen → App-Updates** die installierte Version. **Auf Updates prüfen** sucht nach neueren veröffentlichten Android-Versionen. Den APK-Download öffnet die App im Browser, die Installation bestätigt man über Android.

Ein Update über eine bestehende Installation braucht deren Signatur. Bei einem Signaturkonflikt bleibt die App am besten installiert, damit ihre lokalen Aufnahmen und Modelle erhalten bleiben.

## Aus dem Quellcode bauen

JDK 17 oder 21 und Android SDK 36 installieren. Das Repository in Android Studio öffnen oder mit dem Gradle Wrapper `:app:assembleDebug` ausführen. Signierte Test-Updates werden mit `:app:assembleRelease -PupdateBuild=true` gebaut. `SPRACHASSISTENT_DEBUG_KEYSTORE` muss dabei auf den vorhandenen privaten Test-Keystore zeigen. Der Build prüft das Zertifikat gegen das Zertifikat der verteilten 0.2.3.

## Release-Kanal

- **Android** verwendet stabile GitHub-Releases mit Tags wie `v0.2.4` und dem APK-Namen `Sprachassistent-Lokal-KI-0.2.4-Android.apk`. Version und `versionCode` bei jedem Update erhöhen.
- **Windows** ist als Portierung vorgesehen. Ihre Updateprüfung kann denselben Release-Kanal mit einem eigenen Windows-Installationspaket nutzen.
- **iOS** ist als Portierung vorgesehen. Installation und Aktualisierung laufen für diese Portierung über TestFlight oder den App Store.

## Änderungen in 0.2.4

- Updateprüfung und Versionsanzeige in den Android-Einstellungen.
- Die Umrechnung auf 16 kHz filtert hohe Frequenzen vor dem Heruntersampeln. Dadurch entstehen weniger digitale Störanteile im Sprachsignal.
