package bbbbot.bot;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Jede Chat-Nachricht genau einmal - Grundlage dafuer, dass ein Befehl genau einmal wirkt. */
class ChatInboxTest {

    private static ChatOps.ChatEntry msg(String id, String text) {
        return new ChatOps.ChatEntry(id, false, "", text);
    }

    @Test
    void vorhandenerChatBeimBeitrittWirdNichtAusgefuehrt() {
        ChatInbox inbox = new ChatInbox();
        assertThat(inbox.newEntries(List.of(msg("1", "!rec delete"), msg("2", "hallo")))).isEmpty();
    }

    @Test
    void neueNachrichtenGenauEinmal() {
        ChatInbox inbox = new ChatInbox();
        List<ChatOps.ChatEntry> chat = new ArrayList<>(List.of(msg("1", "hallo")));
        inbox.newEntries(chat);

        chat.add(msg("2", "!rec pause"));
        assertThat(inbox.newEntries(chat)).extracting(ChatOps.ChatEntry::text).containsExactly("!rec pause");
        assertThat(inbox.newEntries(chat)).isEmpty();

        // Gleicher Text spaeter erneut = neue Nachricht (neue ID)
        chat.add(msg("3", "!rec weiter"));
        chat.add(msg("4", "!rec pause"));
        assertThat(inbox.newEntries(chat)).extracting(ChatOps.ChatEntry::text)
                .containsExactly("!rec weiter", "!rec pause");
    }

    @Test
    void ohneIdZaehltDieWiederholungGleichenTexts() {
        ChatInbox inbox = new ChatInbox();
        List<ChatOps.ChatEntry> chat = new ArrayList<>(List.of(msg("", "!rec pause")));
        inbox.newEntries(chat);
        assertThat(inbox.newEntries(chat)).isEmpty();
        chat.add(msg("", "!rec pause"));
        assertThat(inbox.newEntries(chat)).hasSize(1);
    }

    @Test
    void nachResetGiltDerChatAlsBekannt() {
        ChatInbox inbox = new ChatInbox();
        inbox.newEntries(List.of());
        assertThat(inbox.newEntries(List.of(msg("1", "!rec stop")))).hasSize(1);
        inbox.reset();
        assertThat(inbox.newEntries(List.of(msg("1", "!rec stop"), msg("2", "!rec start")))).isEmpty();
    }
}
