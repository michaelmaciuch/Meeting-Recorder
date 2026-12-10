package bbbbot.api;

import bbbbot.config.AppProperties;
import bbbbot.settings.SettingsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Welche optionalen Bereiche diese Installation anbietet. Oeffentlich, weil
 * schon die Anmelde- und Stopp-Seite davon abhaengen koennen und die Angabe
 * nichts Vertrauliches verraet.
 */
@RestController
public class FeatureController {

    private final AppProperties props;
    private final SettingsService settings;

    public FeatureController(AppProperties props, SettingsService settings) {
        this.props = props;
        this.settings = settings;
    }

    /**
     * @param bbbEnabled        BigBlueButton-Bots verfuegbar (Umgebungsvariable BBB_ON)
     * @param mailNotifications E-Mail-Benachrichtigung vom Admin eingeschaltet
     *                          (notify.enabled) - nur dann zeigt das Konto den Schalter
     */
    public record FeaturesView(boolean bbbEnabled, boolean mailNotifications) {}

    @GetMapping("/api/public/features")
    public FeaturesView features() {
        boolean mail;
        try {
            mail = settings.getBool(SettingsService.NOTIFY_ENABLED);
        } catch (RuntimeException e) {
            mail = false;
        }
        return new FeaturesView(props.getBbb().isEnabled(), mail);
    }
}
