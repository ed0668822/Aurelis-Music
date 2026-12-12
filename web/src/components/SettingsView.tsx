import React from 'react';
import { Upload, Download, CopyCheck, Clock } from 'lucide-react';
import { Track } from '../data/library';

export interface AppPreferences {
  theme: 'dark' | 'amoled' | 'light';
  liquidGlass: boolean;
  crossfadeSec: number;
  automixEnabled: boolean;
  automixMode: 'efficient' | 'balanced' | 'performance';
  skipSilence: boolean;
  sleepTimerMin: number | null;
}

interface SettingsViewProps {
  prefs: AppPreferences;
  onChange: (next: AppPreferences) => void;
  tracks: Track[];
  onImportFiles: (files: FileList | null) => void;
  onExportBackup: () => void;
}

export const SettingsView: React.FC<SettingsViewProps> = ({
  prefs,
  onChange,
  tracks,
  onImportFiles,
  onExportBackup,
}) => {
  // Real duplicate scan matching DuplicateMatcher.kt concept (normalized title + artist)
  const seen = new Map<string, Track[]>();
  tracks.forEach((t) => {
    const key = `${t.title.trim().toLowerCase()}::${t.artist.trim().toLowerCase()}`;
    const list = seen.get(key) ?? [];
    list.push(t);
    seen.set(key, list);
  });
  const duplicateGroups = Array.from(seen.values()).filter((g) => g.length > 1);

  return (
    <div className="max-w-3xl mx-auto space-y-8 pb-10">
      <div className="border-b border-black/10 dark:border-white/10 pb-5">
        <h1 className="text-3xl font-extrabold tracking-tight text-black dark:text-white">
          Settings
        </h1>
        <p className="text-sm text-[#6E6E73] dark:text-[#98989F] mt-1">
          Appearance, playback blending, sleep timer, and local library tools.
        </p>
      </div>

      {/* Appearance */}
      <section className="space-y-3">
        <h2 className="text-xs font-semibold text-[#6E6E73] dark:text-[#98989F]">
          Appearance
        </h2>
        <div className="rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] divide-y divide-black/10 dark:divide-white/10">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 px-5 py-4">
            <div>
              <div className="text-sm font-semibold">Theme</div>
              <div className="text-xs text-[#6E6E73] dark:text-[#98989F]">
                Switch between Dark, true-black AMOLED, and Light surfaces.
              </div>
            </div>
            <div className="inline-flex p-1 rounded-xl bg-black/5 dark:bg-white/10 shrink-0">
              {(['dark', 'amoled', 'light'] as const).map((t) => (
                <button
                  key={t}
                  type="button"
                  onClick={() => onChange({ ...prefs, theme: t })}
                  className={`px-3 py-1 text-xs font-semibold rounded-lg capitalize transition-colors ${
                    prefs.theme === t
                      ? 'bg-white dark:bg-[#2C2C2E] text-black dark:text-white shadow-sm'
                      : 'text-[#6E6E73] dark:text-[#98989F]'
                  }`}
                >
                  {t === 'amoled' ? 'AMOLED' : t}
                </button>
              ))}
            </div>
          </div>

          <div className="flex items-center justify-between gap-4 px-5 py-4">
            <div>
              <div className="text-sm font-semibold">Liquid Glass Navigation</div>
              <div className="text-xs text-[#6E6E73] dark:text-[#98989F]">
                Translucent refracting backdrop on the floating playback bar.
              </div>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={prefs.liquidGlass}
              aria-label="Toggle Liquid Glass"
              onClick={() => onChange({ ...prefs, liquidGlass: !prefs.liquidGlass })}
              className={`relative w-12 h-7 rounded-full shrink-0 transition-colors ${
                prefs.liquidGlass ? 'bg-[#34C759]' : 'bg-black/15 dark:bg-white/20'
              }`}
            >
              <span
                className={`block w-5.5 h-5.5 rounded-full bg-white shadow-sm transform transition-transform ${
                  prefs.liquidGlass ? 'translate-x-5.5' : 'translate-x-0.5'
                }`}
              />
            </button>
          </div>
        </div>
      </section>

      {/* Playback & AutoMix */}
      <section className="space-y-3">
        <h2 className="text-xs font-semibold text-[#6E6E73] dark:text-[#98989F]">
          Playback &amp; AutoMix
        </h2>
        <div className="rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] divide-y divide-black/10 dark:divide-white/10">
          <div className="flex items-center justify-between gap-4 px-5 py-4">
            <div>
              <div className="text-sm font-semibold">AutoMix (Beta)</div>
              <div className="text-xs text-[#6E6E73] dark:text-[#98989F]">
                Analyzes BPM and harmonic key to seamlessly blend consecutive tracks.
              </div>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={prefs.automixEnabled}
              aria-label="Toggle AutoMix"
              onClick={() => onChange({ ...prefs, automixEnabled: !prefs.automixEnabled })}
              className={`relative w-12 h-7 rounded-full shrink-0 transition-colors ${
                prefs.automixEnabled ? 'bg-[#34C759]' : 'bg-black/15 dark:bg-white/20'
              }`}
            >
              <span
                className={`block w-5.5 h-5.5 rounded-full bg-white shadow-sm transform transition-transform ${
                  prefs.automixEnabled ? 'translate-x-5.5' : 'translate-x-0.5'
                }`}
              />
            </button>
          </div>

          <div className="px-5 py-4 space-y-2.5">
            <div className="flex items-center justify-between">
              <div className="text-sm font-semibold">AutoMix Performance</div>
              <span className="text-xs font-mono text-[#6E6E73] dark:text-[#98989F] capitalize">
                {prefs.automixMode}
              </span>
            </div>
            <div className="grid grid-cols-3 gap-2">
              {(
                [
                  ['efficient', 'Efficient', '1 thread · lowest heat'],
                  ['balanced', 'Balanced', '2 threads · recommended'],
                  ['performance', 'Performance', '4 threads · fastest'],
                ] as const
              ).map(([id, title, sub]) => (
                <button
                  key={id}
                  type="button"
                  onClick={() => onChange({ ...prefs, automixMode: id })}
                  className={`p-3 rounded-xl border text-left transition-colors ${
                    prefs.automixMode === id
                      ? 'border-[#FA2D48] bg-[#FA2D48]/10'
                      : 'border-black/10 dark:border-white/10 hover:bg-black/5 dark:hover:bg-white/5'
                  }`}
                >
                  <div className="text-xs font-semibold">{title}</div>
                  <div className="text-[11px] text-[#6E6E73] dark:text-[#98989F] mt-0.5">
                    {sub}
                  </div>
                </button>
              ))}
            </div>
          </div>

          <div className="px-5 py-4 space-y-2">
            <div className="flex items-center justify-between">
              <div>
                <div className="text-sm font-semibold">Crossfade</div>
                <div className="text-xs text-[#6E6E73] dark:text-[#98989F]">
                  Blends one track into the next at track boundaries.
                </div>
              </div>
              <span className="text-xs font-mono tabular-nums font-semibold">
                {prefs.crossfadeSec === 0 ? 'Off' : `${prefs.crossfadeSec}s`}
              </span>
            </div>
            <input
              type="range"
              min={0}
              max={12}
              step={2}
              value={prefs.crossfadeSec}
              aria-label="Crossfade duration in seconds"
              onChange={(e) =>
                onChange({ ...prefs, crossfadeSec: parseInt(e.target.value, 10) })
              }
              className="aurelis-range w-full text-[#FA2D48] bg-black/15 dark:bg-white/20 h-1 rounded-full"
            />
          </div>

          <div className="flex items-center justify-between gap-4 px-5 py-4">
            <div>
              <div className="text-sm font-semibold">Skip Silence</div>
              <div className="text-xs text-[#6E6E73] dark:text-[#98989F]">
                Trim quiet gaps longer than one second between tracks.
              </div>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={prefs.skipSilence}
              aria-label="Toggle Skip Silence"
              onClick={() => onChange({ ...prefs, skipSilence: !prefs.skipSilence })}
              className={`relative w-12 h-7 rounded-full shrink-0 transition-colors ${
                prefs.skipSilence ? 'bg-[#34C759]' : 'bg-black/15 dark:bg-white/20'
              }`}
            >
              <span
                className={`block w-5.5 h-5.5 rounded-full bg-white shadow-sm transform transition-transform ${
                  prefs.skipSilence ? 'translate-x-5.5' : 'translate-x-0.5'
                }`}
              />
            </button>
          </div>

          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 px-5 py-4">
            <div className="flex items-center gap-2.5">
              <Clock className="w-4 h-4 text-[#6E6E73] dark:text-[#98989F]" />
              <div>
                <div className="text-sm font-semibold">Sleep Timer</div>
                <div className="text-xs text-[#6E6E73] dark:text-[#98989F]">
                  Automatically pauses playback after the selected duration.
                </div>
              </div>
            </div>
            <div className="flex items-center gap-1.5 flex-wrap">
              {[null, 15, 30, 45, 60].map((min) => (
                <button
                  key={String(min)}
                  type="button"
                  onClick={() => onChange({ ...prefs, sleepTimerMin: min })}
                  className={`px-2.5 py-1 text-xs font-mono tabular-nums font-semibold rounded-lg border transition-colors ${
                    prefs.sleepTimerMin === min
                      ? 'bg-[#FA2D48] border-[#FA2D48] text-white'
                      : 'border-black/10 dark:border-white/12 hover:bg-black/5 dark:hover:bg-white/10'
                  }`}
                >
                  {min === null ? 'Off' : `${min}m`}
                </button>
              ))}
            </div>
          </div>
        </div>
      </section>

      {/* Local Library & Backup */}
      <section className="space-y-3">
        <h2 className="text-xs font-semibold text-[#6E6E73] dark:text-[#98989F]">
          Library &amp; Data
        </h2>
        <div className="rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] divide-y divide-black/10 dark:divide-white/10">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 px-5 py-4">
            <div>
              <div className="text-sm font-semibold">Import Local Audio Files</div>
              <div className="text-xs text-[#6E6E73] dark:text-[#98989F]">
                Add FLAC, MP3, WAV, M4A, or OGG files directly from your computer.
              </div>
            </div>
            <label className="inline-flex items-center gap-2 px-4 py-2 rounded-xl bg-black dark:bg-white text-white dark:text-black text-xs font-semibold cursor-pointer hover:opacity-90 transition-opacity whitespace-nowrap shrink-0">
              <Upload className="w-3.5 h-3.5" />
              Choose Files
              <input
                type="file"
                accept="audio/*"
                multiple
                className="hidden"
                onChange={(e) => {
                  onImportFiles(e.target.files);
                  e.target.value = '';
                }}
              />
            </label>
          </div>

          <div className="flex items-center justify-between gap-4 px-5 py-4">
            <div className="flex items-center gap-2.5">
              <CopyCheck className="w-4 h-4 text-[#6E6E73] dark:text-[#98989F]" />
              <div>
                <div className="text-sm font-semibold">Duplicate Song Check</div>
                <div className="text-xs text-[#6E6E73] dark:text-[#98989F]">
                  {duplicateGroups.length === 0
                    ? `Scanned ${tracks.length} tracks · no duplicate songs detected.`
                    : `Found ${duplicateGroups.length} duplicate group(s) across ${tracks.length} tracks.`}
                </div>
              </div>
            </div>
          </div>

          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 px-5 py-4">
            <div>
              <div className="text-sm font-semibold">Export Data</div>
              <div className="text-xs text-[#6E6E73] dark:text-[#98989F]">
                Download your settings, playlists, and EQ presets as a single JSON file.
              </div>
            </div>
            <button
              type="button"
              onClick={onExportBackup}
              className="inline-flex items-center gap-2 px-4 py-2 rounded-xl border border-black/15 dark:border-white/15 text-xs font-semibold hover:bg-black/5 dark:hover:bg-white/10 transition-colors whitespace-nowrap shrink-0"
            >
              <Download className="w-3.5 h-3.5" />
              Export JSON
            </button>
          </div>
        </div>
      </section>
    </div>
  );
};
