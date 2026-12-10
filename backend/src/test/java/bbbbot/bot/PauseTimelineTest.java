package bbbbot.bot;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** Pausen: Summen und Umrechnung der Sprechanzeige auf die Zeit der Tonspur. */
class PauseTimelineTest {

    private static final long T0 = 1_000_000L;

    @Test
    void pauseUndFortsetzen() {
        PauseTimeline t = new PauseTimeline();
        assertThat(t.isPaused()).isFalse();
        t.pause(T0 + 10_000);
        t.pause(T0 + 11_000); // doppelt: zaehlt nicht
        assertThat(t.isPaused()).isTrue();
        assertThat(t.pausedSinceMs()).isEqualTo(T0 + 10_000);
        assertThat(t.totalPausedMs(T0 + 15_000)).isEqualTo(5_000);
        t.resume(T0 + 20_000);
        assertThat(t.isPaused()).isFalse();
        assertThat(t.totalPausedMs(T0 + 99_000)).isEqualTo(10_000);
        assertThat(t.closed(T0 + 99_000)).hasSize(1);
    }

    @Test
    void laufendePauseWirdBeimAbschliessenBeendet() {
        PauseTimeline t = new PauseTimeline();
        t.pause(T0 + 5_000);
        assertThat(t.closed(T0 + 8_000).get(0).endMs()).isEqualTo(T0 + 8_000);
    }

    @Test
    void sprechzeitenWerdenUmPausenVerschoben() {
        PauseTimeline t = new PauseTimeline();
        t.pause(T0 + 10_000);
        t.resume(T0 + 20_000);

        // vor der Pause: unveraendert
        assertThat(t.toAudioTime(T0, 2, 5)).containsExactly(2, 5);
        // nach der Pause: 10 s frueher
        assertThat(t.toAudioTime(T0, 25, 30)).containsExactly(15, 20);
        // ganz in der Pause: faellt weg
        assertThat(t.toAudioTime(T0, 12, 18)).isNull();
        // ueber die Pause hinweg: Pause herausgeschnitten
        double[] across = t.toAudioTime(T0, 8, 22);
        assertThat(across[0]).isCloseTo(8, within(1e-9));
        assertThat(across[1]).isCloseTo(12, within(1e-9));
        // beginnt in der Pause: ab Pausenende
        assertThat(t.toAudioTime(T0, 15, 25)).containsExactly(10, 15);
    }

    @Test
    void offenePauseSchneidetAb() {
        PauseTimeline t = new PauseTimeline();
        t.pause(T0 + 10_000);
        assertThat(t.toAudioTime(T0, 8, 30)).containsExactly(8, 10);
        assertThat(t.toAudioTime(T0, 12, 30)).isNull();
    }
}
