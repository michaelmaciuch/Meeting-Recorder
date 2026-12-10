import { useState } from 'react';
import { NavLink, Outlet, useNavigate } from 'react-router-dom';
import { useAppDispatch, useAppSelector } from '../store/hooks';
import { loggedOut, saveLanguage } from '../store/authSlice';
import { LANGUAGES, useI18n } from '../i18n';
import type { Language } from '../i18n';
import AboutDialog, { APP_VERSION } from './AboutDialog';
import Icon from './Icon';

/** Zuletzt im Info-Dialog gesehene Version – bis dahin trägt der Knopf einen Punkt. */
const SEEN_VERSION_KEY = 'bbb_about_seen_version';

function readSeenVersion(): string | null {
  try {
    return localStorage.getItem(SEEN_VERSION_KEY);
  } catch {
    return null;
  }
}

export default function Layout() {
  const dispatch = useAppDispatch();
  const navigate = useNavigate();
  const user = useAppSelector((s) => s.auth.user);
  const bbbEnabled = useAppSelector((s) => s.features.bbbEnabled);
  const { t, language } = useI18n();
  const [aboutOpen, setAboutOpen] = useState(false);
  const [hasNews, setHasNews] = useState(() => readSeenVersion() !== APP_VERSION);

  const openAbout = () => {
    setAboutOpen(true);
    setHasNews(false);
    try {
      localStorage.setItem(SEEN_VERSION_KEY, APP_VERSION);
    } catch {
      // Ohne localStorage erscheint der Punkt eben bei jedem Laden wieder.
    }
  };

  const handleLogout = () => {
    dispatch(loggedOut());
    navigate('/login');
  };

  return (
    <div className="app">
      <header className="app-header">
        <div className="app-header-inner">
          <div className="app-brand">
            <span className="app-brand-dot" />
            {t('app.brand')}
          </div>
          <nav className="app-nav">
            <NavLink to="/recordings">{t('app.nav.recordings')}</NavLink>
            <NavLink to="/groups">{t('app.nav.groups')}</NavLink>
            {bbbEnabled && <NavLink to="/bots">{t('app.nav.bots')}</NavLink>}
            <NavLink to="/templates">{t('app.nav.templates')}</NavLink>
            <NavLink to="/glossary">{t('app.nav.glossary')}</NavLink>
            <NavLink to="/developer">{t('app.nav.api')}</NavLink>
            {user?.admin && <NavLink to="/admin">{t('app.nav.admin')}</NavLink>}
          </nav>
          <div className="app-user">
            <span className="app-user-name">{user?.displayName}</span>
            <button
              type="button"
              className="btn btn-ghost btn-sm btn-icon about-button"
              onClick={openAbout}
              title={t('about.buttonTitle')}
              aria-label={t('about.buttonTitle')}
            >
              <Icon name="info" />
              {hasNews && <span className="about-news-dot" aria-hidden="true" />}
            </button>
            <select
              className="language-select"
              aria-label={t('app.languageLabel')}
              title={t('app.languageLabel')}
              value={language}
              onChange={(e) => void dispatch(saveLanguage(e.target.value as Language))}
            >
              {LANGUAGES.map((entry) => (
                <option key={entry.code} value={entry.code}>
                  {entry.label}
                </option>
              ))}
            </select>
            <button
              type="button"
              className="btn btn-ghost btn-sm"
              title={t('app.accountTitle')}
              onClick={() => navigate('/account')}
            >
              {t('app.account')}
            </button>
            <button
              type="button"
              className="btn btn-ghost btn-sm btn-icon"
              onClick={handleLogout}
              title={t('app.logout')}
              aria-label={t('app.logout')}
            >
              <Icon name="logout" />
            </button>
          </div>
        </div>
      </header>
      <main className="app-main">
        <Outlet />
      </main>
      {aboutOpen && <AboutDialog onClose={() => setAboutOpen(false)} />}
    </div>
  );
}
