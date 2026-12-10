package bbbbot.bot;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Chat-Menue des Bots: Erkennung eines Befehls in EINER Chat-Nachricht.
 *
 * <p>Ein Befehl ist eine Nachricht, deren erste Zeile mit dem Praefix beginnt
 * (Standard {@code !rec}), gefolgt von einem Unterbefehl - z.B. {@code !rec pause}.
 * Gross-/Kleinschreibung und Umlaut-Schreibweise sind egal, deutsche und
 * englische Woerter gelten gleichermassen. Steht das Praefix nur irgendwo im
 * Satz ("ich schreibe gleich !rec pause"), ist das KEIN Befehl - so loest
 * keine beilaeufige Erwaehnung und keine Hilfe-Zeile des Bots etwas aus.
 *
 * <p>Die frueheren Schluesselwoerter (STARTRECORDING/STOPRECORDING) bleiben als
 * Aliase erhalten. STOPRECORDING loescht aber nicht mehr sofort, sondern
 * fuehrt - wie {@code !rec delete} - zur Rueckfrage.
 */
public final class ChatCommand {

    public enum Action {
        HELP, STATUS, START, PAUSE, RESUME, STOP, DELETE, CONFIRM, CANCEL,
        /** Praefix erkannt, Unterbefehl unbekannt. */
        UNKNOWN
    }

    /** @param word der eingegebene Unterbefehl (fuer die Rueckmeldung bei UNKNOWN) */
    public record Parsed(Action action, String word) {}

    /** Unterbefehle, normalisiert (klein, Umlaute aufgeloest). */
    private static final Map<String, Action> WORDS = Map.ofEntries(
            Map.entry("help", Action.HELP), Map.entry("hilfe", Action.HELP),
            Map.entry("?", Action.HELP), Map.entry("menu", Action.HELP), Map.entry("menue", Action.HELP),
            Map.entry("status", Action.STATUS), Map.entry("info", Action.STATUS),
            Map.entry("start", Action.START), Map.entry("starten", Action.START),
            Map.entry("aufnehmen", Action.START), Map.entry("record", Action.START),
            Map.entry("pause", Action.PAUSE), Map.entry("pausieren", Action.PAUSE),
            Map.entry("anhalten", Action.PAUSE),
            Map.entry("resume", Action.RESUME), Map.entry("weiter", Action.RESUME),
            Map.entry("fortsetzen", Action.RESUME), Map.entry("continue", Action.RESUME),
            Map.entry("stop", Action.STOP), Map.entry("stopp", Action.STOP),
            Map.entry("beenden", Action.STOP), Map.entry("ende", Action.STOP),
            Map.entry("end", Action.STOP), Map.entry("finish", Action.STOP),
            Map.entry("speichern", Action.STOP), Map.entry("save", Action.STOP),
            Map.entry("delete", Action.DELETE), Map.entry("loeschen", Action.DELETE),
            Map.entry("verwerfen", Action.DELETE), Map.entry("discard", Action.DELETE),
            Map.entry("ja", Action.CONFIRM), Map.entry("yes", Action.CONFIRM),
            Map.entry("confirm", Action.CONFIRM), Map.entry("bestaetigen", Action.CONFIRM),
            Map.entry("nein", Action.CANCEL), Map.entry("no", Action.CANCEL),
            Map.entry("cancel", Action.CANCEL), Map.entry("abbrechen", Action.CANCEL)
    );

    private ChatCommand() {}

    /**
     * @param message      Text einer einzelnen Chat-Nachricht
     * @param prefix       Befehls-Praefix, z.B. "!rec"
     * @param legacyStart  frueheres Start-Schluesselwort (leer = keins)
     * @param legacyStop   frueheres Stopp-Schluesselwort (leer = keins) - fuehrt zur Loesch-Rueckfrage
     */
    public static Optional<Parsed> parse(String message, String prefix, String legacyStart, String legacyStop) {
        if (message == null || message.isBlank()) return Optional.empty();
        // Bot-eigene Hinweise tragen einen Session-Marker - nie als Befehl werten.
        if (SessionMarkers.containsMarker(message)) return Optional.empty();

        String firstLine = message.strip().lines().findFirst().orElse("").strip();
        String p = prefix == null ? "" : prefix.strip();
        if (!p.isEmpty() && startsWithWord(firstLine, p)) {
            String rest = firstLine.substring(p.length()).strip();
            String word = rest.isEmpty() ? "" : rest.split("\\s+")[0];
            if (word.isEmpty()) return Optional.of(new Parsed(Action.HELP, ""));
            Action action = WORDS.get(normalizeWord(word));
            return Optional.of(new Parsed(action == null ? Action.UNKNOWN : action, word));
        }

        // Fruehere Schluesselwoerter: irgendwo in der Nachricht, mit Wortgrenzen.
        if (legacyStop != null && !legacyStop.isBlank() && CommandDetector.containsCommand(message, legacyStop.strip())) {
            return Optional.of(new Parsed(Action.DELETE, legacyStop.strip()));
        }
        if (legacyStart != null && !legacyStart.isBlank() && CommandDetector.containsCommand(message, legacyStart.strip())) {
            return Optional.of(new Parsed(Action.START, legacyStart.strip()));
        }
        return Optional.empty();
    }

    /** Beginnt die Zeile mit dem Praefix, und endet dort ein Wort ("!recording" zaehlt nicht)? */
    private static boolean startsWithWord(String line, String prefix) {
        if (!line.regionMatches(true, 0, prefix, 0, prefix.length())) return false;
        if (line.length() == prefix.length()) return true;
        return Character.isWhitespace(line.charAt(prefix.length()));
    }

    /** Klein, Umlaute als ae/oe/ue/ss, Akzente und Satzzeichen am Ende weg ("Löschen!" -> "loeschen"). */
    static String normalizeWord(String word) {
        String w = word.toLowerCase(Locale.ROOT)
                .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss");
        w = Normalizer.normalize(w, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        if (w.equals("?")) return w;
        return w.replaceAll("[\\p{Punct}]+$", "").replaceAll("^[\\p{Punct}]+", "");
    }
}
