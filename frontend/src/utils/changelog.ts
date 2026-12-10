/**
 * Changelog-Aufbereitung für den Info-Dialog. Quelle sind CHANGELOG.md /
 * CHANGELOG.en.md im Repo-Root – dieselben Dateien wie auf GitHub.
 */

/**
 * Die Hauptüberschrift steht schon im Dialog, und der Verweis auf die andere
 * Sprachfassung ist ein relativer GitHub-Link, der in der App ins Leere führt.
 */
export function prepareChangelog(markdown: string): string {
  return markdown
    .replace(/^# .*\n+/, '')
    .replace(/^\*(English version|Deutsche Fassung):.*\n+/m, '');
}

/** Versionsnummern der Abschnitte („## 1.5.0 – …“), neueste zuerst. */
export function changelogVersions(markdown: string): string[] {
  return [...markdown.matchAll(/^## (\d+\.\d+\.\d+)\b/gm)].map((m) => m[1]);
}
