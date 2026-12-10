package bbbbot.bot;

import bbbbot.bot.ChatCommand.Action;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** Chat-Menue: Erkennung der Befehle, Schutz vor versehentlichen Treffern, Rueckfrage beim Loeschen. */
class ChatCommandTest {

    private static Optional<ChatCommand.Parsed> parse(String text) {
        return ChatCommand.parse(text, "!rec", "STARTRECORDING", "STOPRECORDING");
    }

    private static Action action(String text) {
        return parse(text).map(ChatCommand.Parsed::action).orElse(null);
    }

    @Test
    void menueBefehleAufDeutschUndEnglisch() {
        assertThat(action("!rec pause")).isEqualTo(Action.PAUSE);
        assertThat(action("!rec pausieren")).isEqualTo(Action.PAUSE);
        assertThat(action("!rec resume")).isEqualTo(Action.RESUME);
        assertThat(action("!rec weiter")).isEqualTo(Action.RESUME);
        assertThat(action("!rec stop")).isEqualTo(Action.STOP);
        assertThat(action("!rec stopp")).isEqualTo(Action.STOP);
        assertThat(action("!rec start")).isEqualTo(Action.START);
        assertThat(action("!rec delete")).isEqualTo(Action.DELETE);
        assertThat(action("!rec löschen")).isEqualTo(Action.DELETE);
        assertThat(action("!rec loeschen")).isEqualTo(Action.DELETE);
        assertThat(action("!rec status")).isEqualTo(Action.STATUS);
        assertThat(action("!rec help")).isEqualTo(Action.HELP);
        assertThat(action("!rec hilfe")).isEqualTo(Action.HELP);
        assertThat(action("!rec ja")).isEqualTo(Action.CONFIRM);
        assertThat(action("!rec yes")).isEqualTo(Action.CONFIRM);
        assertThat(action("!rec nein")).isEqualTo(Action.CANCEL);
        assertThat(action("!rec abbrechen")).isEqualTo(Action.CANCEL);
    }

    @Test
    void schreibweiseIstEgal() {
        assertThat(action("!REC Pause")).isEqualTo(Action.PAUSE);
        assertThat(action("  !rec   PAUSE  ")).isEqualTo(Action.PAUSE);
        assertThat(action("!rec Löschen!")).isEqualTo(Action.DELETE);
        assertThat(action("!rec pause bitte, kurze Unterbrechung")).isEqualTo(Action.PAUSE);
    }

    @Test
    void nurDasPraefixZeigtDieHilfe() {
        assertThat(action("!rec")).isEqualTo(Action.HELP);
        assertThat(action("!rec ?")).isEqualTo(Action.HELP);
    }

    @Test
    void unbekannterUnterbefehlWirdGemeldet() {
        Optional<ChatCommand.Parsed> p = parse("!rec pausse");
        assertThat(p).isPresent();
        assertThat(p.get().action()).isEqualTo(Action.UNKNOWN);
        assertThat(p.get().word()).isEqualTo("pausse");
    }

    /** Beilaeufige Erwaehnungen loesen nichts aus - das Praefix muss vorne stehen. */
    @Test
    void erwaehnungMittenImSatzIstKeinBefehl() {
        assertThat(parse("mit !rec pause kann man pausieren")).isEmpty();
        assertThat(parse("!recording ist ein tolles Wort")).isEmpty();
        assertThat(parse("rec pause")).isEmpty();
        assertThat(parse("")).isEmpty();
        assertThat(parse(null)).isEmpty();
    }

    /** Die Hilfe des Bots nennt alle Befehle - sie darf trotzdem nie selbst ausloesen. */
    @Test
    void hilfeDesBotsLoestNichtsAus() {
        for (boolean en : List.of(false, true)) {
            ChatMenuTexts texts = new ChatMenuTexts("!rec", en);
            for (String msg : List.of(texts.help(), texts.paused(), texts.confirmDelete(60), texts.deleted(),
                    texts.statusRecording(3), texts.statusPaused(3, 1), texts.deleteTimedOut(), texts.stopped())) {
                assertThat(parse(msg)).as(msg).isEmpty();
                // Auch keine einzelne Zeile, falls BBB sie getrennt anzeigt.
                for (String line : msg.split("\n")) {
                    assertThat(parse(line)).as(line).isEmpty();
                }
            }
        }
    }

    @Test
    void botHinweiseMitMarkerSindNieBefehle() {
        assertThat(parse("!rec delete [RECabcdefABCDEF]")).isEmpty();
    }

    /**
     * Das fruehere STOPRECORDING verwarf die Aufnahme sofort - ein Teilnehmer
     * wollte nur pausieren und verlor alles. Jetzt fuehrt es zur Rueckfrage.
     */
    @Test
    void altesStopSchluesselwortFuehrtZurLoeschRueckfrage() {
        assertThat(action("STOPRECORDING")).isEqualTo(Action.DELETE);
        assertThat(action("stoprecording bitte")).isEqualTo(Action.DELETE);
        assertThat(action("STARTRECORDING")).isEqualTo(Action.START);
        assertThat(action("NOSTOPRECORDING")).isNull();
        // Ohne alte Schluesselwoerter konfiguriert: kein Treffer.
        assertThat(ChatCommand.parse("STOPRECORDING", "!rec", "", "")).isEmpty();
    }

    @Test
    void eigenesPraefix() {
        assertThat(ChatCommand.parse("/bot pause", "/bot", "", "").map(ChatCommand.Parsed::action))
                .contains(Action.PAUSE);
        assertThat(ChatCommand.parse("!rec pause", "/bot", "", "")).isEmpty();
    }

    @Test
    void ungueltigesPraefixFaelltAufStandardZurueck() {
        BotConfig c = new BotConfig("S", "T", true, "x", 1, 5000, true, 3, 1000, 2.0, 10, 1000,
                false, "", false, "  ", false);
        assertThat(c.chatPrefix()).isEqualTo("!rec");
        assertThat(c.withChatLanguage("en-US").chatEnglish()).isTrue();
        assertThat(c.withChatLanguage("de").chatEnglish()).isFalse();
        assertThat(c.withChatLanguage(null).chatEnglish()).isFalse();
    }

    @Test
    void hinweisNenntDieMenueBefehle() {
        BotConfig c = new BotConfig("S", "T", true,
                "Aufnahme läuft. ${PAUSE} pausiert, ${RESUME} setzt fort, ${HELP} hilft.", 1, 5000, true, 3,
                1000, 2.0, 10, 1000, false, "", false, "!rec", false);
        assertThat(c.buildWarnMessage("RECabc"))
                .isEqualTo("Aufnahme läuft. !rec pause pausiert, !rec resume setzt fort, !rec help hilft. [RECabc]");
    }
}
