package bbbbot.notify;

import bbbbot.config.AppProperties;
import bbbbot.domain.AppUser;
import bbbbot.domain.ProcessingJob;
import bbbbot.domain.Recording;
import bbbbot.repository.Repositories.AppUserRepo;
import bbbbot.repository.Repositories.ProcessingJobRepo;
import bbbbot.repository.Repositories.RecordingRepo;
import bbbbot.settings.SettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminDigestServiceTest {

    private static final ZoneId ZONE = ZoneOffset.UTC;

    private final Map<String, String> values = new HashMap<>();
    private final List<ProcessingJob> failed = new ArrayList<>();
    private SettingsService settings;
    private ProcessingJobRepo jobRepo;
    private RecordingRepo recordingRepo;
    private AppUserRepo userRepo;
    private NotificationService mail;
    private WebhookService webhooks;
    private AppUser admin;
    private Recording recording;

    @BeforeEach
    void setUp() {
        values.putAll(SettingsService.defaults());
        settings = mock(SettingsService.class);
        when(settings.get(anyString())).thenAnswer(inv -> values.get(inv.<String>getArgument(0)));
        when(settings.getBool(anyString())).thenAnswer(inv -> Boolean.parseBoolean(values.get(inv.<String>getArgument(0))));
        jobRepo = mock(ProcessingJobRepo.class);
        recordingRepo = mock(RecordingRepo.class);
        userRepo = mock(AppUserRepo.class);
        mail = mock(NotificationService.class);
        webhooks = mock(WebhookService.class);
        when(mail.mailEnabled()).thenReturn(true);

        admin = AppUser.create("admin", "Ada Admin", "admin@example.org");
        admin.setAdmin(true);
        AppUser noMail = AppUser.create("admin2", "Ohne Mail", null);
        noMail.setAdmin(true);
        when(userRepo.findByAdminTrue()).thenReturn(List.of(admin, noMail));

        AppUser owner = AppUser.create("m.mustermann", "Max Mustermann", "max@example.org");
        recording = Recording.start(null, owner.getId(), null, "/tmp/x", false, true, false);
        recording.setTitle("Teamrunde");
        when(recordingRepo.findById(recording.getId())).thenReturn(Optional.of(recording));
        when(userRepo.findById(owner.getId())).thenReturn(Optional.of(owner));

        when(jobRepo.findByStatusAndAcknowledgedAtIsNullAndDigestReportedAtIsNullOrderByFinishedAtAsc(ProcessingJob.Status.FAILED))
                .thenAnswer(inv -> List.copyOf(failed));
    }

    private ProcessingJob failure(String finishedAtUtc) {
        ProcessingJob job = ProcessingJob.create(recording.getId(), false);
        job.setStatus(ProcessingJob.Status.FAILED);
        job.setLastError("LLM-Timeout");
        job.setFinishedAt(LocalDateTime.parse(finishedAtUtc).toInstant(ZoneOffset.UTC));
        failed.add(job);
        return job;
    }

    private AdminDigestService at(String nowUtc) {
        Clock clock = Clock.fixed(LocalDateTime.parse(nowUtc).toInstant(ZoneOffset.UTC), ZONE);
        return new AdminDigestService(settings, jobRepo, recordingRepo, userRepo, new AppProperties(), mail, webhooks, clock);
    }

    @Test
    void fensterendeHeuteOderGestern() {
        LocalTime end = LocalTime.of(6, 0);
        assertThat(AdminDigestService.lastWindowEnd(LocalDateTime.parse("2026-12-10T07:00"), end))
                .isEqualTo(LocalDateTime.parse("2026-12-10T06:00"));
        assertThat(AdminDigestService.lastWindowEnd(LocalDateTime.parse("2026-12-10T05:59"), end))
                .isEqualTo(LocalDateTime.parse("2026-12-09T06:00"));
    }

    @Test
    void meldetFehlschlaegeEinmalAnAdminsMitAdresse() {
        ProcessingJob job = failure("2026-12-10T02:00");
        AdminDigestService service = at("2026-12-10T06:01");

        assertThat(service.runIfDue()).isEqualTo(1);
        ArgumentCaptor<NotificationService.Mail> sent = ArgumentCaptor.forClass(NotificationService.Mail.class);
        verify(mail, times(1)).deliver(sent.capture());
        assertThat(sent.getValue().to()).isEqualTo("admin@example.org");
        assertThat(sent.getValue().subject()).isEqualTo("Meeting Recorder: 1 Auswertung fehlgeschlagen");
        assertThat(sent.getValue().body()).contains("Teamrunde (Max Mustermann)").contains("Grund: LLM-Timeout");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<java.util.UUID>> ids = ArgumentCaptor.forClass(Collection.class);
        verify(jobRepo).markDigestReported(ids.capture(), any());
        assertThat(ids.getValue()).containsExactly(job.getId());

        // Gleiches Fensterende: kein zweiter Lauf
        assertThat(service.runIfDue()).isZero();
        verify(mail, times(1)).deliver(any());
    }

    @Test
    void ohneFehlschlaegeKeineMeldung() {
        assertThat(at("2026-12-10T06:01").runIfDue()).isZero();
        verify(mail, never()).deliver(any());
        verify(jobRepo, never()).markDigestReported(any(), any());
    }

    @Test
    void fehlschlaegeNachDemFensterendeWartenAufDieNaechsteMeldung() {
        failure("2026-12-10T09:00");
        assertThat(at("2026-12-10T10:00").runIfDue()).isZero();
        verify(mail, never()).deliver(any());
    }

    @Test
    void verpassteMeldungWirdNachgeholt() {
        // Server war um 06:00 aus, startet um 08:30 - die Meldung kommt beim ersten Lauf
        failure("2026-12-10T03:00");
        assertThat(at("2026-12-10T08:30").runIfDue()).isEqualTo(1);
    }

    @Test
    void abschaltbar() {
        failure("2026-12-10T02:00");
        values.put(SettingsService.NOTIFY_ADMIN_DIGEST, "false");
        assertThat(at("2026-12-10T06:01").runIfDue()).isZero();
        verify(mail, never()).deliver(any());
        verify(jobRepo, never()).markDigestReported(any(), any());
    }

    @Test
    void ohneKanalBleibenFehlschlaegeOffen() {
        failure("2026-12-10T02:00");
        when(mail.mailEnabled()).thenReturn(false);
        when(webhooks.globalConfigured()).thenReturn(false);
        assertThat(at("2026-12-10T06:01").runIfDue()).isZero();
        verify(jobRepo, never()).markDigestReported(any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void webhookBekommtDieMeldungOhneDetails() {
        failure("2026-12-10T02:00");
        when(mail.mailEnabled()).thenReturn(false);
        when(webhooks.globalConfigured()).thenReturn(true);
        assertThat(at("2026-12-10T06:01").runIfDue()).isEqualTo(1);

        ArgumentCaptor<Function<Boolean, WebhookNotice>> notice = ArgumentCaptor.forClass(Function.class);
        verify(webhooks).sendGlobalAsync(notice.capture());
        WebhookNotice n = notice.getValue().apply(false);
        assertThat(n.event()).isEqualTo("admin.failures");
        assertThat(n.headline()).isEqualTo("1 Auswertung endgültig fehlgeschlagen");
        assertThat(n.fields().get("count")).isEqualTo(1);
        assertThat(n.fields().toString()).doesNotContain("Teamrunde").doesNotContain("LLM-Timeout");
        assertThat(n.lines()).isEmpty();
    }

    @Test
    void mailfehlerBeiEinemAdminHaeltDieAnderenNichtAuf() {
        AppUser second = AppUser.create("admin3", "Zweite", "zwei@example.org");
        second.setAdmin(true);
        when(userRepo.findByAdminTrue()).thenReturn(List.of(admin, second));
        doThrow(new IllegalStateException("SMTP weg")).doNothing().when(mail).deliver(any());
        failure("2026-12-10T02:00");

        assertThat(at("2026-12-10T06:01").runIfDue()).isEqualTo(1);
        verify(mail, times(2)).deliver(any());
    }

    @Test
    void englischeMailUndKuerzungDerListe() {
        List<AdminDigestService.Failure> items = new ArrayList<>();
        for (int i = 0; i < AdminDigestService.MAX_LISTED + 3; i++) {
            ProcessingJob job = ProcessingJob.create(recording.getId(), false);
            job.setFinishedAt(Instant.parse("2026-12-10T02:00:00Z"));
            items.add(new AdminDigestService.Failure(job, "R" + i, null));
        }
        NotificationService.Mail m = AdminDigestService.composeMail("a@example.org", true, items,
                "https://rec.example.org/admin?tab=processing");
        assertThat(m.subject()).isEqualTo("Meeting Recorder: 23 analyses failed");
        assertThat(m.body()).contains("... and 3 more").contains("https://rec.example.org/admin?tab=processing");
    }
}
