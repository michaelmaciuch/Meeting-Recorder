package bbbbot.bot;

import java.util.ArrayList;
import java.util.List;

/**
 * Pausen einer laufenden Aufnahme in Wanduhrzeit (epoch ms).
 *
 * <p>Waehrend einer Pause liefert der Recorder keinen Ton: Die Tonspur ist um
 * die Pausen kuerzer als die verstrichene Zeit. Alles, was in Wanduhrzeit
 * protokolliert wird (Sprechanzeige, Playwright-Video), muss deshalb auf die
 * Zeit der Tonspur umgerechnet bzw. um die Pausen gekuerzt werden.
 */
public class PauseTimeline {

    /** Eine Pause; {@code endMs} = 0, solange sie noch laeuft. */
    public record Pause(long startMs, long endMs) {
        public boolean open() { return endMs <= 0; }
    }

    private final List<Pause> pauses = new ArrayList<>();

    public boolean isPaused() {
        return !pauses.isEmpty() && pauses.get(pauses.size() - 1).open();
    }

    public void pause(long nowMs) {
        if (!isPaused()) pauses.add(new Pause(nowMs, 0));
    }

    public void resume(long nowMs) {
        if (!isPaused()) return;
        Pause last = pauses.remove(pauses.size() - 1);
        pauses.add(new Pause(last.startMs(), Math.max(nowMs, last.startMs())));
    }

    /** Beginn der laufenden Pause, oder 0. */
    public long pausedSinceMs() {
        return isPaused() ? pauses.get(pauses.size() - 1).startMs() : 0;
    }

    /** Summe aller Pausen bis {@code nowMs} (die laufende eingeschlossen). */
    public long totalPausedMs(long nowMs) {
        long sum = 0;
        for (Pause p : pauses) sum += (p.open() ? nowMs : p.endMs()) - p.startMs();
        return Math.max(0, sum);
    }

    /** Alle Pausen, eine noch laufende bei {@code nowMs} abgeschlossen. */
    public List<Pause> closed(long nowMs) {
        List<Pause> out = new ArrayList<>();
        for (Pause p : pauses) {
            out.add(p.open() ? new Pause(p.startMs(), Math.max(nowMs, p.startMs())) : p);
        }
        return out;
    }

    public void clear() {
        pauses.clear();
    }

    /**
     * Rechnet ein Intervall in Sekunden ab Aufnahmestart (Wanduhr) auf die Zeit
     * der Tonspur um. Teile in einer Pause fallen weg.
     *
     * @return {start, end} auf der Tonspur, oder null, wenn das Intervall ganz in Pausen liegt
     */
    public double[] toAudioTime(long recordingStartMs, double startSec, double endSec) {
        double start = startSec;
        double end = endSec;
        double shiftStart = 0;
        double shiftEnd = 0;
        for (Pause p : pauses) {
            double ps = (p.startMs() - recordingStartMs) / 1000.0;
            double pe = p.open() ? Double.MAX_VALUE : (p.endMs() - recordingStartMs) / 1000.0;
            double len = pe - ps;
            // Anfang in der Pause -> ans Pausenende schieben; Ende in der Pause -> an den Pausenanfang.
            if (start >= ps && start < pe) start = pe;
            if (end > ps && end <= pe) end = ps;
            if (start >= pe) shiftStart += len;
            if (end >= pe) shiftEnd += len;
        }
        if (end <= start) return null;
        return new double[]{start - shiftStart, end - shiftEnd};
    }
}
