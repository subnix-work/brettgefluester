# Brettgeflüster für Android

Die Android-App zeigt die Weboberfläche von **https://boardgame.subnix.de** in einer WebView.
Navigation, Leisten und Dialoge sind native Android-Bausteine. Am Server muss dafür nichts geändert werden.

## Was die App nativ macht

- **Obere Leiste (Material 3):** Titel ist die Überschrift der Seite. Auf Unterseiten gibt es einen Zurück-Pfeil. Außerdem Hell/Dunkel und das Menü (Partien, Profil, Benutzer verwalten für Admins, Abmelden). Die Partien stehen im Menü, weil die untere Leiste mit fünf Einträgen voll ist.
- **Untere Navigation:** Übersicht, Spiele, Spieler, Gruppen, Vorschläge.
- **Zurück-Geste mit eigenem Verlauf:**
  - Detailseite → Liste → Übersicht → App verlassen (mit der System-Animation „Zurück zum Startbildschirm“).
  - Ein offener Dialog wird zuerst geschlossen.
- **Farbschema:** Status- und Navigationsleiste, Menüs, Dialoge, Auswahllisten und der Kalender für Datumsfelder folgen dem Hell/Dunkel-Schema der Weboberfläche. Die App merkt sich das Schema für den nächsten Start.
- **Hinweise:** Meldungen der Weboberfläche erscheinen als Snackbar. `alert()` wird ein Material-Dialog. Ist ein Bestätigungsdialog der Seite offen, werden auch die nativen Leisten abgedunkelt.
- **Start:** Splash-Screen mit dem Würfel-Icon, bis die erste Seite steht. Kein weißes Aufblitzen.
- **Verbindung:** Ohne Netz erscheint ein eigener Bildschirm mit „Erneut versuchen“. Kommt das Netz zurück, lädt die App von selbst neu. Bricht die Live-Verbindung ab, zeigt ein dünner Ladebalken den Wiederaufbau.
- **Cover hochladen:** Über die System-Bildauswahl oder ein Kamerafoto. Dafür sind keine Speicher- oder Kamera-Berechtigungen nötig.
- **Biometrische Anmeldung (falls verfügbar):**
  - Nach einer normalen Anmeldung fragt die App, ob du dich künftig mit Fingerabdruck oder Gesicht anmelden willst.
  - Das Passwort liegt dann AES-verschlüsselt auf dem Gerät. Den Schlüssel hält der Android Keystore, und er funktioniert nur direkt nach einer starken biometrischen Bestätigung.
  - Auf der Anmeldeseite erscheint die Abfrage von selbst, außer direkt nach dem eigenen Abmelden. Zusätzlich gibt es den Knopf „Biometrisch anmelden“.
  - Ändern sich die Fingerabdrücke oder Gesichter auf dem Gerät, oder stimmt das Passwort nicht mehr, wird die gespeicherte Anmeldung verworfen und die App erklärt warum.
  - Ausschalten geht im Menü unter „Biometrische Anmeldung ausschalten“.
- **Externe Links:** Sie öffnen sich in einem Custom Tab. Links auf `https://boardgame.subnix.de/...` können direkt in der App geöffnet werden.

Die Anpassungen an der Seite stehen in [`app/src/main/assets/bridge.js`](app/src/main/assets/bridge.js). Die App spielt das Skript nur auf ihrer eigenen Herkunft ein. Es blendet den Web-Kopf aus und meldet Pfad, Titel, Schema, Anmeldestatus und Hinweise an die App.

## Bauen

Benötigt werden das Android SDK (Plattform 37, Build-Tools 37) und ein **JDK 21**.

```bash
cd android
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```

### Signieren

Der Release-Build wird nur signiert, wenn `android/keystore.properties` existiert. Die Datei steht in `.gitignore` und darf nie ins Repository:

```properties
storeFile=/pfad/zu/release.jks
storePassword=...
keyAlias=brettgefluester
keyPassword=...
```

Einen Schlüssel erzeugst du so:

```bash
keytool -genkeypair -keystore release.jks -storetype PKCS12 -alias brettgefluester \
        -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Brettgefluester"
```

Bewahre Keystore und Passwort sicher auf: Updates der App müssen mit demselben Schlüssel signiert sein.

### Installieren

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

Alternativ die APK aufs Handy kopieren und dort öffnen. Dafür muss „Installation aus unbekannten Quellen“ für die Dateien-App erlaubt sein.

## Gegen eine Testinstanz entwickeln

Der Release-Build geht immer auf `https://boardgame.subnix.de`. Nur Debug-Builds lassen sich auf eine lokale Instanz umbiegen. `10.0.2.2` ist im Emulator der Host-Rechner; nur für diese Adresse ist in Debug-Builds auch HTTP erlaubt.

```bash
./gradlew assembleDebug -PbgBaseUrl=http://10.0.2.2:18080
```

Debug-Builds lassen sich zudem mit `chrome://inspect` untersuchen.
