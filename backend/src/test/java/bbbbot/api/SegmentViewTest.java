package bbbbot.api;

import bbbbot.config.AppProperties;
import bbbbot.domain.RecordingSegment;
import bbbbot.storage.FileStore;
import bbbbot.storage.ObjectStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code hasAudio} steuert im Frontend die Wiedergabe (Player, Sprung aus dem
 * Transkript). Es darf deshalb nicht schon dann true sein, wenn nur ein Pfad in
 * der Datenbank steht - bei alten Aufnahmen kann die Datei laengst weg sein.
 */
class SegmentViewTest {

    @TempDir
    Path dir;

    /** Lokaler Store ohne Ablage - mit Ablage gilt jede Datei als vorhanden. */
    private FileStore store;

    @BeforeEach
    void setUp() {
        AppProperties props = new AppProperties();
        props.getStorage().setRootDir(dir.toString());
        store = new FileStore(props, (ObjectStore) null);
    }

    @Test
    void vorhandeneDateiGiltAlsAbspielbar() throws IOException {
        Path mp3 = Files.writeString(dir.resolve("0.mp3"), "audio", StandardCharsets.UTF_8);

        assertThat(Dtos.SegmentView.of(segment(mp3.toString()), store).hasAudio()).isTrue();
    }

    @Test
    void fehlendeDateiGiltNichtAlsAbspielbar() {
        String missing = dir.resolve("weg.mp3").toString();

        assertThat(Dtos.SegmentView.of(segment(missing), store).hasAudio()).isFalse();
    }

    /**
     * Regression: Der Ablage-Modus war ein statisches Feld, das jeder FileStore
     * beim Bauen setzte. Lief vorher ein Test mit Bucket (FileStoreTest), galt hier
     * auch die fehlende Datei als vorhanden - je nach Reihenfolge der Testklassen.
     */
    @Test
    void einStoreMitAblageWirktNichtAufAndere() {
        AppProperties props = new AppProperties();
        props.getStorage().setRootDir(dir.toString());
        FileStore remote = new FileStore(props, org.mockito.Mockito.mock(ObjectStore.class));
        String missing = dir.resolve("weg.mp3").toString();

        assertThat(Dtos.SegmentView.of(segment(missing), remote).hasAudio()).isTrue();
        assertThat(Dtos.SegmentView.of(segment(missing), store).hasAudio()).isFalse();
    }

    @Test
    void ohnePfadGibtEsKeinAudio() {
        assertThat(Dtos.SegmentView.of(segment(null), store).hasAudio()).isFalse();
        assertThat(Dtos.SegmentView.of(segment("  "), store).hasAudio()).isFalse();
    }

    private static RecordingSegment segment(String mp3Path) {
        RecordingSegment segment = RecordingSegment.create(UUID.randomUUID(), 0, "/tmp/x.webm");
        segment.setStatus(RecordingSegment.Status.READY);
        segment.setMp3Path(mp3Path);
        return segment;
    }
}
