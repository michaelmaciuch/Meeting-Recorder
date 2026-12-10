package bbbbot.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "app_user")
public class AppUser {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String username;

    private String displayName;

    private String email;

    @Column(name = "is_admin", nullable = false)
    private boolean admin;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant lastLoginAt;

    /**
     * Letzte Aktivitaet im Frontend (angefragter Endpunkt mit gueltigem Token).
     * Grundlage fuer "wer ist gerade angemeldet" im Admin-Bereich - die
     * Anmeldung selbst ist zustandslos (JWT), es gibt also keine Sitzung, die
     * man zaehlen koennte. Wird gedrosselt geschrieben, siehe UserActivityService.
     */
    private Instant lastSeenAt;

    /** bcrypt-Hash fuer lokale Anmeldung; NULL bei reinen LDAP-Konten. */
    private String passwordHash;

    @Column(name = "must_change_password", nullable = false)
    private boolean mustChangePassword;

    /**
     * Gewaehlte Oberflaechensprache (z.B. "de", "en"). NULL = noch nicht gewaehlt;
     * das Frontend nimmt dann die Browsersprache.
     */
    @Column(length = 8)
    private String language;

    /** slug des OIDC-Anbieters, ueber den das Konto angelegt wurde; NULL = lokal/LDAP. */
    @Column(name = "auth_provider", length = 40)
    private String authProvider;

    /** Unveraenderliche Kennung beim Anbieter (Claim sub). */
    @Column(name = "external_subject")
    private String externalSubject;

    /**
     * Persoenliche Standardvorlage fuer Auswertungen ohne gewaehlte Vorlage;
     * NULL = Vorgabe des Administrators. Nur lesbar: geschrieben wird gezielt
     * ueber {@code AppUserRepo#setDefaultPromptTemplate}, damit das haeufige
     * Speichern des Kontos (letzte Aktivitaet) die Wahl nie ueberschreibt.
     */
    @Column(name = "default_prompt_template_id", insertable = false, updatable = false)
    private UUID defaultPromptTemplateId;

    /**
     * E-Mail bei fertiger oder endgueltig gescheiterter Auswertung (#4). Nur
     * lesbar wie {@link #defaultPromptTemplateId}: geschrieben wird gezielt ueber
     * {@code AppUserRepo#setNotifyEmail}, damit das gedrosselte Speichern der
     * letzten Aktivitaet einen frischen Klick nicht mit einem alten Stand ueberschreibt.
     */
    @Column(name = "notify_email", insertable = false, updatable = false)
    private Boolean notifyEmail;

    /**
     * Adresse (Schema, Host, Port), unter der der Nutzer die Anwendung zuletzt
     * aufgerufen hat - Link-Basis fuer Mails ohne PUBLIC_URL. Nur lesbar,
     * geschrieben ueber {@code AppUserRepo#setAppOrigin}.
     */
    @Column(name = "app_origin", insertable = false, updatable = false)
    private String appOrigin;

    /**
     * Kanal fuer Meldungen zu eigenen Aufnahmen (#42): email, webhook, both oder
     * none. Nur lesbar, geschrieben ueber {@code AppUserRepo#setNotifyChannel},
     * das auch {@link #notifyEmail} mitfuehrt.
     */
    @Column(name = "notify_channel", insertable = false, updatable = false)
    private String notifyChannel;

    /** Eigenes Webhook-Ziel (#40); nur lesbar, geschrieben ueber {@code AppUserRepo#setWebhook}. */
    @Column(name = "webhook_url", insertable = false, updatable = false)
    private String webhookUrl;

    /** Format des eigenen Webhooks: json, mattermost oder teams. */
    @Column(name = "webhook_format", insertable = false, updatable = false)
    private String webhookFormat;

    /** HMAC-Secret des eigenen Webhooks; leer = unsigniert. Wird nie ausgeliefert. */
    @Column(name = "webhook_secret", insertable = false, updatable = false)
    private String webhookSecret;

    public static AppUser create(String username, String displayName, String email) {
        AppUser u = new AppUser();
        u.id = UUID.randomUUID();
        u.username = username;
        u.displayName = displayName;
        u.email = email;
        u.createdAt = Instant.now();
        return u;
    }

    public UUID getId() { return id; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public boolean isAdmin() { return admin; }
    public void setAdmin(boolean admin) { this.admin = admin; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(Instant lastLoginAt) { this.lastLoginAt = lastLoginAt; }
    public Instant getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(Instant lastSeenAt) { this.lastSeenAt = lastSeenAt; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public boolean isMustChangePassword() { return mustChangePassword; }
    public void setMustChangePassword(boolean mustChangePassword) { this.mustChangePassword = mustChangePassword; }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }
    public String getAuthProvider() { return authProvider; }
    public void setAuthProvider(String authProvider) { this.authProvider = authProvider; }
    public String getExternalSubject() { return externalSubject; }
    public void setExternalSubject(String externalSubject) { this.externalSubject = externalSubject; }
    public UUID getDefaultPromptTemplateId() { return defaultPromptTemplateId; }
    /** Mails erwuenscht? Folgt dem Kanal (#42): email oder both. */
    public boolean isNotifyEmail() { return getNotifyChannel().email(); }
    public String getAppOrigin() { return appOrigin; }

    /**
     * Gewaehlter Kanal. Ein noch nicht gespeichertes Konto gilt wie der
     * Spalten-Standard als "email"; ein altes Opt-out (notify_email=false) als "none".
     */
    public NotifyChannel getNotifyChannel() {
        if (notifyChannel == null) return notifyEmail == null || notifyEmail ? NotifyChannel.EMAIL : NotifyChannel.NONE;
        return NotifyChannel.parse(notifyChannel);
    }
    public String getWebhookUrl() { return webhookUrl; }
    public String getWebhookFormat() { return webhookFormat == null ? "json" : webhookFormat; }
    public String getWebhookSecret() { return webhookSecret; }

    /** Worueber der Nutzer von eigenen Aufnahmen hoert (#42). */
    public enum NotifyChannel {
        EMAIL, WEBHOOK, BOTH, NONE;

        public boolean email() { return this == EMAIL || this == BOTH; }
        public boolean webhook() { return this == WEBHOOK || this == BOTH; }
        /** Wert in der Datenbank und in der API. */
        public String value() { return name().toLowerCase(java.util.Locale.ROOT); }

        public static NotifyChannel of(boolean email, boolean webhook) {
            if (email && webhook) return BOTH;
            if (email) return EMAIL;
            return webhook ? WEBHOOK : NONE;
        }

        /** Wert aus Datenbank oder API; unbekannt = IllegalArgumentException. */
        public static NotifyChannel parse(String value) {
            return valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        }
    }
}
