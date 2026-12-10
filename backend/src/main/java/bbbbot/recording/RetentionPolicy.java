package bbbbot.recording;

import bbbbot.domain.Recording;
import bbbbot.settings.SettingsService;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Die Aufbewahrungsregel an einer Stelle (#10): wann eine Aufnahme abläuft,
 * wann sie aus dem Papierkorb endgültig verschwindet und ab wann die Liste
 * davor warnt. Der Cleanup-Job, die Listenfilter und die Anzeige rechnen alle
 * hiermit - sonst warnt die Oberfläche vor einem anderen Datum, als der Job
 * dann tatsächlich löscht.
 */
@Component
public class RetentionPolicy {

    /**
     * @param enabled   cleanup.enabled
     * @param days      Aufbewahrungsfrist (cleanup.olderThanDays)
     * @param trashDays Nachfrist im Papierkorb; 0 = sofort endgültig löschen
     * @param warnDays  Vorwarnung vor Ablauf
     */
    public record Rules(boolean enabled, long days, long trashDays, long warnDays) {
        public boolean active() { return enabled && days > 0; }
    }

    private final SettingsService settings;

    public RetentionPolicy(SettingsService settings) {
        this.settings = settings;
    }

    public Rules rules() {
        return new Rules(settings.getBool(SettingsService.CLEANUP_ENABLED),
                settings.getLong(SettingsService.CLEANUP_OLDER_THAN_DAYS),
                Math.max(0, settings.getLong(SettingsService.CLEANUP_TRASH_DAYS)),
                Math.max(0, settings.getLong(SettingsService.CLEANUP_WARN_DAYS)));
    }

    /**
     * Wann die Aufnahme in den Papierkorb wandert (bzw. ohne Papierkorb
     * gelöscht wird); null = gar nicht, weil die Aufbewahrung aus ist, die
     * Aufnahme behalten wird oder schon im Papierkorb liegt.
     */
    public static Instant expiresAt(Recording r, Rules rules) {
        if (!rules.active() || r.isKeepForever() || r.getTrashedAt() != null) return null;
        Instant start = r.retentionStart();
        return start == null ? null : start.plus(Duration.ofDays(rules.days()));
    }

    /** Wann eine Aufnahme im Papierkorb endgültig gelöscht wird; null = liegt nicht im Papierkorb. */
    public static Instant purgeAt(Recording r, Rules rules) {
        if (r.getTrashedAt() == null) return null;
        return r.getTrashedAt().plus(Duration.ofDays(rules.trashDays()));
    }

    /**
     * Grenze für "läuft bald ab": Aufnahmen, deren Frist vor diesem Zeitpunkt
     * begann, laufen innerhalb der Vorwarnzeit ab.
     */
    public static Instant expiringStartBefore(Rules rules, Instant now) {
        return now.minus(Duration.ofDays(rules.days())).plus(Duration.ofDays(rules.warnDays()));
    }

    /** Fällt die Aufnahme in die Vorwarnzeit? */
    public static boolean expiringSoon(Recording r, Rules rules, Instant now) {
        Instant expires = expiresAt(r, rules);
        return expires != null && expires.isBefore(now.plus(Duration.ofDays(rules.warnDays())));
    }
}
