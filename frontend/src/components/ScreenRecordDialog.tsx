import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import { Link } from 'react-router-dom';
import Modal from './Modal';
import Alert from './Alert';
import Spinner from './Spinner';
import HelpTip from './HelpTip';
import SttLanguageSelect, { sttLanguageLabel } from './SttLanguageSelect';
import PromptPresetSelect, {
  findOwnTemplate,
  presetLabel,
  resolvePresetPrompt,
} from './PromptPresetSelect';
import { errorMessage } from '../api/client';
import { fetchCaptureConfig } from '../api/capture';
import type { CaptureConfig } from '../api/capture';
import {
  captureSupport,
  systemAudioSupport,
  useScreenRecorder,
  type CaptureQuality,
  type CaptureSourceKind,
} from '../hooks/useScreenRecorder';
import { useInputLevels } from '../hooks/useInputLevels';
import { useAppDispatch, useAppSelector } from '../store/hooks';
import { fetchPromptTemplates } from '../store/promptTemplatesSlice';
import type { RecordingView } from '../types';
import { formatBytes, formatTimestamp } from '../utils/format';
import { useI18n } from '../i18n';

interface ScreenRecordDialogProps {
  onClose: () => void;
  /** Wird aufgerufen, sobald die Aufnahme beim Server abgeschlossen ist. */
  onFinished: (recording: RecordingView) => void;
}

const SOURCE_KINDS: { kind: CaptureSourceKind; icon: string }[] = [
  { kind: 'screen', icon: '🖥️' },
  { kind: 'mic', icon: '🎙️' },
  { kind: 'camera', icon: '📷' },
];

/**
 * Nimmt Bildschirm, Mikrofon oder Kamera direkt im Browser auf und legt daraus
 * eine Aufnahme an. Der Ablauf hat drei sichtbare Schritte:
 *
 *  1. Quelle – was aufgenommen wird, Mikrofon, Vorlage der Auswertung
 *  2. Ton prüfen – Vorschau und Pegel; fehlender Ton fällt hier auf, nicht erst
 *     im fertigen Transkript
 *  3. Aufnahme – Zeit, Pegel, Pause/Beenden; Quellenwechsel hinter einem Menü
 *
 * Ausgewertet wird jede Aufnahme – wählbar sind nur Vorlage, Sprache, Zeitpunkt
 * und Sprechererkennung. Die Bildschirmauswahl selbst übernimmt der Dialog des
 * Browsers – eine Webseite darf die vorhandenen Bildschirme nicht auflisten.
 */
export default function ScreenRecordDialog({ onClose, onFinished }: ScreenRecordDialogProps) {
  const { t } = useI18n();
  const dispatch = useAppDispatch();
  const {
    items: templates,
    loaded: templatesLoaded,
    loading: templatesLoading,
  } = useAppSelector((s) => s.promptTemplates);
  const support = captureSupport();
  const audioSupport = systemAudioSupport();
  const recorder = useScreenRecorder();
  const notifiedRef = useRef(false);

  const [config, setConfig] = useState<CaptureConfig | null>(null);
  const [configError, setConfigError] = useState<string | null>(null);
  const [title, setTitle] = useState('');
  const [sourceChoice, setSourceChoice] = useState<CaptureSourceKind>('screen');
  const [wantVideo, setWantVideo] = useState(true);
  // '' = Standardkamera des Browsers
  const [cameraChoice, setCameraChoice] = useState('');
  const [cameraSwitchChoice, setCameraSwitchChoice] = useState('');
  const [quality, setQuality] = useState<CaptureQuality>('standard');
  const [useMic, setUseMic] = useState(false);
  const [processNow, setProcessNow] = useState(false);
  const [diarize, setDiarize] = useState(false);
  // '' = Sprachvorgabe des Administrators
  const [sttLanguage, setSttLanguage] = useState('');
  // '' = Standardvorlage des Nutzers bzw. Vorgabe des Administrators
  const [preset, setPreset] = useState('');
  // Liste aller Mikrofone mit Pegel – öffnet dafür jedes Gerät, was bei
  // Bluetooth-Headsets den Klang verschlechtern kann. Daher nur auf Wunsch.
  const [showDeviceList, setShowDeviceList] = useState(false);
  const [showSwitchMenu, setShowSwitchMenu] = useState(false);

  const { phase, previewStream, result } = recorder;
  const busy = phase === 'recording' || phase === 'paused' || phase === 'finishing';
  const live = phase === 'recording' || phase === 'paused';
  // Bei „nur Mikrofon" und Kamera ist das Mikrofon die (einzige) Tonquelle.
  // Vor der Quellenwahl zählt die Auswahl im Formular, danach die laufende Quelle.
  const activeKind = phase === 'idle' ? sourceChoice : recorder.sourceKind;
  const micRequired = activeKind !== 'screen';
  const micWanted = useMic || micRequired;
  const deviceListVisible = showDeviceList && recorder.micActive;
  const deviceLevels = useInputLevels(recorder.micDevices, deviceListVisible);

  useEffect(() => {
    if (!support.supported) return;
    fetchCaptureConfig()
      .then(setConfig)
      .catch((e) => setConfigError(errorMessage(e)));
  }, [support.supported]);

  // Eigene Vorlagen nur laden, wenn sie noch nicht im Store sind
  useEffect(() => {
    if (!templatesLoaded && !templatesLoading) {
      dispatch(fetchPromptTemplates());
    }
  }, [dispatch, templatesLoaded, templatesLoading]);

  // Callback-Ref statt Effekt: Beim Wechsel von „bereit" zu „Aufnahme läuft"
  // wird das video-Element neu erzeugt und muss den Stream wieder bekommen.
  const attachPreview = useCallback(
    (node: HTMLVideoElement | null) => {
      if (node) node.srcObject = previewStream;
    },
    [previewStream],
  );

  // Genau einmal melden: Der Aufrufer lädt daraufhin die Liste neu, was ein
  // erneutes Rendern auslöst – ohne die Sperre liefe das im Kreis.
  useEffect(() => {
    if (result && !notifiedRef.current) {
      notifiedRef.current = true;
      onFinished(result);
    }
  }, [result, onFinished]);

  const handleMicToggle = async (checked: boolean) => {
    setUseMic(checked);
    if (checked) {
      const ok = await recorder.enableMic(recorder.micDeviceId || undefined);
      if (!ok) setUseMic(false);
    } else {
      recorder.disableMic();
      setShowDeviceList(false);
    }
  };

  /** Quelle wählen; Mikrofon und Kamera brauchen das Mikrofon als Tonquelle. */
  const selectSource = (kind: CaptureSourceKind) => {
    setSourceChoice(kind);
    if (kind !== 'screen' && !recorder.micActive) void handleMicToggle(true);
  };

  const handleNext = () => {
    if (sourceChoice === 'camera') void recorder.chooseCamera(cameraChoice, quality);
    else if (sourceChoice === 'mic') recorder.chooseMicOnly();
    else void recorder.chooseSource(wantVideo, quality);
  };

  const handleStart = () => {
    // Eine eigene Vorlage bringt ihr Modell und ihre Temperatur mit; sonst gilt
    // die Vorgabe des Administrators.
    const ownTemplate = findOwnTemplate(preset, templates);
    void recorder.beginRecording({
      title,
      processNow,
      diarize,
      sttLanguage,
      summaryPrompt: resolvePresetPrompt(preset, templates),
      summaryTemplateName: presetLabel(preset, templates),
      summaryModel: ownTemplate?.model ?? null,
      summaryTemperature: ownTemplate?.temperature ?? null,
    });
  };

  const handleClose = () => {
    if (busy) return;
    recorder.discardSource();
    onClose();
  };

  if (!support.supported) {
    return (
      <Modal title={t('capture.title')} onClose={onClose} footer={
        <button type="button" className="btn btn-ghost" onClick={onClose}>{t('common.close')}</button>
      }>
        <Alert kind="error">{t(`capture.notSupported.${support.reason ?? 'unsupported'}`)}</Alert>
      </Modal>
    );
  }

  if (config && !config.enabled) {
    return (
      <Modal title={t('capture.title')} onClose={onClose} footer={
        <button type="button" className="btn btn-ghost" onClick={onClose}>{t('common.close')}</button>
      }>
        <Alert kind="info">{t('capture.disabled')}</Alert>
      </Modal>
    );
  }

  const step = phase === 'idle' ? 1 : phase === 'ready' || phase === 'starting' ? 2 : 3;

  return (
    <Modal
      title={t('capture.title')}
      wide
      onClose={handleClose}
      footer={renderFooter()}
    >
      {phase !== 'done' && phase !== 'error' && renderSteps(step)}

      {configError && <Alert kind="error">{configError}</Alert>}
      {recorder.error && <Alert kind="error">{recorder.error}</Alert>}
      {recorder.micError && <Alert kind="error">{recorder.micError}</Alert>}

      {phase === 'idle' && renderSetup()}
      {(phase === 'ready' || phase === 'starting') && renderCheck()}
      {live && renderRecording()}
      {phase === 'finishing' && <Spinner label={t('capture.finishing')} />}
      {phase === 'done' && <Alert kind="success">{t('capture.done')}</Alert>}
    </Modal>
  );

  function renderSteps(current: number) {
    const labels = [t('capture.stepSource'), t('capture.stepCheck'), t('capture.stepRecord')];
    return (
      <ol className="capture-steps">
        {labels.map((label, index) => {
          const number = index + 1;
          const state = number === current ? ' active' : number < current ? ' done' : '';
          return (
            <li
              key={label}
              className={`capture-step${state}`}
              aria-current={number === current ? 'step' : undefined}
            >
              <span className="capture-step-num">{number < current ? '✓' : number}</span>
              <span className="capture-step-label">{label}</span>
            </li>
          );
        })}
      </ol>
    );
  }

  // ───────────── Schritt 1: Quelle ─────────────

  function renderSetup() {
    return (
      <>
        <p className="muted capture-lead">{t('capture.intro')}</p>

        <fieldset className="form-field capture-source-kind">
          <legend>{t('capture.whatLabel')}</legend>
          <div className="capture-source-cards">
            {SOURCE_KINDS.map(({ kind, icon }) => (
              <label
                key={kind}
                className={`capture-source-card${sourceChoice === kind ? ' selected' : ''}`}
              >
                <input
                  type="radio"
                  name="capture-source-kind"
                  checked={sourceChoice === kind}
                  onChange={() => selectSource(kind)}
                />
                <span className="capture-source-icon" aria-hidden="true">{icon}</span>
                <span className="capture-source-title">{t(`capture.sources.${kind}.title`)}</span>
                <span className="capture-source-desc">{t(`capture.sources.${kind}.desc`)}</span>
              </label>
            ))}
          </div>
        </fieldset>

        {sourceChoice === 'screen' && renderScreenOptions()}
        {sourceChoice === 'camera' && renderCameraOptions()}

        {renderMicSection()}

        <div className="form-field">
          <label htmlFor="capture-title">{t('capture.titleLabel')}</label>
          <input
            id="capture-title"
            type="text"
            placeholder={t('capture.titlePlaceholder')}
            value={title}
            onChange={(e) => setTitle(e.target.value)}
          />
        </div>

        {renderAnalysis()}
      </>
    );
  }

  function renderScreenOptions() {
    return (
      <>
        {audioSupport === 'none' ? (
          <Alert kind="error">{t('capture.browserNoSystemAudio')}</Alert>
        ) : audioSupport === 'mac-chromium' ? (
          <Alert kind="info">{t('capture.macSystemAudioHint')}</Alert>
        ) : (
          <Alert kind="info">{t('capture.screenPickerHint')}</Alert>
        )}
        <label className="checkbox-field">
          <input type="checkbox" checked={wantVideo} onChange={(e) => setWantVideo(e.target.checked)} />
          {t('capture.withVideo')}
        </label>
        {wantVideo && renderQuality()}
      </>
    );
  }

  function renderCameraOptions() {
    return (
      <>
        <div className="form-field">
          <label htmlFor="capture-camera">
            {t('capture.cameraLabel')}
            <HelpTip text={t('capture.cameraHint')} />
          </label>
          {renderCameraSelect('capture-camera', cameraChoice, setCameraChoice, true)}
        </div>
        {renderQuality()}
      </>
    );
  }

  function renderQuality() {
    return (
      <div className="form-field">
        <label htmlFor="capture-quality">{t('capture.qualityLabel')}</label>
        <select
          id="capture-quality"
          value={quality}
          onChange={(e) => setQuality(e.target.value as CaptureQuality)}
        >
          <option value="standard">{t('capture.qualityStandard')}</option>
          <option value="high">{t('capture.qualityHigh')}</option>
        </select>
      </div>
    );
  }

  /**
   * Kameraliste. Vor der ersten Freigabe kennt der Browser nur anonyme Geräte –
   * dann stehen dort Platzhalter, nach dem ersten Öffnen die echten Namen.
   */
  function renderCameraSelect(
    id: string,
    value: string,
    onChange: (deviceId: string) => void,
    withDefault: boolean,
  ) {
    const named = recorder.cameraDevices.filter((device) => device.deviceId);
    return (
      <select
        id={id}
        value={value}
        disabled={phase === 'starting' || recorder.switching}
        onFocus={() => void recorder.refreshDevices()}
        onChange={(e) => onChange(e.target.value)}
      >
        {(withDefault || named.length === 0) && (
          <option value="">{t('capture.cameraDefault')}</option>
        )}
        {named.map((device, index) => (
          <option key={device.deviceId} value={device.deviceId}>
            {device.label || t('capture.cameraFallback', { index: index + 1 })}
          </option>
        ))}
      </select>
    );
  }

  // ───────────── Mikrofon (alle Schritte) ─────────────

  /**
   * Mikrofon: beim Bildschirm zuschaltbar, bei „nur Mikrofon" und Kamera fest
   * dabei. Ein Auswahlfeld mit einem Pegel genügt meist; die vollständige Liste
   * mit Pegel je Gerät gibt es auf Wunsch („Welches Gerät hört mich?").
   */
  function renderMicSection() {
    const locked = phase === 'starting';
    return (
      <div className="capture-mic">
        {micRequired ? (
          <div className="capture-mic-heading">{t('capture.micLabel')}</div>
        ) : (
          <label className="checkbox-field">
            <input
              type="checkbox"
              checked={useMic}
              disabled={locked}
              onChange={(e) => void handleMicToggle(e.target.checked)}
            />
            {t('capture.useMic')}
          </label>
        )}

        {micWanted && recorder.micActive && (
          <>
            <div className="capture-mic-row">
              <select
                aria-label={t('capture.micLabel')}
                value={recorder.micDeviceId}
                disabled={locked}
                onFocus={() => void recorder.refreshDevices()}
                onChange={(e) => void recorder.enableMic(e.target.value)}
              >
                {recorder.micDevices.map((device, index) => (
                  <option key={device.deviceId || index} value={device.deviceId}>
                    {device.label || t('capture.micFallback', { index: index + 1 })}
                  </option>
                ))}
              </select>
              <span className="capture-level-bar">
                <span
                  className="capture-level-fill"
                  style={{ width: `${Math.round(recorder.levels.mic * 100)}%` }}
                />
              </span>
            </div>
            <button
              type="button"
              className="capture-link"
              aria-expanded={showDeviceList}
              onClick={() => setShowDeviceList((open) => !open)}
            >
              {showDeviceList ? t('capture.deviceListHide') : t('capture.deviceListShow')}
            </button>
            {deviceListVisible && renderDeviceList()}
          </>
        )}

        {micRequired && !recorder.micActive && (
          <div className="capture-mic-row">
            <span className="muted">{t('capture.micNeeded')}</span>
            <button
              type="button"
              className="btn btn-ghost btn-sm"
              onClick={() => void handleMicToggle(true)}
            >
              {t('capture.micAllow')}
            </button>
          </div>
        )}
      </div>
    );
  }

  /**
   * Alle Eingänge mit Live-Pegel: Man sieht sofort, auf welchem Gerät gerade
   * Ton ankommt – praktisch bei mehreren Headsets, Webcams oder einem
   * virtuellen Loopback-Gerät für den Systemton.
   */
  function renderDeviceList() {
    return (
      <fieldset className="form-field capture-devices" aria-label={t('capture.micLabel')}>
        <p className="muted capture-devices-hint">{t('capture.micPickerHint')}</p>
        {recorder.micDevices.map((device, index) => {
          const level = deviceLevels[device.deviceId];
          const selected = device.deviceId === recorder.micDeviceId;
          return (
            <label
              key={device.deviceId || index}
              className={`capture-device${selected ? ' selected' : ''}`}
            >
              <input
                type="radio"
                name="capture-mic"
                value={device.deviceId}
                checked={selected}
                disabled={phase === 'starting'}
                onChange={() => void recorder.enableMic(device.deviceId)}
              />
              <span className="capture-device-name">
                {device.label || t('capture.micFallback', { index: index + 1 })}
              </span>
              <span className="capture-level-bar">
                <span
                  className="capture-level-fill"
                  style={{ width: `${Math.round((level ?? 0) * 100)}%` }}
                />
              </span>
              <span className="capture-level-state muted">
                {level === null ? t('capture.deviceUnavailable') : ''}
              </span>
            </label>
          );
        })}
      </fieldset>
    );
  }

  // ───────────── Auswertung ─────────────

  /**
   * Vorlage gut sichtbar – sie bestimmt, wie die Zusammenfassung aussieht. Die
   * selteneren Einstellungen stehen eingeklappt dahinter; die Zeile verrät,
   * was gerade gilt. Abschalten lässt sich die Auswertung nicht.
   */
  function renderAnalysis() {
    const languageName = sttLanguage
      ? sttLanguageLabel(sttLanguage, t)
      : t('capture.analysisLanguageDefault');
    const summary = [
      languageName,
      processNow ? t('capture.analysisNow') : t('capture.analysisNight'),
      ...(diarize ? [t('capture.analysisSpeakers')] : []),
    ].join(' · ');
    return (
      <div className="capture-analysis">
        <div className="form-field">
          <label htmlFor="capture-preset">
            {t('capture.templateLabel')}
            <HelpTip text={t('capture.templateHelp')} />
          </label>
          <PromptPresetSelect
            id="capture-preset"
            value={preset}
            templates={templates}
            onChange={setPreset}
          />
          <span className="muted upload-preset-hint">
            <Link to="/templates" target="_blank" rel="noreferrer">
              {t('summaryOptions.manageTemplates')}
            </Link>{' '}
            {t('summaryOptions.manageTemplatesHint')}
          </span>
        </div>

        <details className="capture-more">
          <summary>
            {t('capture.analysisMore')} <span className="muted">– {summary}</span>
          </summary>
          <div className="capture-more-body">
            {/* Sprache der Aufnahme: Sie muss vor der Transkription feststehen –
                ein falscher Sprach-Hinweis beschädigt das Transkript von Anfang an. */}
            <div className="form-field">
              <label htmlFor="capture-stt-language">
                {t('sttLanguage.label')}
                <HelpTip text={t('sttLanguage.help')} />
              </label>
              <SttLanguageSelect
                id="capture-stt-language"
                value={sttLanguage}
                defaultLanguage={config?.sttLanguage}
                onChange={setSttLanguage}
              />
            </div>
            <label className="checkbox-field">
              <input
                type="checkbox"
                checked={processNow}
                onChange={(e) => setProcessNow(e.target.checked)}
              />
              {t('analysis.processNow')}
            </label>
            {config?.diarizeAllowed && (
              <label className="checkbox-field">
                <input
                  type="checkbox"
                  checked={diarize}
                  onChange={(e) => setDiarize(e.target.checked)}
                />
                {t('analysis.diarize')}
              </label>
            )}
          </div>
        </details>
      </div>
    );
  }

  // ───────────── Pegel ─────────────

  /**
   * Pegel der Tonquellen. „Ton der Besprechung" gibt es nur beim Bildschirm,
   * das Mikrofon, sobald es aktiv ist (bei Mikrofon/Kamera immer). Im Schritt
   * „Ton prüfen" steht dahinter, ob die Quelle verbunden ist.
   */
  function renderLevels(withStatus: boolean) {
    const muteButton = recorder.micActive ? (
      <button
        type="button"
        className={`btn btn-sm ${recorder.micMuted ? 'btn-danger' : 'btn-ghost'}`}
        aria-pressed={recorder.micMuted}
        onClick={() => recorder.setMicMute(!recorder.micMuted)}
      >
        {recorder.micMuted ? t('capture.micUnmute') : t('capture.micMute')}
      </button>
    ) : null;
    return (
      <div className="capture-levels">
        {recorder.sourceKind === 'screen' &&
          renderLevel(
            t('capture.levelSystem'),
            recorder.levels.system,
            recorder.systemAudio,
            false,
            withStatus,
          )}
        {(recorder.micActive || recorder.sourceKind !== 'screen') &&
          renderLevel(
            t('capture.levelMic'),
            recorder.levels.mic,
            recorder.micActive,
            recorder.micMuted,
            withStatus,
            muteButton,
          )}
      </div>
    );
  }

  function renderLevel(
    label: string,
    level: number,
    active: boolean,
    muted: boolean,
    withStatus: boolean,
    action?: ReactNode,
  ) {
    let state: ReactNode = '';
    if (!active) {
      state = withStatus ? (
        <span className="capture-state-missing">{t('capture.stateMissing')}</span>
      ) : (
        t('capture.levelOff')
      );
    } else if (muted) {
      state = t('capture.levelMuted');
    } else if (withStatus) {
      state = <span className="capture-state-ok">{t('capture.stateConnected')}</span>;
    }
    return (
      <div className={`capture-level${muted ? ' muted-source' : ''}`}>
        <span className="capture-level-label">{label}</span>
        <div className="capture-level-bar">
          <div
            className="capture-level-fill"
            style={{ width: active ? `${Math.round(level * 100)}%` : '0%' }}
          />
        </div>
        <span className="capture-level-state">{state}</span>
        {action}
      </div>
    );
  }

  // ───────────── Schritt 2: Ton prüfen ─────────────

  function renderCheck() {
    const screenWithoutAudio = recorder.sourceKind === 'screen' && !recorder.systemAudio;
    const noAudioAtAll = !recorder.systemAudio && !recorder.micActive;
    return (
      <>
        {recorder.withVideo && (
          <video className="capture-preview" ref={attachPreview} autoPlay muted playsInline />
        )}

        {renderLevels(true)}

        {screenWithoutAudio ? (
          <Alert kind={noAudioAtAll ? 'error' : 'info'}>
            <strong>{t('capture.systemAudioMissingTitle')}</strong>{' '}
            {audioSupport === 'none'
              ? t('capture.browserNoSystemAudio')
              : audioSupport === 'mac-chromium'
                ? t('capture.systemAudioMissingMac')
                : t('capture.systemAudioMissing')}
            {recorder.micActive && t('capture.systemAudioMissingMic')}
            {audioSupport !== 'none' && (
              <div className="capture-alert-action">
                <button
                  type="button"
                  className="btn btn-ghost btn-sm"
                  disabled={phase === 'starting'}
                  onClick={() => void recorder.chooseSource(recorder.withVideo, quality)}
                >
                  {t('capture.reselect')}
                </button>
              </div>
            )}
          </Alert>
        ) : noAudioAtAll ? (
          <Alert kind="error">{t('capture.cameraNoAudio')}</Alert>
        ) : (
          <p className="muted capture-check-hint">{t('capture.checkHint')}</p>
        )}

        {recorder.sourceKind === 'screen' && renderMicSection()}

        <p className="muted capture-check-summary">
          {t('capture.checkSummary', {
            template: templateName(),
            title: title.trim() || t('capture.titlePlaceholder'),
          })}
        </p>
      </>
    );
  }

  /** Anzeigename der gewählten Vorlage – „Standard" heißt Standardvorlage bzw. Admin-Vorgabe. */
  function templateName() {
    if (preset === '') {
      const defaultTemplate = templates.find((template) => template.isDefault);
      return defaultTemplate ? defaultTemplate.name : t('summaryOptions.presetDefault');
    }
    return presetLabel(preset, templates) ?? t('summaryOptions.presetCustom');
  }

  // ───────────── Schritt 3: Aufnahme ─────────────

  function renderRecording() {
    const limitReached =
      config != null && config.maxBytes > 0 && recorder.uploadedBytes >= config.maxBytes;
    return (
      <>
        <div className="capture-status">
          <span className={`capture-dot${phase === 'paused' ? ' paused' : ''}`} />
          <span className="capture-time">{formatTimestamp(recorder.elapsedMs / 1000)}</span>
          <span className="muted">
            {phase === 'paused' ? t('capture.statusPaused') : t('capture.statusRecording')} ·{' '}
            {t('capture.transferred', { size: formatBytes(recorder.uploadedBytes) })}
            {recorder.pendingChunks > 0 &&
              ` · ${t('capture.queued', { count: recorder.pendingChunks })}`}
          </span>
        </div>

        {recorder.withVideo && (
          <video className="capture-preview" ref={attachPreview} autoPlay muted playsInline />
        )}

        {renderLevels(false)}

        {recorder.sourceKind === 'screen' && !recorder.systemAudio && (
          <Alert kind="info">
            {audioSupport === 'none'
              ? t('capture.browserNoSystemAudio')
              : t('capture.systemAudioMissingShort')}
          </Alert>
        )}
        {recorder.sourceKind === 'camera' && !recorder.micActive && (
          <Alert kind="error">{t('capture.cameraNoAudio')}</Alert>
        )}

        <button
          type="button"
          className="btn btn-ghost btn-sm capture-switch-toggle"
          aria-expanded={showSwitchMenu}
          onClick={() => setShowSwitchMenu((open) => !open)}
        >
          {recorder.sourceKind === 'mic' ? t('capture.switchMenuMic') : t('capture.switchMenu')}{' '}
          {showSwitchMenu ? '▴' : '▾'}
        </button>
        {showSwitchMenu && renderSwitchMenu()}

        {limitReached && (
          <Alert kind="error">
            {t('capture.limitReached', { max: formatBytes(config?.maxBytes) })}
          </Alert>
        )}

        <p className="muted">{t('capture.runningHint')}</p>
      </>
    );
  }

  /** Quellen während der Aufnahme wechseln – selten gebraucht, daher eingeklappt. */
  function renderSwitchMenu() {
    // Kamera für den Wechsel: die gewählte, sonst die laufende, sonst die erste bekannte.
    const switchCamera =
      cameraSwitchChoice ||
      recorder.cameraDeviceId ||
      recorder.cameraDevices.find((device) => device.deviceId)?.deviceId ||
      '';
    return (
      <div className="capture-switch-menu">
        {recorder.sourceKind !== 'mic' &&
          (recorder.canSwitchSource ? (
            <div className="capture-actions">
              <button
                type="button"
                className="btn btn-ghost btn-sm"
                disabled={recorder.switching}
                onClick={() => void recorder.switchSource()}
              >
                {recorder.switching
                  ? t('capture.switching')
                  : !recorder.withVideo
                    ? t('capture.switchSourceAudio')
                    : recorder.sourceKind === 'camera'
                      ? t('capture.switchToScreen')
                      : t('capture.switchSource')}
              </button>
              {recorder.withVideo && (
                <span className="capture-camera-switch">
                  {renderCameraSelect(
                    'capture-camera-switch',
                    switchCamera,
                    setCameraSwitchChoice,
                    recorder.cameraDevices.every((device) => !device.deviceId),
                  )}
                  <button
                    type="button"
                    className="btn btn-ghost btn-sm"
                    disabled={
                      recorder.switching ||
                      (recorder.sourceKind === 'camera' && switchCamera === recorder.cameraDeviceId)
                    }
                    onClick={() => void recorder.switchToCamera(switchCamera)}
                  >
                    {t('capture.switchToCamera')}
                  </button>
                </span>
              )}
            </div>
          ) : (
            <p className="muted">{t('capture.switchUnsupported')}</p>
          ))}
        {renderMicSection()}
      </div>
    );
  }

  // ───────────── Fußleiste ─────────────

  function renderFooter() {
    if (phase === 'idle') {
      return (
        <>
          <button type="button" className="btn btn-ghost" onClick={handleClose}>
            {t('common.cancel')}
          </button>
          <button
            type="button"
            className="btn btn-primary"
            disabled={micRequired && !recorder.micActive}
            onClick={handleNext}
          >
            {sourceChoice === 'screen' ? t('capture.nextScreen') : t('capture.next')}
          </button>
        </>
      );
    }
    if (phase === 'ready' || phase === 'starting') {
      return (
        <>
          <button
            type="button"
            className="btn btn-ghost"
            disabled={phase === 'starting'}
            onClick={() => recorder.discardSource()}
          >
            {t('capture.back')}
          </button>
          <button
            type="button"
            className="btn btn-primary"
            disabled={phase === 'starting'}
            onClick={handleStart}
          >
            {phase === 'starting' ? t('capture.starting') : t('capture.start')}
          </button>
        </>
      );
    }
    if (live) {
      return (
        <>
          <button type="button" className="btn btn-danger" onClick={() => void recorder.cancel()}>
            {t('capture.discard')}
          </button>
          <button
            type="button"
            className="btn btn-ghost"
            onClick={() => (phase === 'paused' ? recorder.resume() : recorder.pause())}
          >
            {phase === 'paused' ? t('capture.resume') : t('capture.pause')}
          </button>
          <button type="button" className="btn btn-primary" onClick={() => void recorder.finish()}>
            {t('capture.stop')}
          </button>
        </>
      );
    }
    if (phase === 'finishing') {
      return (
        <button type="button" className="btn btn-ghost" disabled>
          {t('capture.finishingButton')}
        </button>
      );
    }
    return (
      <button type="button" className="btn btn-primary" onClick={handleClose}>
        {t('common.close')}
      </button>
    );
  }
}
