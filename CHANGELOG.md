# Changelog

Alle nennenswerten Änderungen am Meeting Recorder. Die Einträge sind nach
Version sortiert, die neueste steht oben. Fehler und Wünsche bitte als
[GitHub-Issue](https://github.com/michaelmaciuch/Meeting-Recorder/issues) melden.

*English version: [CHANGELOG.en.md](CHANGELOG.en.md)*

## 1.7.7 – 10.12.2026

### Behoben
- **Testmail ohne E-Mail-Adresse am Konto:** Das Start-Admin-Konto hat keine E-Mail-Adresse, deshalb scheiterte „Verbindung testen“ bei den Mail-Einstellungen immer mit „Ihr Konto hat keine E-Mail-Adresse“. Neben dem Test-Knopf steht jetzt ein Empfängerfeld, vorbelegt mit der eigenen Adresse.
- **E-Mail-Adresse nachtragen:** Unter *Admin > Benutzer* lässt sich die E-Mail-Adresse jedes Kontos setzen oder entfernen. Bei AD- und SSO-Konten überschreibt die nächste Anmeldung den Wert, wenn der Anbieter eine Adresse liefert.

## 1.7.6 – 10.12.2026

### Behoben
- **Begrüßung nannte weiter `!rec delete`:** War noch der ältere Standard-Hinweis („Automatische Audioaufzeichnung wurde gestartet …“) gespeichert, blieb es beim Löschbefehl. Der Hinweis nennt jetzt immer `!rec help`: Ein gespeicherter Text mit `${STOP}` oder `${DELETE}` wird durch den Standard-Hinweis ersetzt. Der Link zum Beenden bleibt.

## 1.7.5 – 10.12.2026

### Behoben
- **Start schlug mit 1.7.4 fehl:** Die Datenbank-Migration für den neuen Aufnahme-Hinweis brach beim Start ab („No value provided for placeholder: ${PAUSE}“). Sie läuft jetzt durch; bitte 1.7.4 überspringen.

## 1.7.4 – 10.12.2026

### Verbessert
- **Klarere Begrüßung des Bots im Chat:** Der Aufnahme-Hinweis nennt jetzt `!rec help` für die Übersicht aller Befehle statt `!rec delete`. Der Link zum Beenden ohne Chat-Nachricht bleibt. Wer den Hinweis selbst angepasst hat, behält seinen Text.

## 1.7.3 – 10.12.2026

### Behoben
- **Weiße Seite beim Öffnen einer Aufnahme:** Die Detailansicht einer Aufnahme stürzte beim Laden ab (React-Fehler #310) und zeigte nur eine weiße Seite. Sie öffnet sich wieder normal.

## 1.7.2 – 10.12.2026

### Verbessert
- **Icons in der Kopfzeile:** „Info“ und „Abmelden“ erscheinen jetzt als Icons statt als Text. Was dahintersteckt, zeigt ein Tooltip beim Darüberfahren.
- **Icons für Aufnahme-Knöpfe:** „Bildschirm aufnehmen“ und „Aufnahme hochladen“ tragen zusätzlich zur Beschriftung ein passendes Icon.

## 1.7.1 – 10.12.2026

### Neu
- **Chat-Menü für den Bot:** Teilnehmer steuern die Aufnahme jetzt über eindeutige Befehle im BBB-Chat: `!rec pause`, `!rec resume`, `!rec stop` (beenden und behalten), `!rec start`, `!rec delete`, `!rec status` und `!rec help`. Deutsche Wörter gehen auch (`!rec weiter`, `!rec löschen`, `!rec hilfe` …). Der Bot bestätigt jeden Befehl im Chat, auf Deutsch oder Englisch je nach Sprache des Besitzers. Das Präfix ist einstellbar (`bot.chatCommandPrefix`).
- **Pausieren statt Abbrechen:** Eine pausierte Aufnahme bleibt eine Aufnahme; bis zum Fortsetzen wird nichts aufgezeichnet. Im Video werden die Pausen herausgeschnitten, damit Bild und Ton synchron bleiben. Pausieren und Fortsetzen gehen auch auf der Bots-Seite und per API.

### Verbessert
- **Löschen nur mit Rückfrage:** `!rec delete` pausiert die Aufnahme sofort und löscht erst nach `!rec ja` (innerhalb von 60 Sekunden). Ohne Bestätigung bleibt die Aufnahme pausiert. Bisher hat das Schlüsselwort `STOPRECORDING` die Aufnahme ohne Nachfrage verworfen, auch wenn jemand nur pausieren wollte. Es funktioniert weiter, fragt jetzt aber ebenfalls nach.
- Jeder Chat-Befehl wirkt genau einmal und nur, wenn die Nachricht damit beginnt. Eine bloße Erwähnung im Satz löst nichts aus. Menü-Befehle landen nicht im Chat-Protokoll der Aufnahme.

## 1.7.0 – 10.12.2026

### Neu
- **Webhook-Benachrichtigung:** Ist eine Auswertung fertig oder scheitert sie endgültig, geht zusätzlich zur Mail eine Nachricht an Mattermost, Slack, Microsoft Teams oder ein eigenes Skript (JSON). Admins richten ein installationsweites Ziel ein, Nutzer auf Wunsch ein eigenes unter „Konto“. Ohne ausdrückliche Freigabe gehen nur Ereignis, Aufnahme-ID und Link hinaus; mit Secret sind die Aufrufe per HMAC signiert. Ziele der Nutzer sind gegen interne Adressen abgesichert. (#40)
- **Sammelmeldung an die Admins:** Sind über Nacht Auswertungen endgültig gescheitert und noch nicht bestätigt, bekommen alle Admins morgens nach dem Verarbeitungsfenster eine Mail (und der Admin-Webhook eine Nachricht) mit Link auf die Verarbeitungsübersicht. Jeder Fehlschlag wird nur einmal gemeldet. (#41)
- **Benachrichtigungskanal wählen:** Unter „Konto“ wählt jeder Nutzer, ob er per E-Mail, Webhook, beidem oder gar nicht benachrichtigt wird. Wer die Mails bisher abgeschaltet hatte, bleibt abgemeldet. (#42)

### Verbessert
- Der Admin-Bereich lässt sich direkt mit einem Reiter öffnen, z. B. `/admin?tab=processing`.

## 1.6.0 – 10.12.2026

### Neu
- **E-Mail-Benachrichtigung:** Ist die Auswertung einer Aufnahme fertig oder scheitert sie endgültig, bekommt der Besitzer eine Mail mit Link zur Aufnahme – auf Deutsch oder Englisch, je nach Sprache des Kontos. Admins richten den Versand per SMTP ein (auch Amazon SES), jeder Nutzer kann die Mails unter „Konto“ für sich abschalten. (#4)
- **PDF-Export:** Zusammenfassung und Transkript lassen sich als PDF herunterladen – auch in der Freigabe-Ansicht. Damit lassen sich Protokolle auch an Empfänger ohne Word oder Markdown-Betrachter weitergeben. (#39)
- **Aufbewahrung mit Papierkorb:** Abgelaufene Aufnahmen landen zuerst im Papierkorb und lassen sich dort bis zur endgültigen Löschung wiederherstellen (Nachfrist einstellbar, Standard 14 Tage). Aufnahmen lassen sich als „Dauerhaft behalten“ markieren; der Reiter „Läuft bald ab“ und ein Hinweis in der Liste warnen vor der Löschung. (#10)
- **Info-Dialog:** Der Knopf „Info“ oben rechts erklärt, was der Meeting Recorder kann, zeigt die laufende Version und dieses Changelog. Ein Punkt am Knopf weist auf eine neue Version hin.

### Intern
- Automatische Prüfung (CI) jedes Pushs: Backend-Tests, erste Frontend-Tests und Frontend-Build. (#15)
- Ein Backend-Test hing von der Reihenfolge der Testklassen ab (statischer Ablage-Zustand im FileStore) und schlug dadurch gelegentlich fehl; der Zustand gehört jetzt zur jeweiligen Instanz.

## 1.5.0 – 26.11.2026

### Neu
- **Freigaben mit Schreibrecht:** Eine geteilte Aufnahme kann jetzt auch zum Bearbeiten freigegeben werden. Empfänger dürfen alles außer die Aufnahme oder ihr Video zu löschen. (#38)
- **Freigaben verlassen:** Wer eine Aufnahme direkt geteilt bekommen hat, kann sie aus der eigenen Liste entfernen. (#33)
- **Fehlschläge bestätigen:** Admins können fehlgeschlagene Verarbeitungen als erledigt markieren. Sie verschwinden dann aus der Fehlerliste und der Zählung; ein erneuter Versuch hebt die Markierung wieder auf. (#35)
- **Automatische Tags für Bots:** Bot-Vorlagen und das Startformular nehmen Tags auf, die jede Aufnahme des Bots automatisch erhält. (#36)

### Verbessert
- Aktionsknöpfe (Teilen, Löschen, Bearbeiten, Herunterladen, Kopieren) tragen jetzt die gewohnten Symbole. (#37)

## 1.4.0 – 17.11.2026

### Neu
- **Geführte Bildschirmaufnahme:** Der Dialog führt in drei Schritten durch die Aufnahme – Quelle wählen, Ton prüfen, aufnehmen. Die Quelle wird als Karte gewählt: Meeting auf diesem Computer, Kamera oder neu **nur Mikrofon** (ganz ohne Bildschirmfreigabe).
- Die Auswertungs-Vorlage lässt sich direkt beim Start einer Bildschirmaufnahme wählen, wie beim Hochladen.

### Verbessert
- Sprache, Zeitplanung und Sprechererkennung liegen gesammelt unter „Weitere Einstellungen“.
- Browserspezifische Hinweise zum Ton: Safari und Firefox liefern keinen Bildschirmton, Chrome/Edge unter macOS zuverlässig nur bei Tabs; Hinweis auf BlackHole als Loopback-Gerät.
- Das Wechseln der Quelle während der Aufnahme sitzt jetzt übersichtlich hinter einem Menü „Quelle wechseln“.
- Bildschirmaufnahmen werden immer per KI ausgewertet; das Häkchen dafür entfällt.

## 1.3.1 – 11.11.2026

### Neu
- **Kamera als Bildquelle:** Statt Bildschirm, Fenster oder Tab kann auch eine Kamera aufgenommen werden – auch virtuelle Kameras wie die von OBS – und während der Aufnahme hin- und hergewechselt werden. So lässt sich z. B. aus einer Remote-Desktop-Sitzung heraus aufzeichnen.

### Verbessert
- Die Mikrofonauswahl erklärt, dass für Wiedergabegeräte ein Loopback-Gerät nötig ist.

## 1.3.0 – 10.11.2026

### Neu
- **ElevenLabs Scribe** als Anbieter für die Spracherkennung: die ganze Aufnahme in einem Durchgang, dadurch stabile Sprecher über alle Abschnitte; optional mit Glossar-Begriffen, maximaler Sprecherzahl, Zero Retention und EU-Endpunkt.
- **Persönliche Standardvorlage:** Im Reiter „Vorlagen“ lässt sich eine Vorlage als eigener Standard festlegen. Sie gilt für jede Auswertung ohne ausdrücklich gewählte Vorlage.
- **Quellen während der Bildschirmaufnahme wechseln:** Bildschirm/Fenster (Chrome/Edge) sowie Mikrofon und Systemton lassen sich mitten in der Aufnahme tauschen – ohne Lücke, die Datei bleibt ein durchgehendes Video.
- Pegelanzeige für jedes Mikrofon in der Geräteliste und Stummschalten des Mikrofons während der Aufnahme.

### Geändert
- Die Werksvorgabe für Auswertungen ist jetzt die Vorlage „Freie Struktur“.

### Behoben
- Zu große Audiodateien für die Cloud-Spracherkennung werden automatisch aufgeteilt, statt mit „HTTP 413“ zu scheitern.

## 1.2.1 – 09.11.2026

### Neu
- **Amazon Bedrock** als KI-Anbieter für Zusammenfassung, Glättung und Sprechernamen (inkl. EU-Inferenzprofilen).
- **Amazon Transcribe** als Spracherkennung: die ganze Aufnahme in einem Auftrag, dadurch stabile Sprecher. Das gemeinsame Glossar lässt sich als Transcribe-Vokabular übertragen.

## 1.2.0 – 09.11.2026

### Neu
- **Speicherung in S3** (oder S3-kompatibel, z. B. MinIO) als Alternative zum lokalen Datenverzeichnis; Audio und Video werden direkt aus dem Bucket gestreamt, Vorspulen inklusive.
- **Single Sign-on per OpenID Connect** (Vorlagen für Microsoft Entra ID, Google, Keycloak oder beliebige Anbieter), verwaltet unter Admin → Authentifizierung. Admin-Rechte können einer Gruppen- oder Rollenzuordnung folgen.
- **Vorlage „Automatisch erkennen“:** Die KI erkennt zuerst die Art der Aufnahme (Besprechung, Vortrag, Interview, Diktat …) und nutzt die passende Vorlage. (#34)
- **Vorlage „Freie Struktur (automatisch)“:** Die KI entwirft die Gliederung der Zusammenfassung selbst passend zum Inhalt. (#34)
- **Erneut auswerten mit Vorlagenwahl** – auch für ältere Aufnahmen. Die neue Zusammenfassung kommt als weitere Fassung hinzu.
- Schlankes Docker-Image ohne Chromium für den Betrieb ohne Bots (ca. 1 GB statt 3,4 GB).

### Verbessert
- Integrierte Vorlagen zeigen ein Symbol in der Auswahl und auf der Vorlagen-Seite.
- „Auswertung anpassen“ zeigt die tatsächlich gespeicherte Vorlage statt immer „Meeting (Standard)“.

*Version 1.1.0 wurde nicht veröffentlicht.*

## 1.0.0 – 09.11.2026

Erste offizielle Version unter dem Namen **Meeting Recorder** (Docker-Image `posiuke/meeting-recorder`).

### Geändert
- Die BigBlueButton-Anbindung ist jetzt optional und standardmäßig **aus** (`BBB_ON`). Ohne sie sind Bots, Bot-Einstellungen und die zugehörige API ausgeblendet.
- Das alte Image `posiuke/bbb-recorder` ist abgekündigt und verweist auf das neue.

## Vorabversionen (August bis Oktober 2026)

Entwicklungsstand vor der ersten offiziellen Version.

### Oktober 2026

#### Neu
- **KI lokal oder in der Cloud:** Der KI-Anbieter lässt sich zwischen eigenem Server und Cloud umschalten, mit Modellauswahl direkt im Admin-Bereich.
- **Sprechererkennung in der Cloud** mit stabilen Sprechern über die ganze Aufnahme.
- **Vorschläge für Sprechernamen:** aus der Sprecheranzeige von BigBlueButton und aus Vorstellungen und Anreden im Gespräch, zum Übernehmen oder Verwerfen.
- **Lokale Benutzer:** Admins können Konten anlegen und Passwörter zurücksetzen.
- Admin-Einstellungen mit passenden Eingabefeldern (Ja/Nein, Zahlen mit Grenzen, Auswahllisten) und Prüfung schon beim Tippen.

#### Behoben
- Der Bot piepte nicht mehr ins Meeting: Sein Ersatz-Mikrofon ist stumm und wird nach dem Beitritt zusätzlich stummgeschaltet. (#30)
- Abschnittsgrenzen bleiben beim Wechsel des Aufnahmeabschnitts intakt; es entstehen keine unlesbaren Kurzabschnitte mehr. (#31)
- Neuladen der API-Seite endet nicht mehr mit „401“; die Seite liegt jetzt unter `/developer`, alte Lesezeichen funktionieren weiter. (#32)
- Die Akkordeons der API-Doku öffnen sich per Klick auf die ganze Kopfzeile.

### September 2026

#### Neu
- **Zeitplan für Bot-Vorlagen:** Wochentage, Start- und Endzeit, Zeitzone – der Bot tritt automatisch bei und verlässt den Raum wieder.
- **Auswertungs-Vorlage pro Bot-Vorlage** und im Startformular.
- **Anonymer Stopp-Link:** Teilnehmende können über einen Link im Aufnahmehinweis die Aufnahme verwerfen und den Bot hinausschicken.
- **Bot-Vorlagen teilen** mit Personen und Gruppen; Gruppenverwaltung im Admin-Bereich.
- Aufnahme nachträglich **umbenennen**.
- Nur das **Video** einer Aufnahme löschen – Ton, Transkript und Zusammenfassung bleiben.

#### Verbessert
- Der Bot ignoriert seine eigenen Chat-Nachrichten; die Aktivitätsprüfung von BigBlueButton wird automatisch bestätigt statt per Chat-Nachricht.

### August 2026

#### Neu
- **Öffentliche und kontogebundene Freigabe-Links** mit Audio, Video und Transkript.
- **Vorlagen-Verwaltung** für eigene Auswertungs-Prompts.
- **Sprache der Spracherkennung pro Aufnahme** wählbar, auch „automatisch erkennen“. (#9)
- **Transkript herunterladen** – als Markdown oder Word, geglättet oder original; auch die Zusammenfassung als Word. (#8)
- **Aus dem Transkript in die Aufnahme springen:** Klick auf eine Zeile spielt die Stelle ab. (#7)
- **Gemeinsames Glossar** der Installation neben dem persönlichen. (#6)
- **Zusammenfassungen als Fassungen:** Erneutes Auswerten überschreibt nichts mehr; ältere Fassungen lassen sich wieder zur aktuellen machen. (#13)
- **Modell und Temperatur** pro Vorlage und pro Aufnahme.
- **Unterlagen beifügen** (PDF, Office, Text …) als Kontext für die Auswertung. (#26)
- Persönliche Bot-Vorlagen.
- Aufnahmenliste mit Seiten, Filtern (Zeitraum, Quelle, Besitzer) und Sortierung.
- Verarbeitungs-Warteschlange im Admin-Bereich mit erneutem Versuch fehlgeschlagener Aufträge.
- Fortschrittsanzeige und „Nächster Schritt“ auf der Aufnahme-Seite.
- Aktivitätsanzeige der Benutzer im Admin-Bereich.
- Zusammenfassung und Transkript zeigen Tabellen, Aufgabenlisten und Mermaid-Diagramme.

#### Behoben
- Aufnahmen bleiben nicht mehr dauerhaft bei „Video wird verarbeitet“ hängen. (#25)
- Kein weißer Bildschirm mehr beim Abspielen aus dem Transkript.
- Bei Aufnahmen ohne abspielbaren Ton erscheint kein toter Player mehr.
