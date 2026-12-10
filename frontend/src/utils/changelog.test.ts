import { describe, expect, it } from 'vitest';
import { changelogVersions, prepareChangelog } from './changelog';
import changelogDe from '../../../CHANGELOG.md?raw';
import changelogEn from '../../../CHANGELOG.en.md?raw';
import pkg from '../../package.json';

describe('prepareChangelog', () => {
  it('removes the main heading and the link to the other language', () => {
    const out = prepareChangelog('# Changelog\n\nIntro\n\n*English version: [x](x.md)*\n\n## 1.0.0\n');
    expect(out).toBe('Intro\n\n## 1.0.0\n');
  });
});

describe('CHANGELOG files', () => {
  // Wächter für Releases: Wer die Version hochzählt, muss das Changelog ergänzen.
  it('have a section for the current version at the top', () => {
    expect(changelogVersions(changelogDe)[0]).toBe(pkg.version);
    expect(changelogVersions(changelogEn)[0]).toBe(pkg.version);
  });

  it('list the same versions in German and English', () => {
    expect(changelogVersions(changelogEn)).toEqual(changelogVersions(changelogDe));
  });
});
