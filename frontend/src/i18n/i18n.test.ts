import { afterEach, describe, expect, it } from 'vitest';
import { de } from './de';
import { en } from './en';
import { setLanguage, translate, translateAll } from './index';

/** Alle Blattpfade samt Text, damit die Wörterbücher vergleichbar sind. */
function leaves(node: unknown, prefix = ''): Map<string, string> {
  const out = new Map<string, string>();
  if (typeof node === 'string') {
    out.set(prefix, node);
    return out;
  }
  for (const [key, value] of Object.entries(node as Record<string, unknown>)) {
    for (const [path, text] of leaves(value, prefix ? `${prefix}.${key}` : key)) out.set(path, text);
  }
  return out;
}

const placeholders = (text: string) => [...text.matchAll(/\{\{(\w+)\}\}/g)].map((m) => m[1]).sort();

describe('dictionaries', () => {
  const deLeaves = leaves(de);
  const enLeaves = leaves(en);

  it('have the same keys', () => {
    expect([...enLeaves.keys()].sort()).toEqual([...deLeaves.keys()].sort());
  });

  it('use the same placeholders per key', () => {
    const mismatches = [...deLeaves]
      .filter(([key, text]) => {
        const other = enLeaves.get(key);
        return other !== undefined && placeholders(other).join() !== placeholders(text).join();
      })
      .map(([key]) => key);
    expect(mismatches).toEqual([]);
  });
});

describe('translate', () => {
  afterEach(() => setLanguage('de', false));

  it('fills placeholders and keeps unknown ones visible', () => {
    expect(translate('about.version', { version: '1.2.3' })).toBe('Version 1.2.3');
    expect(translate('about.version')).toBe('Version {{version}}');
    expect(translate('about.version', {})).toBe('Version {{version}}');
  });

  it('follows the current language', () => {
    setLanguage('en', false);
    expect(translate('about.tabChangelog')).toBe('Changes');
    setLanguage('de', false);
    expect(translate('about.tabChangelog')).toBe('Änderungen');
  });

  it('returns a key in all languages', () => {
    expect(translateAll('about.tabAbout')).toEqual(['Über', 'About']);
  });
});
