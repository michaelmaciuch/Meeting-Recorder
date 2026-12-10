-- #40/#41/#42: Webhook-Benachrichtigung, Kanalwahl pro Nutzer und
-- Sammelmeldung gescheiterter Auftraege an die Admins.

-- #42: Worueber der Nutzer von eigenen Aufnahmen hoert: email, webhook, both
-- oder none. Uebernimmt das bisherige Opt-out (notify_email, V36): wer die
-- Mails abgeschaltet hatte, bekommt "none", alle anderen bleiben bei "email".
ALTER TABLE app_user ADD COLUMN notify_channel VARCHAR(16) NOT NULL DEFAULT 'email';
UPDATE app_user SET notify_channel = 'none' WHERE notify_email = FALSE;
ALTER TABLE app_user ADD CONSTRAINT app_user_notify_channel_check
    CHECK (notify_channel IN ('email', 'webhook', 'both', 'none'));
-- notify_email bleibt bestehen und wird mitgeschrieben (true bei email/both),
-- damit ein Rueckschritt auf 1.6.x weiterhin startet.

-- #40: Eigenes Webhook-Ziel des Nutzers. Format: json, mattermost oder teams.
-- Das Secret (HMAC) wird nie ausgeliefert, nur ob eines gesetzt ist.
ALTER TABLE app_user ADD COLUMN webhook_url VARCHAR(2048);
ALTER TABLE app_user ADD COLUMN webhook_format VARCHAR(16) NOT NULL DEFAULT 'json';
ALTER TABLE app_user ADD COLUMN webhook_secret VARCHAR(255);
ALTER TABLE app_user ADD CONSTRAINT app_user_webhook_format_check
    CHECK (webhook_format IN ('json', 'mattermost', 'teams'));

-- #41: Wann ein endgueltig gescheiterter Auftrag in einer Sammelmeldung an die
-- Admins stand - jeder Fehlschlag wird nur einmal gemeldet, auch ueber Neustarts.
ALTER TABLE processing_job ADD COLUMN digest_reported_at TIMESTAMPTZ;
