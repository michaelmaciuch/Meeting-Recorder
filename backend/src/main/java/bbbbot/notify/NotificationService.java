package bbbbot.notify;

import bbbbot.config.AppProperties;
import bbbbot.domain.AppUser;
import bbbbot.domain.Recording;
import bbbbot.repository.Repositories.AppUserRepo;
import bbbbot.repository.Repositories.RecordingRepo;
import bbbbot.settings.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * E-Mail an den Besitzer einer Aufnahme, wenn ihre Auswertung fertig ist oder
 * endgueltig scheitert (Issue #4).
 *
 * <p>Grundsatz: Eine Mail ist ein Zusatz. Nichts hier darf die Verarbeitung
 * aufhalten oder scheitern lassen - deshalb laeuft der Versand in einem eigenen
 * Thread (ein haengender Mailserver blockiert nicht die naechste Auswertung),
 * und jeder Fehler endet als Warnung im Log.
 *
 * <p>Versand per SMTP mit den Einstellungen {@code notify.*}. Das deckt einen
 * internen Mailserver ebenso ab wie Amazon SES ueber dessen SMTP-Schnittstelle.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    /** Zeitlimit fuer Verbindungsaufbau, Lesen und Schreiben beim Mailserver. */
    static final int SMTP_TIMEOUT_MS = 15_000;
    /** Laenge, ab der eine Fehlermeldung in der Mail gekuerzt wird. */
    private static final int MAX_ERROR_CHARS = 500;

    /** Wie die Auswertung ausgegangen ist - bestimmt Betreff und Text. */
    public enum Outcome {
        /** Zusammenfassung erstellt. */
        DONE,
        /** Nur Transkription bestellt und fertig; die Zusammenfassung stoesst der Nutzer selbst an. */
        TRANSCRIBED,
        /** Fertig, aber zu wenig Inhalt fuer eine Zusammenfassung. */
        NO_CONTENT,
        /** Endgueltig gescheitert (alle Versuche verbraucht). */
        FAILED
    }

    /** Fertige Mail, unabhaengig vom Versandweg - so laesst sich der Text pruefen. */
    public record Mail(String to, String subject, String body) {}

    /** Ergebnis des Testversands aus dem Admin-Bereich. */
    public record TestResult(boolean success, String message) {}

    private final SettingsService settings;
    private final AppUserRepo userRepo;
    private final RecordingRepo recordingRepo;
    private final AppProperties props;
    private final Executor executor;
    private final Function<SettingsService, JavaMailSender> senderFactory;
    private final WebhookService webhooks;

    @Autowired
    public NotificationService(SettingsService settings, AppUserRepo userRepo, RecordingRepo recordingRepo,
                               AppProperties props, WebhookService webhooks) {
        this(settings, userRepo, recordingRepo, props, webhooks,
                Executors.newSingleThreadExecutor(r -> {
                    Thread t = new Thread(r, "mail");
                    t.setDaemon(true);
                    return t;
                }),
                NotificationService::buildSender);
    }

    /** Fuer Tests: Versand im aufrufenden Thread und ohne echten Mailserver. */
    NotificationService(SettingsService settings, AppUserRepo userRepo, RecordingRepo recordingRepo,
                        AppProperties props, WebhookService webhooks, Executor executor,
                        Function<SettingsService, JavaMailSender> senderFactory) {
        this.webhooks = webhooks;
        this.settings = settings;
        this.userRepo = userRepo;
        this.recordingRepo = recordingRepo;
        this.props = props;
        this.executor = executor;
        this.senderFactory = senderFactory;
    }

    /**
     * Ueber das Ende einer Auswertung benachrichtigen: Mail an den Besitzer
     * (#4) und Webhooks (#40) - jeweils nach Einstellungen und gewaehltem Kanal
     * (#42). Kehrt sofort zurueck und wirft nie - auch nicht, wenn die
     * Warteschlange eines Versand-Threads streikt.
     *
     * @param error Grund des Scheiterns bei {@link Outcome#FAILED}, sonst null
     */
    public void recordingFinished(UUID recordingId, Outcome outcome, String error) {
        try {
            if (settings.getBool(SettingsService.NOTIFY_ENABLED)) {
                executor.execute(() -> sendQuietly(recordingId, outcome, error));
            }
        } catch (RuntimeException e) {
            log.warn("Benachrichtigung fuer Aufnahme {} nicht moeglich: {}", recordingId, e.getMessage());
        }
        try {
            if (webhooks != null) webhooks.recordingFinished(recordingId, outcome, error);
        } catch (RuntimeException e) {
            log.warn("Webhook fuer Aufnahme {} nicht moeglich: {}", recordingId, e.getMessage());
        }
    }

    /** Mail-Versand eingeschaltet (notify.enabled)? */
    boolean mailEnabled() {
        return settings.getBool(SettingsService.NOTIFY_ENABLED);
    }

    /** Fertige Mail synchron verschicken (Sammelmeldung #41); wirft bei Fehlern. */
    void deliver(Mail mail) {
        send(mail);
    }

    private void sendQuietly(UUID recordingId, Outcome outcome, String error) {
        try {
            Mail mail = prepare(recordingId, outcome, error);
            if (mail == null) return;
            send(mail);
            log.info("Benachrichtigung ({}) fuer Aufnahme {} an {} verschickt", outcome, recordingId, mail.to());
        } catch (RuntimeException e) {
            // Auch Fehler beim Lesen der Einstellungen oder der Datenbank: Eine
            // fehlende Mail ist kein Grund fuer mehr als eine Warnung.
            log.warn("Benachrichtigung ({}) fuer Aufnahme {} fehlgeschlagen: {}",
                    outcome, recordingId, describe(e));
        }
    }

    /**
     * Die Mail fuer diese Aufnahme, oder null, wenn keine verschickt wird: Aufnahme
     * oder Besitzer gibt es nicht mehr, keine Adresse am Konto, oder der Nutzer hat
     * die Mails abgeschaltet.
     */
    Mail prepare(UUID recordingId, Outcome outcome, String error) {
        Recording recording = recordingRepo.findById(recordingId).orElse(null);
        if (recording == null || recording.getOwnerId() == null) return null;
        AppUser owner = userRepo.findById(recording.getOwnerId()).orElse(null);
        if (owner == null) return null;
        if (!owner.isNotifyEmail()) {
            log.debug("Benachrichtigung fuer Aufnahme {} entfaellt: {} hat Mails nicht als Kanal gewaehlt",
                    recordingId, owner.getUsername());
            return null;
        }
        String to = owner.getEmail() == null ? "" : owner.getEmail().trim();
        if (to.isEmpty()) {
            log.info("Benachrichtigung fuer Aufnahme {} entfaellt: Konto {} hat keine E-Mail-Adresse",
                    recordingId, owner.getUsername());
            return null;
        }
        return compose(to, isEnglish(owner.getLanguage()), recording, outcome, error, linkBase(owner));
    }

    /** Betreff und Text in der Sprache des Kontos; ohne Link-Basis entfaellt der Link. */
    static Mail compose(String to, boolean english, Recording recording, Outcome outcome, String error,
                        String linkBase) {
        String title = titleOf(recording, english);
        String link = linkBase == null ? null : linkBase + "/recordings/" + recording.getId();
        StringBuilder body = new StringBuilder();
        String subject;
        if (english) {
            body.append("Hello,\n\n");
            switch (outcome) {
                case DONE -> {
                    subject = "Analysis ready: " + title;
                    body.append("the analysis of your recording \"").append(title)
                            .append("\" is ready. Transcript and summary are now available.\n");
                }
                case TRANSCRIBED -> {
                    subject = "Transcript ready: " + title;
                    body.append("the transcript of your recording \"").append(title)
                            .append("\" is ready. You can now start the summary.\n");
                }
                case NO_CONTENT -> {
                    subject = "Analysis finished: " + title;
                    body.append("the analysis of your recording \"").append(title)
                            .append("\" has finished. The recording contained too little content")
                            .append(" for a summary, so none was created.\n");
                }
                default -> {
                    subject = "Analysis failed: " + title;
                    body.append("the analysis of your recording \"").append(title)
                            .append("\" failed, even after several attempts.\n");
                    if (error != null && !error.isBlank()) {
                        body.append("\nReason: ").append(shorten(error)).append('\n');
                    }
                    body.append("\nYou can start it again from the recording. If it keeps failing,")
                            .append(" please contact your administrator.\n");
                }
            }
            if (link != null) body.append("\nOpen the recording: ").append(link).append('\n');
            body.append("\n-- \nMeeting Recorder\n")
                    .append("You can turn off these emails in the app under \"Account\".\n");
        } else {
            body.append("Hallo,\n\n");
            switch (outcome) {
                case DONE -> {
                    subject = "Auswertung fertig: " + title;
                    body.append("die Auswertung Ihrer Aufnahme „").append(title)
                            .append("“ ist fertig. Transkript und Zusammenfassung stehen bereit.\n");
                }
                case TRANSCRIBED -> {
                    subject = "Transkript fertig: " + title;
                    body.append("das Transkript Ihrer Aufnahme „").append(title)
                            .append("“ ist fertig. Die Zusammenfassung können Sie jetzt anstoßen.\n");
                }
                case NO_CONTENT -> {
                    subject = "Auswertung abgeschlossen: " + title;
                    body.append("die Auswertung Ihrer Aufnahme „").append(title)
                            .append("“ ist abgeschlossen. Die Aufnahme enthielt zu wenig Inhalt")
                            .append(" für eine Zusammenfassung, deshalb wurde keine erstellt.\n");
                }
                default -> {
                    subject = "Auswertung fehlgeschlagen: " + title;
                    body.append("die Auswertung Ihrer Aufnahme „").append(title)
                            .append("“ ist auch nach mehreren Versuchen fehlgeschlagen.\n");
                    if (error != null && !error.isBlank()) {
                        body.append("\nGrund: ").append(shorten(error)).append('\n');
                    }
                    body.append("\nSie können sie in der Aufnahme erneut anstoßen. Scheitert sie wieder,")
                            .append(" wenden Sie sich bitte an Ihre Administration.\n");
                }
            }
            if (link != null) body.append("\nZur Aufnahme: ").append(link).append('\n');
            body.append("\n-- \nMeeting Recorder\n")
                    .append("Diese Mails können Sie in der Anwendung unter „Konto“ abschalten.\n");
        }
        return new Mail(to, subject, body.toString());
    }

    /**
     * Testmail an die angegebene Adresse mit den gespeicherten Einstellungen -
     * unabhaengig davon, ob die Benachrichtigung schon eingeschaltet ist, damit
     * der Admin den Mailserver vorher pruefen kann. Synchron, mit Ergebnis.
     */
    public TestResult sendTest(String to, boolean english) {
        if (to == null || to.isBlank()) {
            return new TestResult(false, english
                    ? "Your account has no email address - enter a recipient next to the test button,"
                            + " or add your address under Admin > Users."
                    : "Ihr Konto hat keine E-Mail-Adresse - tragen Sie neben dem Test-Knopf einen Empfänger ein"
                            + " oder hinterlegen Sie Ihre Adresse unter Admin > Benutzer.");
        }
        Mail mail = english
                ? new Mail(to.trim(), "Meeting Recorder: test email",
                        "This is a test email from Meeting Recorder.\n"
                                + "If it arrived, the mail server settings (notify.*) are correct.\n")
                : new Mail(to.trim(), "Meeting Recorder: Testmail",
                        "Dies ist eine Testmail des Meeting Recorders.\n"
                                + "Ist sie angekommen, stimmen die Mailserver-Einstellungen (notify.*).\n");
        try {
            send(mail);
            return new TestResult(true, english
                    ? "Test email sent to " + mail.to() + "."
                    : "Testmail an " + mail.to() + " verschickt.");
        } catch (RuntimeException e) {
            return new TestResult(false, (english ? "Sending failed: " : "Versand fehlgeschlagen: ")
                    + describe(e));
        }
    }

    private void send(Mail mail) {
        String from = settings.get(SettingsService.NOTIFY_FROM).trim();
        if (from.isEmpty()) {
            // Ohne Absender lehnen praktisch alle Server ab; der Benutzername ist
            // bei SES kein gueltiger Absender, bei vielen anderen schon.
            String user = settings.get(SettingsService.NOTIFY_SMTP_USERNAME).trim();
            if (!user.contains("@")) {
                throw new IllegalStateException("Kein Absender eingetragen (notify.from)");
            }
            from = user;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(mail.to());
        message.setSubject(mail.subject());
        message.setText(mail.body());
        senderFactory.apply(settings).send(message);
    }

    /**
     * SMTP-Verbindung aus den Einstellungen. Jedes Mal frisch gebaut: Die Werte
     * sind zur Laufzeit aenderbar, und Mails sind selten genug, dass sich ein
     * Zwischenspeicher nicht lohnt.
     */
    static JavaMailSenderImpl buildSender(SettingsService settings) {
        String host = settings.get(SettingsService.NOTIFY_SMTP_HOST).trim();
        if (host.isEmpty()) throw new IllegalStateException("Kein Mailserver eingetragen (notify.smtpHost)");
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(settings.getInt(SettingsService.NOTIFY_SMTP_PORT));
        sender.setDefaultEncoding("UTF-8");
        Properties p = sender.getJavaMailProperties();
        p.put("mail.smtp.connectiontimeout", String.valueOf(SMTP_TIMEOUT_MS));
        p.put("mail.smtp.timeout", String.valueOf(SMTP_TIMEOUT_MS));
        p.put("mail.smtp.writetimeout", String.valueOf(SMTP_TIMEOUT_MS));

        String username = settings.get(SettingsService.NOTIFY_SMTP_USERNAME).trim();
        if (!username.isEmpty()) {
            sender.setUsername(username);
            sender.setPassword(settings.get(SettingsService.NOTIFY_SMTP_PASSWORD));
            p.put("mail.smtp.auth", "true");
        }
        switch (settings.get(SettingsService.NOTIFY_TLS).trim().toLowerCase(Locale.ROOT)) {
            case "ssl" -> {
                p.put("mail.smtp.ssl.enable", "true");
                p.put("mail.smtp.ssl.checkserveridentity", "true");
            }
            case "none" -> { /* unverschluesselt, z.B. ein Relay im selben Netz */ }
            default -> {
                // STARTTLS verlangen statt nur anbieten: Sonst ginge das Passwort
                // still im Klartext raus, wenn der Server kein TLS kann.
                p.put("mail.smtp.starttls.enable", "true");
                p.put("mail.smtp.starttls.required", "true");
                p.put("mail.smtp.ssl.checkserveridentity", "true");
            }
        }
        return sender;
    }

    /**
     * Adresse der Anwendung fuer den Link: feste Adresse (PUBLIC_URL), dann die
     * Adresse fuer Bot-Links (bot.publicUrl), zuletzt die, unter der der Besitzer
     * die Anwendung zuletzt aufgerufen hat - dieselbe, mit der die Oberflaeche
     * ihre Freigabe-Links baut. Null, wenn nichts davon bekannt ist.
     */
    String linkBase(AppUser owner) {
        return LinkBase.of(props, settings, owner);
    }

    private static boolean isEnglish(String language) {
        return language != null && language.trim().toLowerCase(Locale.ROOT).startsWith("en");
    }

    private static String titleOf(Recording recording, boolean english) {
        if (recording.getTitle() != null && !recording.getTitle().isBlank()) return recording.getTitle().trim();
        if (recording.getStartedAt() == null) return english ? "Recording" : "Aufnahme";
        String when = DateTimeFormatter.ofPattern(english ? "yyyy-MM-dd HH:mm" : "dd.MM.yyyy HH:mm")
                .withZone(ZoneId.systemDefault())
                .format(recording.getStartedAt());
        return (english ? "Recording from " : "Aufnahme vom ") + when;
    }

    private static String shorten(String text) {
        String t = text.trim();
        return t.length() <= MAX_ERROR_CHARS ? t : t.substring(0, MAX_ERROR_CHARS) + " …";
    }

    /** Die eigentliche Ursache einer Mail-Ausnahme - die aeussere sagt oft nur "Mail server connection failed". */
    private static String describe(RuntimeException e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String message = e.getMessage();
        if (e instanceof MailException && root != e && root.getMessage() != null) {
            message = message + " (" + root.getMessage() + ")";
        }
        return message == null ? e.getClass().getSimpleName() : message;
    }
}
