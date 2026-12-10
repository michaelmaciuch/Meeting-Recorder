package bbbbot.notify;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Locale;

/**
 * SSRF-Schutz fuer Webhook-Ziele, die Nutzer selbst eintragen (#40).
 *
 * <p>Regel: Ist eine Allowlist gesetzt ({@code webhook.allowedHosts}), muss der
 * Host dazu passen - exakt oder als Subdomain eines Eintrags, wie bei
 * {@code bot.allowedUrlHosts}; dann sind auch interne Server erlaubt (z.B. ein
 * Mattermost im Intranet). Ohne Allowlist sind nur oeffentliche Adressen
 * erlaubt: Jede Adresse, in die der Host aufloest, darf weder Loopback noch
 * privat, Link-Local (Cloud-Metadaten 169.254.169.254), CGNAT, Multicast oder
 * unspezifiziert sein.
 *
 * <p>Geprueft wird beim Speichern und noch einmal vor jedem Aufruf, weil sich
 * die DNS-Aufloesung dazwischen aendern kann. Weiterleitungen folgt der Client
 * nicht, damit eine erlaubte Adresse nicht auf eine interne umleiten kann.
 */
public final class WebhookTargetGuard {

    /** DNS-Aufloesung, im Test ersetzbar. */
    @FunctionalInterface
    public interface Resolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    /** Ziel abgelehnt - die Meldung ist fuer den Nutzer gedacht. */
    public static class RejectedTargetException extends IllegalArgumentException {
        public RejectedTargetException(String message) { super(message); }
    }

    private final Resolver resolver;

    public WebhookTargetGuard(Resolver resolver) {
        this.resolver = resolver;
    }

    public static WebhookTargetGuard withSystemDns() {
        return new WebhookTargetGuard(InetAddress::getAllByName);
    }

    /**
     * Prueft das Ziel und gibt die normalisierte URI zurueck.
     *
     * @throws RejectedTargetException wenn das Ziel nicht erlaubt ist
     */
    public URI check(String url, String allowedHosts) {
        URI uri = parse(url);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (allowedHosts != null && !allowedHosts.isBlank()) {
            if (!hostMatches(host, allowedHosts)) {
                throw new RejectedTargetException(
                        "Host " + host + " ist nicht in der erlaubten Liste (webhook.allowedHosts)");
            }
            return uri;
        }
        InetAddress[] addresses;
        try {
            addresses = resolver.resolve(stripBrackets(host));
        } catch (UnknownHostException e) {
            throw new RejectedTargetException("Host " + host + " ist unbekannt");
        }
        if (addresses == null || addresses.length == 0) {
            throw new RejectedTargetException("Host " + host + " ist unbekannt");
        }
        for (InetAddress address : addresses) {
            if (!isPublic(address)) {
                throw new RejectedTargetException("Host " + host + " zeigt auf eine interne Adresse ("
                        + address.getHostAddress() + "); interne Ziele nur ueber webhook.allowedHosts");
            }
        }
        return uri;
    }

    /** Nur Form und Schema, ohne Netz - fuer das installationsweite Ziel des Admins. */
    public static URI parse(String url) {
        if (url == null || url.isBlank()) throw new RejectedTargetException("Keine Webhook-Adresse angegeben");
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            throw new RejectedTargetException("Webhook-Adresse ist ungueltig");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("https") && !scheme.equals("http")) {
            throw new RejectedTargetException("Webhook-Adresse muss mit https:// oder http:// beginnen");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new RejectedTargetException("Webhook-Adresse enthaelt keinen Host");
        }
        if (uri.getRawUserInfo() != null) {
            throw new RejectedTargetException("Webhook-Adresse darf keine Zugangsdaten vor dem Host enthalten");
        }
        return uri;
    }

    /** Exakter Host oder Subdomain eines Eintrags; "*.example.org" und ".example.org" wie "example.org". */
    static boolean hostMatches(String host, String allowedCsv) {
        String h = stripBrackets(host.toLowerCase(Locale.ROOT));
        return Arrays.stream(allowedCsv.split(","))
                .map(e -> e.trim().toLowerCase(Locale.ROOT))
                .map(e -> e.startsWith("*.") ? e.substring(2) : e.startsWith(".") ? e.substring(1) : e)
                .filter(e -> !e.isEmpty())
                .anyMatch(e -> h.equals(e) || h.endsWith("." + e));
    }

    /** Oeffentlich erreichbare Unicast-Adresse? */
    static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            int first = b[0] & 0xff;
            int second = b[1] & 0xff;
            if (first == 0) return false;                                   // 0.0.0.0/8
            if (first == 100 && second >= 64 && second <= 127) return false; // CGNAT 100.64.0.0/10
            if (first == 192 && second == 0 && (b[2] & 0xff) == 0) return false; // 192.0.0.0/24
            if (first == 198 && (second == 18 || second == 19)) return false;    // Benchmark 198.18.0.0/15
            if (first >= 240) return false;                                 // reserviert, Broadcast
            return true;
        }
        if (address instanceof Inet6Address) {
            if ((b[0] & 0xfe) == 0xfc) return false;                         // ULA fc00::/7
            if ((b[0] & 0xff) == 0xfe && (b[1] & 0xc0) == 0xc0) return false; // site-local fec0::/10
            // IPv4-mapped (::ffff:a.b.c.d) und NAT64 (64:ff9b::/96) nach der IPv4-Adresse beurteilen
            boolean mapped = isZero(b, 0, 10) && (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff;
            boolean nat64 = (b[0] & 0xff) == 0x00 && (b[1] & 0xff) == 0x64 && (b[2] & 0xff) == 0xff
                    && (b[3] & 0xff) == 0x9b && isZero(b, 4, 12);
            if (mapped || nat64) {
                try {
                    return isPublic(InetAddress.getByAddress(Arrays.copyOfRange(b, 12, 16)));
                } catch (UnknownHostException e) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    private static boolean isZero(byte[] b, int from, int to) {
        for (int i = from; i < to; i++) if (b[i] != 0) return false;
        return true;
    }

    private static String stripBrackets(String host) {
        return host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
    }
}
