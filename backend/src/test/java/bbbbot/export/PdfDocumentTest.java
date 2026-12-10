package bbbbot.export;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PdfDocumentTest {

    private static final String SUMMARY = """
            # 📋 Wochenbesprechung

            ## Teilnehmende
            - Jürgen Müller, Änne Groß
            - **Fettes** und *kursives* Wort

            | Aufgabe | Verantwortlich | Bis |
            |---|---|---|
            | Angebot prüfen | Ölmann | 12.12. |

            > Zitat mit „Anführungszeichen“ – und Gedankenstrich

            ```mermaid
            graph TD; A-->B
            ```
            """;

    @Test
    void erzeugtLesbaresPdfMitUmlautenTabelleUndSeitenzahl() throws Exception {
        byte[] pdf = PdfDocument.render("Wochenbesprechung", "2026-12-10", MarkdownHtml.toHtml(SUMMARY));

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Wochenbesprechung", "Jürgen Müller, Änne Groß", "Ölmann",
                    "„Anführungszeichen“ – und", "graph TD; A-->B", "2026-12-10", "1 / 1");
            // Das Emoji hat keine Glyphe in der Schrift: weggelassen, nicht als "#"
            assertThat(text).doesNotContain("#").doesNotContain("📋");
            assertThat(doc.getDocumentInformation().getTitle()).isEqualTo("Wochenbesprechung");
        }
        // Zum Anschauen: -Dpdf.out=/pfad/datei.pdf
        String out = System.getProperty("pdf.out");
        if (out != null) Files.write(Path.of(out), pdf);
    }

    @Test
    void transkriptMitSonderzeichenImTitel() throws Exception {
        String body = "<h3>Anna</h3>\n<p><span class=\"time\">[00:05]</span> Hallo &amp; willkommen &lt;alle&gt;</p>";
        byte[] pdf = PdfDocument.render("Angebot <Nord> & Süd", "2026-12-10 · korrigiert", body);

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Angebot <Nord> & Süd", "[00:05] Hallo & willkommen <alle>", "korrigiert");
        }
    }

    @Test
    void behaeltAlleZeichenMitGlyphe() {
        assertThat(PdfDocument.printable("Grüße ✓ → € ½ 🚀‍✨ Ende")).isEqualTo("Grüße ✓ → € ½ ✨ Ende".replace("✨", PdfDocument.printable("✨")));
    }
}
