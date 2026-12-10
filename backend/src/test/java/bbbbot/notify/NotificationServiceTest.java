package bbbbot.notify;

import bbbbot.config.AppProperties;
import bbbbot.domain.AppUser;
import bbbbot.domain.Recording;
import bbbbot.repository.Repositories.AppUserRepo;
import bbbbot.repository.Repositories.RecordingRepo;
import bbbbot.settings.SettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationServiceTest {

    private final Map<String, String> values = new HashMap<>();
    private SettingsService settings;
    private AppUserRepo userRepo;
    private RecordingRepo recordingRepo;
    private AppProperties props;
    private JavaMailSender mailSender;
    private WebhookService webhooks;
    private NotificationService service;

    private AppUser owner;
    private Recording recording;

    @BeforeEach
    void setUp() {
        values.putAll(SettingsService.defaults());
        values.put(SettingsService.NOTIFY_ENABLED, "true");
        values.put(SettingsService.NOTIFY_SMTP_HOST, "smtp.example.org");
        values.put(SettingsService.NOTIFY_FROM, "Meeting Recorder <rec@example.org>");
        settings = mock(SettingsService.class);
        when(settings.get(anyString())).thenAnswer(inv -> values.get(inv.<String>getArgument(0)));
        when(settings.getBool(anyString())).thenAnswer(inv -> Boolean.parseBoolean(values.get(inv.<String>getArgument(0))));
        when(settings.getInt(anyString())).thenAnswer(inv -> Integer.parseInt(values.get(inv.<String>getArgument(0))));

        userRepo = mock(AppUserRepo.class);
        recordingRepo = mock(RecordingRepo.class);
        props = new AppProperties();
        mailSender = mock(JavaMailSender.class);
        webhooks = mock(WebhookService.class);
        // Versand im Test-Thread, damit die Pruefungen nicht auf den Mail-Thread warten muessen
        service = new NotificationService(settings, userRepo, recordingRepo, props, webhooks, Runnable::run, s -> mailSender);

        owner = AppUser.create("m.mustermann", "Max Mustermann", "max@example.org");
        recording = Recording.start(null, owner.getId(), null, "/tmp/x", false, true, false);
        recording.setTitle("Teamrunde");
        when(recordingRepo.findById(recording.getId())).thenReturn(Optional.of(recording));
        when(userRepo.findById(owner.getId())).thenReturn(Optional.of(owner));
    }

    private SimpleMailMessage sentMessage() {
        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());
        return captor.getValue();
    }

    @Test
    void fertigeAuswertungGehtAnDenBesitzerMitLink() {
        props.getAuth().setPublicUrl("https://rec.example.org/");

        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);

        SimpleMailMessage mail = sentMessage();
        assertThat(mail.getTo()).containsExactly("max@example.org");
        assertThat(mail.getFrom()).isEqualTo("Meeting Recorder <rec@example.org>");
        assertThat(mail.getSubject()).isEqualTo("Auswertung fertig: Teamrunde");
        assertThat(mail.getText())
                .contains("Teamrunde")
                .contains("https://rec.example.org/recordings/" + recording.getId());
    }

    @Test
    void englischesKontoBekommtEnglischeMail() {
        owner.setLanguage("en");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.FAILED, "LLM timeout");

        SimpleMailMessage mail = sentMessage();
        assertThat(mail.getSubject()).isEqualTo("Analysis failed: Teamrunde");
        assertThat(mail.getText()).contains("Reason: LLM timeout");
    }

    @Test
    void gescheiterteAuswertungNenntDenGrund() {
        service.recordingFinished(recording.getId(), NotificationService.Outcome.FAILED, "Whisper nicht erreichbar");

        SimpleMailMessage mail = sentMessage();
        assertThat(mail.getSubject()).isEqualTo("Auswertung fehlgeschlagen: Teamrunde");
        assertThat(mail.getText()).contains("Grund: Whisper nicht erreichbar");
    }

    @Test
    void ohneFesteAdresseGiltDieZuletztGenutzte() {
        ReflectionTestUtils.setField(owner, "appOrigin", "https://intern.example.org:8443");
        NotificationService.Mail mail = service.prepare(recording.getId(), NotificationService.Outcome.DONE, null);
        assertThat(mail.body()).contains("https://intern.example.org:8443/recordings/" + recording.getId());
    }

    @Test
    void botAdresseGehtDerZuletztGenutztenVor() {
        values.put(SettingsService.BOT_PUBLIC_URL, "https://bot.example.org");
        ReflectionTestUtils.setField(owner, "appOrigin", "https://intern.example.org");
        assertThat(service.linkBase(owner)).isEqualTo("https://bot.example.org");
    }

    @Test
    void ohneBekannteAdresseEntfaelltNurDerLink() {
        NotificationService.Mail mail = service.prepare(recording.getId(), NotificationService.Outcome.DONE, null);
        assertThat(mail).isNotNull();
        assertThat(mail.body()).doesNotContain("/recordings/");
    }

    @Test
    void ohneTitelGiltDasAufnahmedatum() {
        recording.setTitle(null);
        NotificationService.Mail mail = service.prepare(recording.getId(), NotificationService.Outcome.TRANSCRIBED, null);
        assertThat(mail.subject()).startsWith("Transkript fertig: Aufnahme vom ");
    }

    @Test
    void abgeschalteteMailsWerdenNichtVerschickt() {
        ReflectionTestUtils.setField(owner, "notifyEmail", false);
        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void ohneAdresseAmKontoKeineMail() {
        owner.setEmail("  ");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void ausgeschalteteBenachrichtigungSchicktNichts() {
        values.put(SettingsService.NOTIFY_ENABLED, "false");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
        verify(recordingRepo, never()).findById(any());
    }

    @Test
    void webhooksLaufenAuchOhneMail() {
        values.put(SettingsService.NOTIFY_ENABLED, "false");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.FAILED, "Whisper weg");
        verify(webhooks).recordingFinished(recording.getId(), NotificationService.Outcome.FAILED, "Whisper weg");
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void webhookfehlerVerhindertDieMailNicht() {
        doThrow(new IllegalStateException("kaputt")).when(webhooks).recordingFinished(any(), any(), any());
        assertThatCode(() -> service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null))
                .doesNotThrowAnyException();
        verify(mailSender).send(any(SimpleMailMessage.class));
    }

    @Test
    void kanalNurWebhookSchicktKeineMail() {
        ReflectionTestUtils.setField(owner, "notifyChannel", "webhook");
        assertThat(service.prepare(recording.getId(), NotificationService.Outcome.DONE, null)).isNull();
    }

    @Test
    void kanalBeidesSchicktMail() {
        ReflectionTestUtils.setField(owner, "notifyChannel", "both");
        assertThat(service.prepare(recording.getId(), NotificationService.Outcome.DONE, null)).isNotNull();
    }

    @Test
    void mailfehlerWirdNieWeitergereicht() {
        doThrow(new MailSendException("Mail server connection failed")).when(mailSender).send(any(SimpleMailMessage.class));
        assertThatCode(() -> service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null))
                .doesNotThrowAnyException();
    }

    @Test
    void auchDatenbankfehlerWerdenNichtWeitergereicht() {
        when(recordingRepo.findById(any())).thenThrow(new IllegalStateException("DB weg"));
        assertThatCode(() -> service.recordingFinished(recording.getId(), NotificationService.Outcome.FAILED, "x"))
                .doesNotThrowAnyException();
    }

    @Test
    void ueberlasteterVersandThreadWirdNichtWeitergereicht() {
        NotificationService rejecting = new NotificationService(settings, userRepo, recordingRepo, props, webhooks,
                r -> { throw new java.util.concurrent.RejectedExecutionException("voll"); }, s -> mailSender);
        assertThatCode(() -> rejecting.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null))
                .doesNotThrowAnyException();
    }

    @Test
    void ohneAbsenderDientEinBenutzernameMitAt() {
        values.put(SettingsService.NOTIFY_FROM, "");
        values.put(SettingsService.NOTIFY_SMTP_USERNAME, "rec@example.org");
        service.recordingFinished(recording.getId(), NotificationService.Outcome.DONE, null);
        assertThat(sentMessage().getFrom()).isEqualTo("rec@example.org");
    }

    @Test
    void testmailMeldetFehlerStattZuWerfen() {
        doThrow(new MailSendException("Authentication failed")).when(mailSender).send(any(SimpleMailMessage.class));
        NotificationService.TestResult result = service.sendTest("admin@example.org", false);
        assertThat(result.success()).isFalse();
        assertThat(result.message()).contains("Authentication failed");
    }

    @Test
    void testmailOhneAdresseScheitertVerstaendlich() {
        NotificationService.TestResult result = service.sendTest(null, false);
        assertThat(result.success()).isFalse();
        assertThat(result.message()).contains("keine E-Mail-Adresse");
    }

    @Test
    void testmailGehtAuchBeiAusgeschalteterBenachrichtigung() {
        values.put(SettingsService.NOTIFY_ENABLED, "false");
        NotificationService.TestResult result = service.sendTest("admin@example.org", true);
        assertThat(result.success()).isTrue();
        assertThat(sentMessage().getTo()).containsExactly("admin@example.org");
    }

    // ------------------------------------------------------------ SMTP-Verbindung

    @Test
    void starttlsIstStandardUndPflicht() {
        JavaMailSenderImpl sender = NotificationService.buildSender(settings);
        assertThat(sender.getHost()).isEqualTo("smtp.example.org");
        assertThat(sender.getPort()).isEqualTo(587);
        assertThat(sender.getJavaMailProperties())
                .containsEntry("mail.smtp.starttls.enable", "true")
                .containsEntry("mail.smtp.starttls.required", "true")
                .doesNotContainKey("mail.smtp.auth")
                .containsEntry("mail.smtp.connectiontimeout", String.valueOf(NotificationService.SMTP_TIMEOUT_MS));
    }

    @Test
    void sesUeberSmtpsMitAnmeldung() {
        values.put(SettingsService.NOTIFY_SMTP_HOST, "email-smtp.eu-central-1.amazonaws.com");
        values.put(SettingsService.NOTIFY_SMTP_PORT, "465");
        values.put(SettingsService.NOTIFY_TLS, "ssl");
        values.put(SettingsService.NOTIFY_SMTP_USERNAME, "AKIAEXAMPLE");
        values.put(SettingsService.NOTIFY_SMTP_PASSWORD, "geheim");

        JavaMailSenderImpl sender = NotificationService.buildSender(settings);
        assertThat(sender.getPort()).isEqualTo(465);
        assertThat(sender.getUsername()).isEqualTo("AKIAEXAMPLE");
        assertThat(sender.getPassword()).isEqualTo("geheim");
        assertThat(sender.getJavaMailProperties())
                .containsEntry("mail.smtp.ssl.enable", "true")
                .containsEntry("mail.smtp.auth", "true")
                .doesNotContainKey("mail.smtp.starttls.enable");
    }

    @Test
    void ohneVerschluesselungKeinTls() {
        values.put(SettingsService.NOTIFY_TLS, "none");
        values.put(SettingsService.NOTIFY_SMTP_PORT, "25");
        assertThat(NotificationService.buildSender(settings).getJavaMailProperties())
                .doesNotContainKey("mail.smtp.starttls.enable")
                .doesNotContainKey("mail.smtp.ssl.enable");
    }

    @Test
    void ohneMailserverKeinVersand() {
        values.put(SettingsService.NOTIFY_SMTP_HOST, "");
        assertThatThrownBy(() -> NotificationService.buildSender(settings))
                .hasMessageContaining("notify.smtpHost");
    }
}
