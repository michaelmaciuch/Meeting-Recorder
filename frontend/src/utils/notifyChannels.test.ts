import { describe, expect, it } from 'vitest';
import { availableChannels } from './notifyChannels';

describe('availableChannels', () => {
  it('offers everything when mail and webhooks are available', () => {
    expect(availableChannels('email', true, true)).toEqual(['email', 'webhook', 'both', 'none']);
  });

  it('offers only mail and none without webhooks', () => {
    expect(availableChannels('email', true, false)).toEqual(['email', 'none']);
  });

  it('offers only webhook and none without mail', () => {
    expect(availableChannels('none', false, true)).toEqual(['webhook', 'none']);
  });

  it('keeps a choice the server no longer offers visible', () => {
    expect(availableChannels('both', true, false)).toEqual(['email', 'both', 'none']);
  });
});
