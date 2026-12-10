-- Aelterer Standard-Aufnahmehinweis (vor 1.7.1): Sein Platzhalter fuer das
-- Stopp-Schluesselwort fuehrt heute zum Loeschbefehl. Unveraendert gespeichert
-- ueberdeckte er den neuen Standard (Hilfe statt Loeschen) - V38 kannte nur
-- den Text aus 1.7.1. Eigene Texte bleiben; der Bot ersetzt solche mit
-- Loesch-Platzhalter ohnehin durch den Standard (BotConfig#effectiveWarnMessage).
-- Dollarzeichen getrennt: Flyway liest Dollar+Klammer sonst als Platzhalter.
DELETE FROM app_setting
WHERE setting_key = 'bot.warnMessage'
  AND setting_value = 'Automatische Audioaufzeichnung wurde gestartet. Wenn Sie die Aufzeichnung '
      || 'verhindern moechten, schreiben Sie folgendes in den Chat: '
      || '$' || '{STOP}';
