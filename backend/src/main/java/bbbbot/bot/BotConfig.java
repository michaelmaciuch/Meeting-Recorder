package bbbbot.bot;

import bbbbot.settings.SettingsService;

/**
 * Unveraenderlicher Einstellungs-Schnappschuss fuer eine Bot-Instanz.
 * Wird beim Bot-Start aus den aktuellen Admin-Einstellungen erzeugt.
 */
public record BotConfig(
        String chatStartCommand,
        String chatStopCommand,
        boolean sendChatWarning,
        String warnMessage,
        int recordMinOthers,
        long checkIntervalMs,
        boolean autoReconnect,
        int reconnectMaxAttempts,
        long reconnectBackoffBaseMs,
        double reconnectBackoffFactor,
        int segmentMinutes,
        long minAudioBytes,
        boolean anonymousStopEnabled,
        String publicUrl,
        // Sprechanzeige von BBB mitprotokollieren (Namensvorschlaege fuer Sprecher)
        boolean trackSpeakers,
        // Praefix des Chat-Menues, z.B. "!rec" (siehe ChatCommand)
        String chatCommandPrefix,
        // Antworten im Chat auf Englisch (Kontosprache des Bot-Besitzers)
        boolean chatEnglish
) {
    /** Standard-Praefix des Chat-Menues. */
    public static final String DEFAULT_CHAT_PREFIX = "!rec";

    public static BotConfig fromSettings(SettingsService settings) {
        return new BotConfig(
                settings.get(SettingsService.BOT_CHAT_START_COMMAND),
                settings.get(SettingsService.BOT_CHAT_STOP_COMMAND),
                settings.getBool(SettingsService.BOT_SEND_CHAT_WARNING),
                settings.get(SettingsService.BOT_WARN_MESSAGE),
                settings.getInt(SettingsService.BOT_RECORD_MIN_OTHERS),
                settings.getLong(SettingsService.BOT_CHECK_INTERVAL_MS),
                settings.getBool(SettingsService.BOT_AUTO_RECONNECT),
                settings.getInt(SettingsService.BOT_RECONNECT_MAX_ATTEMPTS),
                settings.getLong(SettingsService.BOT_RECONNECT_BACKOFF_BASE_MS),
                settings.getDouble(SettingsService.BOT_RECONNECT_BACKOFF_FACTOR),
                settings.getInt(SettingsService.RECORDING_SEGMENT_MINUTES),
                settings.getLong(SettingsService.RECORDING_MIN_AUDIO_BYTES),
                settings.getBool(SettingsService.BOT_ANONYMOUS_STOP_ENABLED),
                settings.get(SettingsService.BOT_PUBLIC_URL),
                settings.getBool(SettingsService.SPEAKERS_BBB_ACTIVITY)
                        && settings.getBool(SettingsService.SPEAKERS_NAME_SUGGESTIONS),
                settings.get(SettingsService.BOT_CHAT_COMMAND_PREFIX),
                false
        );
    }

    /**
     * Ist keine feste Adresse eingetragen ({@code bot.publicUrl}), gilt die, unter
     * der der Nutzer die Anwendung beim Start aufgerufen hat - so wie die
     * Oberflaeche Freigabe-Links aus {@code window.location.origin} baut.
     */
    public BotConfig withFallbackPublicUrl(String appOrigin) {
        if ((publicUrl != null && !publicUrl.isBlank()) || appOrigin == null || appOrigin.isBlank()) {
            return this;
        }
        return new BotConfig(chatStartCommand, chatStopCommand, sendChatWarning, warnMessage,
                recordMinOthers, checkIntervalMs, autoReconnect, reconnectMaxAttempts,
                reconnectBackoffBaseMs, reconnectBackoffFactor, segmentMinutes, minAudioBytes,
                anonymousStopEnabled, appOrigin, trackSpeakers, chatCommandPrefix, chatEnglish);
    }

    /** Antworten im Chat in der Kontosprache des Besitzers ("en..." = Englisch, sonst Deutsch). */
    public BotConfig withChatLanguage(String language) {
        boolean english = language != null && language.toLowerCase(java.util.Locale.ROOT).startsWith("en");
        return new BotConfig(chatStartCommand, chatStopCommand, sendChatWarning, warnMessage,
                recordMinOthers, checkIntervalMs, autoReconnect, reconnectMaxAttempts,
                reconnectBackoffBaseMs, reconnectBackoffFactor, segmentMinutes, minAudioBytes,
                anonymousStopEnabled, publicUrl, trackSpeakers, chatCommandPrefix, english);
    }

    /** Praefix des Chat-Menues; leer/ungueltig = Standard "!rec". */
    public String chatPrefix() {
        String p = chatCommandPrefix == null ? "" : chatCommandPrefix.strip();
        return p.isEmpty() || p.chars().anyMatch(Character::isWhitespace) ? DEFAULT_CHAT_PREFIX : p;
    }

    /** Texte des Chat-Menues in der passenden Sprache. */
    public ChatMenuTexts chatTexts() {
        return new ChatMenuTexts(chatPrefix(), chatEnglish);
    }

    /** Platzhalter fuer den anonymen Stopp-Link in der Warnmeldung. */
    static final String STOP_URL_PLACEHOLDER = "${STOP_URL}";

    /**
     * Basisadresse fuer den anonymen Stopp-Link ohne abschliessenden Schraegstrich,
     * oder null, wenn die Funktion aus ist bzw. keine Adresse eingetragen ist.
     */
    public String stopUrlBase() {
        if (!anonymousStopEnabled || publicUrl == null || publicUrl.isBlank()) return null;
        return publicUrl.trim().replaceAll("/+$", "");
    }

    /** Warnmeldung ohne Stopp-Link. */
    public String buildWarnMessage(String marker) {
        return buildWarnMessage(marker, null);
    }

    /**
     * Warnmeldung mit eingesetzten Chat-Befehlen, optionalem Stopp-Link und
     * angehaengtem Session-Marker.
     *
     * <p>Der Link landet an der Stelle von {@code ${STOP_URL}}. Fehlt der
     * Platzhalter (z.B. in einer frueher angepassten Meldung), wird er als
     * eigener Satz angehaengt - sonst ginge der Link stillschweigend verloren.
     * Ohne Link verschwindet der Platzhalter.
     */
    public String buildWarnMessage(String marker, String stopUrl) {
        ChatMenuTexts texts = chatTexts();
        String msg = effectiveWarnMessage()
                .replace("${START}", texts.cmd("start"))
                .replace("${PAUSE}", texts.cmd("pause"))
                .replace("${RESUME}", texts.cmd("resume"))
                .replace("${HELP}", texts.cmd("help"));
        if (stopUrl == null) {
            if (msg.contains(STOP_URL_PLACEHOLDER)) {
                msg = msg.replace(STOP_URL_PLACEHOLDER, "").replaceAll(" {2,}", " ").trim();
            }
        } else if (msg.contains(STOP_URL_PLACEHOLDER)) {
            msg = msg.replace(STOP_URL_PLACEHOLDER, stopUrl);
        } else {
            msg = msg + " Ohne Chat-Nachricht beenden und verwerfen: " + stopUrl;
        }
        return msg + " [" + marker + "]";
    }

    /** Platzhalter, die im Hinweis zum Loeschbefehl fuehren wuerden. */
    private static final java.util.List<String> DELETE_PLACEHOLDERS =
            java.util.List.of("${STOP}", "${CHAT_STOP_MESSAGE}", "${DELETE}");

    /**
     * Der Aufnahme-Hinweis nennt nie den Loeschbefehl, sondern die Hilfe (Vorgabe
     * seit 1.7.4): Ein Hinweis zum Loeschen verleitet zum Fehlgriff. Enthaelt der
     * gespeicherte Text noch einen Loesch-Platzhalter (alte Standardtexte oder
     * frueher angepasste Meldungen), gilt stattdessen der Standardtext.
     */
    String effectiveWarnMessage() {
        String msg = warnMessage == null || warnMessage.isBlank()
                ? SettingsService.DEFAULT_WARN_MESSAGE : warnMessage;
        if (DELETE_PLACEHOLDERS.stream().anyMatch(msg::contains)) {
            org.slf4j.LoggerFactory.getLogger(BotConfig.class).warn(
                    "bot.warnMessage enthaelt einen Loesch-Platzhalter (${STOP}/${DELETE}) - "
                    + "verwende den Standard-Hinweis mit ${HELP}. Bitte den Text in den Admin-Einstellungen anpassen.");
            return SettingsService.DEFAULT_WARN_MESSAGE;
        }
        return msg;
    }
}
