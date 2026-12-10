package bbbbot.notify;

import bbbbot.config.AppProperties;
import bbbbot.domain.AppUser;
import bbbbot.domain.ProcessingJob;
import bbbbot.domain.Recording;
import bbbbot.repository.Repositories.AppUserRepo;
import bbbbot.repository.Repositories.ProcessingJobRepo;
import bbbbot.repository.Repositories.RecordingRepo;
import bbbbot.settings.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Sammelmeldung an die Admins (#41): Nach dem Ende des Verarbeitungsfensters
 * ({@code processing.windowEnd}) eine Mail an alle Admin-Konten mit Adresse
 * und eine Meldung an den installationsweiten Webhook - aber nur, wenn seit der
 * letzten Meldung Auftraege endgueltig gescheitert und noch nicht bestaetigt sind.
 *
 * <p>Jeder Fehlschlag steht nur einmal in einer Meldung: Gemeldete Auftraege
 * bekommen {@code digest_reported_at}, das ueberdauert Neustarts. Wurde die
 * Meldung verpasst (Server war aus), holt der erste Lauf danach sie nach.
 * Fehlschlaege nach dem Fensterende warten auf die naechste Meldung.
 */
@Service
public class AdminDigestService {

    private static final Logger log = LoggerFactory.getLogger(AdminDigestService.class);

    /** So viele Fehlschlaege werden einzeln aufgefuehrt, der Rest nur gezaehlt. */
    static final int MAX_LISTED = 20;

    private final SettingsService settings;
    private final ProcessingJobRepo jobRepo;
    private final RecordingRepo recordingRepo;
    private final AppUserRepo userRepo;
    private final AppProperties props;
    private final NotificationService mail;
    private final WebhookService webhooks;
    private final Clock clock;

    /** Fensterende, fuer das die Meldung zuletzt erledigt wurde - je Instanz, nicht statisch. */
    private LocalDateTime handledWindowEnd;

    @org.springframework.beans.factory.annotation.Autowired
    public AdminDigestService(SettingsService settings, ProcessingJobRepo jobRepo, RecordingRepo recordingRepo,
                              AppUserRepo userRepo, AppProperties props, NotificationService mail,
                              WebhookService webhooks) {
        this(settings, jobRepo, recordingRepo, userRepo, props, mail, webhooks, Clock.systemDefaultZone());
    }

    AdminDigestService(SettingsService settings, ProcessingJobRepo jobRepo, RecordingRepo recordingRepo,
                       AppUserRepo userRepo, AppProperties props, NotificationService mail,
                       WebhookService webhooks, Clock clock) {
        this.settings = settings;
        this.jobRepo = jobRepo;
        this.recordingRepo = recordingRepo;
        this.userRepo = userRepo;
        this.props = props;
        this.mail = mail;
        this.webhooks = webhooks;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 90_000)
    public void tick() {
        try {
            runIfDue();
        } catch (RuntimeException e) {
            log.warn("Sammelmeldung an die Admins nicht moeglich: {}", e.getMessage());
        }
    }

    /**
     * Einmal je Fensterende: melden, was seit der letzten Meldung gescheitert ist.
     *
     * @return Zahl der gemeldeten Fehlschlaege (0 = nichts verschickt)
     */
    int runIfDue() {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime windowEnd = lastWindowEnd(now, LocalTime.parse(settings.get(SettingsService.PROCESSING_WINDOW_END).trim()));
        if (windowEnd.equals(handledWindowEnd)) return 0;
        int reported = 0;
        if (settings.getBool(SettingsService.NOTIFY_ADMIN_DIGEST)) {
            reported = report(windowEnd.atZone(clock.getZone()).toInstant());
        }
        handledWindowEnd = windowEnd;
        return reported;
    }

    /** Das letzte Fensterende bis jetzt: heute, wenn schon vorbei, sonst gestern. */
    static LocalDateTime lastWindowEnd(LocalDateTime now, LocalTime end) {
        LocalDateTime today = now.toLocalDate().atTime(end);
        return now.isBefore(today) ? today.minusDays(1) : today;
    }

    private int report(Instant until) {
        boolean byMail = mail.mailEnabled();
        boolean byWebhook = webhooks.globalConfigured();
        if (!byMail && !byWebhook) return 0; // kein Kanal - Fehlschlaege bleiben fuer spaeter offen

        List<ProcessingJob> failures = jobRepo
                .findByStatusAndAcknowledgedAtIsNullAndDigestReportedAtIsNullOrderByFinishedAtAsc(ProcessingJob.Status.FAILED)
                .stream()
                .filter(j -> j.getFinishedAt() == null || j.getFinishedAt().isBefore(until))
                .toList();
        if (failures.isEmpty()) return 0;

        List<Failure> items = failures.stream().map(this::describe).toList();
        List<AppUser> admins = userRepo.findByAdminTrue();
        AppUser linkAccount = admins.stream().filter(a -> a.getAppOrigin() != null).findFirst().orElse(null);

        if (byMail) {
            for (AppUser admin : admins) {
                String to = admin.getEmail() == null ? "" : admin.getEmail().trim();
                if (to.isEmpty()) continue;
                try {
                    mail.deliver(composeMail(to, WebhookService.isEnglish(admin.getLanguage()), items,
                            adminLink(LinkBase.of(props, settings, admin))));
                    log.info("Sammelmeldung ({} Fehlschlaege) an {} verschickt", items.size(), to);
                } catch (RuntimeException e) {
                    log.warn("Sammelmeldung an {} fehlgeschlagen: {}", to, e.getMessage());
                }
            }
        }
        if (byWebhook) {
            String link = adminLink(LinkBase.of(props, settings, linkAccount));
            boolean details = settings.getBool(SettingsService.WEBHOOK_INCLUDE_DETAILS);
            webhooks.sendGlobalAsync(english -> digestNotice(items, link, english, details));
        }
        jobRepo.markDigestReported(failures.stream().map(ProcessingJob::getId).toList(), Instant.now(clock));
        return failures.size();
    }

    /** Ein gescheiterter Auftrag mit den Angaben fuer die Meldung. */
    record Failure(ProcessingJob job, String title, String owner) {}

    private Failure describe(ProcessingJob job) {
        Recording recording = recordingRepo.findById(job.getRecordingId()).orElse(null);
        String title = recording == null ? null : WebhookService.titleOf(recording, false);
        String owner = null;
        if (recording != null && recording.getOwnerId() != null) {
            owner = userRepo.findById(recording.getOwnerId())
                    .map(u -> u.getDisplayName() == null || u.getDisplayName().isBlank() ? u.getUsername() : u.getDisplayName())
                    .orElse(null);
        }
        return new Failure(job, title, owner);
    }

    private static String adminLink(String base) {
        return base == null ? null : base + "/admin?tab=processing";
    }

    static NotificationService.Mail composeMail(String to, boolean english, List<Failure> items, String link) {
        StringBuilder body = new StringBuilder();
        String subject;
        DateTimeFormatter when = DateTimeFormatter.ofPattern(english ? "yyyy-MM-dd HH:mm" : "dd.MM.yyyy HH:mm")
                .withZone(ZoneId.systemDefault());
        if (english) {
            subject = items.size() == 1 ? "1 analysis failed" : items.size() + " analyses failed";
            body.append("Hello,\n\nsince the last report, ").append(items.size() == 1 ? "1 analysis has" : items.size() + " analyses have")
                    .append(" failed for good (all attempts used) and not yet been acknowledged:\n\n");
        } else {
            subject = items.size() == 1 ? "1 Auswertung fehlgeschlagen" : items.size() + " Auswertungen fehlgeschlagen";
            body.append("Hallo,\n\nseit der letzten Meldung ").append(items.size() == 1 ? "ist 1 Auswertung" : "sind " + items.size() + " Auswertungen")
                    .append(" endgültig fehlgeschlagen (alle Versuche verbraucht) und noch nicht bestätigt:\n\n");
        }
        subject = "Meeting Recorder: " + subject;
        for (Failure f : items.subList(0, Math.min(items.size(), MAX_LISTED))) {
            body.append("- ").append(f.title() == null ? f.job().getRecordingId().toString() : f.title());
            if (f.owner() != null) body.append(" (").append(f.owner()).append(')');
            if (f.job().getFinishedAt() != null) body.append(", ").append(when.format(f.job().getFinishedAt()));
            body.append('\n');
            if (f.job().getLastError() != null && !f.job().getLastError().isBlank()) {
                body.append("  ").append(english ? "Reason: " : "Grund: ")
                        .append(WebhookService.shorten(f.job().getLastError()).replace('\n', ' ')).append('\n');
            }
        }
        if (items.size() > MAX_LISTED) {
            body.append(english ? "... and " : "... und ").append(items.size() - MAX_LISTED)
                    .append(english ? " more\n" : " weitere\n");
        }
        if (english) {
            body.append("\nPlease check them under Admin > Processing and acknowledge them there.\n");
            if (link != null) body.append(link).append('\n');
            body.append("\n-- \nMeeting Recorder\nThis report goes to all administrators. Turn it off with notify.adminDigest.\n");
        } else {
            body.append("\nBitte prüfen Sie sie unter Admin > Verarbeitung und bestätigen Sie sie dort.\n");
            if (link != null) body.append(link).append('\n');
            body.append("\n-- \nMeeting Recorder\nDiese Meldung geht an alle Admins. Abschalten über notify.adminDigest.\n");
        }
        return new NotificationService.Mail(to, subject, body.toString());
    }

    /** Webhook-Fassung; ohne Details nur Anzahl, Auftrags- und Aufnahme-IDs. */
    static WebhookNotice digestNotice(List<Failure> items, String link, boolean english, boolean details) {
        String headline = english
                ? (items.size() == 1 ? "1 analysis failed for good" : items.size() + " analyses failed for good")
                : (items.size() == 1 ? "1 Auswertung endgültig fehlgeschlagen" : items.size() + " Auswertungen endgültig fehlgeschlagen");
        List<String> lines = new ArrayList<>();
        List<Map<String, Object>> list = new ArrayList<>();
        for (Failure f : items) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("jobId", f.job().getId().toString());
            entry.put("recordingId", f.job().getRecordingId().toString());
            if (f.job().getFinishedAt() != null) entry.put("failedAt", f.job().getFinishedAt().toString());
            if (details) {
                if (f.title() != null) entry.put("title", f.title());
                if (f.owner() != null) entry.put("owner", f.owner());
                if (f.job().getLastError() != null) entry.put("error", WebhookService.shorten(f.job().getLastError()));
            }
            list.add(entry);
            if (lines.size() < MAX_LISTED && details) {
                String line = "- " + Objects.requireNonNullElse(f.title(), f.job().getRecordingId().toString());
                if (f.owner() != null) line += " (" + f.owner() + ")";
                lines.add(line);
            }
        }
        if (details && items.size() > MAX_LISTED) {
            lines.add((english ? "... and " : "... und ") + (items.size() - MAX_LISTED) + (english ? " more" : " weitere"));
        }
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("occurredAt", Instant.now().toString());
        fields.put("count", items.size());
        fields.put("failures", list);
        return new WebhookNotice("admin.failures", headline, lines, link,
                english ? "Open processing" : "Zur Verarbeitung", fields);
    }
}
