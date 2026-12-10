-- Neuer Standard-Aufnahmehinweis (1.7.4): nennt "!rec help" statt "!rec delete".
-- Wurde der alte Standardtext unveraendert gespeichert, wuerde er den neuen
-- ueberdecken - nur dann den Eintrag entfernen; eigene Texte bleiben.
-- Das Dollarzeichen steht bewusst getrennt ('$' || '{...}'): Flyway liest die
-- Zeichenfolge Dollar+Klammer sonst als eigenen Platzhalter und bricht ab.
DELETE FROM app_setting
WHERE setting_key = 'bot.warnMessage'
  AND setting_value = 'Diese Sitzung wird aufgezeichnet. Steuerung über den Chat: '
      || '$' || '{PAUSE} pausiert, '
      || '$' || '{DELETE} löscht die Aufnahme (mit Rückfrage), '
      || '$' || '{HELP} zeigt alle Befehle.';
