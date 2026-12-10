package bbbbot.notify;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Eine Webhook-Meldung unabhaengig vom Zielformat (#40): Ereignis, Ueberschrift,
 * einige Zeilen Text, Link - und die Felder des generischen JSON-Formats.
 *
 * @param event    Ereignisname, z.B. {@code recording.done} oder {@code admin.failures}
 * @param headline Ueberschrift in der Sprache des Ziels
 * @param lines    weitere Zeilen (Titel, Grund ...); leer, wenn keine Details mitgehen
 * @param link     Ziel des Knopfs/Links, oder null
 * @param linkText Beschriftung des Links
 * @param fields   Felder fuer das Format json (ohne event und text, die setzt {@link #render})
 */
public record WebhookNotice(String event, String headline, List<String> lines, String link, String linkText,
                            Map<String, Object> fields) {

    /** Zielformate. */
    public enum Format {
        /** Eigene feste Struktur fuer Skripte und Automatisierung. */
        JSON,
        /** {"text": ...} - Mattermost, Slack, Rocket.Chat (Incoming Webhook). */
        MATTERMOST,
        /** Adaptive Card fuer Microsoft Teams (Workflows: "Webhook-Anforderung empfangen"). */
        TEAMS;

        public String value() { return name().toLowerCase(Locale.ROOT); }

        /** Wert aus Einstellung oder Konto; unbekannt = json. */
        public static Format parse(String value) {
            if (value == null) return JSON;
            return switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "mattermost", "slack" -> MATTERMOST;
                case "teams" -> TEAMS;
                default -> JSON;
            };
        }

        public static boolean isKnown(String value) {
            return value != null && List.of("json", "mattermost", "teams").contains(value.trim().toLowerCase(Locale.ROOT));
        }
    }

    /** Text als eine Nachricht: Ueberschrift, Zeilen, Link. */
    String plainText() {
        StringBuilder text = new StringBuilder(headline);
        for (String line : lines) text.append('\n').append(line);
        if (link != null) text.append('\n').append(linkText).append(": ").append(link);
        return text.toString();
    }

    /** Request-Body im gewuenschten Format. */
    String render(Format format, ObjectMapper json) {
        Object body = switch (format) {
            case JSON -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("event", event);
                m.put("text", plainText());
                m.putAll(fields);
                if (link != null) m.put("link", link);
                yield m;
            }
            case MATTERMOST -> Map.of("text", markdown());
            case TEAMS -> teamsCard();
        };
        try {
            return json.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Webhook-Nachricht nicht darstellbar", e);
        }
    }

    private String markdown() {
        StringBuilder text = new StringBuilder("**").append(escapeMarkdown(headline)).append("**");
        for (String line : lines) text.append('\n').append(escapeMarkdown(line));
        if (link != null) text.append('\n').append('[').append(escapeMarkdown(linkText)).append("](").append(link).append(')');
        return text.toString();
    }

    /** Nachricht mit einer Adaptive Card - das Format, das Teams-Workflows erwarten. */
    private Map<String, Object> teamsCard() {
        List<Object> body = new ArrayList<>();
        body.add(Map.of("type", "TextBlock", "text", headline, "weight", "Bolder", "size", "Medium", "wrap", true));
        for (String line : lines) body.add(Map.of("type", "TextBlock", "text", line, "wrap", true));
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("$schema", "http://adaptivecards.io/schemas/adaptive-card.json");
        card.put("type", "AdaptiveCard");
        card.put("version", "1.4");
        card.put("body", body);
        if (link != null) {
            card.put("actions", List.of(Map.of("type", "Action.OpenUrl", "title", linkText, "url", link)));
        }
        Map<String, Object> attachment = new LinkedHashMap<>();
        attachment.put("contentType", "application/vnd.microsoft.card.adaptive");
        attachment.put("contentUrl", null);
        attachment.put("content", card);
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", "message");
        message.put("attachments", List.of(attachment));
        return message;
    }

    /** Titel und Fehlertexte stammen von Nutzern bzw. Diensten - keine Formatierung oder Links einschleusen. */
    static String escapeMarkdown(String text) {
        return text.replaceAll("([\\\\*_`\\[\\]~<>|#])", "\\\\$1");
    }
}
