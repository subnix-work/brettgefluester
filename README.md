# 🎲 Brettgeflüster

**Die gemeinsame Brettspielsammlung für Freundeskreis, Familie und Spieleabend – mit Bewertungen und Vorschlägen, was heute auf den Tisch kommt.**

Brettgeflüster verwaltet, wer welche Spiele besitzt und wie gern jede Person sie spielt. Für eine Runde schlägt die App die Spiele vor, die zur Spieleranzahl passen und **allen** gefallen, nicht nur im Durchschnitt. Jeder Vorschlag sagt, warum er vorgeschlagen wird.

Gebaut mit [Tinox](https://github.com/subnix-work/tinox) (Backend und Tinox-UI), PostgreSQL und Docker Compose.

![Übersicht](docs/screenshots/dashboard.png)

## Funktionen

- **Spiele**: Titel, Beschreibung, Cover (Upload oder URL), Spieleranzahl (min./max./optimal), Spieldauer, Mindestalter, Kategorie, Schwierigkeitsgrad, Besitzer (auch mehrere), optionaler BoardGameGeek-Link. Suche, Filter (Kategorie, Spieleranzahl, Spieldauer, Mindestalter, Schwierigkeit, Besitzer) und Sortierung, als Karten oder Tabelle.
- **Spieler**: mit oder ohne Benutzerkonto, Profilbild, eigene Spiele, Bewertungen und Gruppen.
- **Bewertungen** mit 1–5 Sternen: 1 Spiele ich nicht gerne · 2 Eher ungern · 3 Spiele ich gelegentlich · 4 Spiele ich gerne · 5 Eines meiner Lieblingsspiele. Pro Spieler und Spiel eine Bewertung, jederzeit änderbar. Angezeigt werden Durchschnitt, Verteilung und Einzelbewertungen. Nicht bewertete Spiele gelten nicht als schlecht.
- **Gruppen**: feste Runden und spontane Runden, mit den Lieblingsspielen der Gruppe.
- **Partien (Spielhistorie)**:
  - Festhalten, wann welches Spiel mit wem gespielt wurde, optional mit Gruppe, Gewinnern, Punkten und Notiz.
  - Eintragen über „Partien“ oder direkt auf der Seite eines Spiels. Wählt man eine Gruppe, werden ihre Mitglieder als Mitspieler übernommen.
  - Die Historie lässt sich nach Spiel, Spieler, Gruppe und Zeitraum filtern. Dazu kommen Statistiken: am meisten gespielt, lange nicht gespielt, Siege pro Spieler.
  - Spiel- und Spielerseiten zeigen die letzten Partien.
  - Eintragen darf jeder angemeldete Benutzer. Ändern und löschen dürfen nur, wer die Partie eingetragen hat, und Administratoren.
- **Spielvorschläge** für eine Gruppe oder eine spontan zusammengestellte Runde, mit Begründung (siehe unten).
- **Übersicht**: Zahlen, bestbewertete Spiele, persönliche Lieblingsspiele, zuletzt hinzugefügt, Schnellzugriff auf Vorschläge.
- **Benutzer und Rechte**: Anmeldung mit Benutzername und Passwort, Rollen *Administrator* und *Benutzer*, Konten mit Spielern verknüpfbar, Konten sperren und Passwörter zurücksetzen.
- Heller und dunkler Modus, für Smartphone, Tablet und Desktop.

| Spiele | Spiel | Vorschläge |
|---|---|---|
| ![Spiele](docs/screenshots/spiele.png) | ![Spiel](docs/screenshots/spiel.png) | ![Vorschläge](docs/screenshots/vorschlaege.png) |

| Tabelle | Dunkler Modus | Smartphone |
|---|---|---|
| ![Tabelle](docs/screenshots/tabelle.png) | ![Dunkel](docs/screenshots/dunkel.png) | ![Mobil](docs/screenshots/mobil.png) |

## So entstehen die Vorschläge

1. **Ausschluss**: Spiele, die nicht zur Spieleranzahl passen, erscheinen nicht. Optional fallen auch Spiele weg, die länger dauern als gewünscht oder die niemand aus der Runde besitzt.
2. **Bewertung** jedes passenden Spiels (0–100 % „Passung“):
   - 35 % **niedrigste Einzelbewertung**: Ein Spiel, das niemand ablehnt, schlägt ein Spiel mit hohem Schnitt und einem Gegner.
   - 30 % **Durchschnitt** der Runde.
   - 15 % **Anteil der Spieler, die es gern spielen** (4–5 ★).
   - 15 % **Spieleranzahl**: optimal laut Angabe > keine Angabe > möglich, aber nicht optimal.
   - 5 % **im Besitz** von jemandem aus der Runde.
3. **Veto**: Hat jemand das Spiel mit 1 ★ bewertet („spiele ich nicht gerne“), wird die Wertung halbiert.
4. **Unbewertet = neutral**: Fehlende Bewertungen zählen wie 3 ★. Spiele mit wenigen Bewertungen werden leicht abgewertet, damit gut belegte Favoriten vorn liegen.

Jeder Vorschlag zeigt die Gründe (z. B. „Niedrigste Bewertung: 3 ★ (Cem)“) und Hinweise (z. B. „Am besten mit 2–3 Spielern“). Die Logik liegt in `src/recommend/` und ist mit eigenen Tests abgedeckt.

## Schnellstart mit Docker Compose

Voraussetzung: Docker mit Compose-Plugin.

```bash
git clone https://github.com/subnix-work/brettgefluester.git
cd brettgefluester
cp .env.example .env
# In .env ein Datenbank-Passwort eintragen, z. B. mit: openssl rand -hex 24
docker compose up -d --build
```

Danach läuft die App unter **http://localhost:8080**. Beim ersten Aufruf legst du das Administratorkonto an (siehe unten).

`docker compose ps` zeigt den Zustand. Beide Container haben Healthchecks; die App meldet sich erst gesund, wenn auch die Datenbank erreichbar ist (`GET /health`).

### Ports

| Port | Zweck |
|---|---|
| `BG_HTTP_PORT` (8080) | Weboberfläche, Bilder, `/health` |
| `BG_WS_PORT` (8088) | Live-Verbindung der Oberfläche (WebSocket). Der Browser muss diesen Port ebenfalls erreichen. |

## Konfiguration

Alle Einstellungen kommen aus Umgebungsvariablen. Docker Compose liest sie aus `.env` (Vorlage: `.env.example`). Im Code sind keine Passwörter oder Schlüssel hinterlegt.

| Variable | Standard | Bedeutung |
|---|---|---|
| `POSTGRES_PASSWORD` | – (Pflicht) | Passwort der Datenbank |
| `POSTGRES_DB` / `POSTGRES_USER` | `brettgefluester` | Datenbankname und -benutzer |
| `BG_BIND_ADDRESS` | leer = alle Adressen | Adresse auf dem Host, auf der beide Ports lauschen, z. B. `192.168.1.20` (nur diese Netzwerkkarte) oder `127.0.0.1` (nur lokal, etwa hinter einem Reverse-Proxy auf demselben Rechner); IPv6 in eckigen Klammern, z. B. `[::1]` |
| `BG_HTTP_PORT` | `8080` | Port der Weboberfläche auf dem Host |
| `BG_WS_PORT` | `8088` | WebSocket-Port auf dem Host |
| `BG_PUBLIC_WS_PORT` | = `BG_WS_PORT` | Port, den der Browser für den WebSocket nutzt (hinter einem Reverse-Proxy z. B. `443`) |
| `BG_ADMIN_USERNAME` / `BG_ADMIN_PASSWORD` | leer | Legt beim Start den ersten Administrator an, falls noch keiner existiert |
| `BG_ALLOW_WEB_SETUP` | `true` | Erlaubt die Einrichtung des ersten Administrators im Browser |
| `BG_SESSION_DAYS` | `30` | Gültigkeit einer Anmeldung in Tagen |

Ohne Docker liest die App die Datenbankverbindung aus den Standard-Variablen von PostgreSQL (`PGHOST`, `PGPORT`, `PGUSER`, `PGPASSWORD`, `PGDATABASE`).

## Erster Administrator

Zwei Wege:

- **Im Browser** (Standard): Solange es kein Konto gibt, zeigt die App eine Einrichtungsseite. Dort legst du Benutzername und Passwort (mindestens 8 Zeichen) des ersten Administrators fest. Sobald ein Konto existiert, ist die Seite gesperrt.
- **Per Umgebungsvariable**: `BG_ADMIN_USERNAME` und `BG_ADMIN_PASSWORD` in `.env` setzen. Beim Start wird der Administrator angelegt, falls es noch keinen gibt. Danach kannst du die Variablen wieder leeren. Mit `BG_ALLOW_WEB_SETUP=false` ist die Einrichtung im Browser ganz abgeschaltet.

Weitere Konten legen Administratoren unter **Benutzer** an. **Jedes Konto ist zugleich ein Spieler:** Beim Anlegen entsteht automatisch ein Spieler mit dem Benutzernamen; gibt es schon einen gleichnamigen Spieler ohne Konto, wird dieser übernommen. Alternativ wählt der Administrator beim Anlegen oder später einen vorhandenen Spieler ohne Konto aus (ein dabei ersetzter, noch unbenutzter Spieler wird entfernt). Ein Konto bewertet für seinen Spieler; Spieler ohne Konto (z. B. Gäste) können von allen angemeldeten Benutzern mitbewertet werden. Spieler mit Konto lassen sich erst löschen, wenn das Konto gelöscht ist; beim Löschen eines Kontos bleibt der Spieler mit seinen Bewertungen erhalten. Löschen von Spielen, Spielern und Konten ist Administratoren vorbehalten.

## Hinter einem Reverse-Proxy (HTTPS)

Die Oberfläche öffnet ihren WebSocket unter `/__tinoxui` auf dem Port `BG_PUBLIC_WS_PORT`, unter HTTPS automatisch als `wss://`. Hinter einem Proxy leitest du `/__tinoxui` an Port 8088 weiter, alles andere an 8080, und setzt `BG_PUBLIC_WS_PORT=443`. Beispiel mit Caddy:

```
spiele.example.org {
    reverse_proxy /__tinoxui app:8088
    reverse_proxy app:8080
}
```

## Sicherheit und Datenschutz

- Passwörter werden mit PBKDF2-HMAC-SHA256 (120 000 Iterationen, eigenes Salt pro Konto) gespeichert.
- Anmeldungen sind zufällige 256-Bit-Tokens; in der Datenbank liegt nur ihr SHA-256-Hash. Ändern oder Zurücksetzen des Passworts und Sperren beenden alle Anmeldungen des Kontos.
- Alle Daten werden erst nach der Anmeldung ausgeliefert; jede Aktion wird serverseitig auf Rechte geprüft und validiert.
- Hochgeladene Bilder werden im Browser verkleinert, in der Datenbank gespeichert und nur über signierte Adressen ausgeliefert.
- Das Repository enthält keine Zugangsdaten, keine Benutzerdaten und keine Datenbankinhalte. `.env`, Backups und SQL-Dumps sind über `.gitignore` ausgeschlossen.

## Datenbankstruktur

Das Schema wird beim Start automatisch über Changesets in `migrations/changelog.yaml` angelegt und aktualisiert (Tinox-Migrationen, Liquibase-ähnlich).

| Tabelle | Inhalt |
|---|---|
| `app_user` | Benutzerkonten: Benutzername (eindeutig), Passwort-Hash, Salt, Rolle (`ADMIN`/`USER`), aktiv |
| `user_session` | Anmeldungen: Token-Hash, Konto, Ablaufzeit |
| `player` | Spieler (mit oder ohne Konto) |
| `user_player` | Verknüpfung Konto ↔ Spieler (jedes Konto genau einen Spieler) |
| `game` | Spiele mit allen Angaben (Spieleranzahl, optimal von/bis, Dauer, Alter, Kategorie, Schwierigkeit, BGG-Link) |
| `game_owner` | Besitz: Spiel ↔ Spieler (n:m) |
| `rating` | Bewertungen 1–5, eindeutig pro Spiel und Spieler |
| `play_group` | Gruppen (`FEST`/`SPONTAN`) |
| `group_member` | Mitglieder: Gruppe ↔ Spieler (n:m) |
| `game_image`, `player_image` | Hochgeladene Bilder (Base64) |
| `play` | Partien: Spiel, Datum (`YYYY-MM-DD`), optionale Gruppe, Notiz, eingetragen von |
| `play_player` | Mitspieler einer Partie, mit Gewinner-Markierung und optionalen Punkten |
| `app_setting` | Interne Einstellungen, z. B. der zufällig erzeugte Schlüssel für Bildsignaturen |

Fremdschlüssel löschen abhängige Daten mit (`ON DELETE CASCADE`): Wird ein Spieler gelöscht, verschwinden seine Bewertungen, Besitzeinträge und Gruppenmitgliedschaften. Aus Partien wird er nur entfernt, die Partien selbst bleiben. Wird ein Spiel gelöscht, gehen seine Partien mit. Wird eine Gruppe oder ein Konto gelöscht, bleiben die Partien ohne Gruppe bzw. ohne Autor erhalten. Check-Constraints sichern Sterne (1–5), Rollen, Gruppenarten und Spieleranzahlen ab.

## Backup und Wiederherstellung

Alle Daten (inklusive Bilder) liegen in PostgreSQL, im Docker-Volume `brettgefluester_db-data`.

**Backup erstellen:**

```bash
mkdir -p backups
docker compose exec -T db sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --clean --if-exists' \
  | gzip > backups/brettgefluester-$(date +%F).sql.gz
```

**Wiederherstellen:**

```bash
docker compose stop app
gunzip -c backups/brettgefluester-2026-12-18.sql.gz \
  | docker compose exec -T db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1'
docker compose start app
```

Backups enthalten persönliche Daten und Passwort-Hashes: sicher aufbewahren und nicht ins Repository legen (`backups/` ist ignoriert). Für regelmäßige Backups eignet sich ein Cronjob mit dem obigen Befehl.

**Alles löschen** (Container und Daten): `docker compose down -v`.

## Entwicklung

Voraussetzungen: Tinox 2.9.11 (`scripts/install-tinox.sh` installiert es unter Debian/Ubuntu) und ein PostgreSQL.

```bash
tinox install                     # Abhängigkeiten laden
tinox check                       # Typprüfung und Komplexitätsanalyse
PGHOST=localhost PGUSER=... PGPASSWORD=... PGDATABASE=brettgefluester ./brettgefluester  # nach tinox build
```

**Tests**: `tests/RecommenderTest.tnx` prüft die Vorschlagslogik ohne Datenbank, `tests/ServiceTest.tnx` Anmeldung, Rechte, Validierung, Bewertungen, Gruppen, Suche und Bilder gegen eine echte PostgreSQL-Datenbank. Die Tests leeren die Datenbank und laufen deshalb nur, wenn ihr Name auf `_test` endet:

```bash
PGHOST=localhost PGUSER=... PGPASSWORD=... PGDATABASE=brettgefluester_test tinox test
```

GitHub Actions (`.github/workflows/ci.yml`) führt Typprüfung, Tests und Build aus und startet anschließend den Stack mit `docker compose up -d --build` bis zum erfolgreichen Healthcheck.

### Aufbau

```
src/
  Main.tnx        Start: Administrator aus Umgebungsvariablen, Aufräumen alter Anmeldungen
  domain/         Entitäten (ORM)
  recommend/      Vorschlagslogik, ohne Datenbankzugriff
  service/        Geschäftslogik, Validierung, Rechte, Passwörter, Bilder
  ui/             Seiten der Tinox-UI-Oberfläche, Sitzungen, Routing
  web/            HTTP: Seitenrahmen, statische Dateien, Bilder, Healthcheck
static/           CSS, JavaScript-Ergänzungen, Favicon
migrations/       Datenbank-Changesets
tests/            Tests
```

## Lizenz

[MIT](LICENSE)
