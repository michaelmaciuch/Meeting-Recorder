-- #4: E-Mail-Benachrichtigung, wenn die Auswertung einer Aufnahme fertig ist
-- oder endgueltig scheitert.

-- Jeder Nutzer kann die Mails fuer sich abschalten. Standard: an - der Admin
-- schaltet die Funktion insgesamt ueber notify.enabled frei.
ALTER TABLE app_user ADD COLUMN notify_email BOOLEAN NOT NULL DEFAULT TRUE;

-- Adresse, unter der der Nutzer die Anwendung zuletzt aufgerufen hat. Grundlage
-- fuer den Link in der Mail, wenn keine feste Adresse (PUBLIC_URL) gesetzt ist;
-- die Mail entsteht im Hintergrund, ohne eine Anfrage, aus der sie sich ergaebe.
ALTER TABLE app_user ADD COLUMN app_origin VARCHAR(255);
