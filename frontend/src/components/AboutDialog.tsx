import { useState } from 'react';
import Modal from './Modal';
import Markdown from './Markdown';
import { useI18n } from '../i18n';
import type { Language } from '../i18n';
import changelogDe from '../../../CHANGELOG.md?raw';
import changelogEn from '../../../CHANGELOG.en.md?raw';

/**
 * Info-Dialog: was der Meeting Recorder ist, welche Version läuft, und das
 * Changelog. Quelle des Changelogs sind CHANGELOG.md / CHANGELOG.en.md im
 * Repo-Root – dieselben Dateien, die auf GitHub zu sehen sind, damit es nur
 * eine Stelle zu pflegen gibt.
 */

export const APP_VERSION = __APP_VERSION__;

const REPO_URL = 'https://github.com/michaelmaciuch/Meeting-Recorder';

const CHANGELOGS: Record<Language, string> = { de: changelogDe, en: changelogEn };

/**
 * Die Hauptüberschrift steht schon im Dialog, und der Verweis auf die andere
 * Sprachfassung ist ein relativer GitHub-Link, der in der App ins Leere führt.
 */
function prepareChangelog(markdown: string): string {
  return markdown
    .replace(/^# .*\n+/, '')
    .replace(/^\*(English version|Deutsche Fassung):.*\n+/m, '');
}

type Tab = 'about' | 'changelog';

export default function AboutDialog({ onClose }: { onClose: () => void }) {
  const { t, language } = useI18n();
  const [tab, setTab] = useState<Tab>('about');

  const features = [
    t('about.featureCapture'),
    t('about.featureTranscript'),
    t('about.featureSummary'),
    t('about.featureShare'),
    t('about.featureProviders'),
  ];

  return (
    <Modal title={t('about.title')} onClose={onClose} wide>
      <div className="tabs" role="tablist">
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'about'}
          className={`tab${tab === 'about' ? ' active' : ''}`}
          onClick={() => setTab('about')}
        >
          {t('about.tabAbout')}
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'changelog'}
          className={`tab${tab === 'changelog' ? ' active' : ''}`}
          onClick={() => setTab('changelog')}
        >
          {t('about.tabChangelog')}
        </button>
      </div>

      {tab === 'about' ? (
        <div className="about-panel">
          <div className="about-head">
            <span className="app-brand-dot" />
            <strong>{t('app.brand')}</strong>
            <span className="tag">{t('about.version', { version: APP_VERSION })}</span>
          </div>
          <p>{t('about.intro')}</p>
          <ul className="about-features">
            {features.map((feature) => (
              <li key={feature}>{feature}</li>
            ))}
          </ul>
          <p className="muted">{t('about.feedback')}</p>
          <div className="about-links">
            <a
              className="btn btn-ghost btn-sm"
              href={`${REPO_URL}/issues/new?template=bug_report.yml`}
              target="_blank"
              rel="noopener noreferrer"
            >
              {t('about.reportBug')}
            </a>
            <a
              className="btn btn-ghost btn-sm"
              href={`${REPO_URL}/issues/new?template=feature_request.yml`}
              target="_blank"
              rel="noopener noreferrer"
            >
              {t('about.requestFeature')}
            </a>
            <button type="button" className="btn btn-ghost btn-sm" onClick={() => setTab('changelog')}>
              {t('about.showChangelog')}
            </button>
          </div>
          <p className="muted about-license">{t('about.license')}</p>
        </div>
      ) : (
        <Markdown className="about-changelog">{prepareChangelog(CHANGELOGS[language])}</Markdown>
      )}
    </Modal>
  );
}
