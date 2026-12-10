package bbbbot.notify;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookTargetGuardTest {

    /** Feste "DNS"-Tabelle - kein Netz im Test. */
    private static final Map<String, String> DNS = Map.of(
            "chat.example.org", "203.0.113.10",
            "intern.example.org", "10.1.2.3",
            "localhost", "127.0.0.1",
            "metadata.example.org", "169.254.169.254",
            "cgnat.example.org", "100.64.1.1",
            "v6.example.org", "2001:db8::1",
            "ula.example.org", "fd12:3456::1",
            "mapped.example.org", "::ffff:192.168.1.1");

    private final WebhookTargetGuard guard = new WebhookTargetGuard(host -> {
        String ip = DNS.get(host);
        if (ip == null) {
            // Adressliterale wie "[::1]" oder "127.0.0.1" ohne Netz aufloesen
            if (host.matches("[0-9.]+") || host.contains(":")) return new InetAddress[] {InetAddress.getByName(host)};
            throw new UnknownHostException(host);
        }
        return new InetAddress[] {InetAddress.getByName(ip)};
    });

    @Test
    void oeffentlicherHostIstOhneAllowlistErlaubt() {
        assertThatCode(() -> guard.check("https://chat.example.org/hooks/abc", "")).doesNotThrowAnyException();
        assertThatCode(() -> guard.check("https://v6.example.org/x", null)).doesNotThrowAnyException();
    }

    @Test
    void interneAdressenSindOhneAllowlistGesperrt() {
        for (String url : new String[] {
                "https://intern.example.org/x", "http://localhost:8080/x", "http://127.0.0.1/x",
                "http://metadata.example.org/latest/meta-data", "https://cgnat.example.org/",
                "https://ula.example.org/", "https://mapped.example.org/", "http://[::1]/x", "http://0.0.0.0/"}) {
            assertThatThrownBy(() -> guard.check(url, ""))
                    .as(url)
                    .isInstanceOf(WebhookTargetGuard.RejectedTargetException.class);
        }
    }

    @Test
    void allowlistErlaubtAuchInterneHostsAberNurDiese() {
        assertThatCode(() -> guard.check("https://intern.example.org/x", "example.org")).doesNotThrowAnyException();
        assertThatCode(() -> guard.check("https://intern.example.org/x", "*.example.org")).doesNotThrowAnyException();
        assertThatThrownBy(() -> guard.check("https://chat.example.com/x", "example.org"))
                .hasMessageContaining("webhook.allowedHosts");
        // Kein Suffix-Trick: "evilexample.org" ist keine Subdomain von example.org
        assertThatThrownBy(() -> guard.check("https://evilexample.org/x", "example.org"))
                .isInstanceOf(WebhookTargetGuard.RejectedTargetException.class);
    }

    @Test
    void nurHttpUndHttpsOhneZugangsdaten() {
        assertThatThrownBy(() -> guard.check("ftp://chat.example.org/x", "")).hasMessageContaining("https://");
        assertThatThrownBy(() -> guard.check("file:///etc/passwd", "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> guard.check("https://user:pw@chat.example.org/x", ""))
                .hasMessageContaining("Zugangsdaten");
        assertThatThrownBy(() -> guard.check("", "")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unbekannterHostWirdAbgelehnt() {
        assertThatThrownBy(() -> guard.check("https://gibts-nicht.example.org/", ""))
                .hasMessageContaining("unbekannt");
    }

    @Test
    void oeffentlichOderNicht() throws Exception {
        assertThat(WebhookTargetGuard.isPublic(InetAddress.getByName("8.8.8.8"))).isTrue();
        assertThat(WebhookTargetGuard.isPublic(InetAddress.getByName("192.168.0.1"))).isFalse();
        assertThat(WebhookTargetGuard.isPublic(InetAddress.getByName("172.16.0.1"))).isFalse();
        assertThat(WebhookTargetGuard.isPublic(InetAddress.getByName("fe80::1"))).isFalse();
        assertThat(WebhookTargetGuard.isPublic(InetAddress.getByName("64:ff9b::a00:1"))).isFalse(); // NAT64 auf 10.0.0.1
    }
}
