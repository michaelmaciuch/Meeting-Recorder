package bbbbot.recording;

import bbbbot.config.AppProperties;
import bbbbot.domain.BotSession;
import bbbbot.domain.Recording;
import bbbbot.domain.SummaryChoice;
import bbbbot.media.FfmpegService;
import bbbbot.repository.Repositories.BotSessionRepo;
import bbbbot.repository.Repositories.ProcessingJobRepo;
import bbbbot.repository.Repositories.RecordingRepo;
import bbbbot.repository.Repositories.RecordingSegmentRepo;
import bbbbot.settings.SettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Issue #36: Die Schlagworte eines Bots (aus Vorlage oder Startformular) landen
 * beim Anlegen der Aufnahme automatisch an ihr.
 */
class RecordingAutoTagsTest {

    @TempDir
    Path storageRoot;

    private BotSessionRepo sessionRepo;
    private RecordingTagService tagService;
    private RecordingService service;

    @BeforeEach
    void setup() {
        RecordingRepo recordingRepo = mock(RecordingRepo.class);
        sessionRepo = mock(BotSessionRepo.class);
        tagService = mock(RecordingTagService.class);
        AppProperties props = new AppProperties();
        props.getStorage().setRootDir(storageRoot.toString());
        when(recordingRepo.save(any(Recording.class))).thenAnswer(inv -> inv.getArgument(0));

        service = new RecordingService(props, mock(FfmpegService.class), mock(SettingsService.class),
                recordingRepo, mock(RecordingSegmentRepo.class), mock(ProcessingJobRepo.class), sessionRepo,
                mock(bbbbot.sharing.BotTemplateAccess.class),
                new bbbbot.storage.FileStore(props, (bbbbot.storage.ObjectStore) null), tagService);
    }

    private BotSession session(List<String> tags) {
        BotSession s = BotSession.create("https://bbb.example.org/b/x", "Bot", UUID.randomUUID(),
                true, false, true, false);
        s.setAutoTags(tags);
        when(sessionRepo.findById(s.getId())).thenReturn(Optional.of(s));
        return s;
    }

    @Test
    void schlagworteDerSessionWerdenGesetzt() {
        BotSession s = session(List.of("Jour fixe", "Team"));
        Recording r = service.createRecording(s.getId(), s.getCreatedBy(), s.getMeetingUrl(),
                false, true, false, null, SummaryChoice.DEFAULT, null);
        verify(tagService).applyAutoTags(r.getId(), List.of("Jour fixe", "Team"));
    }

    @Test
    void ohneSchlagworteKeinAufruf() {
        BotSession s = session(List.of());
        service.createRecording(s.getId(), s.getCreatedBy(), s.getMeetingUrl(),
                false, true, false, null, SummaryChoice.DEFAULT, null);
        verify(tagService, never()).applyAutoTags(any(), anyList());
    }

    @Test
    void fehlerBeimTaggenVerhindertDieAufnahmeNicht() {
        BotSession s = session(List.of("Team"));
        org.mockito.Mockito.doThrow(new IllegalStateException("DB weg"))
                .when(tagService).applyAutoTags(any(), eq(List.of("Team")));
        Recording r = service.createRecording(s.getId(), s.getCreatedBy(), s.getMeetingUrl(),
                false, true, false, null, SummaryChoice.DEFAULT, null);
        org.assertj.core.api.Assertions.assertThat(r).isNotNull();
    }
}
