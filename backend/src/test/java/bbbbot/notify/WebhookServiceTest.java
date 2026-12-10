package bbbbot.notify;

import bbbbot.config.AppProperties;
import bbbbot.domain.AppUser;
import bbbbot.domain.Recording;
import bbbbot.repository.Repositories.AppUserRepo;
import bbbbot.repository.Repositories.RecordingRepo;
import bbbbot.settings.SettingsService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WebhookServiceTest {

    private record Call(URI uri, String body, Map<String, String> headers) {}

    private final Map<String, String> values = new HashMap<>();
    private final List<Call> calls = new ArrayList<>();
    private final ObjectMapper json = new ObjectMapper();
    private SettingsService settings;
    private AppUserRepo userRepo;
    private RecordingRepo recordingRepo;
    private AppProperties props;
    private WebhookService.Response nextResponse;
    private IOException nextFailure;
    private WebhookService service;

    private AppUser owner;
    private Recording recording;

    @BeforeEach
    void setUp() {
        values.putAll(SettingsService.defaults());
        values.put(SettingsService.WEBHOOK_ENABLED, "true");
        settings = mock(SettingsService.class);
        when(settings.get(anyString())).thenAnswer(inv -> values.get(inv.<String>getArgument(0)));
        when(settings.getBool(anyString())).thenAnswer(inv -> Boolean.parseBoolean(values.get(inv.<String>getArgument(0))));
        when(settings.getInt(anyString())).thenAnswer(inv -> Integer.parseInt(values.get(inv.<String>getArgument(0))));
        userRepo = mock(AppUserRepo.class);
        recordingRepo = mock(RecordingRepo.class);
        props = new AppProperties();
        props.getAuth().setPublicUrl("https://rec.example.org");
        nextResponse = new WebhookService.Response(200, "ok");
        nextFailure = null;
        WebhookService.Transport transport = (uri, body, headers, timeout) -> {
            calls.add(new Call(uri, body, headers));
            if (nextFailure != null) throw nextFailure;
            return nextResponse;
        };
        WebhookTargetGuard guard = new WebhookTargetGuard(host -> new InetAddress[] {
                InetAddress.getByName(host.startsWith("intern") ? "10.0.0.5" : "203.0.113.7")});
        service = new WebhookService(settings, userRepo, recordingRepo, props, Runnable::run, transport, guard);

        owner = AppUser.create("m.mustermann", "Max Mustermann", "max@example.org");
        recording = Recording.start(null, owner.getId(), null, "/tmp/x", false, true, false);
        recording.setTitle("Teamrunde");
        when(recordingRepo.findById(recording.getId())).thenReturn(Optional.of(recording));
        when(userRepo.findById(owner.getId())).thenReturn(Optional.of(owner));
    }

    private void userTarget(String url, String format, String channel) {
        ReflectionTestUtils.setField(owner, "notifyChannel", channel);
        ReflectionTestUtils.setField(owner, "webhookUrl", url);
        ReflectionTestUtils.setField(owner, "webhookFormat", format);
    }

    private JsonNode body(int i) throws Exception {
        return json.readTree(calls.get(i).body());
    }

    @Test
    void globalesZielBekommtNurIdUndLinkOhneDetails() throws Exception {
        values.put(SettingsService.WEBHOOK_URL, "https://hooks.example.org/abc");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.FAILED, "Whisper nicht erreichbar");

        assertThat(calls).hasSize(1);
        JsonNode b = body(0);
        assertThat(b.get("event").asText()).isEqualTo("recording.failed");
        assertThat(b.get("recordingId").asText()).isEqualTo(recording.getId().toString());
        assertThat(b.get("link").asText()).isEqualTo("https://rec.example.org/recordings/" + recording.getId());
        assertThat(b.has("title")).isFalse();
        assertThat(b.has("error")).isFalse();
        assertThat(calls.get(0).body()).doesNotContain("Teamrunde").doesNotContain("Whisper");
        assertThat(calls.get(0).headers()).containsEntry(WebhookService.HEADER_EVENT, "recording.failed")
                .doesNotContainKey(WebhookService.HEADER_SIGNATURE);
    }

    @Test
    void mitDetailsKommenTitelBesitzerUndGrundMit() throws Exception {
        values.put(SettingsService.WEBHOOK_URL, "https://hooks.example.org/abc");
        values.put(SettingsService.WEBHOOK_INCLUDE_DETAILS, "true");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.FAILED, "Whisper nicht erreichbar");

        JsonNode b = body(0);
        assertThat(b.get("title").asText()).isEqualTo("Teamrunde");
        assertThat(b.get("owner").asText()).isEqualTo("Max Mustermann");
        assertThat(b.get("error").asText()).isEqualTo("Whisper nicht erreichbar");
    }

    @Test
    void ohneLinkBasisStehtDieIdImText() throws Exception {
        props.getAuth().setPublicUrl(null);
        values.put(SettingsService.WEBHOOK_URL, "https://hooks.example.org/abc");
        values.put(SettingsService.WEBHOOK_FORMAT, "mattermost");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);

        String text = body(0).get("text").asText();
        assertThat(text).startsWith("**Auswertung fertig**").contains(recording.getId().toString());
    }

    @Test
    void mattermostFormatMitLinkUndEscaping() throws Exception {
        values.put(SettingsService.WEBHOOK_URL, "https://hooks.example.org/abc");
        values.put(SettingsService.WEBHOOK_FORMAT, "mattermost");
        values.put(SettingsService.WEBHOOK_INCLUDE_DETAILS, "true");
        recording.setTitle("Runde *wichtig* [x](http://evil)");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);

        JsonNode b = body(0);
        assertThat(b.size()).isEqualTo(1);
        String text = b.get("text").asText();
        assertThat(text).contains("\\*wichtig\\*").contains("\\[x\\]")
                .contains("[Zur Aufnahme](https://rec.example.org/recordings/" + recording.getId() + ")");
    }

    @Test
    void teamsFormatIstEineAdaptiveCard() throws Exception {
        values.put(SettingsService.WEBHOOK_URL, "https://prod.westeurope.logic.azure.com/workflows/x");
        values.put(SettingsService.WEBHOOK_FORMAT, "teams");
        values.put(SettingsService.WEBHOOK_LANGUAGE, "en");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.TRANSCRIBED, null);

        JsonNode b = body(0);
        assertThat(b.get("type").asText()).isEqualTo("message");
        JsonNode attachment = b.get("attachments").get(0);
        assertThat(attachment.get("contentType").asText()).isEqualTo("application/vnd.microsoft.card.adaptive");
        JsonNode card = attachment.get("content");
        assertThat(card.get("type").asText()).isEqualTo("AdaptiveCard");
        assertThat(card.get("body").get(0).get("text").asText()).isEqualTo("Transcript ready");
        assertThat(card.get("actions").get(0).get("url").asText()).endsWith("/recordings/" + recording.getId());
    }

    @Test
    void mitSecretWirdSigniert() throws Exception {
        values.put(SettingsService.WEBHOOK_URL, "https://hooks.example.org/abc");
        values.put(SettingsService.WEBHOOK_SECRET, "geheim");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);

        Map<String, String> h = calls.get(0).headers();
        String ts = h.get(WebhookService.HEADER_TIMESTAMP);
        assertThat(ts).matches("\\d+");
        assertThat(h.get(WebhookService.HEADER_SIGNATURE))
                .isEqualTo("sha256=" + WebhookService.sign("geheim", ts + "." + calls.get(0).body()));
    }

    @Test
    void signaturIstStandardHmacSha256() {
        // Referenzwert aus RFC 4231, Testfall 2
        assertThat(WebhookService.sign("Jefe", "what do ya want for nothing?"))
                .isEqualTo("5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843");
    }

    @Test
    void nutzerzielNurBeiPassendemKanal() throws Exception {
        userTarget("https://chat.example.org/hooks/me", "json", "email");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);
        assertThat(calls).isEmpty();

        userTarget("https://chat.example.org/hooks/me", "json", "both");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);
        assertThat(calls).hasSize(1);
        assertThat(calls.get(0).uri().getHost()).isEqualTo("chat.example.org");
        assertThat(body(0).has("owner")).isFalse();
    }

    @Test
    void globalUndNutzerzielBekommenBeideEineMeldung() {
        values.put(SettingsService.WEBHOOK_URL, "https://hooks.example.org/abc");
        userTarget("https://chat.example.org/hooks/me", "mattermost", "webhook");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);
        assertThat(calls).extracting(c -> c.uri().getHost()).containsExactly("hooks.example.org", "chat.example.org");
    }

    @Test
    void nutzerzieleAbschaltbar() {
        values.put(SettingsService.WEBHOOK_USER_TARGETS, "false");
        userTarget("https://chat.example.org/hooks/me", "json", "webhook");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);
        assertThat(calls).isEmpty();
    }

    @Test
    void internesNutzerzielWirdVorDemAufrufGesperrt() {
        userTarget("https://intern.example.org/hooks/me", "json", "webhook");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);
        assertThat(calls).isEmpty();

        values.put(SettingsService.WEBHOOK_ALLOWED_HOSTS, "example.org");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);
        assertThat(calls).hasSize(1);
    }

    @Test
    void ausgeschalteteWebhooksRufenNichtsAuf() {
        values.put(SettingsService.WEBHOOK_ENABLED, "false");
        values.put(SettingsService.WEBHOOK_URL, "https://hooks.example.org/abc");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);
        assertThat(calls).isEmpty();
    }

    @Test
    void fehlerWerdenNieWeitergereicht() {
        values.put(SettingsService.WEBHOOK_URL, "https://hooks.example.org/abc");
        nextFailure = new IOException("Connection refused");
        assertThatCode(() -> service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null))
                .doesNotThrowAnyException();
        nextFailure = null;
        nextResponse = new WebhookService.Response(500, "kaputt");
        assertThatCode(() -> service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null))
                .doesNotThrowAnyException();
        when(recordingRepo.findById(any())).thenThrow(new IllegalStateException("DB weg"));
        assertThatCode(() -> service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null))
                .doesNotThrowAnyException();
    }

    @Test
    void ueberlasteterThreadWirdNichtWeitergereicht() {
        WebhookService rejecting = new WebhookService(settings, userRepo, recordingRepo, props,
                r -> { throw new java.util.concurrent.RejectedExecutionException("voll"); },
                (u, b, h, t) -> new WebhookService.Response(200, ""), WebhookTargetGuard.withSystemDns());
        assertThatCode(() -> rejecting.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null))
                .doesNotThrowAnyException();
    }

    @Test
    void testMeldetHttpFehlerVerstaendlich() {
        values.put(SettingsService.WEBHOOK_ENABLED, "false"); // Test geht auch bei ausgeschalteten Webhooks
        values.put(SettingsService.WEBHOOK_URL, "https://hooks.example.org/abc");
        nextResponse = new WebhookService.Response(404, "no such hook");
        WebhookService.TestResult result = service.testGlobal(false);
        assertThat(result.success()).isFalse();
        assertThat(result.message()).contains("HTTP 404").contains("no such hook");

        nextResponse = new WebhookService.Response(200, "ok");
        assertThat(service.testGlobal(false).success()).isTrue();
    }

    @Test
    void testOhneAdresse() {
        assertThat(service.testGlobal(true).message()).contains("webhook.url");
        assertThat(service.testUser(owner).message()).contains("Keine Webhook-Adresse");
    }

    @Test
    void nutzertestPrueftDasZiel() {
        userTarget("http://intern.example.org/x", "json", "none");
        WebhookService.TestResult result = service.testUser(owner);
        assertThat(result.success()).isFalse();
        assertThat(result.message()).contains("interne Adresse");
        assertThat(calls).isEmpty();
    }

    @Test
    void logZeigtNurDenHost() {
        assertThat(WebhookService.hostOf("https://chat.example.org/hooks/geheimes-token")).isEqualTo("chat.example.org");
    }
}
