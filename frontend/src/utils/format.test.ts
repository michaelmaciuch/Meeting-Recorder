import { describe, expect, it } from 'vitest';
import { formatBytes, formatDuration, formatShortDuration, formatTimestamp } from './format';

describe('format', () => {
  it('formats durations', () => {
    expect(formatDuration(null)).toBe('–');
    expect(formatDuration(65_000)).toBe('1:05 min');
    expect(formatDuration(3_725_000)).toBe('1:02 h');
  });

  it('keeps short durations in seconds', () => {
    expect(formatShortDuration(400)).toBe('<1 s');
    expect(formatShortDuration(7_200)).toBe('7 s');
    expect(formatShortDuration(90_000)).toBe('1:30 min');
  });

  it('formats transcript timestamps', () => {
    expect(formatTimestamp(65)).toBe('01:05');
    expect(formatTimestamp(3_661)).toBe('1:01:01');
  });

  it('formats sizes', () => {
    expect(formatBytes(512)).toBe('512 B');
    expect(formatBytes(1024)).toMatch(/^1(\.0)? KB$/);
    expect(formatBytes(5 * 1024 * 1024)).toMatch(/^5(\.0)? MB$/);
  });
});
