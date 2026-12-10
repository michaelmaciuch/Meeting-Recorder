package bbbbot.recording;

import bbbbot.bot.BotManager;
import bbbbot.domain.Recording;
import bbbbot.repository.Repositories.RecordingRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;

/**
 * Setzt die Aufbewahrungsrichtlinie durch (cleanup.*), siehe {@link RetentionPolicy}.
 *
 * <p>Zwei Stufen (#10): Abgelaufene Aufnahmen wandern zuerst in den Papierkorb
 * und verschwinden aus allen Listen und Freigaben; der Besitzer kann sie dort
 * innerhalb von cleanup.trashDays zurückholen. Erst danach wird endgültig
 * gelöscht - Verzeichnis samt Dateien und per DB-Cascade Segmente,
 * Zusammenfassungen, Jobs und Freigaben. Mit cleanup.trashDays = 0 wird wie
 * früher sofort gelöscht.
 *
 * <p>Nie angefasst: als "dauerhaft behalten" markierte Aufnahmen sowie solche,
 * die noch laufen oder verarbeitet werden. Ist die Aufbewahrung ausgeschaltet,
 * ruht auch der Papierkorb - was darin liegt, bleibt wiederherstellbar.
 */
@Service
public class RetentionCleanupService {

    private static final Logger log = LoggerFactory.getLogger(RetentionCleanupService.class);

    /** Aufnahmen, die noch laufen oder verarbeitet werden, werden nie automatisch geloescht. */
    private static final Set<Recording.Status> PROTECTED = EnumSet.of(
            Recording.Status.RECORDING, Recording.Status.FINALIZING, Recording.Status.PROCESSING);

    private final RecordingRepo recordingRepo;
    private final RetentionPolicy policy;
    private final BotManager botManager;
    private final bbbbot.storage.FileStore store;

    public RetentionCleanupService(RecordingRepo recordingRepo, RetentionPolicy policy, BotManager botManager,
                                   bbbbot.storage.FileStore store) {
        this.recordingRepo = recordingRepo;
        this.policy = policy;
        this.botManager = botManager;
        this.store = store;
    }

    /** Stuendliche Pruefung (leichtgewichtig, wenn nichts zu tun ist). */
    @Scheduled(fixedDelay = 3_600_000, initialDelay = 300_000)
    public void cleanup() {
        RetentionPolicy.Rules rules = policy.rules();
        if (!rules.active()) return;
        Instant now = Instant.now();

        int trashed = 0;
        int deleted = 0;
        for (Recording r : recordingRepo.findExpired(now.minus(Duration.ofDays(rules.days())))) {
            if (PROTECTED.contains(r.getStatus())) continue;
            if (botManager.isRecordingActive(r.getId())) continue;
            if (rules.trashDays() > 0) {
                r.setTrashedAt(now);
                recordingRepo.save(r);
                trashed++;
            } else {
                delete(r);
                deleted++;
            }
        }
        for (Recording r : recordingRepo.findByTrashedAtBefore(now.minus(Duration.ofDays(rules.trashDays())))) {
            if (r.isKeepForever() || PROTECTED.contains(r.getStatus())) continue;
            delete(r);
            deleted++;
        }
        if (trashed > 0) {
            log.info("Aufbewahrung: {} Aufnahme(n) aelter als {} Tage in den Papierkorb gelegt (Nachfrist {} Tage)",
                    trashed, rules.days(), rules.trashDays());
        }
        if (deleted > 0) {
            log.info("Aufbewahrung: {} Aufnahme(n) endgueltig geloescht", deleted);
        }
    }

    private void delete(Recording r) {
        Path dir = r.getDirectory() == null ? null : Path.of(r.getDirectory());
        if (dir != null && !store.deleteDirectory(dir)) {
            log.warn("Verzeichnis der abgelaufenen Aufnahme {} konnte nicht vollstaendig geloescht werden", dir);
        }
        recordingRepo.delete(r);
    }
}
