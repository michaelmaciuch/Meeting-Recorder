package bbbbot.recording;

import bbbbot.bot.BotManager;
import bbbbot.domain.Recording;
import bbbbot.repository.Repositories.RecordingRepo;
import bbbbot.settings.SettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RetentionCleanupServiceTest {

    private RecordingRepo recordingRepo;
    private SettingsService settings;
    private BotManager botManager;
    private RetentionCleanupService service;

    @BeforeEach
    void setup() {
        recordingRepo = org.mockito.Mockito.mock(RecordingRepo.class);
        settings = org.mockito.Mockito.mock(SettingsService.class);
        botManager = org.mockito.Mockito.mock(BotManager.class);
        service = new RetentionCleanupService(recordingRepo, new RetentionPolicy(settings), botManager,
                new bbbbot.storage.FileStore(new bbbbot.config.AppProperties(), (bbbbot.storage.ObjectStore) null));

        when(settings.getBool(SettingsService.CLEANUP_ENABLED)).thenReturn(true);
        when(settings.getLong(SettingsService.CLEANUP_OLDER_THAN_DAYS)).thenReturn(90L);
        when(settings.getLong(SettingsService.CLEANUP_TRASH_DAYS)).thenReturn(14L);
        when(settings.getLong(SettingsService.CLEANUP_WARN_DAYS)).thenReturn(7L);
        when(recordingRepo.findExpired(any())).thenReturn(List.of());
        when(recordingRepo.findByTrashedAtBefore(any())).thenReturn(List.of());
    }

    private Recording oldRecording(Recording.Status status) {
        Recording r = Recording.start(null, UUID.randomUUID(), null, "/tmp/does-not-exist", false, false, false);
        r.setStatus(status);
        return r;
    }

    @Test
    void legtAbgelaufeneAufnahmeInDenPapierkorb() {
        Recording r = oldRecording(Recording.Status.DONE);
        when(recordingRepo.findExpired(any())).thenReturn(List.of(r));

        service.cleanup();

        assertThat(r.getTrashedAt()).isNotNull();
        verify(recordingRepo).save(r);
        verify(recordingRepo, never()).delete(any());
    }

    @Test
    void loeschtOhneNachfristSofort() {
        when(settings.getLong(SettingsService.CLEANUP_TRASH_DAYS)).thenReturn(0L);
        Recording r = oldRecording(Recording.Status.DONE);
        when(recordingRepo.findExpired(any())).thenReturn(List.of(r));

        service.cleanup();

        verify(recordingRepo, times(1)).delete(r);
    }

    @Test
    void loeschtNachAblaufDerNachfristEndgueltig() {
        Recording r = oldRecording(Recording.Status.DONE);
        r.setTrashedAt(Instant.now().minus(Duration.ofDays(15)));
        when(recordingRepo.findByTrashedAtBefore(any())).thenReturn(List.of(r));

        service.cleanup();

        verify(recordingRepo, times(1)).delete(r);
    }

    @Test
    void ueberspringtNochLaufendeVerarbeitung() {
        Recording r = oldRecording(Recording.Status.PROCESSING);
        when(recordingRepo.findExpired(any())).thenReturn(List.of(r));

        service.cleanup();

        assertThat(r.getTrashedAt()).isNull();
        verify(recordingRepo, never()).delete(any());
    }

    @Test
    void ueberspringtAktivAufnehmende() {
        Recording r = oldRecording(Recording.Status.DONE);
        when(recordingRepo.findExpired(any())).thenReturn(List.of(r));
        when(botManager.isRecordingActive(r.getId())).thenReturn(true);

        service.cleanup();

        assertThat(r.getTrashedAt()).isNull();
        verify(recordingRepo, never()).delete(any());
    }

    @Test
    void machtNichtsWennDeaktiviert() {
        when(settings.getBool(SettingsService.CLEANUP_ENABLED)).thenReturn(false);

        service.cleanup();

        verify(recordingRepo, never()).findExpired(any());
        verify(recordingRepo, never()).findByTrashedAtBefore(any());
        verify(recordingRepo, never()).delete(any());
    }

    @Test
    void policyBerechnetAblaufUndVorwarnung() {
        RetentionPolicy.Rules rules = new RetentionPolicy.Rules(true, 90, 14, 7);
        Instant now = Instant.now();
        Recording r = oldRecording(Recording.Status.DONE);
        r.setRetentionFrom(now.minus(Duration.ofDays(85)));

        assertThat(RetentionPolicy.expiresAt(r, rules)).isEqualTo(r.getRetentionFrom().plus(Duration.ofDays(90)));
        assertThat(RetentionPolicy.expiringSoon(r, rules, now)).isTrue();

        r.setKeepForever(true);
        assertThat(RetentionPolicy.expiresAt(r, rules)).isNull();
        assertThat(RetentionPolicy.expiringSoon(r, rules, now)).isFalse();

        r.setKeepForever(false);
        r.setTrashedAt(now);
        assertThat(RetentionPolicy.expiresAt(r, rules)).isNull();
        assertThat(RetentionPolicy.purgeAt(r, rules)).isEqualTo(now.plus(Duration.ofDays(14)));

        assertThat(RetentionPolicy.expiresAt(oldRecording(Recording.Status.DONE),
                new RetentionPolicy.Rules(false, 90, 14, 7))).isNull();
    }
}
