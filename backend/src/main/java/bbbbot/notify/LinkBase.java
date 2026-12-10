package bbbbot.notify;

import bbbbot.config.AppProperties;
import bbbbot.domain.AppUser;
import bbbbot.settings.SettingsService;

/**
 * Adresse der Anwendung fuer Links in Mails und Webhooks: feste Adresse
 * (PUBLIC_URL), dann die Adresse fuer Bot-Links (bot.publicUrl), zuletzt die,
 * unter der das Konto die Anwendung zuletzt aufgerufen hat - dieselbe, mit der
 * die Oberflaeche ihre Freigabe-Links baut. Null, wenn nichts davon bekannt ist.
 */
final class LinkBase {

    private LinkBase() {}

    static String of(AppProperties props, SettingsService settings, AppUser account) {
        String configured = props.getAuth().getPublicUrl();
        if (configured != null && !configured.isBlank()) return trimSlash(configured);
        String botUrl = settings.get(SettingsService.BOT_PUBLIC_URL);
        if (botUrl != null && !botUrl.isBlank()) return trimSlash(botUrl);
        String origin = account == null ? null : account.getAppOrigin();
        return origin == null || origin.isBlank() ? null : trimSlash(origin);
    }

    private static String trimSlash(String url) {
        return url.trim().replaceAll("/+$", "");
    }
}
