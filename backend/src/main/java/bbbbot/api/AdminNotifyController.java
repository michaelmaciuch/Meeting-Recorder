package bbbbot.api;

import bbbbot.auth.CurrentUser;
import bbbbot.domain.AppUser;
import bbbbot.notify.EmailAddresses;
import bbbbot.notify.NotificationService;
import bbbbot.notify.WebhookService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Testversand der Benachrichtigungen: eine Mail an die Adresse des angemeldeten
 * Admins mit den gespeicherten Einstellungen notify.* (#4) und eine Nachricht an
 * das installationsweite Webhook-Ziel webhook.* (#40) - auch solange sie noch
 * aus sind.
 */
@RestController
@RequestMapping("/api/admin/settings")
public class AdminNotifyController {

    private final NotificationService notifications;
    private final WebhookService webhooks;

    public AdminNotifyController(NotificationService notifications, WebhookService webhooks) {
        this.notifications = notifications;
        this.webhooks = webhooks;
    }

    /**
     * Testnachricht an das installationsweite Webhook-Ziel (webhook.url, #40) -
     * auch solange Webhooks noch aus sind.
     */
    @PostMapping("/test-webhook")
    public Dtos.ConnectionTestResult testWebhook() {
        AppUser admin = CurrentUser.get();
        long start = System.currentTimeMillis();
        boolean english = admin.getLanguage() != null && admin.getLanguage().startsWith("en");
        WebhookService.TestResult result = webhooks.testGlobal(english);
        return new Dtos.ConnectionTestResult(result.success(), result.message(),
                System.currentTimeMillis() - start);
    }

    /**
     * Testmail an die angegebene Adresse, ohne Angabe an die des angemeldeten
     * Admins. Die Angabe ist noetig, weil der Start-Admin ohne Adresse angelegt
     * wird und sonst gar nicht testen koennte.
     */
    @PostMapping("/test-mail")
    public Dtos.ConnectionTestResult testMail(@RequestBody(required = false) Dtos.TestMailRequest request) {
        AppUser admin = CurrentUser.get();
        long start = System.currentTimeMillis();
        boolean english = admin.getLanguage() != null && admin.getLanguage().startsWith("en");
        String to = request == null || request.to() == null || request.to().isBlank()
                ? admin.getEmail() : request.to().trim();
        if (to != null && !to.isBlank() && !EmailAddresses.isValid(to.trim())) {
            return new Dtos.ConnectionTestResult(false, english
                    ? "Invalid email address: " + to
                    : "Ungültige E-Mail-Adresse: " + to, 0);
        }
        NotificationService.TestResult result = notifications.sendTest(to, english);
        return new Dtos.ConnectionTestResult(result.success(), result.message(),
                System.currentTimeMillis() - start);
    }
}
