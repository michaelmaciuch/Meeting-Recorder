package bbbbot.api;

import bbbbot.auth.CurrentUser;
import bbbbot.domain.AppUser;
import bbbbot.notify.NotificationService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Testversand der E-Mail-Benachrichtigung (#4): Eine Mail an die Adresse des
 * angemeldeten Admins mit den gespeicherten Einstellungen notify.* - auch
 * solange die Benachrichtigung noch aus ist.
 */
@RestController
@RequestMapping("/api/admin/settings")
public class AdminNotifyController {

    private final NotificationService notifications;

    public AdminNotifyController(NotificationService notifications) {
        this.notifications = notifications;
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
