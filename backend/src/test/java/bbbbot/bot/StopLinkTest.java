package bbbbot.bot;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Anonymer Stopp-Link: Token, Hash und Einbau in den Aufnahme-Hinweis. */
class StopLinkTest {

    private static BotConfig config(String warnMessage, boolean enabled, String publicUrl) {
        return new BotConfig("STARTRECORDING", "STOPRECORDING", true, warnMessage, 1, 5000,
                true, 3, 1000, 2.0, 10, 1000, enabled, publicUrl, false, "!rec", false);
    }

    @Test
    void tokensSindZufaelligUndUrlTauglich() {
        String a = StopTokens.generate();
        String b = StopTokens.generate();
        assertThat(a).isNotEqualTo(b).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(StopTokens.hash(a)).hasSize(64).isEqualTo(StopTokens.hash(a));
        assertThat(StopTokens.matches(StopTokens.hash(a), StopTokens.hash(b))).isFalse();
    }

    /** Pfad-Eingaben von aussen: Unsinn fuehrt nicht zu einem Treffer. */
    @Test
    void unpassendeEingabenErgebenKeinenHash() {
        assertThat(StopTokens.hash(null)).isNull();
        assertThat(StopTokens.hash("")).isNull();
        assertThat(StopTokens.hash("../../etc")).isNull();
        assertThat(StopTokens.hash("x".repeat(StopTokens.MAX_LENGTH + 1))).isNull();
        assertThat(StopTokens.matches(null, null)).isFalse();
    }

    @Test
    void linkNurWennEingeschaltetUndAdresseGesetzt() {
        assertThat(config("x", false, "https://rec.intern").stopUrlBase()).isNull();
        assertThat(config("x", true, "  ").stopUrlBase()).isNull();
        assertThat(config("x", true, "https://rec.intern/").stopUrlBase()).isEqualTo("https://rec.intern");
    }

    @Test
    void linkErsetztDenPlatzhalter() {
        BotConfig c = config("Aufnahme laeuft. ${HELP} oder anonym: ${STOP_URL}", true, "https://rec.intern");
        assertThat(c.buildWarnMessage("RECabc", "https://rec.intern/stop/T"))
                .isEqualTo("Aufnahme laeuft. !rec help oder anonym: https://rec.intern/stop/T [RECabc]");
    }

    /** Eine frueher angepasste Meldung ohne Platzhalter verliert den Link nicht. */
    @Test
    void ohnePlatzhalterWirdDerLinkAngehaengt() {
        BotConfig c = config("Aufnahme laeuft. Befehle: ${HELP}", true, "https://rec.intern");
        assertThat(c.buildWarnMessage("RECabc", "https://rec.intern/stop/T"))
                .isEqualTo("Aufnahme laeuft. Befehle: !rec help"
                        + " Ohne Chat-Nachricht beenden und verwerfen: https://rec.intern/stop/T [RECabc]");
    }

    @Test
    void ohneLinkVerschwindetDerPlatzhalter() {
        BotConfig c = config("Aufnahme laeuft. ${STOP_URL} Befehle: ${HELP}", false, "");
        assertThat(c.buildWarnMessage("RECabc", null))
                .isEqualTo("Aufnahme laeuft. Befehle: !rec help [RECabc]");
        // Mehrzeilige Meldungen ohne Platzhalter bleiben unangetastet.
        assertThat(config("Zeile 1\nZeile 2", false, "").buildWarnMessage("RECabc"))
                .isEqualTo("Zeile 1\nZeile 2 [RECabc]");
    }

    /** Ohne feste Adresse gilt die, unter der der Nutzer die Anwendung aufgerufen hat. */
    @Test
    void adresseDesAufrufsAlsRueckfall() {
        assertThat(config("x", true, "").withFallbackPublicUrl("http://192.168.178.43:8090").stopUrlBase())
                .isEqualTo("http://192.168.178.43:8090");
        // Eine eingetragene Adresse des Admins hat Vorrang.
        assertThat(config("x", true, "https://recorder.intern").withFallbackPublicUrl("http://x:1").stopUrlBase())
                .isEqualTo("https://recorder.intern");
        // Ausgeschaltet bleibt ausgeschaltet.
        assertThat(config("x", false, "").withFallbackPublicUrl("http://x:1").stopUrlBase()).isNull();
        assertThat(config("x", true, "").withFallbackPublicUrl(null).stopUrlBase()).isNull();
    }

    /**
     * Vorgabe seit 1.7.4: Die Begruessung nennt nie den Loeschbefehl. Alte
     * Standardtexte und angepasste Meldungen mit Loesch-Platzhalter fallen auf
     * den Standard zurueck - der Stopp-Link bleibt.
     */
    @Test
    void begruessungNenntNieDenLoeschbefehl() {
        String alterStandard = "Automatische Audioaufzeichnung wurde gestartet. Wenn Sie die Aufzeichnung "
                + "verhindern moechten, schreiben Sie folgendes in den Chat: ${STOP}";
        for (String text : java.util.List.of(alterStandard, "Loeschen mit ${DELETE}",
                "Stopp: ${CHAT_STOP_MESSAGE}", "")) {
            String msg = config(text, true, "https://rec.intern")
                    .buildWarnMessage("RECabc", "https://rec.intern/stop/T");
            assertThat(msg)
                    .doesNotContain("delete")
                    .contains("!rec help")
                    .contains("!rec pause")
                    .contains("https://rec.intern/stop/T")
                    .endsWith("[RECabc]");
        }
    }
}
