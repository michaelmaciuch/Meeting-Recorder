package bbbbot.api;

import bbbbot.auth.CurrentUser;
import bbbbot.domain.AppUser;
import bbbbot.notify.WebhookNotice;
import bbbbot.notify.WebhookService;
import bbbbot.notify.WebhookTargetGuard;
import bbbbot.repository.Repositories.AppUserRepo;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;
import java.util.Set;

@RestController
@RequestMapping("/api/users")
public class UserController {

    /**
     * Sprachen, fuer die es Uebersetzungen im Frontend gibt. Erweitern heisst:
     * hier eintragen UND ein Woerterbuch unter frontend/src/i18n anlegen.
     */
    private static final Set<String> SUPPORTED_LANGUAGES = Set.of("de", "en");

    /** Laengen wie in der Datenbank (V37). */
    private static final int MAX_WEBHOOK_URL = 2048;
    private static final int MAX_WEBHOOK_SECRET = 255;

    private final AppUserRepo userRepo;
    private final WebhookService webhooks;

    public UserController(AppUserRepo userRepo, WebhookService webhooks) {
        this.userRepo = userRepo;
        this.webhooks = webhooks;
    }

    /**
     * Oberflaechensprache des angemeldeten Nutzers setzen. Sie wird am Konto
     * gespeichert und gilt damit auf jedem Geraet und in jedem Browser.
     */
    @PutMapping("/me/language")
    public Dtos.UserView setLanguage(@RequestBody Dtos.LanguageRequest request) {
        AppUser user = CurrentUser.get();
        String language = request.language() == null ? "" : request.language().trim().toLowerCase(Locale.ROOT);
        if (!SUPPORTED_LANGUAGES.contains(language)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Sprache nicht unterstuetzt (moeglich: "
                            + String.join(", ", SUPPORTED_LANGUAGES.stream().sorted().toList()) + ")");
        }
        AppUser fresh = userRepo.findById(user.getId()).orElse(user);
        fresh.setLanguage(language);
        userRepo.save(fresh);
        return Dtos.UserView.of(fresh);
    }

    /**
     * Benachrichtigungskanal des eigenen Kontos (#42): email, webhook, both oder
     * none - Meldung, wenn die Auswertung einer eigenen Aufnahme fertig ist oder
     * endgueltig scheitert. Das alte Feld notifyEmail (#4) schaltet nur den
     * Mail-Anteil um.
     */
    @PutMapping("/me/notifications")
    public Dtos.UserView setNotifications(@RequestBody Dtos.NotificationsRequest request) {
        AppUser user = CurrentUser.get();
        AppUser fresh = userRepo.findById(user.getId()).orElse(user);
        AppUser.NotifyChannel channel = channelFrom(request, fresh.getNotifyChannel());
        userRepo.setNotifyChannel(user.getId(), channel);
        return Dtos.UserView.of(userRepo.findById(user.getId()).orElse(user));
    }

    /** Neuer Kanal aus der Anfrage; channel geht vor notifyEmail. */
    static AppUser.NotifyChannel channelFrom(Dtos.NotificationsRequest request, AppUser.NotifyChannel current) {
        if (request != null && request.channel() != null && !request.channel().isBlank()) {
            try {
                return AppUser.NotifyChannel.parse(request.channel());
            } catch (IllegalArgumentException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "channel unbekannt (moeglich: email, webhook, both, none)");
            }
        }
        if (request == null || request.notifyEmail() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "channel oder notifyEmail fehlt");
        }
        return AppUser.NotifyChannel.of(request.notifyEmail(), current.webhook());
    }

    /** Eigenes Webhook-Ziel (#40) - ohne Secret, nur ob eines gesetzt ist. */
    @GetMapping("/me/webhook")
    public Dtos.WebhookView getWebhook() {
        AppUser user = userRepo.findById(CurrentUser.get().getId()).orElse(CurrentUser.get());
        return webhookView(user);
    }

    /**
     * Eigenes Webhook-Ziel setzen oder (leere url) entfernen. Das Ziel wird gegen
     * den SSRF-Schutz geprueft: Allowlist webhook.allowedHosts, ohne Allowlist
     * nur oeffentliche Adressen.
     */
    @PutMapping("/me/webhook")
    public Dtos.WebhookView setWebhook(@RequestBody Dtos.WebhookRequest request) {
        AppUser user = CurrentUser.get();
        if (request == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Angaben fehlen");
        String url = request.url() == null ? "" : request.url().trim();
        if (url.isEmpty()) {
            userRepo.setWebhook(user.getId(), null, "json", null);
            return webhookView(userRepo.findById(user.getId()).orElse(user));
        }
        if (!webhooks.userTargetsEnabled()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Webhooks sind auf diesem Server nicht freigegeben");
        }
        if (url.length() > MAX_WEBHOOK_URL) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Webhook-Adresse ist zu lang");
        }
        String format = request.format() == null || request.format().isBlank() ? "json"
                : request.format().trim().toLowerCase(Locale.ROOT);
        if (!WebhookNotice.Format.isKnown(format)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "format unbekannt (moeglich: json, mattermost, teams)");
        }
        try {
            webhooks.validateUserTarget(url);
        } catch (WebhookTargetGuard.RejectedTargetException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
        AppUser fresh = userRepo.findById(user.getId()).orElse(user);
        String secret = request.secret() == null ? fresh.getWebhookSecret() : request.secret().trim();
        if (secret != null && secret.isEmpty()) secret = null;
        if (secret != null && secret.length() > MAX_WEBHOOK_SECRET) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Secret ist zu lang");
        }
        userRepo.setWebhook(user.getId(), url, format, secret);
        return webhookView(userRepo.findById(user.getId()).orElse(user));
    }

    /** Testnachricht an das gespeicherte eigene Ziel, mit Ergebnis. */
    @PostMapping("/me/webhook/test")
    public Dtos.ConnectionTestResult testWebhook() {
        AppUser user = userRepo.findById(CurrentUser.get().getId()).orElse(CurrentUser.get());
        long start = System.currentTimeMillis();
        WebhookService.TestResult result = webhooks.testUser(user);
        return new Dtos.ConnectionTestResult(result.success(), result.message(), System.currentTimeMillis() - start);
    }

    private static Dtos.WebhookView webhookView(AppUser user) {
        String secret = user.getWebhookSecret();
        return new Dtos.WebhookView(user.getWebhookUrl(), user.getWebhookFormat(), secret != null && !secret.isBlank());
    }

    /**
     * Nutzersuche fuer Teilen-/Einladen-Dialoge. Findet nur Nutzer, die sich
     * schon einmal angemeldet haben (das AD wird nicht durchsucht).
     */
    @GetMapping("/search")
    public List<Dtos.UserView> search(@RequestParam String q) {
        if (q == null || q.trim().length() < 2) return List.of();
        String query = q.trim();
        return userRepo.findTop20ByUsernameContainingIgnoreCaseOrDisplayNameContainingIgnoreCase(query, query)
                .stream()
                .map(Dtos.UserView::of)
                .toList();
    }
}
