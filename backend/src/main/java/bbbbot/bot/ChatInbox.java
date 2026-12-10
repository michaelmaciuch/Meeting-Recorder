package bbbbot.bot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Liefert jede Chat-Nachricht genau EINMAL als "neu" - Grundlage dafuer, dass
 * ein Chat-Befehl genau einmal wirkt.
 *
 * <p>Frueher suchte der Bot bei jedem Durchlauf im ganzen Chat nach einem
 * Schluesselwort. Das ging fuer einen einzigen Befehl, der die Aufnahme beendet;
 * fuer ein Menue mit Pause/Weiter muss jede Nachricht einzeln abgearbeitet werden.
 *
 * <p>Schluessel ist die Nachrichten-ID von BBB ({@code data-chat-message-id}).
 * Fehlt sie (aeltere BBB-Versionen), gilt Text + laufende Nummer gleichlautender
 * Nachrichten. Beim ersten Aufruf (nach jedem Beitritt) zaehlt alles Vorhandene
 * als bekannt: Befehle von vor dem Beitritt werden nicht nachtraeglich ausgefuehrt.
 */
public class ChatInbox {

    private final Set<String> seen = new HashSet<>();
    private boolean primed;

    /** Nach einem Wiederbeitritt: neuer Stand, alte Nachrichten nicht erneut auswerten. */
    public void reset() {
        seen.clear();
        primed = false;
    }

    /** Die Nachrichten aus {@code entries}, die noch nie geliefert wurden, in Chat-Reihenfolge. */
    public List<ChatOps.ChatEntry> newEntries(List<ChatOps.ChatEntry> entries) {
        List<ChatOps.ChatEntry> fresh = new ArrayList<>();
        Map<String, Integer> textCount = new HashMap<>();
        for (ChatOps.ChatEntry e : entries) {
            String key;
            if (e.id() != null && !e.id().isBlank()) {
                key = "id:" + e.id();
            } else {
                String text = CommandDetector.normalize(e.text());
                int n = textCount.merge(text, 1, Integer::sum);
                key = "tx:" + n + ":" + text;
            }
            if (seen.add(key) && primed) fresh.add(e);
        }
        primed = true;
        return fresh;
    }
}
