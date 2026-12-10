package bbbbot.api;

import bbbbot.auth.CurrentUser;
import bbbbot.domain.AppUser;
import bbbbot.notify.NotificationService;
import bbbbot.notify.WebhookService;
import org.springframework.web.bind.annotation.PostMapping;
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

    @PostMapping("/test-mail")
    public Dtos.ConnectionTestResult testMail() {
        AppUser admin = CurrentUser.get();
        long start = System.currentTimeMillis();
        boolean english = admin.getLanguage() != null && admin.getLanguage().startsWith("en");
        NotificationService.TestResult result = notifications.sendTest(admin.getEmail(), english);
        return new Dtos.ConnectionTestResult(result.success(), result.message(),
                System.currentTimeMillis() - start);
    }
}
