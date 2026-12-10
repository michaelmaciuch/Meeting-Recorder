import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAppDispatch, useAppSelector } from '../store/hooks';
import { saveNotifications } from '../store/authSlice';
import Alert from '../components/Alert';
import { api, errorMessage } from '../api/client';
import { useI18n } from '../i18n';
import type { TranslationKey } from '../i18n';
import type { NotifyChannel, WebhookFormat, WebhookView } from '../types';
import { availableChannels } from '../utils/notifyChannels';

type Message = { kind: 'success' | 'error'; text: string } | null;

const CHANNEL_LABELS: Record<NotifyChannel, TranslationKey> = {
  email: 'account.channelEmail',
  webhook: 'account.channelWebhook',
  both: 'account.channelBoth',
  none: 'account.channelNone',
};

const FORMAT_LABELS: Record<WebhookFormat, TranslationKey> = {
  json: 'account.webhookFormatJson',
  mattermost: 'account.webhookFormatMattermost',
  teams: 'account.webhookFormatTeams',
};

/**
 * Eigenes Konto: Angaben aus der Anmeldung, die Wahl des Benachrichtigungskanals
 * (#42) und das eigene Webhook-Ziel (#40). Eine Glocke oder Liste in der App
 * gibt es bewusst nicht.
 */
export default function AccountPage() {
  const { t } = useI18n();
  const dispatch = useAppDispatch();
  const navigate = useNavigate();
  const user = useAppSelector((s) => s.auth.user);
  const mailAvailable = useAppSelector((s) => s.features.mailNotifications);
  const webhookAvailable = useAppSelector((s) => s.features.webhookNotifications);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<Message>(null);

  const [webhook, setWebhook] = useState<WebhookView | null>(null);
  const [url, setUrl] = useState('');
  const [format, setFormat] = useState<WebhookFormat>('json');
  const [secret, setSecret] = useState('');
  const [webhookBusy, setWebhookBusy] = useState(false);
  const [webhookMessage, setWebhookMessage] = useState<Message>(null);

  useEffect(() => {
    if (!webhookAvailable) return;
    api<WebhookView>('/api/users/me/webhook')
      .then((view) => {
        setWebhook(view);
        setUrl(view.url ?? '');
        setFormat(view.format);
      })
      .catch((e) => setWebhookMessage({ kind: 'error', text: errorMessage(e) }));
  }, [webhookAvailable]);

  if (!user) return null;
  const hasEmail = !!user.email && user.email.trim() !== '';
  const channel = user.notifyChannel ?? (user.notifyEmail ? 'email' : 'none');

  const channels = availableChannels(channel, mailAvailable, webhookAvailable);

  const chooseChannel = async (next: NotifyChannel) => {
    setBusy(true);
    setMessage(null);
    try {
      await dispatch(saveNotifications(next)).unwrap();
      setMessage({ kind: 'success', text: t('account.channelSaved') });
    } catch (e) {
      setMessage({ kind: 'error', text: errorMessage(e) });
    } finally {
      setBusy(false);
    }
  };

  const saveWebhook = async (body: { url: string; format: WebhookFormat; secret: string | null }) => {
    setWebhookBusy(true);
    setWebhookMessage(null);
    try {
      const view = await api<WebhookView>('/api/users/me/webhook', { method: 'PUT', body });
      setWebhook(view);
      setUrl(view.url ?? '');
      setFormat(view.format);
      setSecret('');
      setWebhookMessage({
        kind: 'success',
        text: t(view.url ? 'account.webhookSaved' : 'account.webhookRemoved'),
      });
    } catch (e) {
      setWebhookMessage({ kind: 'error', text: errorMessage(e) });
    } finally {
      setWebhookBusy(false);
    }
  };

  const testWebhook = async () => {
    setWebhookBusy(true);
    setWebhookMessage(null);
    try {
      const result = await api<{ success: boolean; message: string }>('/api/users/me/webhook/test', {
        method: 'POST',
      });
      setWebhookMessage({ kind: result.success ? 'success' : 'error', text: result.message });
    } catch (e) {
      setWebhookMessage({ kind: 'error', text: errorMessage(e) });
    } finally {
      setWebhookBusy(false);
    }
  };

  const webhookDirty = webhook !== null && ((webhook.url ?? '') !== url.trim() || webhook.format !== format || secret !== '');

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
        {!mailAvailable && !webhookAvailable ? (
          <p className="muted">{t('account.notifyUnavailable')}</p>
        ) : (
          <>
            {message && <Alert kind={message.kind}>{message.text}</Alert>}
            {(channel === 'email' || channel === 'both') && !hasEmail && (
              <Alert kind="info">{t('account.notifyNoEmail')}</Alert>
            )}
            <fieldset className="account-channels" disabled={busy}>
              <legend>{t('account.channelLabel')}</legend>
              {channels.map((c) => (
                <label key={c} className="checkbox-field">
                  <input
                    type="radio"
                    name="notify-channel"
                    value={c}
                    checked={channel === c}
                    onChange={() => void chooseChannel(c)}
                  />
                  {t(CHANNEL_LABELS[c])}
                </label>
              ))}
            </fieldset>
            <p className="field-hint">{t('account.notifyHint')}</p>
          </>
        )}
      </section>

      {webhookAvailable && (
        <section className="card">
          <h2>{t('account.webhookHeading')}</h2>
          <p className="field-hint">{t('account.webhookIntro')}</p>
          {webhookMessage && <Alert kind={webhookMessage.kind}>{webhookMessage.text}</Alert>}
          {(channel === 'webhook' || channel === 'both') && webhook !== null && !webhook.url && (
            <Alert kind="info">{t('account.webhookMissing')}</Alert>
          )}
          <form
            onSubmit={(e) => {
              e.preventDefault();
              void saveWebhook({ url: url.trim(), format, secret: secret === '' ? null : secret });
            }}
          >
            <div className="form-field">
              <label htmlFor="webhook-url">{t('account.webhookUrlLabel')}</label>
              <input
                id="webhook-url"
                type="url"
                value={url}
                placeholder="https://chat.example.org/hooks/…"
                onChange={(e) => setUrl(e.target.value)}
                disabled={webhookBusy}
              />
            </div>
            <div className="form-field">
              <label htmlFor="webhook-format">{t('account.webhookFormatLabel')}</label>
              <select
                id="webhook-format"
                value={format}
                onChange={(e) => setFormat(e.target.value as WebhookFormat)}
                disabled={webhookBusy}
              >
                {(Object.keys(FORMAT_LABELS) as WebhookFormat[]).map((f) => (
                  <option key={f} value={f}>
                    {t(FORMAT_LABELS[f])}
                  </option>
                ))}
              </select>
            </div>
            <div className="form-field">
              <label htmlFor="webhook-secret">{t('account.webhookSecretLabel')}</label>
              <input
                id="webhook-secret"
                type="password"
                autoComplete="new-password"
                value={secret}
                placeholder={webhook?.secretSet ? t('account.webhookSecretKeep') : ''}
                onChange={(e) => setSecret(e.target.value)}
                disabled={webhookBusy}
              />
              <span className="field-hint">{t('account.webhookSecretHint')}</span>
            </div>
            <div className="account-actions">
              <button type="submit" className="btn btn-primary btn-sm" disabled={webhookBusy || !webhookDirty}>
                {t('account.webhookSave')}
              </button>
              <button
                type="button"
                className="btn btn-ghost btn-sm"
                disabled={webhookBusy || !webhook?.url || webhookDirty}
                onClick={() => void testWebhook()}
              >
                {t('account.webhookTest')}
              </button>
              {webhook?.secretSet && (
                <button
                  type="button"
                  className="btn btn-ghost btn-sm"
                  disabled={webhookBusy}
                  onClick={() => void saveWebhook({ url: webhook.url ?? '', format: webhook.format, secret: '' })}
                >
                  {t('account.webhookSecretRemove')}
                </button>
              )}
              {webhook?.url && (
                <button
                  type="button"
                  className="btn btn-ghost btn-sm"
                  disabled={webhookBusy}
                  onClick={() => void saveWebhook({ url: '', format: 'json', secret: '' })}
                >
                  {t('account.webhookRemove')}
                </button>
              )}
            </div>
          </form>
        </section>
      )}
    </div>
  );
}
