package bbbbot.export;

/**
 * Inhalt eines exportierten Dokuments (Word oder PDF): Hauptueberschrift,
 * Datumszeile und das eigentliche HTML-Fragment - fuer beide Formate gleich,
 * damit Word-Datei und PDF denselben Aufbau haben.
 */
final class DocumentBody {

    private DocumentBody() {}

    /**
     * @param title    Titel des Dokuments. Bringt der Inhalt bereits eine eigene
     *                 Hauptueberschrift mit - Zusammenfassungen beginnen meist mit
     *                 einer -, wird sie nicht ein zweites Mal davorgesetzt.
     * @param subtitle Zeile unter dem Titel, z.B. Datum und Fassung (darf null sein)
     * @param bodyHtml fertiges HTML-Fragment fuer den Inhalt
     */
    static String compose(String title, String subtitle, String bodyHtml) {
        String meta = subtitle == null || subtitle.isBlank()
                ? "" : "<p class=\"meta\">" + MarkdownHtml.escape(subtitle) + "</p>\n";
        String body = bodyHtml == null ? "" : bodyHtml;

        if (body.stripLeading().startsWith("<h1>")) {
            // Eigene Hauptueberschrift: Die Datumszeile gehoert darunter, nicht davor.
            int end = body.indexOf("</h1>");
            return end < 0 ? meta + body
                    : body.substring(0, end + 5) + "\n" + meta + body.substring(end + 5).stripLeading();
        }
        return "<h1>" + MarkdownHtml.escape(title) + "</h1>\n" + meta + body;
    }
}
