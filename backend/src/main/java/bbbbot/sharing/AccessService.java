package bbbbot.sharing;

import bbbbot.domain.AppUser;
import bbbbot.domain.Recording;
import bbbbot.domain.ShareGrant;
import bbbbot.repository.Repositories.RecordingRepo;
import bbbbot.repository.Repositories.ShareGrantRepo;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Rechtepruefung fuer Aufnahmen in drei Stufen:
 * <ul>
 *   <li><b>Lesen</b> darf der Besitzer sowie jeder, mit dem die Aufnahme direkt
 *       oder ueber eine Gruppe geteilt wurde.</li>
 *   <li><b>Bearbeiten</b> (Titel, Schlagworte, Sprecher, Auswertung, Unterlagen,
 *       Freigaben) darf der Besitzer und jeder mit einer Freigabe mit
 *       Schreibrecht (Issue #38).</li>
 *   <li><b>Loeschen</b> (Aufnahme, Video) darf nur der Besitzer.</li>
 * </ul>
 * Ein Admin darf alles.
 */
@Service
public class AccessService {

    private final RecordingRepo recordingRepo;
    private final ShareGrantRepo shareRepo;

    public AccessService(RecordingRepo recordingRepo, ShareGrantRepo shareRepo) {
        this.recordingRepo = recordingRepo;
        this.shareRepo = shareRepo;
    }

    /** Was der Nutzer mit einer Aufnahme tun darf - fuer die Oberflaeche. */
    public record Permissions(boolean canEdit, boolean canLeave) {
        public static final Permissions NONE = new Permissions(false, false);
    }

    public Recording requireReadable(UUID recordingId, AppUser user) {
        Recording recording = find(recordingId);
        if (canRead(recording, user)) return recording;
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Kein Zugriff auf diese Aufnahme");
    }

    /** Bearbeiten: Besitzer, Admin oder Freigabe mit Schreibrecht. */
    public Recording requireWritable(UUID recordingId, AppUser user) {
        Recording recording = find(recordingId);
        if (canWrite(recording, user)) return recording;
        if (canRead(recording, user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Diese Aufnahme wurde nur zum Ansehen mit dir geteilt");
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Kein Zugriff auf diese Aufnahme");
    }

    /** Loeschen: nur Besitzer oder Admin - auch Schreibrecht reicht dafuer nicht. */
    public Recording requireOwner(UUID recordingId, AppUser user) {
        Recording recording = find(recordingId);
        if (isOwner(recording, user)) return recording;
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Nur der Besitzer darf diese Aktion ausfuehren");
    }

    public boolean canRead(Recording recording, AppUser user) {
        if (isOwner(recording, user)) return true;
        // Im Papierkorb ruhen Freigaben: Nur der Besitzer sieht die Aufnahme noch (#10)
        if (recording.getTrashedAt() != null) return false;
        return shareRepo.hasAccess(recording.getId(), user.getId());
    }

    public boolean canWrite(Recording recording, AppUser user) {
        if (isOwner(recording, user)) return true;
        if (recording.getTrashedAt() != null) return false;
        return shareRepo.findGrantsFor(List.of(recording.getId()), user.getId()).stream()
                .anyMatch(ShareGrant::isCanWrite);
    }

    private static boolean isOwner(Recording recording, AppUser user) {
        return user.isAdmin() || recording.getOwnerId().equals(user.getId());
    }

    /**
     * Rechte fuer mehrere Aufnahmen in EINER Abfrage (Listenansicht).
     * {@code canLeave}: Es gibt eine direkte Freigabe an den Nutzer, die er
     * selbst wieder entfernen kann ("aus meiner Liste entfernen").
     */
    public Map<UUID, Permissions> permissions(Collection<Recording> recordings, AppUser user) {
        Map<UUID, Permissions> result = new HashMap<>();
        List<UUID> foreign = recordings.stream()
                .filter(r -> !r.getOwnerId().equals(user.getId()))
                .map(Recording::getId).toList();
        Map<UUID, List<ShareGrant>> grants = new HashMap<>();
        if (!foreign.isEmpty()) {
            for (ShareGrant g : shareRepo.findGrantsFor(foreign, user.getId())) {
                grants.computeIfAbsent(g.getRecordingId(), k -> new java.util.ArrayList<>()).add(g);
            }
        }
        for (Recording r : recordings) {
            if (r.getOwnerId().equals(user.getId())) {
                result.put(r.getId(), new Permissions(true, false));
                continue;
            }
            List<ShareGrant> mine = grants.getOrDefault(r.getId(), List.of());
            boolean write = user.isAdmin() || mine.stream().anyMatch(ShareGrant::isCanWrite);
            boolean leave = mine.stream().anyMatch(g -> user.getId().equals(g.getGranteeUserId()));
            result.put(r.getId(), new Permissions(write, leave));
        }
        return result;
    }

    public Permissions permissions(Recording recording, AppUser user) {
        return permissions(List.of(recording), user).getOrDefault(recording.getId(), Permissions.NONE);
    }

    private Recording find(UUID recordingId) {
        return recordingRepo.findById(recordingId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Aufnahme nicht gefunden"));
    }
}
