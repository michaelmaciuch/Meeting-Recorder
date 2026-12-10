package bbbbot.bot;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import bbbbot.config.AppProperties;
import bbbbot.domain.BotSession;
import bbbbot.domain.Recording;
import bbbbot.domain.RecordingSegment;
import bbbbot.recording.RecordingService;
import bbbbot.repository.Repositories.BotSessionRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Eine Bot-Instanz = ein Meeting-Raum = eine Headless-Chromium-Instanz.
 *
 * Alle Playwright-Aufrufe laufen auf einem einzigen, dedizierten Thread
 * (Playwright-Objekte sind nicht threadsicher). Oeffentliche Methoden aus dem
 * REST-Layer reichen ihre Arbeit als Task auf diesen Thread weiter.
 *
 * Die Ablauflogik ist die bewaehrte des alten Node-Bots: Auto-Start nach
 * Teilnehmerzahl + Audiotracks (mit Doppel-Bestaetigung ueber zwei Ticks),
 * Chat-Menue ("!rec pause", "!rec help", ...), Anwesenheits-Bestaetigung, Auto-Reconnect.
 */
public class BotInstance {

    private static final Logger log = LoggerFactory.getLogger(BotInstance.class);

    private static final int BOT_ABSENT_THRESHOLD = 2;
    private static final int CONFIRM_TICKS = 2;
    private static final int AUDIO_STALL_INTERVALS = 8;
    /** So lange wartet "!rec delete" auf "!rec ja". */
    static final int DELETE_CONFIRM_SECONDS = 60;
    /** Hilfe/Unbekannt hoechstens so oft beantworten - gegen Chat-Fluten. */
    private static final long HELP_COOLDOWN_MS = 10_000;
    /**
     * Nach einem (Wieder-)Beitritt laedt BBB den bisherigen Chat nach. Was in
     * dieser Zeit erscheint, ist alt und wird nicht als Befehl ausgefuehrt.
     */
    private static final long CHAT_SETTLE_MS = 10_000;

    /**
     * Gemeinsamer Watchdog-Thread fuer alle Bot-Instanzen: prueft, ob ein
     * Bot-Thread eingefroren ist (haengender Playwright-Aufruf / totes Chromium),
     * und erzwingt dann die Beendigung. Laeuft bewusst NICHT auf dem jeweiligen
     * Bot-Executor, damit er von einem Haenger dort nicht selbst blockiert wird.
     */
    private static final ScheduledExecutorService WATCHDOG =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "bot-watchdog");
                t.setDaemon(true);
                return t;
            });
    private static final long WATCHDOG_CHECK_MS = 30_000;

    private final UUID sessionId;
    private final String meetingUrl;
    private final String botName;
    private final UUID ownerId;
    private final boolean autoRecord;
    private final boolean recordVideo;
    private final boolean aiAnalysis;
    private final boolean diarize;
    /** Sprache der Spracherkennung; null = Admin-Standard, "auto" = automatisch erkennen. */
    private final String sttLanguage;
    /** Auswertungs-Vorlage, die jede Aufnahme dieser Session mitbekommt. */
    private final bbbbot.domain.SummaryChoice summaryChoice;
    /** Bot-Vorlage, aus der die Session stammt (null = von Hand gestartet). */
    private final UUID botTemplateId;
    /**
     * Ende laut Zeitplan (null = kein geplantes Ende). Veraenderlich, weil es
     * sich im laufenden Termin verlaengern laesst (siehe
     * {@link BotManager#extendScheduledStop}).
     */
    private volatile Instant scheduledStopAt;
    private final BotConfig config;
    private final AppProperties.Bots botProps;
    private final RecordingService recordingService;
    private final BotSessionRepo sessionRepo;
    private final Runnable onTerminated;

    private final ScheduledExecutorService executor;
    private final SessionMarkers markers = new SessionMarkers();
    /** Antworten des Chat-Menues in der Sprache des Besitzers. */
    private final ChatMenuTexts texts;

    // Playwright-Stack (nur auf dem Bot-Thread anfassen)
    private Playwright playwright;
    private Browser browser;
    private BrowserContext context;
    private Page page;
    private ChatOps chat;
    private ParticipantOps participants;
    private PageAudioRecorder recorder;
    private final BbbJoiner joiner = new BbbJoiner();

    private ScheduledFuture<?> monitorTask;
    private ScheduledFuture<?> watchdogTask;

    /** Zeitstempel des letzten Lebenszeichens des Bot-Threads (fuer den Watchdog). */
    private volatile long lastHeartbeatMs;
    /** Maximal erlaubte Zeit ohne Lebenszeichen, bevor der Watchdog zuschlaegt. */
    private final long watchdogTimeoutMs;
    /** Verhindert doppelte Beendigung (normaler Abbau vs. Watchdog). */
    private final AtomicBoolean terminated = new AtomicBoolean(false);

    // Aufnahme-Zustand (nur Bot-Thread)
    private UUID currentRecordingId;
    // ALLE Aufnahmen, die zum Video des aktuellen Browser-Kontextes gehoeren
    // (wird beim Kontext-Close gemuxt). Nur im Video-Modus gefuellt.
    // Playwright zeichnet den ganzen Kontext auf: Stoppt und startet die Sitzung
    // die Aufnahme zwischendurch, gehoeren mehrere Aufnahmen zu einem Video -
    // jede bekommt beim Muxen ihren eigenen Ausschnitt.
    private final List<UUID> videoRecordingIds = new ArrayList<>();
    // Wall-Clock-Start (epoch ms) der Playwright-Video-/Kontextaufnahme des aktuellen
    // Kontextes - fuer die A/V-Synchronisierung beim Muxen.
    private long videoStartEpochMs;
    private RecordingSegment currentSegment;
    private OutputStream segmentOut;
    private int segmentSeq;
    private boolean stoppingRecording;
    private boolean lastChunkReceived;
    private final StringBuilder participantsLog = new StringBuilder();
    /**
     * Hash des anonymen Stopp-Links der laufenden Aufnahme (null = kein Link
     * gueltig). Atomar, weil der Link aus einem Web-Request eingeloest wird,
     * waehrend der Bot-Thread die Aufnahme beenden kann.
     */
    private final java.util.concurrent.atomic.AtomicReference<String> stopTokenHash =
            new java.util.concurrent.atomic.AtomicReference<>();
    /** Vom Bot gesendete Chat-Texte - bleiben ueber Reconnects erhalten (siehe ChatOps). */
    private final Set<String> sentChatTexts =
            java.util.Collections.synchronizedSet(new java.util.LinkedHashSet<>());
    private final Set<String> knownParticipants = new LinkedHashSet<>();

    // Chat-Menue (nur Bot-Thread)
    private final ChatInbox chatInbox = new ChatInbox();
    /** Bis hierhin gilt neu erscheinender Chat als nachgeladene Historie (epoch ms). */
    private long chatSettledAtMs;
    /** Wartet "!rec delete" auf Bestaetigung? Zeitpunkt der Rueckfrage, sonst 0. */
    private long pendingDeleteAtMs;
    /** Lief die Aufnahme vor "!rec delete"? Dann setzt "!rec nein" sie fort. */
    private boolean resumeAfterDeleteCancel;
    private long lastHelpReplyAtMs;

    // Pausen der laufenden Aufnahme; fuer das Video je Aufnahme aufbewahrt, bis
    // es beim Kontext-Close gemuxt wird (die Pausen werden herausgeschnitten).
    private final PauseTimeline pauses = new PauseTimeline();
    private final Map<UUID, List<PauseTimeline.Pause>> videoPauses = new HashMap<>();
    private volatile boolean paused;

    // Monitor-Zaehler (nur Bot-Thread)
    private int startConfirmTicks;
    private int stopConfirmTicks;
    private int botAbsentCount;
    private int reconnectAttempts;
    private volatile long lastChunkAtMs;

    // Diagnose der laufenden Aufnahme: Pegel-Log einmal pro Minute, Warnung bei
    // anhaltender Stille, Zusammenfassung beim Stopp.
    private static final long LEVEL_LOG_INTERVAL_MS = 60_000;
    private static final int SILENT_PCT_THRESHOLD = 98;
    private static final int SILENT_MINUTES_WARN = 3;
    private long lastLevelLogAtMs;
    private int silentMinutesInRow;
    private long recordedBytes;
    private long recordingStartedAtMs;

    // Sprechanzeige von BBB waehrend der Aufnahme ("start<TAB>ende<TAB>Name" je
    // Zeile, Sekunden ab Aufnahmestart) - Grundlage fuer Namensvorschlaege.
    private final StringBuilder talkLog = new StringBuilder();

    // Sichtbarer Zustand fuer REST/Frontend
    private volatile BotSession.Status status = BotSession.Status.STARTING;
    // Aus der BBB-Oberflaeche erkannter Raumname (nach Join, ggf. verzoegert)
    private volatile String roomName;
    private volatile int currentOthers;
    private volatile int currentAudioTracks;
    private volatile String lastError;
    private volatile boolean shuttingDown;
    // Unterdrueckt den automatischen Neustart der Aufnahme nach einem MANUELLEN
    // Stopp (Frontend-Button oder Chat-STOP). Wird durch einen manuellen/Chat-Start
    // wieder aufgehoben. Auto-Stopp (keine Teilnehmer) setzt dies NICHT.
    private volatile boolean autoRecordSuppressed;

    /** Grund an der verworfenen Aufnahme - bewusst ohne jeden Hinweis auf die Person. */
    static final String ANONYMOUS_STOP_REASON = "Durch einen Teilnehmer beendet";
    /** Neutrale Abschiedsnachricht: verraet nicht, wie die Aufnahme beendet wurde. */
    static final String ANONYMOUS_STOP_CHAT_MESSAGE =
            "Die Aufnahme wurde beendet und verworfen. Der Bot verlaesst jetzt den Raum.";

    public BotInstance(BotSession session, BotConfig config, AppProperties.Bots botProps,
                       RecordingService recordingService, BotSessionRepo sessionRepo, Runnable onTerminated) {
        this.sessionId = session.getId();
        this.meetingUrl = session.getMeetingUrl();
        this.botName = session.getBotName();
        this.ownerId = session.getCreatedBy();
        this.autoRecord = session.isAutoRecord();
        this.recordVideo = session.isRecordVideo();
        this.aiAnalysis = session.isAiAnalysis();
        this.diarize = session.isDiarize();
        this.sttLanguage = session.getSttLanguage();
        this.summaryChoice = session.getSummaryChoice();
        this.botTemplateId = session.getBotTemplateId();
        this.scheduledStopAt = session.getScheduledStopAt();
        this.config = config;
        this.texts = config.chatTexts();
        this.botProps = botProps;
        this.recordingService = recordingService;
        this.sessionRepo = sessionRepo;
        this.onTerminated = onTerminated;
        // Grosszuegiger Puffer ueber den laengsten legitimen Blockier-Vorgang
        // (Join + Warten auf Audio) hinaus, damit der Watchdog nicht faelschlich
        // waehrend eines langsamen, aber gesunden Joins zuschlaegt.
        this.watchdogTimeoutMs = botProps.getJoinTimeoutMs() + botProps.getAudioReadyTimeoutMs() + 120_000;
        String shortId = sessionId.toString().substring(0, 8);
        this.executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(() -> {
                MDC.put("bot", shortId);
                r.run();
            }, "bot-" + shortId);
            t.setDaemon(true);
            return t;
        });
    }

    // ---------------------------------------------------------------- API

    public void startAsync() {
        heartbeat();
        watchdogTask = WATCHDOG.scheduleWithFixedDelay(this::watchdogCheck,
                WATCHDOG_CHECK_MS, WATCHDOG_CHECK_MS, TimeUnit.MILLISECONDS);
        executor.execute(this::doStart);
    }

    /** Vom Bot-Thread aufgerufen, um dem Watchdog "ich lebe" zu signalisieren. */
    private void heartbeat() {
        lastHeartbeatMs = System.currentTimeMillis();
    }

    private void watchdogCheck() {
        if (terminated.get()) return;
        long idle = System.currentTimeMillis() - lastHeartbeatMs;
        if (idle > watchdogTimeoutMs) {
            forceTerminate("Watchdog: Bot-Thread reagiert seit " + (idle / 1000)
                    + "s nicht (eingefrorenes Chromium?)");
        }
    }

    /**
     * Erzwingt die Beendigung eines eingefrorenen Bots vom Watchdog-Thread aus:
     * killt Browser/Playwright-Treiber (entblockt so den haengenden Aufruf),
     * bricht den Bot-Executor ab und meldet den Bot als beendet. Nur im bereits
     * defekten Zustand aktiv.
     */
    private void forceTerminate(String reason) {
        if (!terminated.compareAndSet(false, true)) return;
        log.error("Bot {} wird zwangsweise beendet: {}", botName, reason);
        shuttingDown = true;
        if (watchdogTask != null) watchdogTask.cancel(false);
        try { if (context != null) context.close(); } catch (RuntimeException ignored) {}
        try { if (browser != null) browser.close(); } catch (RuntimeException ignored) {}
        try { if (playwright != null) playwright.close(); } catch (RuntimeException ignored) {}
        updateStatus(BotSession.Status.FAILED, reason);
        try {
            sessionRepo.findById(sessionId).ifPresent(s -> {
                s.setEndedAt(Instant.now());
                sessionRepo.save(s);
            });
        } catch (RuntimeException ignored) {}
        executor.shutdownNow();
        try { onTerminated.run(); } catch (RuntimeException ignored) {}
    }

    public void requestRecordingStart() {
        executor.execute(() -> {
            // Manueller Start: Auto-Restart-Sperre aufheben.
            autoRecordSuppressed = false;
            if (status == BotSession.Status.JOINED && currentRecordingId == null) {
                startRecording("Frontend");
            }
        });
    }

    public void requestRecordingStop(boolean discard) {
        executor.execute(() -> {
            // Manueller Stopp: kein automatischer Neustart, bis wieder manuell/per
            // Chat gestartet wird.
            autoRecordSuppressed = true;
            if (currentRecordingId != null) {
                stopRecording(discard, discard ? "Frontend (verwerfen)" : "Frontend");
            }
        });
    }

    /** Pause ueber die Weboberflaeche; Teilnehmer erfahren es im Chat. */
    public void requestRecordingPause() {
        executor.execute(() -> {
            if (pauseRecording("Weboberflaeche")) notifyChat(texts.pausedByOwner());
        });
    }

    public void requestRecordingResume() {
        executor.execute(() -> {
            pendingDeleteAtMs = 0;
            if (resumeRecording("Weboberflaeche")) notifyChat(texts.resumedByOwner());
        });
    }

    /** Gehoert der (gehashte) Stopp-Link zur laufenden Aufnahme dieses Bots? */
    public boolean hasStopToken(String hash) {
        return StopTokens.matches(stopTokenHash.get(), hash);
    }

    /**
     * Loest den Stopp-Link ein - genau einmal: Der erste Aufruf mit passendem
     * Hash gewinnt und entwertet den Link, jeder weitere liefert false.
     */
    public boolean claimStopToken(String hash) {
        String current = stopTokenHash.get();
        return StopTokens.matches(current, hash) && stopTokenHash.compareAndSet(current, null);
    }

    /**
     * Anonymer Stopp ueber den Link: Die laufende Aufnahme wird verworfen
     * (Dateien geloescht), der Bot verabschiedet sich mit einer neutralen
     * Nachricht - ohne Hinweis auf den Link - und verlaesst den Raum.
     */
    public void requestAnonymousStop() {
        shuttingDown = true;
        executor.execute(() -> {
            try {
                log.info("Aufnahme ueber den anonymen Stopp-Link beendet - verwerfen und Raum verlassen.");
                autoRecordSuppressed = true;
                if (currentRecordingId != null) {
                    stopRecording(true, ANONYMOUS_STOP_REASON);
                }
                try {
                    chat.sendMessage(ANONYMOUS_STOP_CHAT_MESSAGE);
                } catch (RuntimeException e) {
                    log.debug("Abschiedsnachricht konnte nicht gesendet werden: {}", e.getMessage());
                }
            } finally {
                terminate(BotSession.Status.STOPPED, null);
            }
        });
    }

    public void shutdownAsync() {
        shuttingDown = true;
        executor.execute(() -> {
            try {
                if (currentRecordingId != null) {
                    stopRecording(false, "Bot wird beendet");
                }
            } finally {
                terminate(BotSession.Status.STOPPED, null);
            }
        });
    }

    public UUID getSessionId() { return sessionId; }
    public BotSession.Status getStatus() { return status; }
    public UUID getCurrentRecordingId() { return currentRecordingId; }
    /** Ist die laufende Aufnahme pausiert? */
    public boolean isPaused() { return paused; }
    public int getCurrentOthers() { return currentOthers; }
    public int getCurrentAudioTracks() { return currentAudioTracks; }
    public String getLastError() { return lastError; }
    public String getMeetingUrl() { return meetingUrl; }
    public String getBotName() { return botName; }
    public String getRoomName() { return roomName; }
    public UUID getOwnerId() { return ownerId; }
    public UUID getBotTemplateId() { return botTemplateId; }
    public Instant getScheduledStopAt() { return scheduledStopAt; }
    void setScheduledStopAt(Instant scheduledStopAt) { this.scheduledStopAt = scheduledStopAt; }
    /** Wurde der Bot bereits zum Beenden aufgefordert? */
    public boolean isShuttingDown() { return shuttingDown; }

    // ---------------------------------------------------------- Lebenszyklus

    private void doStart() {
        heartbeat();
        try {
            launchBrowserAndJoin();
            reconnectAttempts = 0;
            // Chat oeffnen und den Grundstand merken: Befehle von vor dem
            // Beitritt (oder vor einem Reconnect) werden nicht ausgefuehrt.
            try { chat.ensureChatOpen(); } catch (RuntimeException ignored) {}
            chatInbox.reset();
            chatSettledAtMs = System.currentTimeMillis() + CHAT_SETTLE_MS;
            updateStatus(BotSession.Status.JOINED, null);
            detectRoomName();
            startMonitor();
            log.info("Bot {} ist dem Raum beigetreten.", botName);
        } catch (RuntimeException e) {
            log.error("Join fehlgeschlagen: {}", e.getMessage());
            if (config.autoReconnect()) {
                scheduleReconnect("Join fehlgeschlagen: " + e.getMessage());
            } else {
                terminate(BotSession.Status.FAILED, e.getMessage());
            }
        }
    }

    private void launchBrowserAndJoin() {
        playwright = Playwright.create();
        List<String> args = new ArrayList<>(List.of(
                "--autoplay-policy=no-user-gesture-required",
                "--no-sandbox",
                "--disable-features=AudioServiceOutOfProcess",
                "--disable-dev-shm-usage",
                "--use-fake-ui-for-media-stream",
                // Fake-Mikrofon: noetig, damit der Mikrofon-Fallback der
                // Audio-Auswahl auch headless/ohne Audiogeraet funktioniert.
                "--use-fake-device-for-media-stream",
                // Ohne Datei piept das Fake-Mikrofon jede Sekunde - im Raum und in
                // der Aufnahme (Issue #30). Mit der Stille-WAV bleibt es stumm.
                "--use-file-for-fake-audio-capture=" + SilentMicrophone.wavFile()
        ));
        if (botProps.isInsecureTls()) {
            args.add("--ignore-certificate-errors");
            args.add("--allow-insecure-localhost");
        }
        BrowserType.LaunchOptions launch = new BrowserType.LaunchOptions()
                .setHeadless(botProps.isHeadless())
                .setArgs(args);
        if (botProps.getChromePath() != null && !botProps.getChromePath().isBlank()) {
            launch.setExecutablePath(Path.of(botProps.getChromePath()));
        }
        browser = playwright.chromium().launch(launch);
        Browser.NewContextOptions contextOptions = new Browser.NewContextOptions()
                .setIgnoreHTTPSErrors(true)
                .setPermissions(List.of("microphone"));
        if (recordVideo) {
            // Playwright zeichnet die gesamte Kontext-Lebensdauer als VP8-WebM auf;
            // das fertige Video wird beim Kontext-Close eingesammelt und gemuxt.
            Path videoDir = recordingService.videoTmpDir(sessionId);
            contextOptions.setViewportSize(1280, 720)
                    .setRecordVideoDir(videoDir)
                    .setRecordVideoSize(1280, 720);
        }
        context = browser.newContext(contextOptions);
        page = context.newPage();
        // Ab hier laeuft die Kontext-/Videoaufnahme; Zeitpunkt fuer die A/V-Sync merken.
        videoStartEpochMs = System.currentTimeMillis();
        chat = new ChatOps(page, sentChatTexts);
        // Menue-Befehle der Teilnehmer gehoeren nicht ins Chat-Protokoll der Aufnahme.
        chat.setCommandFilter(text -> ChatCommand.parse(text, config.chatPrefix(),
                config.chatStartCommand(), config.chatStopCommand()).isPresent());
        participants = new ParticipantOps(page);
        recorder = new PageAudioRecorder(page);

        joiner.join(page, meetingUrl, botName, botProps.getJoinTimeoutMs(), botProps.getAudioReadyTimeoutMs());
    }

    /**
     * Liest den Raumnamen aus der BBB-Oberflaeche (Navbar-Titel bzw.
     * Dokumenttitel) und persistiert ihn an der Session. Best-effort - wenn der
     * Name noch nicht geladen ist, versucht es der Monitor-Tick erneut.
     */
    private void detectRoomName() {
        if (roomName != null && !roomName.isBlank()) return;
        try {
            Object result = page.evaluate(BrowserScripts.load(BrowserScripts.ROOM_NAME));
            String name = result == null ? "" : result.toString().trim();
            if (name.isEmpty()) return;
            roomName = name;
            sessionRepo.findById(sessionId).ifPresent(s -> {
                s.setRoomName(name);
                sessionRepo.save(s);
            });
            log.info("Raumname erkannt: '{}'", name);
        } catch (RuntimeException e) {
            log.debug("Raumname konnte nicht ermittelt werden: {}", e.getMessage());
        }
    }

    private void startMonitor() {
        if (monitorTask != null) monitorTask.cancel(false);
        monitorTask = executor.scheduleWithFixedDelay(this::monitorTick,
                config.checkIntervalMs(), config.checkIntervalMs(), TimeUnit.MILLISECONDS);
    }

    private void terminate(BotSession.Status finalStatus, String error) {
        if (!terminated.compareAndSet(false, true)) return;
        stopTokenHash.set(null);
        if (watchdogTask != null) watchdogTask.cancel(false);
        closeBrowserQuietly();
        updateStatus(finalStatus, error);
        sessionRepo.findById(sessionId).ifPresent(s -> {
            s.setEndedAt(Instant.now());
            sessionRepo.save(s);
        });
        executor.shutdown();
        onTerminated.run();
        log.info("Bot beendet (Status {}).", finalStatus);
    }

    private void closeBrowserQuietly() {
        // Video-Handle vor dem Schliessen greifen; die Datei wird erst beim
        // Kontext-Close geschrieben, der Pfad ist danach abrufbar.
        com.microsoft.playwright.Video video = null;
        if (recordVideo && page != null) {
            try { video = page.video(); } catch (RuntimeException ignored) {}
        }
        try { if (page != null) page.close(); } catch (RuntimeException ignored) {}
        try { if (context != null) context.close(); } catch (RuntimeException ignored) {}
        Path videoPath = null;
        if (video != null) {
            try { videoPath = video.path(); } catch (RuntimeException e) {
                log.warn("Video-Pfad konnte nicht ermittelt werden: {}", e.getMessage());
            }
        }
        try { if (browser != null) browser.close(); } catch (RuntimeException ignored) {}
        try { if (playwright != null) playwright.close(); } catch (RuntimeException ignored) {}
        page = null; context = null; browser = null; playwright = null;

        if (videoPath != null) {
            if (!videoRecordingIds.isEmpty()) {
                recordingService.attachVideo(List.copyOf(videoRecordingIds), List.of(videoPath), videoStartEpochMs,
                        Map.copyOf(videoPauses));
            } else {
                // Kein Aufnahme-Bezug (z.B. Bot joint, niemand kommt) -> Video verwerfen
                try { Files.deleteIfExists(videoPath); } catch (IOException ignored) {}
            }
        } else if (!videoRecordingIds.isEmpty()) {
            // Playwright hat kein Video geliefert (Kontext-Close fehlgeschlagen,
            // kein Handle). Ohne diese Meldung wartete das Frontend fuer immer
            // auf ein Video, das nie kommt.
            log.warn("Kein Video-Pfad aus dem Browser-Kontext - {} Aufnahme(n) bleiben ohne Video.",
                    videoRecordingIds.size());
            recordingService.markVideoUnavailable(List.copyOf(videoRecordingIds));
        }
        videoRecordingIds.clear();
        videoPauses.clear();
    }

    private void updateStatus(BotSession.Status newStatus, String error) {
        this.status = newStatus;
        this.lastError = error;
        try {
            sessionRepo.findById(sessionId).ifPresent(s -> {
                s.setStatus(newStatus);
                if (error != null) s.setLastError(error);
                sessionRepo.save(s);
            });
        } catch (RuntimeException e) {
            log.warn("Status-Persistierung fehlgeschlagen: {}", e.getMessage());
        }
    }

    // ------------------------------------------------------------- Reconnect

    private void scheduleReconnect(String reason) {
        if (shuttingDown) return;
        if (!config.autoReconnect()) {
            terminate(BotSession.Status.FAILED, reason);
            return;
        }
        reconnectAttempts++;
        if (config.reconnectMaxAttempts() >= 0 && reconnectAttempts > config.reconnectMaxAttempts()) {
            terminate(BotSession.Status.FAILED, "Reconnect-Limit erreicht: " + reason);
            return;
        }
        updateStatus(BotSession.Status.RECONNECTING, reason);

        // War die Aufnahme pausiert (oder sollte sie geloescht werden), startet
        // der Bot nach dem Wiederbeitritt NICHT von selbst neu - sonst naehme er
        // auf, obwohl die Teilnehmer gerade "Pause" gesagt haben.
        if (currentRecordingId != null && (pauses.isPaused() || pendingDeleteAtMs > 0)) {
            autoRecordSuppressed = true;
        }
        // Laufende Aufnahme best-effort finalisieren (Segmente liegen auf Platte)
        if (currentRecordingId != null) {
            try {
                stopRecording(false, "Reconnect: " + reason);
            } catch (RuntimeException e) {
                log.warn("Finalisierung vor Reconnect fehlgeschlagen: {}", e.getMessage());
                forceCloseRecordingState();
            }
        }
        closeBrowserQuietly();
        if (recorder != null) recorder.resetBindingState();

        long delay = (long) (config.reconnectBackoffBaseMs()
                * Math.pow(config.reconnectBackoffFactor(), Math.min(reconnectAttempts - 1, 10)));
        log.warn("Reconnect-Versuch {} in {} ms (Grund: {})", reconnectAttempts, delay, reason);
        executor.schedule(this::doStart, delay, TimeUnit.MILLISECONDS);
    }

    /** Notfall-Aufraeumen, wenn der Browser bereits tot ist. */
    private void forceCloseRecordingState() {
        try { if (segmentOut != null) segmentOut.close(); } catch (IOException ignored) {}
        if (currentSegment != null) recordingService.segmentFinished(currentSegment);
        UUID recId = currentRecordingId;
        String pLog = participantsLog.toString();
        rememberVideoPauses(recId);
        clearRecordingState();
        if (recId != null) {
            // Bis zum letzten Abholen protokollierte Intervalle sind nicht verloren.
            persistTalkLog(recId);
            recordingService.finalizeRecording(recId, pLog, "", false, "Browser-Verbindung verloren");
        }
    }

    // ------------------------------------------------------------ Monitoring

    private void monitorTick() {
        heartbeat();
        if (shuttingDown || status == BotSession.Status.RECONNECTING || page == null) return;
        try {
            // Anwesenheitsabfrage von BBB ("Sind Sie noch da?") bestaetigen, sonst
            // wirft BBB den Bot als inaktiv hinaus. Das ersetzt die fruehere
            // Keepalive-Nachricht im Chat.
            try { joiner.confirmActivityCheck(page); } catch (RuntimeException ignored) {}

            // Verzoegert erscheinende Info-Fenster (z.B. "Session details") wegklicken,
            // damit sie im aufgenommenen Video die geteilte Ansicht nicht verdecken.
            try { joiner.dismissModals(page); } catch (RuntimeException ignored) {}

            // Raumname nachtragen, falls er beim Join noch nicht geladen war
            detectRoomName();

            ParticipantOps.AttendeeInfo info = participants.getAttendeeInfo(botName);
            currentOthers = info.others();
            int tracks = participants.remoteAudioTrackCount();
            currentAudioTracks = tracks;

            // Bot-Praesenz-Check: fliegt der Bot aus dem Raum -> Reconnect
            if (info.total() > 0 && !participants.isBotPresent(botName, info)) {
                botAbsentCount++;
                if (botAbsentCount >= BOT_ABSENT_THRESHOLD) {
                    botAbsentCount = 0;
                    // Diagnose: erkannte Namen mitloggen, damit sichtbar wird, ob der
                    // Bot-Eintrag vom Scraper (attendees.js) einfach nicht erfasst wird.
                    scheduleReconnect("Bot nicht mehr in Teilnehmerliste (Bot='" + botName
                            + "', erkannt=" + info.names() + ")");
                    return;
                }
            } else {
                botAbsentCount = 0;
            }

            // Chat-Menue: jede neue Nachricht genau einmal auswerten.
            if (processChatCommands(info, tracks)) return;
            checkPendingDeleteTimeout();

            if (currentRecordingId != null) {
                tickWhileRecording(info);
            } else if (status == BotSession.Status.JOINED) {
                tickWhileIdle(info, tracks);
            }
        } catch (RuntimeException e) {
            log.warn("Monitor-Tick fehlgeschlagen: {}", e.getMessage());
        }
    }

    private void tickWhileRecording(ParticipantOps.AttendeeInfo info) {
        // Audio-Stall: keine Chunks mehr -> Verbindung vermutlich tot. In einer
        // Pause kommen absichtlich keine Chunks.
        long stallThreshold = AUDIO_STALL_INTERVALS * config.checkIntervalMs();
        if (!pauses.isPaused() && lastChunkAtMs > 0
                && System.currentTimeMillis() - lastChunkAtMs > stallThreshold) {
            scheduleReconnect("Audio-Stall (keine Daten seit " + stallThreshold + " ms)");
            return;
        }
        if (!pauses.isPaused()) logRecordingLevels();
        drainTalkLog(false);

        // Neue Teilnehmer protokollieren
        for (String name : info.names()) {
            if (!NameUtils.isNameLikeBot(name, botName) && knownParticipants.add(name)) {
                participantsLog.append("+ ").append(Instant.now()).append(" JOINED: ").append(name).append('\n');
            }
        }

        // Keine Teilnehmer mehr -> Aufnahme beenden (mit Doppel-Bestaetigung)
        if (info.others() == 0) {
            stopConfirmTicks++;
            if (stopConfirmTicks >= CONFIRM_TICKS) {
                stopConfirmTicks = 0;
                stopRecording(false, "Keine Teilnehmer mehr im Raum");
            }
        } else {
            stopConfirmTicks = 0;
        }
    }

    /**
     * Loggt einmal pro Minute den Pegel des aufgenommenen Mixes. Bleibt die
     * Aufnahme mehrere Minuten am Stueck praktisch still, kommt eine Warnung
     * mit dem Audio-Zustand der Seite - so faellt eine stumme oder falsch
     * verbundene Aufnahme schon waehrend des Meetings im Log auf.
     */
    private void logRecordingLevels() {
        long now = System.currentTimeMillis();
        if (now - lastLevelLogAtMs < LEVEL_LOG_INTERVAL_MS) return;
        lastLevelLogAtMs = now;
        Map<?, ?> lv = recorder.pollLevels();
        if (lv == null) {
            log.warn("Pegel der Aufnahme nicht lesbar (Recorder-Skript antwortet nicht).");
            return;
        }
        Object silentPct = lv.get("silentPct");
        log.info("Aufnahme-Pegel (1 min): RMS {} dBFS, Spitze {} dBFS, still {} %, Quellen {}, "
                        + "AudioContext {}, Recorder {}, Teilnehmer {}, {} KB bisher",
                lv.get("rmsDb"), lv.get("peakDb"), silentPct, lv.get("sources"),
                lv.get("ctxState"), lv.get("recorderState"), currentOthers, recordedBytes / 1024);

        boolean silent = silentPct instanceof Number n && n.intValue() >= SILENT_PCT_THRESHOLD;
        silentMinutesInRow = silent ? silentMinutesInRow + 1 : 0;
        // Einmal bei Erreichen der Schwelle warnen, danach alle 10 Minuten erinnern.
        if (silentMinutesInRow == SILENT_MINUTES_WARN
                || (silentMinutesInRow > SILENT_MINUTES_WARN && silentMinutesInRow % 10 == 0)) {
            log.warn("Aufnahme seit {} min praktisch still - Audio-Zustand: {}",
                    silentMinutesInRow, joiner.audioState(page).summary());
        }
    }

    /** Startet die Abtastung der BBB-Sprechanzeige (talkActivity.js), sofern eingeschaltet. */
    private void startTalkLog() {
        talkLog.setLength(0);
        if (!config.trackSpeakers()) return;
        try {
            page.evaluate(BrowserScripts.load(BrowserScripts.TALK_ACTIVITY), botName);
        } catch (RuntimeException e) {
            log.warn("Sprechanzeige kann nicht protokolliert werden: {}", e.getMessage());
        }
    }

    /**
     * Holt die abgeschlossenen Sprechintervalle aus der Seite. Mit final=true
     * werden auch die offenen geschlossen und die Abtastung beendet.
     */
    private void drainTalkLog(boolean finalDrain) {
        if (!config.trackSpeakers() || page == null) return;
        try {
            Object result = page.evaluate(
                    "(f) => window.__BBB_TALK_LOG_DRAIN__ ? window.__BBB_TALK_LOG_DRAIN__(f) : []", finalDrain);
            if (!(result instanceof List<?> intervals)) return;
            for (Object o : intervals) {
                if (!(o instanceof Map<?, ?> m)) continue;
                String name = String.valueOf(m.get("name")).replace('\t', ' ').replace('\n', ' ').trim();
                if (name.isEmpty() || !(m.get("start") instanceof Number start)
                        || !(m.get("end") instanceof Number end)) continue;
                // Wanduhr -> Zeit der Tonspur: Pausen fehlen in der Aufnahme.
                double[] t = pauses.toAudioTime(recordingStartedAtMs, start.doubleValue(), end.doubleValue());
                if (t == null) continue;
                talkLog.append(String.format(java.util.Locale.ROOT, "%.1f", t[0])).append('\t')
                        .append(String.format(java.util.Locale.ROOT, "%.1f", t[1])).append('\t')
                        .append(name).append('\n');
            }
        } catch (RuntimeException e) {
            log.debug("Sprechanzeige nicht abholbar: {}", e.getMessage());
        }
    }

    /** Sprechprotokoll an der Aufnahme speichern (vor der Finalisierung). */
    private void persistTalkLog(UUID recordingId) {
        if (talkLog.isEmpty()) return;
        String logText = talkLog.toString();
        long names = logText.lines().map(l -> l.substring(l.lastIndexOf('\t') + 1)).distinct().count();
        log.info("Sprechanzeige protokolliert: {} Intervalle von {} Person(en).", logText.lines().count(), names);
        recordingService.saveTalkLog(recordingId, logText);
        talkLog.setLength(0);
    }

    private void tickWhileIdle(ParticipantOps.AttendeeInfo info, int tracks) {
        boolean enoughParticipants = info.others() >= config.recordMinOthers();
        boolean hasAudio = tracks > 0;

        // Automatischer Start nach Teilnehmerzahl (mit Doppel-Bestaetigung).
        // Nach einem manuellen Stopp (autoRecordSuppressed) NICHT neu starten.
        if (autoRecord && !autoRecordSuppressed && enoughParticipants && hasAudio) {
            startConfirmTicks++;
            if (startConfirmTicks >= CONFIRM_TICKS) {
                startConfirmTicks = 0;
                startRecording("Automatisch (Teilnehmer anwesend)");
            }
        } else {
            startConfirmTicks = 0;
        }
    }

    // -------------------------------------------------------------- Aufnahme

    private void startRecording(String trigger) {
        try {
            // Erkannter Raumname wird Titel der Aufnahme (Uebersicht zeigt dann
            // den Namen statt der Meeting-URL).
            Recording recording = recordingService.createRecording(sessionId, ownerId, meetingUrl,
                    recordVideo, aiAnalysis, diarize, sttLanguage, summaryChoice, roomName);
            currentRecordingId = recording.getId();
            if (recordVideo) {
                // Video des laufenden Kontextes auch dieser Aufnahme zuordnen.
                videoRecordingIds.add(recording.getId());
            }
            segmentSeq = 0;
            stoppingRecording = false;
            lastChunkReceived = false;
            lastChunkAtMs = System.currentTimeMillis();
            openSegmentFile(recording.getDirectory());

            participantsLog.setLength(0);
            knownParticipants.clear();
            ParticipantOps.AttendeeInfo info = participants.getAttendeeInfo(botName);
            participantsLog.append("Aufnahme: ").append(recording.getId()).append('\n')
                    .append("Start (UTC): ").append(Instant.now()).append('\n')
                    .append("Bot: ").append(botName).append('\n')
                    .append("Teilnehmer zu Beginn:\n");
            for (String name : info.names()) {
                if (!NameUtils.isNameLikeBot(name, botName)) {
                    knownParticipants.add(name);
                    participantsLog.append("  - ").append(name).append('\n');
                }
            }

            String marker = SessionMarkers.generate();
            markers.setActive(marker);
            markers.clearCutoff();
            pauses.clear();
            paused = false;
            pendingDeleteAtMs = 0;

            long segmentMs = config.segmentMinutes() * 60_000L;
            recorder.start(segmentMs, this::onAudioChunk);
            recordingStartedAtMs = System.currentTimeMillis();
            lastLevelLogAtMs = recordingStartedAtMs;
            silentMinutesInRow = 0;
            recordedBytes = 0;
            log.info("Audio-Zustand bei Aufnahmestart: {}", joiner.audioState(page).summary());
            startTalkLog();

            if (config.sendChatWarning()) {
                // Anonymer Stopp-Link: nur sinnvoll, wenn er auch im Chat steht.
                String stopUrl = null;
                String base = config.stopUrlBase();
                if (base != null) {
                    String token = StopTokens.generate();
                    stopTokenHash.set(StopTokens.hash(token));
                    stopUrl = base + "/stop/" + token;
                }
                try {
                    chat.sendMessage(config.buildWarnMessage(marker, stopUrl));
                } catch (RuntimeException e) {
                    log.warn("Warnmeldung konnte nicht gesendet werden: {}", e.getMessage());
                }
            }

            updateStatus(BotSession.Status.RECORDING, null);
            log.info("Aufnahme {} gestartet (Ausloeser: {}).", currentRecordingId, trigger);
        } catch (RuntimeException e) {
            log.error("Aufnahmestart fehlgeschlagen: {}", e.getMessage());
            clearRecordingState();
        }
    }

    // ------------------------------------------------------------ Chat-Menue

    /**
     * Wertet neue Chat-Nachrichten der Teilnehmer als Menue-Befehle aus. Jede
     * Nachricht wirkt genau einmal (siehe {@link ChatInbox}).
     *
     * @return true, wenn ein Befehl die Aufnahme gestartet/beendet hat - der
     *         Tick endet dann, damit keine Automatik im selben Durchlauf eingreift
     */
    private boolean processChatCommands(ParticipantOps.AttendeeInfo info, int tracks) {
        List<ChatOps.ChatEntry> fresh = chatInbox.newEntries(chat.readEntries());
        if (fresh.isEmpty()) return false;
        if (System.currentTimeMillis() < chatSettledAtMs) {
            // Nachgeladene Historie direkt nach dem Beitritt: nur merken.
            return false;
        }
        UUID before = currentRecordingId;
        for (ChatOps.ChatEntry e : fresh) {
            if (e.own()) continue;
            Optional<ChatCommand.Parsed> cmd = ChatCommand.parse(e.text(), config.chatPrefix(),
                    config.chatStartCommand(), config.chatStopCommand());
            if (cmd.isEmpty()) continue;
            log.info("Chat-Befehl erkannt: {} (\"{}\")", cmd.get().action(), cmd.get().word());
            handleChatCommand(cmd.get(), info, tracks);
            if (shuttingDown || page == null) return true;
        }
        return !java.util.Objects.equals(before, currentRecordingId);
    }

    private void handleChatCommand(ChatCommand.Parsed cmd, ParticipantOps.AttendeeInfo info, int tracks) {
        boolean recording = currentRecordingId != null;
        switch (cmd.action()) {
            case HELP -> {
                if (helpCooldownOver()) notifyChat(texts.help());
            }
            case UNKNOWN -> {
                if (helpCooldownOver()) notifyChat(texts.unknown(cmd.word()));
            }
            case STATUS -> notifyChat(statusText());
            case START -> {
                if (recording && pauses.isPaused()) {
                    pendingDeleteAtMs = 0;
                    notifyChat(resumeRecording("Chat") ? texts.resumed() : texts.startFailed());
                } else if (recording) {
                    notifyChat(texts.alreadyRunning());
                } else if (status == BotSession.Status.JOINED) {
                    // Chat-Start hebt eine vorherige Stopp-Sperre auf.
                    autoRecordSuppressed = false;
                    if (info.others() >= config.recordMinOthers() && tracks > 0) {
                        startRecording("Chat-Befehl");
                        if (currentRecordingId == null) {
                            notifyChat(texts.startFailed());
                        } else if (!config.sendChatWarning()) {
                            // Sonst bestaetigt der Aufnahme-Hinweis den Start.
                            notifyChat(statusText());
                        }
                    } else {
                        log.info("START-Befehl, aber Bedingungen nicht erfuellt (Teilnehmer: {}, Tracks: {}).",
                                info.others(), tracks);
                        notifyChat(texts.cannotStart());
                    }
                } else {
                    notifyChat(texts.cannotStart());
                }
            }
            case PAUSE -> {
                if (!recording) notifyChat(texts.noRecording());
                else if (pauses.isPaused()) notifyChat(texts.alreadyPaused());
                else notifyChat(pauseRecording("Chat") ? texts.paused() : texts.pauseFailed());
            }
            case RESUME -> {
                if (!recording) {
                    notifyChat(texts.noRecording());
                } else if (!pauses.isPaused()) {
                    notifyChat(texts.alreadyRunning());
                } else {
                    // Fortsetzen erledigt eine offene Loesch-Rueckfrage.
                    pendingDeleteAtMs = 0;
                    notifyChat(resumeRecording("Chat") ? texts.resumed() : texts.startFailed());
                }
            }
            case STOP -> {
                if (!recording) {
                    notifyChat(texts.noRecording());
                } else {
                    // Bewusst beendet: kein automatischer Neustart.
                    autoRecordSuppressed = true;
                    stopRecording(false, "Chat: beendet durch Teilnehmer", texts.stopped());
                }
            }
            case DELETE -> {
                if (!recording) {
                    notifyChat(texts.noRecording());
                } else {
                    // Sofort pausieren: Wer loeschen will, soll waehrend der
                    // Rueckfrage nicht weiter aufgenommen werden.
                    if (pendingDeleteAtMs == 0) resumeAfterDeleteCancel = !pauses.isPaused();
                    if (!pauses.isPaused()) pauseRecording("Chat (Loeschen angefragt)");
                    pendingDeleteAtMs = System.currentTimeMillis();
                    notifyChat(texts.confirmDelete(DELETE_CONFIRM_SECONDS));
                }
            }
            case CONFIRM -> {
                if (!recording || pendingDeleteAtMs == 0) {
                    notifyChat(texts.nothingToConfirm());
                } else {
                    log.info("Loeschen im Chat bestaetigt - Aufnahme wird verworfen.");
                    pendingDeleteAtMs = 0;
                    autoRecordSuppressed = true;
                    stopRecording(true, "Chat: geloescht durch Teilnehmer", texts.deleted());
                }
            }
            case CANCEL -> {
                if (!recording || pendingDeleteAtMs == 0) {
                    notifyChat(texts.nothingToCancel());
                } else {
                    pendingDeleteAtMs = 0;
                    if (resumeAfterDeleteCancel && resumeRecording("Chat (Loeschen abgebrochen)")) {
                        notifyChat(texts.deleteCancelledResumed());
                    } else {
                        notifyChat(texts.deleteCancelledPaused());
                    }
                }
            }
        }
    }

    /** Unbestaetigte Loesch-Rueckfrage nach Ablauf: Aufnahme bleibt pausiert. */
    private void checkPendingDeleteTimeout() {
        if (pendingDeleteAtMs == 0) return;
        if (System.currentTimeMillis() - pendingDeleteAtMs < DELETE_CONFIRM_SECONDS * 1000L) return;
        pendingDeleteAtMs = 0;
        log.info("Loeschen nicht bestaetigt - Aufnahme bleibt pausiert.");
        notifyChat(texts.deleteTimedOut());
    }

    private boolean helpCooldownOver() {
        long now = System.currentTimeMillis();
        if (now - lastHelpReplyAtMs < HELP_COOLDOWN_MS) return false;
        lastHelpReplyAtMs = now;
        return true;
    }

    private String statusText() {
        if (currentRecordingId == null) return texts.statusIdle();
        long now = System.currentTimeMillis();
        long recordedMin = Math.max(0, now - recordingStartedAtMs - pauses.totalPausedMs(now)) / 60_000;
        if (pauses.isPaused()) {
            return texts.statusPaused(recordedMin, (now - pauses.pausedSinceMs()) / 60_000);
        }
        return texts.statusRecording(recordedMin);
    }

    private void notifyChat(String message) {
        try {
            chat.sendMessage(message);
        } catch (RuntimeException e) {
            log.warn("Chat-Nachricht konnte nicht gesendet werden: {}", e.getMessage());
        }
    }

    /** Haelt die laufende Aufnahme an. false = keine Aufnahme, schon pausiert oder Recorder verweigert. */
    private boolean pauseRecording(String by) {
        if (currentRecordingId == null || pauses.isPaused()) return false;
        if (!recorder.pause()) {
            log.warn("Aufnahme {} liess sich nicht pausieren ({}).", currentRecordingId, by);
            return false;
        }
        pauses.pause(System.currentTimeMillis());
        paused = true;
        participantsLog.append("Pause (UTC): ").append(Instant.now()).append(" - ").append(by).append('\n');
        log.info("Aufnahme {} pausiert ({}).", currentRecordingId, by);
        return true;
    }

    private boolean resumeRecording(String by) {
        if (currentRecordingId == null || !pauses.isPaused()) return false;
        if (!recorder.resume()) {
            log.warn("Aufnahme {} liess sich nicht fortsetzen ({}).", currentRecordingId, by);
            return false;
        }
        long now = System.currentTimeMillis();
        pauses.resume(now);
        paused = false;
        // Die Stall-Erkennung beginnt nach der Pause von vorn.
        lastChunkAtMs = now;
        participantsLog.append("Fortgesetzt (UTC): ").append(Instant.now()).append(" - ").append(by).append('\n');
        log.info("Aufnahme {} fortgesetzt ({}).", currentRecordingId, by);
        return true;
    }

    private void stopRecording(boolean discard, String reason) {
        stopRecording(discard, reason, null);
    }

    /**
     * @param chatNotice Nachricht an die Teilnehmer nach dem Stopp; null = die
     *                   uebliche Meldung (nur beim Behalten und mit eingeschaltetem
     *                   Aufnahme-Hinweis)
     */
    private void stopRecording(boolean discard, String reason, String chatNotice) {
        if (currentRecordingId == null) return;
        UUID recId = currentRecordingId;
        log.info("Stoppe Aufnahme {} ({}, verwerfen={}) nach {} s, {} KB in {} Segment(en).",
                recId, reason, discard, (System.currentTimeMillis() - recordingStartedAtMs) / 1000,
                recordedBytes / 1024, segmentSeq + 1);
        stoppingRecording = true;
        drainTalkLog(true);
        try {
            recorder.stop();
            // Auf letzten Chunk warten; page.waitForTimeout pumpt dabei die
            // Playwright-Events, ueber die die Chunks ankommen.
            long deadline = System.currentTimeMillis() + 10_000;
            while (!lastChunkReceived && System.currentTimeMillis() < deadline) {
                try {
                    page.waitForTimeout(200);
                } catch (RuntimeException e) {
                    break;
                }
            }
        } catch (RuntimeException e) {
            log.warn("Recorder-Stopp fehlgeschlagen: {}", e.getMessage());
        }
        recorder.clearSink();

        try { if (segmentOut != null) segmentOut.close(); } catch (IOException ignored) {}
        segmentOut = null;
        if (currentSegment != null) {
            recordingService.segmentFinished(currentSegment);
            currentSegment = null;
        }

        String chatLog = "";
        if (!discard) {
            try {
                chatLog = chat.getChatSinceMarker(markers.getActive(), 3, 250);
            } catch (RuntimeException e) {
                log.warn("Chat-Extraktion fehlgeschlagen: {}", e.getMessage());
            }
        }
        participantsLog.append("Ende (UTC): ").append(Instant.now()).append(" - ").append(reason).append('\n');
        String pLog = participantsLog.toString();

        String notice = chatNotice != null ? chatNotice
                : (!discard && config.sendChatWarning() && !shuttingDown ? texts.endedNotice() : null);
        if (notice != null) notifyChat(notice);

        if (!discard) rememberVideoPauses(recId);
        clearRecordingState();
        if (!discard) persistTalkLog(recId);
        talkLog.setLength(0);
        recordingService.finalizeRecording(recId, pLog, chatLog, discard, reason);
        if (!shuttingDown && status == BotSession.Status.RECORDING) {
            updateStatus(BotSession.Status.JOINED, null);
        }
    }

    private void clearRecordingState() {
        // Mit der Aufnahme endet auch ihr Stopp-Link.
        stopTokenHash.set(null);
        currentRecordingId = null;
        currentSegment = null;
        try { if (segmentOut != null) segmentOut.close(); } catch (IOException ignored) {}
        segmentOut = null;
        stoppingRecording = false;
        markers.clearActive();
        lastChunkAtMs = 0;
        pauses.clear();
        paused = false;
        pendingDeleteAtMs = 0;
    }

    /** Pausen der Aufnahme fuer das spaetere Muxen des Videos aufheben. */
    private void rememberVideoPauses(UUID recId) {
        if (!recordVideo || recId == null) return;
        List<PauseTimeline.Pause> list = pauses.closed(System.currentTimeMillis());
        if (!list.isEmpty()) videoPauses.put(recId, list);
    }

    private void openSegmentFile(String directory) {
        try {
            Path webm = Path.of(directory).resolve("segment_%03d.webm".formatted(segmentSeq));
            segmentOut = Files.newOutputStream(webm, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            currentSegment = recordingService.registerSegment(currentRecordingId, segmentSeq, webm);
        } catch (IOException e) {
            throw new IllegalStateException("Segmentdatei kann nicht geoeffnet werden", e);
        }
    }

    /** Chunk-Callback aus dem Browser (laeuft auf dem Bot-Thread waehrend Playwright-Dispatch). */
    private void onAudioChunk(byte[] data, boolean isLast) {
        lastChunkAtMs = System.currentTimeMillis();
        try {
            if (segmentOut != null && data.length > 0) {
                segmentOut.write(data);
                recordedBytes += data.length;
            }
            if (isLast) {
                if (stoppingRecording) {
                    lastChunkReceived = true;
                    return;
                }
                // Segment-Rotation: aktuelles Segment abschliessen, naechstes oeffnen
                if (segmentOut != null) segmentOut.close();
                segmentOut = null;
                if (currentSegment != null) {
                    recordingService.segmentFinished(currentSegment);
                }
                currentSegment = null;
                segmentSeq++;
                if (currentRecordingId != null && !rotateToNextSegment()) {
                    // Konnte kein neues Segment oeffnen -> nicht still alle weiteren
                    // Chunks verwerfen, sondern die Aufnahme kontrolliert beenden,
                    // damit das bereits Aufgenommene finalisiert wird.
                    failRecordingAfterRotation();
                }
            }
        } catch (IOException e) {
            log.error("Audio-Chunk konnte nicht geschrieben werden: {}", e.getMessage());
        }
    }

    /** Oeffnet die naechste Segmentdatei nach einer Rotation. false = fehlgeschlagen. */
    private boolean rotateToNextSegment() {
        var dir = recordingService.findDirectory(currentRecordingId);
        if (dir.isEmpty()) {
            log.error("Aufnahme-Verzeichnis fuer {} nicht gefunden - Segment-Rotation nicht moeglich",
                    currentRecordingId);
            return false;
        }
        try {
            openSegmentFile(dir.get());
            return segmentOut != null;
        } catch (RuntimeException e) {
            log.error("Naechstes Segment konnte nicht geoeffnet werden: {}", e.getMessage());
            return false;
        }
    }

    /** Beendet die Aufnahme nach einem Rotationsfehler kontrolliert (auf dem Bot-Thread). */
    private void failRecordingAfterRotation() {
        String reason = "Segment-Rotation fehlgeschlagen - Aufnahme wird beendet";
        this.lastError = reason;
        // Deferred: vermeidet Re-Entrancy waehrend des laufenden Chunk-Dispatches.
        executor.execute(() -> {
            if (currentRecordingId != null && !stoppingRecording) {
                stopRecording(false, reason);
            }
        });
    }
}
