import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAppDispatch, useAppSelector } from '../store/hooks';
import { saveNotifications } from '../store/authSlice';
import Alert from '../components/Alert';
import { errorMessage } from '../api/client';
import { useI18n } from '../i18n';

/**
 * Eigenes Konto: Angaben aus der Anmeldung und der Schalter für die
 * E-Mail-Benachrichtigung (#4). Eine Glocke oder Liste in der App gibt es
 * bewusst nicht – die Mail ist der einzige Kanal.
 */
export default function AccountPage() {
  const { t } = useI18n();
  const dispatch = useAppDispatch();
  const navigate = useNavigate();
  const user = useAppSelector((s) => s.auth.user);
  const mailAvailable = useAppSelector((s) => s.features.mailNotifications);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ kind: 'success' | 'error'; text: string } | null>(null);

  if (!user) return null;
  const hasEmail = !!user.email && user.email.trim() !== '';

  const toggle = async (enabled: boolean) => {
    setBusy(true);
    setMessage(null);
    try {
      await dispatch(saveNotifications(enabled)).unwrap();
      setMessage({ kind: 'success', text: t(enabled ? 'account.notifySavedOn' : 'account.notifySavedOff') });
    } catch (e) {
      setMessage({ kind: 'error', text: errorMessage(e) });
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="page narrow">
      <h1>{t('account.heading')}</h1>
      <section className="card">
        <dl className="account-facts">
          <dt>{t('account.nameLabel')}</dt>
          <dd>{user.displayName}</dd>
          <dt>{t('account.usernameLabel')}</dt>
          <dd>{user.username}</dd>
          <dt>{t('account.emailLabel')}</dt>
          <dd>{hasEmail ? user.email : <span className="muted">{t('account.emailMissing')}</span>}</dd>
        </dl>
        {user.local && (
          <button type="button" className="btn btn-ghost btn-sm" onClick={() => navigate('/change-password')}>
            {t('account.changePassword')}
          </button>
        )}
      </section>

      <section className="card">
        <h2>{t('account.notifyHeading')}</h2>
        {!mailAvailable ? (
          <p className="muted">{t('account.notifyUnavailable')}</p>
        ) : (
          <>
            {message && <Alert kind={message.kind}>{message.text}</Alert>}
            {!hasEmail && <Alert kind="info">{t('account.notifyNoEmail')}</Alert>}
            <label className="checkbox-field">
              <input
                type="checkbox"
                checked={user.notifyEmail}
                disabled={busy || !hasEmail}
                onChange={(e) => void toggle(e.target.checked)}
              />
              {t('account.notifyLabel')}
            </label>
            <p className="field-hint">{t('account.notifyHint')}</p>
          </>
        )}
      </section>
    </div>
  );
}
