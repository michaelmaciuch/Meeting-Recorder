-- #10: Aufbewahrung mit "dauerhaft behalten", Vorwarnung und Papierkorb.

-- Vom Besitzer (oder mit Schreibrecht) gesetzt: die Aufbewahrungsfrist gilt
-- fuer diese Aufnahme nicht.
ALTER TABLE recording ADD COLUMN keep_forever BOOLEAN NOT NULL DEFAULT FALSE;

-- Abgelaufene Aufnahmen landen zuerst im Papierkorb (cleanup.trashDays) und
-- werden erst danach endgueltig geloescht. NULL = nicht im Papierkorb.
ALTER TABLE recording ADD COLUMN trashed_at TIMESTAMPTZ;

-- Beginn der Aufbewahrungsfrist, wenn er nicht der Aufnahmebeginn ist: Wer eine
-- Aufnahme aus dem Papierkorb holt, bekommt die volle Frist von vorn - sonst
-- laege sie eine Stunde spaeter wieder im Papierkorb. NULL = started_at.
ALTER TABLE recording ADD COLUMN retention_from TIMESTAMPTZ;

CREATE INDEX idx_recording_trashed_at ON recording (trashed_at) WHERE trashed_at IS NOT NULL;
