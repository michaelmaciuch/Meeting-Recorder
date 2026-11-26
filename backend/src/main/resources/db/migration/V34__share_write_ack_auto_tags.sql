-- Drei kleine Erweiterungen aus den Issues #38, #35 und #36.

-- #38: Freigaben mit Schreibrecht. Wer eine Aufnahme mit Schreibrecht geteilt
-- bekommt, darf sie bearbeiten wie der Besitzer (Titel, Schlagworte, Sprecher,
-- Auswertung, Unterlagen, Freigaben) - nur das Loeschen bleibt beim Besitzer.
-- Bestehende Freigaben bleiben reine Lesefreigaben.
ALTER TABLE share_grant ADD COLUMN can_write BOOLEAN NOT NULL DEFAULT FALSE;

-- #35: Fehlgeschlagene Auftraege im Admin-Tab "Verarbeitung" als erledigt
-- markieren. Sie verschwinden dann aus der Fehlerliste und zaehlen nicht mehr
-- als Fehlschlag; erneutes Anstossen setzt die Markierung zurueck.
ALTER TABLE processing_job ADD COLUMN acknowledged_at TIMESTAMPTZ;
ALTER TABLE processing_job ADD COLUMN acknowledged_by UUID REFERENCES app_user(id) ON DELETE SET NULL;

-- #36: Schlagworte, die ein Bot automatisch an seine Aufnahmen haengt. Die
-- Vorlage haelt sie dauerhaft, die Session uebernimmt sie beim Start (wie die
-- Auswertungs-Vorlage) - so gilt fuer eine laufende Aufnahme der Stand beim
-- Start, auch wenn jemand die Vorlage zwischendurch aendert.
-- Eine Zeile je Schlagwort.
ALTER TABLE bot_template ADD COLUMN auto_tags TEXT;
ALTER TABLE bot_session ADD COLUMN auto_tags TEXT;
