package bbbbot.notify;

import bbbbot.config.AppProperties;
import bbbbot.domain.AppUser;
import bbbbot.domain.Recording;
import bbbbot.repository.Repositories.AppUserRepo;
import bbbbot.repository.Repositories.RecordingRepo;
import bbbbot.settings.SettingsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Webhook-Benachrichtigung (#40): dieselben Anlaesse wie die Mail - Auswertung
 * fertig oder endgueltig gescheitert - an das installationsweite Ziel
 * ({@code webhook.url}, bekommt alles) und an das eigene Ziel des Besitzers,
 * wenn er den Kanal Webhook gewaehlt hat (#42).
 *
 * <p>Wie bei der Mail gilt: Nichts hier darf die Verarbeitung aufhalten. Die
 * Aufrufe laufen in einem eigenen Thread mit Zeitlimit, Fehler landen nur im Log.
 * Weiterleitungen werden nicht verfolgt (SSRF), Ziele der Nutzer vor jedem
 * Aufruf mit {@link WebhookTargetGuard} geprueft.
 *
 * <p>Signatur: Ist ein Secret gesetzt, tragen die Aufrufe
 * {@code X-MeetingRecorder-Timestamp} (Unix-Sekunden) und
 * {@code X-MeetingRecorder-Signature: sha256=<hex>} - HMAC-SHA256 ueber
 * {@code <timestamp>.<body>}.
 */
@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    static final String HEADER_EVENT = "X-MeetingRecorder-Event";
    static final String HEADER_TIMESTAMP = "X-MeetingRecorder-Timestamp";
    static final String HEADER_SIGNATURE = "X-MeetingRecorder-Signature";
    /** Laenge, ab der ein Fehlertext gekuerzt wird. */
    private static final int MAX_ERROR_CHARS = 300;
    /** So viel der Antwort eines abgelehnten Aufrufs kommt in Log und Testergebnis. */
    private static final int MAX_RESPONSE_CHARS = 200;

    /** Ein Ziel: Adresse, Format, Secret, Sprache; {@code guarded} = Ziel eines Nutzers. */
    public record Target(String url, WebhookNotice.Format format, String secret, boolean english, boolean guarded) {}

    /** Ergebnis eines Testaufrufs. */
    public record TestResult(boolean success, String message) {}

    /** Ein POST; im Test ersetzbar. Gibt den HTTP-Status zurueck, wirft bei Netzfehlern. */
    @FunctionalInterface
    public interface Transport {
        Response post(URI uri, String body, Map<String, String> headers, Duration timeout)
                throws IOException, InterruptedException;
    }

    public record Response(int status, String body) {}

    private final SettingsService settings;
    private final AppUserRepo userRepo;
    private final RecordingRepo recordingRepo;
    private final AppProperties props;
    private final Executor executor;
    private final Transport transport;
    private final WebhookTargetGuard guard;
    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    public WebhookService(SettingsService settings, AppUserRepo userRepo, RecordingRepo recordingRepo,
                          AppProperties props) {
        this(settings, userRepo, recordingRepo, props,
                Executors.newSingleThreadExecutor(r -> {
                    Thread t = new Thread(r, "webhook");
                    t.setDaemon(true);
                    return t;
                }),
                WebhookService::httpPost, WebhookTargetGuard.withSystemDns());
    }

    /** Fuer Tests: Aufruf im aufrufenden Thread, ohne Netz. */
    WebhookService(SettingsService settings, AppUserRepo userRepo, RecordingRepo recordingRepo,
                   AppProperties props, Executor executor, Transport transport, WebhookTargetGuard guard) {
        this.settings = settings;
        this.userRepo = userRepo;
        this.recordingRepo = recordingRepo;
        this.props = props;
        this.executor = executor;
        this.transport = transport;
        this.guard = guard;
    }

    /** Webhooks insgesamt freigegeben? */
    public boolean enabled() {
        return settings.getBool(SettingsService.WEBHOOK_ENABLED);
    }

    /** Duerfen Nutzer ein eigenes Ziel eintragen? Nur bei freigegebenen Webhooks. */
    public boolean userTargetsEnabled() {
        return enabled() && settings.getBool(SettingsService.WEBHOOK_USER_TARGETS);
    }

    /**
     * Meldung zu einer Aufnahme an alle passenden Ziele. Kehrt sofort zurueck
     * und wirft nie.
     */
    public void recordingFinished(UUID recordingId, NotificationService.Outcome outcome, String error) {
        try {
            if (!enabled()) return;
            executor.execute(() -> deliverRecordingQuietly(recordingId, outcome, error));
        } catch (RuntimeException e) {
            log.warn("Webhook fuer Aufnahme {} nicht moeglich: {}", recordingId, e.getMessage());
        }
    }

    /** Meldung an das installationsweite Ziel (Sammelmeldung #41). Kehrt sofort zurueck, wirft nie. */
    void sendGlobalAsync(java.util.function.Function<Boolean, WebhookNotice> noticeForLanguage) {
        try {
            if (!enabled()) return;
            Target target = globalTarget();
            if (target == null) return;
            executor.execute(() -> deliverQuietly(target, noticeForLanguage.apply(target.english()), "Sammelmeldung"));
        } catch (RuntimeException e) {
            log.warn("Webhook-Sammelmeldung nicht moeglich: {}", e.getMessage());
        }
    }

    /** Ist ein installationsweites Ziel eingerichtet (und Webhooks an)? */
    boolean globalConfigured() {
        return enabled() && globalTarget() != null;
    }

    private void deliverRecordingQuietly(UUID recordingId, NotificationService.Outcome outcome, String error) {
        try {
            for (Map.Entry<Target, WebhookNotice> e : prepare(recordingId, outcome, error).entrySet()) {
                deliverQuietly(e.getKey(), e.getValue(), "Aufnahme " + recordingId);
            }
        } catch (RuntimeException e) {
            log.warn("Webhook ({}) fuer Aufnahme {} fehlgeschlagen: {}", outcome, recordingId, e.getMessage());
        }
    }

    private void deliverQuietly(Target target, WebhookNotice notice, String what) {
        try {
            deliver(target, notice);
            log.info("Webhook {} ({}) an {} verschickt", notice.event(), what, hostOf(target.url()));
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.warn("Webhook {} ({}) an {} fehlgeschlagen: {}", notice.event(), what, hostOf(target.url()),
                    describe(e));
        }
    }

    /**
     * Ziele mit ihrer Meldung fuer diese Aufnahme: das installationsweite (falls
     * gesetzt) und das des Besitzers (falls Kanal Webhook und Ziel eingetragen).
     */
    Map<Target, WebhookNotice> prepare(UUID recordingId, NotificationService.Outcome outcome, String error) {
        Map<Target, WebhookNotice> result = new LinkedHashMap<>();
        Recording recording = recordingRepo.findById(recordingId).orElse(null);
        if (recording == null) return result;
        AppUser owner = recording.getOwnerId() == null ? null : userRepo.findById(recording.getOwnerId()).orElse(null);
        boolean details = settings.getBool(SettingsService.WEBHOOK_INCLUDE_DETAILS);
        String linkBase = LinkBase.of(props, settings, owner);

        Target global = globalTarget();
        if (global != null) {
            result.put(global, recordingNotice(recording, owner, outcome, error, linkBase, global.english(), details, true));
        }
        Target own = owner == null ? null : userTarget(owner);
        if (own != null) {
            result.put(own, recordingNotice(recording, owner, outcome, error, linkBase, own.english(), details, false));
        }
        return result;
    }

    Target globalTarget() {
        String url = settings.get(SettingsService.WEBHOOK_URL).trim();
        if (url.isEmpty()) return null;
        return new Target(url, WebhookNotice.Format.parse(settings.get(SettingsService.WEBHOOK_FORMAT)),
                settings.get(SettingsService.WEBHOOK_SECRET),
                "en".equalsIgnoreCase(settings.get(SettingsService.WEBHOOK_LANGUAGE).trim()), false);
    }

    /** Eigenes Ziel des Nutzers, wenn er es nutzen will und darf - sonst null. */
    Target userTarget(AppUser user) {
        if (!user.getNotifyChannel().webhook() || !settings.getBool(SettingsService.WEBHOOK_USER_TARGETS)) return null;
        return configuredUserTarget(user);
    }

    private Target configuredUserTarget(AppUser user) {
        String url = user.getWebhookUrl();
        if (url == null || url.isBlank()) return null;
        return new Target(url.trim(), WebhookNotice.Format.parse(user.getWebhookFormat()), user.getWebhookSecret(),
                isEnglish(user.getLanguage()), true);
    }

    /**
     * Prueft ein Ziel, das ein Nutzer eintragen will.
     *
     * @throws WebhookTargetGuard.RejectedTargetException mit verstaendlichem Grund
     */
    public void validateUserTarget(String url) {
        guard.check(url, settings.get(SettingsService.WEBHOOK_ALLOWED_HOSTS));
    }

    /** Ein Aufruf, synchron; wirft bei Netzfehler, abgelehntem Ziel oder Nicht-2xx-Antwort. */
    void deliver(Target target, WebhookNotice notice) throws IOException, InterruptedException {
        URI uri = target.guarded()
                ? guard.check(target.url(), settings.get(SettingsService.WEBHOOK_ALLOWED_HOSTS))
                : WebhookTargetGuard.parse(target.url());
        String body = notice.render(target.format(), json);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json; charset=utf-8");
        headers.put(HEADER_EVENT, notice.event());
        String secret = target.secret();
        if (secret != null && !secret.isBlank()) {
            String timestamp = String.valueOf(Instant.now().getEpochSecond());
            headers.put(HEADER_TIMESTAMP, timestamp);
            headers.put(HEADER_SIGNATURE, "sha256=" + sign(secret, timestamp + "." + body));
        }
        Response response = transport.post(uri, body, headers,
                Duration.ofSeconds(settings.getInt(SettingsService.WEBHOOK_TIMEOUT_SECONDS)));
        if (response.status() < 200 || response.status() >= 300) {
            String answer = response.body() == null ? "" : response.body().strip();
            if (answer.length() > MAX_RESPONSE_CHARS) answer = answer.substring(0, MAX_RESPONSE_CHARS) + " …";
            throw new IOException("HTTP " + response.status() + (answer.isEmpty() ? "" : ": " + answer));
        }
    }

    /** HMAC-SHA256 in Hex - so pruefbar mit einer Zeile in jeder Sprache. */
    static String sign(String secret, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 nicht verfuegbar", e);
        }
    }

    // ---- Tests aus Admin-Bereich und Konto ----

    /** Testmeldung an das installationsweite Ziel - auch bei ausgeschalteten Webhooks. */
    public TestResult testGlobal(boolean english) {
        Target target = globalTarget();
        if (target == null) {
            return new TestResult(false, english
                    ? "No webhook address entered (webhook.url)."
                    : "Keine Webhook-Adresse eingetragen (webhook.url).");
        }
        return test(target, english);
    }

    /** Testmeldung an das eigene Ziel des Nutzers - unabhaengig vom gewaehlten Kanal. */
    public TestResult testUser(AppUser user) {
        boolean english = isEnglish(user.getLanguage());
        if (!userTargetsEnabled()) {
            return new TestResult(false, english
                    ? "Webhooks are not available on this server."
                    : "Webhooks sind auf diesem Server nicht freigegeben.");
        }
        Target target = configuredUserTarget(user);
        if (target == null) {
            return new TestResult(false, english ? "No webhook address saved." : "Keine Webhook-Adresse gespeichert.");
        }
        return test(target, english);
    }

    private TestResult test(Target target, boolean english) {
        WebhookNotice notice = new WebhookNotice("test",
                english ? "Meeting Recorder: test message" : "Meeting Recorder: Testnachricht",
                List.of(english ? "If this message arrived, the webhook is set up correctly."
                        : "Ist diese Nachricht angekommen, ist der Webhook richtig eingerichtet."),
                null, null, Map.of("occurredAt", Instant.now().toString()));
        try {
            deliver(target, notice);
            return new TestResult(true, english
                    ? "Test message sent to " + hostOf(target.url()) + "."
                    : "Testnachricht an " + hostOf(target.url()) + " verschickt.");
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return new TestResult(false, (english ? "Sending failed: " : "Versand fehlgeschlagen: ") + describe(e));
        }
    }

    // ---- Inhalte ----

    /**
     * Meldung zu einer Aufnahme. Ohne Details nur Ereignis, Aufnahme-ID und Link -
     * Titel, Besitzer und Fehlertext gehen erst mit {@code webhook.includeDetails}
     * hinaus, weil Ziele oft Cloud-Dienste sind.
     *
     * @param forGlobal fuer das installationsweite Ziel: nennt den Besitzer (mit Details)
     */
    static WebhookNotice recordingNotice(Recording recording, AppUser owner, NotificationService.Outcome outcome,
                                         String error, String linkBase, boolean english, boolean details,
                                         boolean forGlobal) {
        String event = "recording." + outcome.name().toLowerCase(Locale.ROOT);
        String headline = switch (outcome) {
            case DONE -> english ? "Analysis ready" : "Auswertung fertig";
            case TRANSCRIBED -> english ? "Transcript ready" : "Transkript fertig";
            case NO_CONTENT -> english ? "Analysis finished without summary (too little content)"
                    : "Auswertung abgeschlossen, ohne Zusammenfassung (zu wenig Inhalt)";
            case FAILED -> english ? "Analysis failed, even after several attempts"
                    : "Auswertung auch nach mehreren Versuchen fehlgeschlagen";
        };
        List<String> lines = new ArrayList<>();
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("occurredAt", Instant.now().toString());
        fields.put("recordingId", recording.getId().toString());
        fields.put("outcome", outcome.name().toLowerCase(Locale.ROOT));
        if (details) {
            String title = titleOf(recording, english);
            headline = headline + ": " + title;
            fields.put("title", title);
            if (forGlobal && owner != null) {
                String name = owner.getDisplayName() == null || owner.getDisplayName().isBlank()
                        ? owner.getUsername() : owner.getDisplayName();
                lines.add((english ? "Owner: " : "Besitzer: ") + name);
                fields.put("owner", name);
            }
            if (outcome == NotificationService.Outcome.FAILED && error != null && !error.isBlank()) {
                String reason = shorten(error);
                lines.add((english ? "Reason: " : "Grund: ") + reason);
                fields.put("error", reason);
            }
        } else if (linkBase == null) {
            // Ohne Link bliebe sonst nichts, woran man die Aufnahme wiederfindet.
            lines.add((english ? "Recording ID: " : "Aufnahme-ID: ") + recording.getId());
        }
        String link = linkBase == null ? null : linkBase + "/recordings/" + recording.getId();
        return new WebhookNotice(event, headline, lines, link,
                english ? "Open the recording" : "Zur Aufnahme", fields);
    }

    // ---- Versand ----

    private static Response httpPost(URI uri, String body, Map<String, String> headers, Duration timeout)
            throws IOException, InterruptedException {
        // Je Aufruf frisch: Zeitlimit ist zur Laufzeit aenderbar, Webhooks sind selten.
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        headers.forEach(request::header);
        HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        return new Response(response.statusCode(), response.body());
    }

    static String titleOf(Recording recording, boolean english) {
        if (recording.getTitle() != null && !recording.getTitle().isBlank()) return recording.getTitle().trim();
        if (recording.getStartedAt() == null) return english ? "Recording" : "Aufnahme";
        String when = DateTimeFormatter.ofPattern(english ? "yyyy-MM-dd HH:mm" : "dd.MM.yyyy HH:mm")
                .withZone(ZoneId.systemDefault())
                .format(recording.getStartedAt());
        return (english ? "Recording from " : "Aufnahme vom ") + when;
    }

    static String shorten(String text) {
        String t = text.strip();
        return t.length() <= MAX_ERROR_CHARS ? t : t.substring(0, MAX_ERROR_CHARS) + " …";
    }

    static boolean isEnglish(String language) {
        return language != null && language.trim().toLowerCase(Locale.ROOT).startsWith("en");
    }

    /** Nur der Host ins Log - Pfade von Webhooks enthalten oft das Zugangstoken. */
    static String hostOf(String url) {
        try {
            String host = URI.create(url.trim()).getHost();
            return host == null ? "(ungueltige Adresse)" : host;
        } catch (RuntimeException e) {
            return "(ungueltige Adresse)";
        }
    }

    private static String describe(Exception e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            message = e.getClass().getSimpleName();
            if (e instanceof java.net.http.HttpTimeoutException) message = "Zeitlimit ueberschritten";
        }
        return message;
    }
}
