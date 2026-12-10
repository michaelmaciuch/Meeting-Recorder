package bbbbot.export;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.fontbox.ttf.CmapLookup;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.jsoup.Jsoup;
import org.jsoup.helper.W3CDom;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

/**
 * PDF-Fassung von Zusammenfassung und Transkript (#39). Fuer Empfaenger, die
 * weder Markdown lesen noch Word oeffnen wollen oder koennen - etwa externe
 * Teilnehmende auf verwalteten Arbeitsplaetzen ohne passenden Betrachter.
 *
 * <p>Derselbe Inhalt wie die Word-Fassung ({@link DocumentBody}), gesetzt mit
 * openhtmltopdf/PDFBox. Die Schrift (DejaVu Sans, Bitstream-Vera-Lizenz) liegt
 * im JAR: Das Image bringt keine Systemschriften mit, und die PDF-Grundschriften
 * koennen ausserhalb von Latin-1 nichts darstellen.
 *
 * <p>Grenzen: Mermaid-Diagramme erscheinen als Quelltext-Kasten (es gibt keinen
 * Browser, der sie zeichnet), und Zeichen ohne Glyphe in der Schrift - vor allem
 * Emojis, die Vorlagen gern in die erste Zeile setzen - werden weggelassen statt
 * als "#" zu erscheinen.
 */
public final class PdfDocument {

    private PdfDocument() {}

    public static final String EXTENSION = "pdf";
    public static final String CONTENT_TYPE = "application/pdf";

    private static final String SANS = "DejaVu Sans";
    private static final String MONO = "DejaVu Sans Mono";

    private record FontFile(String resource, String family, int weight, FontStyle style) {}

    private static final List<FontFile> FONTS = List.of(
            new FontFile("/fonts/DejaVuSans.ttf", SANS, 400, FontStyle.NORMAL),
            new FontFile("/fonts/DejaVuSans-Bold.ttf", SANS, 700, FontStyle.NORMAL),
            new FontFile("/fonts/DejaVuSans-Oblique.ttf", SANS, 400, FontStyle.ITALIC),
            new FontFile("/fonts/DejaVuSans-BoldOblique.ttf", SANS, 700, FontStyle.ITALIC),
            new FontFile("/fonts/DejaVuSansMono.ttf", MONO, 400, FontStyle.NORMAL));

    private static final String STYLES = """
            @page {
              size: A4;
              margin: 20mm 18mm 18mm 18mm;
              @bottom-right { content: counter(page) " / " counter(pages); font-family: 'DejaVu Sans'; font-size: 8pt; color: #67717f; }
            }
            body { font-family: 'DejaVu Sans'; font-size: 10pt; line-height: 1.45; color: #1f2933; }
            h1 { font-size: 18pt; margin: 0 0 4pt 0; color: #1e3a5f; }
            h2 { font-size: 13.5pt; margin: 16pt 0 4pt 0; color: #1e3a5f; page-break-after: avoid; }
            h3 { font-size: 11.5pt; margin: 12pt 0 4pt 0; page-break-after: avoid; }
            h4, h5, h6 { font-size: 10pt; margin: 10pt 0 4pt 0; page-break-after: avoid; }
            p { margin: 0 0 7pt 0; }
            ul, ol { margin: 0 0 7pt 0; padding-left: 18pt; }
            li { margin: 0 0 3pt 0; }
            table { border-collapse: collapse; margin: 0 0 10pt 0; width: 100%; -fs-table-paginate: paginate; }
            thead { display: table-header-group; }
            tr { page-break-inside: avoid; }
            th, td { border: 0.75pt solid #b9c2cc; padding: 3pt 5pt; vertical-align: top; text-align: left; }
            th { background: #eef2f6; }
            pre { background: #f4f6f9; border: 0.75pt solid #dde3ea; padding: 6pt; white-space: pre-wrap; font-size: 8.5pt; }
            code { font-family: 'DejaVu Sans Mono', 'DejaVu Sans'; font-size: 9pt; }
            blockquote { margin: 0 0 7pt 0; padding-left: 8pt; border-left: 2pt solid #b9c2cc; color: #4a5561; }
            hr { border: none; border-top: 0.75pt solid #dde3ea; margin: 10pt 0; }
            .meta { color: #67717f; font-size: 9pt; margin: 0 0 14pt 0; }
            .time { color: #67717f; font-family: 'DejaVu Sans Mono', 'DejaVu Sans'; font-size: 8.5pt; }
            .speaker { font-weight: bold; }
            """;

    /** Zeichenvorrat der eingebetteten Schriften, einmal gelesen. */
    private static final List<CmapLookup> GLYPHS = loadGlyphLookups();

    /**
     * @param title    Titel des Dokuments (Ueberschrift und PDF-Eigenschaften)
     * @param subtitle Zeile unter dem Titel (darf null sein)
     * @param bodyHtml fertiges HTML-Fragment fuer den Inhalt
     * @see DocumentBody#compose(String, String, String)
     */
    public static byte[] render(String title, String subtitle, String bodyHtml) {
        String html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"/>"
                + "<title>" + MarkdownHtml.escape(title) + "</title>"
                + "<meta name=\"generator\" content=\"Meeting Recorder\"/>"
                + "<style>" + STYLES + "</style></head><body>"
                + DocumentBody.compose(title, subtitle, bodyHtml)
                + "</body></html>";

        // jsoup macht aus dem Fragment wohlgeformtes XHTML, das openhtmltopdf verlangt
        Document doc = Jsoup.parse(html);
        dropUnprintableCharacters(doc);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withW3cDocument(new W3CDom().fromJsoup(doc), null);
            for (FontFile font : FONTS) {
                builder.useFont(() -> resource(font.resource()), font.family(), font.weight(), font.style(), true);
            }
            builder.toStream(out);
            builder.run();
        } catch (IOException e) {
            throw new UncheckedIOException("PDF konnte nicht erzeugt werden", e);
        }
        return out.toByteArray();
    }

    /**
     * Entfernt Zeichen, fuer die keine eingebettete Schrift eine Glyphe hat -
     * sonst setzt der Renderer an ihre Stelle ein "#". Betroffen sind praktisch
     * nur Emojis und ihre Steuerzeichen (Variantenwahl, Verbinder).
     */
    static void dropUnprintableCharacters(Document doc) {
        NodeTraversor.traverse((NodeVisitor) (node, depth) -> {
            if (node instanceof TextNode text) {
                String original = text.getWholeText();
                String cleaned = printable(original);
                if (!cleaned.equals(original)) text.text(cleaned);
            }
        }, doc);
        doc.title(printable(doc.title()).strip());
    }

    static String printable(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> {
            if (isEmojiControl(cp)) return;
            if (cp < 0x80 || Character.isWhitespace(cp) || hasGlyph(cp)) sb.appendCodePoint(cp);
        });
        return sb.toString();
    }

    /**
     * Verbinder (ZWJ), Variantenwahl und Tastenkappe gehoeren zu Emoji-Folgen.
     * Die Schrift kennt sie zwar, ohne das Emoji davor bleiben sie aber als
     * leerer Kasten stehen.
     */
    private static boolean isEmojiControl(int cp) {
        return cp == 0x200D || cp == 0x20E3 || (cp >= 0xFE00 && cp <= 0xFE0F)
                || (cp >= 0xE0020 && cp <= 0xE007F);
    }

    private static boolean hasGlyph(int codePoint) {
        for (CmapLookup lookup : GLYPHS) {
            if (lookup.getGlyphId(codePoint) > 0) return true;
        }
        return false;
    }

    private static List<CmapLookup> loadGlyphLookups() {
        try (InputStream sans = resource("/fonts/DejaVuSans.ttf");
             InputStream mono = resource("/fonts/DejaVuSansMono.ttf")) {
            TrueTypeFont sansFont = new TTFParser().parse(new RandomAccessReadBuffer(sans));
            TrueTypeFont monoFont = new TTFParser().parse(new RandomAccessReadBuffer(mono));
            return List.of(sansFont.getUnicodeCmapLookup(), monoFont.getUnicodeCmapLookup());
        } catch (IOException e) {
            throw new UncheckedIOException("Schriften fuer den PDF-Export fehlen", e);
        }
    }

    private static InputStream resource(String path) {
        InputStream in = PdfDocument.class.getResourceAsStream(path);
        if (in == null) throw new IllegalStateException("Schrift fehlt im Classpath: " + path);
        return in;
    }
}
