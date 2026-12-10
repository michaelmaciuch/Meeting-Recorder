/**
 * Kleine Strich-Icons für gängige Aktionen (Issue #37): Knöpfe sollen auf einen
 * Blick erkennbar sein – „Teilen" mit dem üblichen Teilen-Symbol, „Löschen" mit
 * dem Papierkorb usw. Bewusst ohne Icon-Bibliothek: eine Handvoll SVG-Pfade
 * reicht, und das Bundle bleibt klein.
 *
 * Die Icons sind dekorativ (aria-hidden) – die Beschriftung steht daneben. Wo
 * ein Knopf nur ein Icon zeigt, braucht er ein eigenes `aria-label`/`title`.
 */

export type IconName =
  | 'share'
  | 'trash'
  | 'edit'
  | 'download'
  | 'copy'
  | 'refresh'
  | 'leave'
  | 'check'
  | 'plus'
  | 'play'
  | 'stop'
  | 'link'
  | 'tag'
  | 'info'
  | 'logout'
  | 'screen'
  | 'upload';

const PATHS: Record<IconName, JSX.Element> = {
  // Drei verbundene Punkte – das verbreitete Teilen-Symbol
  share: (
    <>
      <circle cx="18" cy="5" r="3" />
      <circle cx="6" cy="12" r="3" />
      <circle cx="18" cy="19" r="3" />
      <path d="M8.6 10.5l6.8-4M8.6 13.5l6.8 4" />
    </>
  ),
  trash: (
    <>
      <path d="M3 6h18" />
      <path d="M8 6V4h8v2" />
      <path d="M6 6l1 14h10l1-14" />
      <path d="M10 11v5M14 11v5" />
    </>
  ),
  edit: (
    <>
      <path d="M4 20h4L19 9l-4-4L4 16v4z" />
      <path d="M13.5 6.5l4 4" />
    </>
  ),
  download: (
    <>
      <path d="M12 4v11" />
      <path d="M7 10l5 5 5-5" />
      <path d="M4 19h16" />
    </>
  ),
  copy: (
    <>
      <rect x="9" y="9" width="11" height="11" rx="2" />
      <path d="M5 15V6a2 2 0 0 1 2-2h8" />
    </>
  ),
  refresh: (
    <>
      <path d="M20 12a8 8 0 1 1-2.3-5.7" />
      <path d="M20 4v5h-5" />
    </>
  ),
  // Tür mit Pfeil nach draußen: „aus meiner Liste entfernen"
  leave: (
    <>
      <path d="M10 4H5v16h5" />
      <path d="M14 8l4 4-4 4" />
      <path d="M18 12H9" />
    </>
  ),
  check: <path d="M5 12.5l4.5 4.5L19 7" />,
  plus: <path d="M12 5v14M5 12h14" />,
  play: <path d="M7 5l12 7-12 7V5z" />,
  stop: <rect x="6" y="6" width="12" height="12" rx="1.5" />,
  link: (
    <>
      <path d="M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1" />
      <path d="M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1" />
    </>
  ),
  tag: (
    <>
      <path d="M3 12V4h8l10 10-8 8L3 12z" />
      <circle cx="7.5" cy="8.5" r="1.2" />
    </>
  ),
  // Kreis mit „i“ – Info-Dialog
  info: (
    <>
      <circle cx="12" cy="12" r="9" />
      <path d="M12 11v5" />
      <path d="M12 7.5h.01" />
    </>
  ),
  // Pfeil aus dem Rahmen heraus – Abmelden
  logout: (
    <>
      <path d="M9 20H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1h4" />
      <path d="M16 16l4-4-4-4" />
      <path d="M20 12H10" />
    </>
  ),
  // Monitor mit Aufnahmepunkt – Bildschirm aufnehmen
  screen: (
    <>
      <rect x="3" y="4" width="18" height="12" rx="2" />
      <path d="M8 20h8M12 16v4" />
      <circle cx="12" cy="10" r="2" fill="currentColor" />
    </>
  ),
  // Pfeil nach oben auf eine Ablage – Datei hochladen
  upload: (
    <>
      <path d="M12 15V4" />
      <path d="M7 9l5-5 5 5" />
      <path d="M4 19h16" />
    </>
  ),
};

export default function Icon({ name, className }: { name: IconName; className?: string }) {
  return (
    <svg
      className={`icon${className ? ` ${className}` : ''}`}
      viewBox="0 0 24 24"
      width="1em"
      height="1em"
      fill="none"
      stroke="currentColor"
      strokeWidth={2}
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      focusable="false"
    >
      {PATHS[name]}
    </svg>
  );
}
