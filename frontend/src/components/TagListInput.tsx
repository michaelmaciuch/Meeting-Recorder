import { useEffect, useState } from 'react';
import { useAppDispatch, useAppSelector } from '../store/hooks';
import { fetchTagCounts } from '../store/recordingsSlice';
import { useI18n } from '../i18n';

/** Grenzen wie auf dem Server (RecordingTag.MAX_LENGTH, MAX_TAGS_PER_RECORDING). */
const MAX_TAG_LENGTH = 40;
const MAX_TAGS = 20;

interface TagListInputProps {
  id?: string;
  value: string[];
  disabled?: boolean;
  onChange: (tags: string[]) => void;
}

/**
 * Schlagworte als Liste erfassen, ohne sie sofort zu speichern – für Formulare
 * wie Bot-Vorlage und Bot-Start (Issue #36): Die Schlagworte landen erst beim
 * Speichern im Formular und später automatisch an jeder Aufnahme. Bereits
 * vergebene Schlagworte dienen wie im {@link TagEditor} als Vorschläge.
 */
export default function TagListInput({ id, value, disabled = false, onChange }: TagListInputProps) {
  const { t } = useI18n();
  const dispatch = useAppDispatch();
  const known = useAppSelector((s) => s.recordings.tags);
  const [input, setInput] = useState('');

  useEffect(() => {
    if (known.length === 0) void dispatch(fetchTagCounts());
  }, [dispatch, known.length]);

  const add = () => {
    const name = input.trim().replace(/\s+/g, ' ').slice(0, MAX_TAG_LENGTH);
    if (!name) return;
    // Doppelte ohne Rücksicht auf Groß-/Kleinschreibung übergehen, wie der Server
    if (!value.some((tag) => tag.toLowerCase() === name.toLowerCase()) && value.length < MAX_TAGS) {
      onChange([...value, name]);
    }
    setInput('');
  };

  return (
    <div className="tag-editor">
      {value.map((tag) => (
        <span key={tag} className="tag-pill tag-pill-static">
          {tag}
          <button
            type="button"
            className="tag-remove"
            aria-label={t('tags.removeLabel', { tag })}
            title={t('tags.remove')}
            disabled={disabled}
            onClick={() => onChange(value.filter((other) => other !== tag))}
          >
            ×
          </button>
        </span>
      ))}
      <input
        id={id}
        type="text"
        className="tag-input"
        list="known-tags-form"
        maxLength={MAX_TAG_LENGTH}
        placeholder={t('tags.addPlaceholder')}
        value={input}
        disabled={disabled || value.length >= MAX_TAGS}
        onChange={(e) => setInput(e.target.value)}
        // Enter fügt hinzu, statt das umgebende Formular abzuschicken
        onKeyDown={(e) => {
          if (e.key === 'Enter' || e.key === ',') {
            e.preventDefault();
            add();
          }
        }}
        // Was noch im Feld steht, beim Verlassen übernehmen – sonst ginge es
        // beim Speichern stillschweigend verloren
        onBlur={add}
      />
      <datalist id="known-tags-form">
        {known.map((tag) => (
          <option key={tag.name} value={tag.name} />
        ))}
      </datalist>
    </div>
  );
}
