import type { NotifyChannel } from '../types';

const ALL: NotifyChannel[] = ['email', 'webhook', 'both', 'none'];

/**
 * Kanäle, die die Konto-Seite anbietet (#42): nur, was der Server kann – die
 * aktuelle Wahl und „keins“ bleiben immer sichtbar, damit niemand in einer
 * Wahl festhängt, die der Admin inzwischen abgeschaltet hat.
 */
export function availableChannels(
  current: NotifyChannel,
  mailAvailable: boolean,
  webhookAvailable: boolean,
): NotifyChannel[] {
  return ALL.filter((c) => {
    if (c === current || c === 'none') return true;
    if (c === 'email') return mailAvailable;
    if (c === 'webhook') return webhookAvailable;
    return mailAvailable && webhookAvailable;
  });
}
