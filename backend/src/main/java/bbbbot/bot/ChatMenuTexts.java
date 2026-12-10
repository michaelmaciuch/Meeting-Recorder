package bbbbot.bot;

/**
 * Antworten des Bots auf Chat-Befehle, deutsch oder englisch (Kontosprache des
 * Bot-Besitzers). Befehle selbst versteht der Bot immer in beiden Sprachen.
 *
 * <p>Keine Zeile einer Antwort beginnt mit dem Praefix: Selbst wenn die
 * Erkennung eigener Nachrichten versagt, loest der Bot so nie seine eigene
 * Hilfe aus (siehe {@link ChatCommand#parse}).
 */
public final class ChatMenuTexts {

    private final boolean en;
    private final String p;

    public ChatMenuTexts(String prefix, boolean english) {
        this.p = prefix == null || prefix.isBlank() ? "!rec" : prefix.strip();
        this.en = english;
    }

    public String cmd(String word) {
        return p + " " + word;
    }

    public String help() {
        return en
                ? "Meeting Recorder – chat commands:\n"
                        + "• " + cmd("pause") + " – pause the recording\n"
                        + "• " + cmd("resume") + " – continue the recording\n"
                        + "• " + cmd("stop") + " – end the recording and keep it\n"
                        + "• " + cmd("start") + " – start a new recording\n"
                        + "• " + cmd("delete") + " – end the recording and delete it (asks for confirmation)\n"
                        + "• " + cmd("status") + " – show the current state\n"
                        + "• " + cmd("help") + " – show this list"
                : "Meeting-Recorder – Befehle im Chat:\n"
                        + "• " + cmd("pause") + " – Aufnahme pausieren\n"
                        + "• " + cmd("resume") + " – Aufnahme fortsetzen (auch: " + cmd("weiter") + ")\n"
                        + "• " + cmd("stop") + " – Aufnahme beenden und behalten\n"
                        + "• " + cmd("start") + " – neue Aufnahme starten\n"
                        + "• " + cmd("delete") + " – Aufnahme beenden und löschen (mit Rückfrage; auch: " + cmd("löschen") + ")\n"
                        + "• " + cmd("status") + " – aktuellen Stand anzeigen\n"
                        + "• " + cmd("help") + " – diese Übersicht (auch: " + cmd("hilfe") + ")";
    }

    public String unknown(String word) {
        return en
                ? "Unknown command \"" + word + "\". All commands: " + cmd("help")
                : "Unbekannter Befehl „" + word + "“. Alle Befehle: " + cmd("help");
    }

    // ---------------------------------------------------------------- Status

    public String statusIdle() {
        return en
                ? "Not recording right now. Start a recording with " + cmd("start") + "."
                : "Zurzeit läuft keine Aufnahme. Starten mit " + cmd("start") + ".";
    }

    public String statusRecording(long recordedMin) {
        return en
                ? "● Recording (" + recordedMin + " min recorded). Pause: " + cmd("pause")
                        + " · End: " + cmd("stop") + " · All commands: " + cmd("help")
                : "● Aufnahme läuft (" + recordedMin + " min aufgenommen). Pausieren: " + cmd("pause")
                        + " · Beenden: " + cmd("stop") + " · Alle Befehle: " + cmd("help");
    }

    public String statusPaused(long recordedMin, long pausedMin) {
        return en
                ? "⏸ Recording paused for " + pausedMin + " min (" + recordedMin + " min recorded so far). Continue: "
                        + cmd("resume")
                : "⏸ Aufnahme seit " + pausedMin + " min pausiert (bisher " + recordedMin + " min aufgenommen). Fortsetzen: "
                        + cmd("resume");
    }

    // ------------------------------------------------------------ Aktionen

    public String paused() {
        return en
                ? "⏸ Recording paused – nothing is being recorded. Continue with " + cmd("resume")
                        + ", end with " + cmd("stop") + "."
                : "⏸ Aufnahme pausiert – es wird nichts aufgezeichnet. Fortsetzen mit " + cmd("resume")
                        + ", beenden mit " + cmd("stop") + ".";
    }

    public String alreadyPaused() {
        return en
                ? "The recording is already paused. Continue with " + cmd("resume") + "."
                : "Die Aufnahme ist bereits pausiert. Fortsetzen mit " + cmd("resume") + ".";
    }

    public String resumed() {
        return en
                ? "▶ Recording continues. Pause again with " + cmd("pause") + "."
                : "▶ Aufnahme läuft weiter. Erneut pausieren mit " + cmd("pause") + ".";
    }

    public String alreadyRunning() {
        return en
                ? "The recording is already running. Pause with " + cmd("pause") + "."
                : "Die Aufnahme läuft bereits. Pausieren mit " + cmd("pause") + ".";
    }

    public String noRecording() {
        return en
                ? "Not recording right now – nothing to do. Start a recording with " + cmd("start") + "."
                : "Zurzeit läuft keine Aufnahme – nichts zu tun. Starten mit " + cmd("start") + ".";
    }

    public String cannotStart() {
        return en
                ? "The recording cannot start yet: not enough participants or no audio in the room."
                : "Die Aufnahme kann noch nicht starten: zu wenige Teilnehmer oder kein Ton im Raum.";
    }

    public String startFailed() {
        return en
                ? "The recording could not be started. Please try again later."
                : "Die Aufnahme konnte nicht gestartet werden. Bitte später erneut versuchen.";
    }

    public String pauseFailed() {
        return en
                ? "The recording could not be paused. End it with " + cmd("stop") + " or delete it with "
                        + cmd("delete") + "."
                : "Die Aufnahme ließ sich nicht pausieren. Beenden mit " + cmd("stop") + " oder löschen mit "
                        + cmd("delete") + ".";
    }

    public String stopped() {
        return en
                ? "⏹ Recording ended and saved. Start a new one with " + cmd("start") + "."
                : "⏹ Aufnahme beendet und gespeichert. Neue Aufnahme mit " + cmd("start") + ".";
    }

    // ------------------------------------------------------------- Loeschen

    public String confirmDelete(int seconds) {
        return en
                ? "⚠ The recording is paused. Really delete it? Everything recorded so far will be lost.\n"
                        + "Confirm with " + cmd("yes") + " within " + seconds + " s – cancel with " + cmd("no") + "."
                : "⚠ Die Aufnahme ist pausiert. Wirklich löschen? Alles bisher Aufgenommene geht verloren.\n"
                        + "Bestätigen mit " + cmd("ja") + " innerhalb von " + seconds + " s – abbrechen mit "
                        + cmd("nein") + ".";
    }

    public String deleted() {
        return en
                ? "🗑 Recording deleted – everything recorded so far has been discarded. Start a new one with "
                        + cmd("start") + "."
                : "🗑 Aufnahme gelöscht – alles bisher Aufgenommene wurde verworfen. Neue Aufnahme mit "
                        + cmd("start") + ".";
    }

    public String deleteCancelledResumed() {
        return en
                ? "Not deleted. ▶ The recording continues."
                : "Nicht gelöscht. ▶ Die Aufnahme läuft weiter.";
    }

    public String deleteCancelledPaused() {
        return en
                ? "Not deleted. The recording stays paused – continue with " + cmd("resume") + "."
                : "Nicht gelöscht. Die Aufnahme bleibt pausiert – fortsetzen mit " + cmd("resume") + ".";
    }

    public String deleteTimedOut() {
        return en
                ? "Deletion was not confirmed. The recording stays paused – continue with " + cmd("resume")
                        + ", delete with " + cmd("delete") + "."
                : "Löschen wurde nicht bestätigt. Die Aufnahme bleibt pausiert – fortsetzen mit " + cmd("resume")
                        + ", löschen mit " + cmd("delete") + ".";
    }

    public String nothingToConfirm() {
        return en
                ? "There is nothing to confirm. To delete the recording: " + cmd("delete")
                : "Es gibt nichts zu bestätigen. Aufnahme löschen: " + cmd("delete");
    }

    public String nothingToCancel() {
        return en
                ? "There is nothing to cancel. All commands: " + cmd("help")
                : "Es gibt nichts abzubrechen. Alle Befehle: " + cmd("help");
    }

    // ------------------------------------------------- Meldungen ohne Befehl

    /** Nach einem Stopp ohne Chat-Befehl (Teilnehmer weg, Frontend). */
    public String endedNotice() {
        return en
                ? "Recording ended. Start a new one with " + cmd("start") + "."
                : "Aufzeichnung beendet. Neue Aufnahme mit " + cmd("start") + ".";
    }

    /** Nach Pause/Weiter ueber die Weboberflaeche. */
    public String pausedByOwner() {
        return en
                ? "⏸ The recording was paused via the web interface. Continue with " + cmd("resume") + "."
                : "⏸ Die Aufnahme wurde über die Weboberfläche pausiert. Fortsetzen mit " + cmd("resume") + ".";
    }

    public String resumedByOwner() {
        return en
                ? "▶ The recording was continued via the web interface. Pause with " + cmd("pause") + "."
                : "▶ Die Aufnahme wurde über die Weboberfläche fortgesetzt. Pausieren mit " + cmd("pause") + ".";
    }
}
