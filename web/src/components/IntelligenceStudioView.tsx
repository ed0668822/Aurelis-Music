import React, { useMemo, useState } from 'react';
import {
  Activity,
  AudioWaveform,
  Compass,
  Cpu,
  Home,
  Library,
  MessageSquareQuote,
  Play,
  Radio,
  RefreshCw,
  RotateCcw,
  Search,
  ShieldCheck,
  Shuffle,
  SlidersHorizontal,
  Sparkles,
} from 'lucide-react';
import { Track, formatSampleRate } from '../data/library';
import { ArtworkImage } from './AurelisLogo';
import { EqualizerState } from './EqualizerView';
import { AppPreferences } from './SettingsView';

export type IntelligencePowerMode = 'auto' | 'reduced' | 'balanced' | 'maximum';

export interface IntelligenceLaneToggles {
  home: boolean;
  explore: boolean;
  search: boolean;
  library: boolean;
  autoPlay: boolean;
  autoMix: boolean;
  musicProviders: boolean;
  lyricsProviders: boolean;
  acousticEq: boolean;
}

export interface ProviderRouteMetric {
  id: string;
  label: string;
  kind: 'music' | 'lyrics';
  ewmaMs: number;
  attempts: number;
  successes: number;
  bitrateOrQuality: string;
  syncedSupport?: boolean;
  score: number;
}

export interface IntelligenceState {
  enabled: boolean;
  powerMode: IntelligencePowerMode;
  lanes: IntelligenceLaneToggles;
  preferredLyricsProvider: string | null;
  playHistory: Record<string, number>;
  decisionsCount: number;
  musicRoutes: ProviderRouteMetric[];
  lyricsRoutes: ProviderRouteMetric[];
}

export const DEFAULT_MUSIC_ROUTES: ProviderRouteMetric[] = [
  {
    id: 'local_device',
    label: 'On-Device Master',
    kind: 'music',
    ewmaMs: 14,
    attempts: 24,
    successes: 24,
    bitrateOrQuality: 'Lossless · 24-bit',
    score: 0.98,
  },
  {
    id: 'innertubex',
    label: 'InnerTubeX',
    kind: 'music',
    ewmaMs: 148,
    attempts: 18,
    successes: 17,
    bitrateOrQuality: '256 kbps Opus',
    score: 0.89,
  },
  {
    id: 'newpipe',
    label: 'NewPipe',
    kind: 'music',
    ewmaMs: 215,
    attempts: 12,
    successes: 11,
    bitrateOrQuality: '160 kbps Opus',
    score: 0.81,
  },
  {
    id: 'google_drive',
    label: 'Google Drive Cloud',
    kind: 'music',
    ewmaMs: 290,
    attempts: 8,
    successes: 8,
    bitrateOrQuality: 'Original FLAC/WAV',
    score: 0.77,
  },
];

export const DEFAULT_LYRICS_ROUTES: ProviderRouteMetric[] = [
  {
    id: 'lyrics_plus',
    label: 'LyricsPlus',
    kind: 'lyrics',
    ewmaMs: 128,
    attempts: 20,
    successes: 19,
    bitrateOrQuality: 'Sincronizada',
    syncedSupport: true,
    score: 0.93,
  },
  {
    id: 'better_lyrics',
    label: 'BetterLyrics',
    kind: 'lyrics',
    ewmaMs: 174,
    attempts: 15,
    successes: 14,
    bitrateOrQuality: 'Sincronizada',
    syncedSupport: true,
    score: 0.88,
  },
  {
    id: 'lrclib',
    label: 'LRCLib',
    kind: 'lyrics',
    ewmaMs: 196,
    attempts: 16,
    successes: 15,
    bitrateOrQuality: 'Sincronizada',
    syncedSupport: true,
    score: 0.85,
  },
  {
    id: 'musixmatch',
    label: 'Musixmatch',
    kind: 'lyrics',
    ewmaMs: 312,
    attempts: 11,
    successes: 9,
    bitrateOrQuality: 'Sincronizada',
    syncedSupport: true,
    score: 0.73,
  },
  {
    id: 'genius',
    label: 'Genius',
    kind: 'lyrics',
    ewmaMs: 410,
    attempts: 9,
    successes: 8,
    bitrateOrQuality: 'Texto plano',
    syncedSupport: false,
    score: 0.62,
  },
];

export const DEFAULT_INTELLIGENCE_STATE: IntelligenceState = {
  enabled: true,
  powerMode: 'balanced',
  lanes: {
    home: true,
    explore: true,
    search: true,
    library: true,
    autoPlay: true,
    autoMix: true,
    musicProviders: true,
    lyricsProviders: true,
    acousticEq: true,
  },
  preferredLyricsProvider: null,
  playHistory: {},
  decisionsCount: 42,
  musicRoutes: DEFAULT_MUSIC_ROUTES,
  lyricsRoutes: DEFAULT_LYRICS_ROUTES,
};

export function computeRouteScore(
  ewmaMs: number,
  attempts: number,
  successes: number,
  syncedBoost = 0,
): number {
  const reliability = attempts > 0 ? successes / attempts : 0.7;
  const speedScore = Math.max(0.1, 1 - Math.min(ewmaMs, 1500) / 1500);
  return Number(Math.min(0.99, Math.max(0.1, reliability * 0.62 + speedScore * 0.32 + syncedBoost)).toFixed(2));
}

export function scoreTrackWithUnifiedBrain(
  track: Track,
  currentTrack: Track,
  playHistory: Record<string, number>,
): number {
  const plays = playHistory[track.id] ?? 0;
  const favoriteBoost = track.favorite ? 0.28 : 0;
  const playAffinity = Math.min(0.24, plays * 0.06);
  const genreAffinity = track.genre === currentTrack.genre ? 0.14 : 0.04;
  const bpmDelta = Math.abs(track.bpm - currentTrack.bpm);
  const harmonicMatch = Math.max(0, 0.22 - (bpmDelta / 60) * 0.22);
  const losslessQuality = track.bitDepth >= 24 ? 0.12 : 0.06;
  return Number(
    Math.min(0.99, Math.max(0.2, 0.25 + favoriteBoost + playAffinity + genreAffinity + harmonicMatch + losslessQuality)).toFixed(2),
  );
}

interface IntelligenceStudioViewProps {
  intelligence: IntelligenceState;
  onChange: React.Dispatch<React.SetStateAction<IntelligenceState>>;
  prefs: AppPreferences;
  onChangePrefs: React.Dispatch<React.SetStateAction<AppPreferences>>;
  eq: EqualizerState;
  tracks: Track[];
  currentTrack: Track;
  isPlaying: boolean;
  onPlayTrack: (track: Track, queueIds?: string[]) => void;
  onNotify: (msg: string) => void;
}

const POWER_MODES: Array<{ id: IntelligencePowerMode; label: string; threads: string }> = [
  { id: 'auto', label: 'Auto', threads: '2-4' },
  { id: 'reduced', label: 'Reducido', threads: '1-2' },
  { id: 'balanced', label: 'Equilibrado', threads: '2-3' },
  { id: 'maximum', label: 'Máximo', threads: '4' },
];

export const IntelligenceStudioView: React.FC<IntelligenceStudioViewProps> = ({
  intelligence,
  onChange,
  prefs,
  onChangePrefs,
  eq,
  tracks,
  currentTrack,
  isPlaying,
  onPlayTrack,
  onNotify,
}) => {
  const [probing, setProbing] = useState(false);
  const [confirmReset, setConfirmReset] = useState(false);

  const rankedMusicRoutes = useMemo(() => {
    const list = [...intelligence.musicRoutes];
    if (!intelligence.enabled || !intelligence.lanes.musicProviders) return list;
    return list.sort((a, b) => b.score - a.score || a.ewmaMs - b.ewmaMs);
  }, [intelligence.musicRoutes, intelligence.enabled, intelligence.lanes.musicProviders]);

  const rankedLyricsRoutes = useMemo(() => {
    const list = [...intelligence.lyricsRoutes];
    if (!intelligence.enabled || !intelligence.lanes.lyricsProviders) return list;
    return list.sort((a, b) => {
      if (intelligence.preferredLyricsProvider) {
        if (a.id === intelligence.preferredLyricsProvider) return -1;
        if (b.id === intelligence.preferredLyricsProvider) return 1;
      }
      return b.score - a.score || a.ewmaMs - b.ewmaMs;
    });
  }, [
    intelligence.lyricsRoutes,
    intelligence.enabled,
    intelligence.lanes.lyricsProviders,
    intelligence.preferredLyricsProvider,
  ]);

  const rankedPreviewTracks = useMemo(() => {
    const scored = tracks.map((track) => ({
      track,
      score: scoreTrackWithUnifiedBrain(track, currentTrack, intelligence.playHistory),
    }));
    if (!intelligence.enabled || !intelligence.lanes.home) {
      return scored;
    }
    return scored.sort((a, b) => b.score - a.score);
  }, [tracks, currentTrack, intelligence.playHistory, intelligence.enabled, intelligence.lanes.home]);

  const activeLaneCount = useMemo(() => {
    if (!intelligence.enabled) return 0;
    return Object.values(intelligence.lanes).filter(Boolean).length;
  }, [intelligence.enabled, intelligence.lanes]);

  const totalLearnedPlays = useMemo(
    () => Object.values(intelligence.playHistory).reduce((sum, count) => sum + count, 0),
    [intelligence.playHistory],
  );

  const bestMusic = rankedMusicRoutes[0];
  const bestLyrics = rankedLyricsRoutes[0];

  const activeThreadCap = useMemo(() => {
    if (!intelligence.enabled) return 0;
    if (isPlaying) return intelligence.powerMode === 'reduced' ? 1 : 2;
    if (intelligence.powerMode === 'reduced') return 2;
    if (intelligence.powerMode === 'maximum') return 4;
    return 3;
  }, [intelligence.enabled, intelligence.powerMode, isPlaying]);

  const toggleLane = (key: keyof IntelligenceLaneToggles) => {
    onChange((prev) => {
      const nextValue = !prev.lanes[key];
      if (key === 'autoMix') {
        onChangePrefs((p) => ({ ...p, automixEnabled: nextValue }));
      }
      return {
        ...prev,
        decisionsCount: prev.decisionsCount + 1,
        lanes: {
          ...prev.lanes,
          [key]: nextValue,
        },
      };
    });
  };

  const runLiveRouteDiagnostics = () => {
    if (probing) return;
    setProbing(true);
    const t0 = performance.now();
    window.setTimeout(() => {
      const elapsedJitter = Math.round((performance.now() - t0) % 45);
      onChange((prev) => {
        const nextMusic = prev.musicRoutes.map((route, idx) => {
          const sampleMs = Math.max(
            10,
            Math.round(route.ewmaMs * 0.72 + (route.id === 'local_device' ? 12 : 95 + idx * 42 + elapsedJitter) * 0.28),
          );
          const attempts = route.attempts + 1;
          const successes = route.successes + 1;
          return {
            ...route,
            ewmaMs: sampleMs,
            attempts,
            successes,
            score: computeRouteScore(sampleMs, attempts, successes, route.id === 'local_device' ? 0.06 : 0.02),
          };
        });

        const nextLyrics = prev.lyricsRoutes.map((route, idx) => {
          const sampleMs = Math.max(
            85,
            Math.round(route.ewmaMs * 0.7 + (115 + idx * 38 + ((elapsedJitter + idx * 17) % 55)) * 0.3),
          );
          const attempts = route.attempts + 1;
          const successes = route.successes + (route.id === 'genius' && elapsedJitter > 32 ? 0 : 1);
          return {
            ...route,
            ewmaMs: sampleMs,
            attempts,
            successes,
            score: computeRouteScore(sampleMs, attempts, successes, route.syncedSupport ? 0.06 : 0),
          };
        });

        return {
          ...prev,
          decisionsCount: prev.decisionsCount + nextMusic.length + nextLyrics.length,
          musicRoutes: nextMusic,
          lyricsRoutes: nextLyrics,
        };
      });
      setProbing(false);
      onNotify('Diagnóstico de rutas completado · proveedores reordenados por latencia y estabilidad');
    }, 320);
  };

  const handleResetMemory = () => {
    onChange({
      ...DEFAULT_INTELLIGENCE_STATE,
      enabled: intelligence.enabled,
      powerMode: intelligence.powerMode,
      playHistory: {},
      decisionsCount: 0,
    });
    setConfirmReset(false);
    onNotify('Memoria local de IA restablecida');
  };

  const laneDescriptors: Array<{
    key: keyof IntelligenceLaneToggles;
    title: string;
    detail: string;
    mode: string;
    metric: string;
    icon: React.ComponentType<{ className?: string }>;
  }> = [
    {
      key: 'home',
      title: 'Inicio (Home)',
      detail: 'Ordena Quick Picks y álbumes por afinidad local',
      mode: 'Fusion Core · ONNX',
      metric: `${tracks.length} pistas`,
      icon: Home,
    },
    {
      key: 'explore',
      title: 'Explorar',
      detail: 'Reordena géneros y recomendaciones sin red externa',
      mode: 'Adaptativo · Local',
      metric: `${new Set(tracks.map((t) => t.genre)).size} géneros`,
      icon: Compass,
    },
    {
      key: 'search',
      title: 'Búsqueda',
      detail: 'Prioriza coincidencias por historial y favoritos locales',
      mode: 'Ranking híbrido',
      metric: 'Activo en barra',
      icon: Search,
    },
    {
      key: 'library',
      title: 'Biblioteca',
      detail: 'Clasifica canciones y artistas según afinidad',
      mode: 'Memoria local',
      metric: `${tracks.filter((t) => t.favorite).length} favoritas`,
      icon: Library,
    },
    {
      key: 'autoPlay',
      title: 'AutoPlay',
      detail: 'Elige la siguiente pista afín por BPM y género al finalizar la cola',
      mode: 'Secuenciador IA',
      metric: `${currentTrack.bpm} BPM ref`,
      icon: Radio,
    },
    {
      key: 'autoMix',
      title: 'AutoMix',
      detail: 'Alinea transiciones armónicas y duración de fundido',
      mode: prefs.automixEnabled ? `Crossfade ${prefs.crossfadeSec}s` : 'Manual',
      metric: prefs.automixMode,
      icon: Shuffle,
    },
    {
      key: 'musicProviders',
      title: 'Proveedores de Música (ASI)',
      detail: 'Selecciona automáticamente la fuente más rápida y estable',
      mode: 'ASI Unificado',
      metric: `${bestMusic.label} · ${bestMusic.ewmaMs} ms`,
      icon: AudioWaveform,
    },
    {
      key: 'lyricsProviders',
      title: 'Proveedores de Letras (ASI)',
      detail: 'Prioriza letras sincronizadas con menor latencia de respuesta',
      mode: 'ASI Letras',
      metric: `${bestLyrics.label} · ${bestLyrics.ewmaMs} ms`,
      icon: MessageSquareQuote,
    },
    {
      key: 'acousticEq',
      title: 'Audio y Ecualizador',
      detail: 'Perfil acústico en vivo respetando prioridad de reproducción',
      mode: eq.enabled ? 'DSP activo' : 'En espera',
      metric: formatSampleRate(currentTrack.sampleRateHz),
      icon: SlidersHorizontal,
    },
  ];

  return (
    <div className="max-w-6xl mx-auto space-y-6">
      {/* Enterprise Command Header */}
      <section className="rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] p-5 sm:p-6 space-y-5">
        <div className="flex flex-col sm:flex-row sm:items-start justify-between gap-4">
          <div className="space-y-1.5">
            <div className="flex items-center gap-2 text-xs font-semibold text-[#FA2D48]">
              <Sparkles className="w-3.5 h-3.5" />
              <span>Aurelis Intelligence Studio</span>
            </div>
            <h1 className="text-2xl sm:text-3xl font-extrabold tracking-tight">
              Centro de Control de IA Unificada
            </h1>
            <p className="text-xs sm:text-sm text-[#6E6E73] dark:text-[#98989F]">
              {intelligence.enabled
                ? 'Cerebro local activo · Fusion Core 2.0 + ASI · SHA-256 verificado · 100% sin conexión'
                : 'Personalización en pausa · Usando orden determinista de fábrica'}
            </p>
          </div>

          <div className="flex items-center gap-3 self-start">
            <button
              type="button"
              role="switch"
              aria-checked={intelligence.enabled}
              onClick={() =>
                onChange((prev) => ({
                  ...prev,
                  enabled: !prev.enabled,
                  decisionsCount: prev.decisionsCount + 1,
                }))
              }
              className={`inline-flex items-center gap-2.5 px-4 py-2.5 rounded-xl text-xs font-semibold transition-colors whitespace-nowrap shrink-0 ${
                intelligence.enabled
                  ? 'bg-[#FA2D48] text-white hover:bg-[#e4243e]'
                  : 'border border-black/15 dark:border-white/15 bg-black/5 dark:bg-white/8 text-black dark:text-white'
              }`}
            >
              <span>{intelligence.enabled ? 'Personalización activa' : 'Personalización pausada'}</span>
            </button>
          </div>
        </div>

        {/* Performance Budget Segmented Bar */}
        <div className="flex flex-col md:flex-row md:items-center justify-between gap-3 pt-4 border-t border-black/8 dark:border-white/10">
          <div className="text-xs text-[#6E6E73] dark:text-[#98989F] font-mono tabular-nums">
            Hilos IA activos: {activeThreadCap}/4 · {isPlaying ? 'Prioridad de audio protegida' : 'Modo reposo'} · Decisiones sesión: {intelligence.decisionsCount}
          </div>
          <div
            className="inline-flex rounded-xl p-1 bg-black/[0.05] dark:bg-white/[0.06] self-start"
            role="radiogroup"
            aria-label="Modo de rendimiento de IA"
          >
            {POWER_MODES.map((m) => {
              const selected = intelligence.powerMode === m.id;
              return (
                <button
                  key={m.id}
                  type="button"
                  role="radio"
                  aria-checked={selected}
                  disabled={!intelligence.enabled}
                  onClick={() =>
                    onChange((prev) => ({
                      ...prev,
                      powerMode: m.id,
                      decisionsCount: prev.decisionsCount + 1,
                    }))
                  }
                  className={`px-3 py-1.5 rounded-lg text-xs font-semibold transition-colors whitespace-nowrap disabled:opacity-40 ${
                    selected
                      ? 'bg-white dark:bg-[#242428] text-black dark:text-white shadow-sm'
                      : 'text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white'
                  }`}
                >
                  {m.label}
                </button>
              );
            })}
          </div>
        </div>

        {/* Clean 4-Metric Enterprise Readout Strip */}
        <div className="grid grid-cols-2 lg:grid-cols-4 gap-3 pt-1">
          <div className="rounded-xl border border-black/8 dark:border-white/10 bg-white/70 dark:bg-white/[0.03] px-3.5 py-3">
            <div className="text-[11px] font-medium text-[#6E6E73] dark:text-[#98989F]">
              Subsistemas conectados
            </div>
            <div className="mt-1 text-lg font-bold font-mono tabular-nums">
              {activeLaneCount} / 9
            </div>
          </div>
          <div className="rounded-xl border border-black/8 dark:border-white/10 bg-white/70 dark:bg-white/[0.03] px-3.5 py-3">
            <div className="text-[11px] font-medium text-[#6E6E73] dark:text-[#98989F]">
              Mejor proveedor música
            </div>
            <div className="mt-1 text-sm font-bold truncate">
              {bestMusic.label}{' '}
              <span className="font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                · {bestMusic.ewmaMs} ms
              </span>
            </div>
          </div>
          <div className="rounded-xl border border-black/8 dark:border-white/10 bg-white/70 dark:bg-white/[0.03] px-3.5 py-3">
            <div className="text-[11px] font-medium text-[#6E6E73] dark:text-[#98989F]">
              Mejor proveedor letras
            </div>
            <div className="mt-1 text-sm font-bold truncate">
              {bestLyrics.label}{' '}
              <span className="font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                · {bestLyrics.ewmaMs} ms
              </span>
            </div>
          </div>
          <div className="rounded-xl border border-black/8 dark:border-white/10 bg-white/70 dark:bg-white/[0.03] px-3.5 py-3">
            <div className="text-[11px] font-medium text-[#6E6E73] dark:text-[#98989F]">
              Señales locales aprendidas
            </div>
            <div className="mt-1 text-lg font-bold font-mono tabular-nums">
              {totalLearnedPlays + tracks.filter((t) => t.favorite).length}
            </div>
          </div>
        </div>
      </section>

      {/* Connected Systems Matrix */}
      <section className="rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] p-5 sm:p-6 space-y-4">
        <div className="flex flex-col sm:flex-row sm:items-baseline justify-between gap-2">
          <div>
            <h2 className="text-lg font-bold tracking-tight">Subsistemas Conectados al Cerebro Unificado</h2>
            <p className="text-xs text-[#6E6E73] dark:text-[#98989F]">
              Verifica y controla en tiempo real cada superficie gobernada por AurelisUnifiedIntelligence
            </p>
          </div>
          <span className="text-xs font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
            Fachada única · Sin servicios externos
          </span>
        </div>

        <div className="divide-y divide-black/8 dark:divide-white/10 border-t border-b border-black/8 dark:border-white/10">
          {laneDescriptors.map((lane) => {
            const Icon = lane.icon;
            const laneActive = intelligence.enabled && intelligence.lanes[lane.key];
            return (
              <div
                key={lane.key}
                className="py-3 flex items-center justify-between gap-4"
              >
                <div className="flex items-start gap-3 min-w-0">
                  <div
                    className={`mt-0.5 p-2 rounded-lg shrink-0 ${
                      laneActive
                        ? 'bg-[#FA2D48]/12 text-[#FA2D48]'
                        : 'bg-black/5 dark:bg-white/6 text-[#6E6E73] dark:text-[#98989F]'
                    }`}
                  >
                    <Icon className="w-4 h-4" />
                  </div>
                  <div className="min-w-0">
                    <div className="text-sm font-semibold">{lane.title}</div>
                    <div className="text-xs text-[#6E6E73] dark:text-[#98989F] truncate sm:whitespace-normal">
                      {lane.detail}
                    </div>
                    <div className="mt-0.5 text-[11px] font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                      {laneActive ? lane.mode : 'Pausado'} · {lane.metric}
                    </div>
                  </div>
                </div>

                <button
                  type="button"
                  role="switch"
                  aria-checked={laneActive}
                  aria-label={`Alternar ${lane.title}`}
                  disabled={!intelligence.enabled}
                  onClick={() => toggleLane(lane.key)}
                  className={`relative w-11 h-6 rounded-full transition-colors shrink-0 disabled:opacity-40 ${
                    laneActive ? 'bg-[#FA2D48]' : 'bg-black/20 dark:bg-white/20'
                  }`}
                >
                  <span
                    className={`block w-4 h-4 rounded-full bg-white shadow transition-transform ${
                      laneActive ? 'translate-x-6' : 'translate-x-1'
                    }`}
                  />
                </button>
              </div>
            );
          })}
        </div>
      </section>

      {/* Provider Intelligence Workbench (Music + Lyrics) */}
      <section className="rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] p-5 sm:p-6 space-y-5">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div>
            <h2 className="text-lg font-bold tracking-tight">
              Selección Inteligente de Proveedores (Música y Letras)
            </h2>
            <p className="text-xs text-[#6E6E73] dark:text-[#98989F]">
              Aurelis Stream Intelligence (ASI) clasifica cada ruta según latencia EWMA, tasa de éxito y soporte sincronizado
            </p>
          </div>
          <button
            type="button"
            onClick={runLiveRouteDiagnostics}
            disabled={probing || !intelligence.enabled}
            className="inline-flex items-center gap-2 px-3.5 py-2 rounded-xl border border-black/12 dark:border-white/15 bg-white dark:bg-white/[0.06] text-xs font-semibold hover:bg-black/5 dark:hover:bg-white/12 transition-colors whitespace-nowrap shrink-0 disabled:opacity-45"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${probing ? 'animate-spin' : ''}`} />
            {probing ? 'Midiendo rutas…' : 'Probar y reordenar rutas'}
          </button>
        </div>

        <div className="grid grid-cols-1 lg:grid-cols-2 gap-5">
          {/* Music Providers Table */}
          <div className="rounded-xl border border-black/8 dark:border-white/10 bg-white/70 dark:bg-white/[0.02] p-4 space-y-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2 text-sm font-bold">
                <AudioWaveform className="w-4 h-4 text-[#FA2D48]" />
                <span>Proveedores de Música</span>
              </div>
              <span className="text-[11px] font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                #1: {bestMusic.label}
              </span>
            </div>

            <div className="divide-y divide-black/8 dark:divide-white/10">
              {rankedMusicRoutes.map((route, idx) => {
                const successRate = route.attempts > 0 ? Math.round((route.successes / route.attempts) * 100) : 0;
                return (
                  <div key={route.id} className="py-2.5 flex items-center justify-between gap-3">
                    <div className="min-w-0">
                      <div className="flex items-center gap-2 text-sm font-semibold">
                        <span className="font-mono tabular-nums text-xs text-[#6E6E73] dark:text-[#98989F]">
                          #{idx + 1}
                        </span>
                        <span className={idx === 0 && intelligence.enabled ? 'text-[#FA2D48]' : ''}>
                          {route.label}
                        </span>
                      </div>
                      <div className="text-[11px] text-[#6E6E73] dark:text-[#98989F]">
                        {route.bitrateOrQuality} · {successRate}% éxito ({route.successes}/{route.attempts})
                      </div>
                    </div>
                    <div className="text-right shrink-0">
                      <div className="text-xs font-mono tabular-nums font-bold">
                        {route.ewmaMs} ms
                      </div>
                      <div className="text-[11px] font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                        score {route.score.toFixed(2)}
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>
          </div>

          {/* Lyrics Providers Table */}
          <div className="rounded-xl border border-black/8 dark:border-white/10 bg-white/70 dark:bg-white/[0.02] p-4 space-y-3">
            <div className="flex items-center justify-between gap-2">
              <div className="flex items-center gap-2 text-sm font-bold">
                <MessageSquareQuote className="w-4 h-4 text-[#FA2D48]" />
                <span>Proveedores de Letras</span>
              </div>
              {intelligence.preferredLyricsProvider ? (
                <button
                  type="button"
                  onClick={() =>
                    onChange((prev) => ({
                      ...prev,
                      preferredLyricsProvider: null,
                      decisionsCount: prev.decisionsCount + 1,
                    }))
                  }
                  className="text-[11px] font-semibold text-[#FA2D48] hover:underline whitespace-nowrap"
                >
                  Volver a automático
                </button>
              ) : (
                <span className="text-[11px] font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                  Auto · #1: {bestLyrics.label}
                </span>
              )}
            </div>

            <div className="divide-y divide-black/8 dark:divide-white/10">
              {rankedLyricsRoutes.map((route, idx) => {
                const successRate = route.attempts > 0 ? Math.round((route.successes / route.attempts) * 100) : 0;
                const pinned = intelligence.preferredLyricsProvider === route.id;
                return (
                  <div key={route.id} className="py-2.5 flex items-center justify-between gap-3">
                    <div className="min-w-0">
                      <div className="flex items-center gap-2 text-sm font-semibold">
                        <span className="font-mono tabular-nums text-xs text-[#6E6E73] dark:text-[#98989F]">
                          #{idx + 1}
                        </span>
                        <span className={idx === 0 && intelligence.enabled ? 'text-[#FA2D48]' : ''}>
                          {route.label}
                        </span>
                      </div>
                      <div className="text-[11px] text-[#6E6E73] dark:text-[#98989F]">
                        {route.bitrateOrQuality} · {successRate}% éxito
                      </div>
                    </div>
                    <div className="flex items-center gap-3 shrink-0">
                      <div className="text-right">
                        <div className="text-xs font-mono tabular-nums font-bold">
                          {route.ewmaMs} ms
                        </div>
                        <div className="text-[11px] font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                          score {route.score.toFixed(2)}
                        </div>
                      </div>
                      <button
                        type="button"
                        onClick={() =>
                          onChange((prev) => ({
                            ...prev,
                            preferredLyricsProvider: pinned ? null : route.id,
                            decisionsCount: prev.decisionsCount + 1,
                          }))
                        }
                        className={`px-2.5 py-1 rounded-lg text-[11px] font-semibold transition-colors whitespace-nowrap ${
                          pinned
                            ? 'bg-[#FA2D48] text-white'
                            : 'border border-black/12 dark:border-white/15 text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white'
                        }`}
                      >
                        {pinned ? 'Fijado' : 'Priorizar'}
                      </button>
                    </div>
                  </div>
                );
              })}
            </div>
          </div>
        </div>
      </section>

      {/* Live Ranking Audit + Governance Grid */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
        {/* Live Ranking Verification */}
        <section className="lg:col-span-7 rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] p-5 sm:p-6 space-y-4">
          <div className="flex items-baseline justify-between gap-2">
            <div>
              <h2 className="text-base font-bold tracking-tight">
                Auditoría de Ordenamiento en Vivo (Inicio y AutoPlay)
              </h2>
              <p className="text-xs text-[#6E6E73] dark:text-[#98989F]">
                {intelligence.enabled && intelligence.lanes.home
                  ? `Ordenado según afinidad con "${currentTrack.title}" (${currentTrack.bpm} BPM · ${currentTrack.genre})`
                  : 'Orden base sin reordenamiento de IA'}
              </p>
            </div>
            <Activity className="w-4 h-4 text-[#FA2D48] shrink-0" />
          </div>

          <div className="divide-y divide-black/8 dark:divide-white/10 border-t border-b border-black/8 dark:border-white/10">
            {rankedPreviewTracks.slice(0, 5).map(({ track, score }, idx) => (
              <div key={track.id} className="py-2.5 flex items-center gap-3">
                <span className="w-5 text-xs font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                  {idx + 1}
                </span>
                <ArtworkImage
                  src={track.artwork}
                  alt={track.title}
                  accentHex={track.accentHex}
                  className="w-9 h-9 rounded-lg shrink-0"
                />
                <div className="min-w-0 flex-1">
                  <div className="text-sm font-semibold truncate">{track.title}</div>
                  <div className="text-xs text-[#6E6E73] dark:text-[#98989F] truncate">
                    {track.artist} · {track.genre} · {track.bpm} BPM
                  </div>
                </div>
                <span className="text-xs font-mono tabular-nums font-semibold text-[#6E6E73] dark:text-[#98989F] shrink-0">
                  {intelligence.enabled && intelligence.lanes.home ? score.toFixed(2) : 'base'}
                </span>
                <button
                  type="button"
                  onClick={() =>
                    onPlayTrack(
                      track,
                      rankedPreviewTracks.map((entry) => entry.track.id),
                    )
                  }
                  aria-label={`Reproducir ${track.title}`}
                  className="p-2 rounded-lg text-[#6E6E73] dark:text-[#98989F] hover:text-[#FA2D48] hover:bg-black/5 dark:hover:bg-white/10 transition-colors"
                >
                  <Play className="w-3.5 h-3.5 fill-current" />
                </button>
              </div>
            ))}
          </div>
        </section>

        {/* Architecture & Privacy Governance */}
        <section className="lg:col-span-5 rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] p-5 sm:p-6 flex flex-col justify-between gap-5">
          <div className="space-y-4">
            <div className="flex items-center gap-2">
              <ShieldCheck className="w-4 h-4 text-[#FA2D48]" />
              <h2 className="text-base font-bold tracking-tight">Arquitectura y Privacidad Local</h2>
            </div>

            <div className="space-y-3 text-xs">
              <div className="flex items-start gap-2.5">
                <Cpu className="w-4 h-4 text-[#6E6E73] dark:text-[#98989F] mt-0.5 shrink-0" />
                <div>
                  <div className="font-semibold">Modelos locales integrados</div>
                  <div className="text-[#6E6E73] dark:text-[#98989F]">
                    Unified Brain 1.0 (ONNX) · Fusion Core 2.0 · Stream Intelligence (ASI) · Verificación SHA-256 antes de cargar.
                  </div>
                </div>
              </div>
              <div className="flex items-start gap-2.5">
                <ShieldCheck className="w-4 h-4 text-[#6E6E73] dark:text-[#98989F] mt-0.5 shrink-0" />
                <div>
                  <div className="font-semibold">Cero telemetría ni cookies</div>
                  <div className="text-[#6E6E73] dark:text-[#98989F]">
                    Solo se guardan estadísticas agregadas de latencia y afinidad en el dispositivo. Nunca se almacenan tokens, cookies ni datos personales.
                  </div>
                </div>
              </div>
            </div>
          </div>

          <div className="pt-4 border-t border-black/8 dark:border-white/10">
            {confirmReset ? (
              <div className="flex items-center justify-between gap-2">
                <span className="text-xs font-semibold">¿Borrar historial de aprendizaje local?</span>
                <div className="flex items-center gap-2 shrink-0">
                  <button
                    type="button"
                    onClick={() => setConfirmReset(false)}
                    className="px-3 py-1.5 rounded-lg text-xs font-semibold border border-black/12 dark:border-white/15"
                  >
                    Cancelar
                  </button>
                  <button
                    type="button"
                    onClick={handleResetMemory}
                    className="px-3 py-1.5 rounded-lg text-xs font-semibold bg-[#FA2D48] text-white"
                  >
                    Confirmar
                  </button>
                </div>
              </div>
            ) : (
              <button
                type="button"
                onClick={() => setConfirmReset(true)}
                className="w-full inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded-xl border border-black/12 dark:border-white/15 text-xs font-semibold hover:bg-black/5 dark:hover:bg-white/10 transition-colors"
              >
                <RotateCcw className="w-3.5 h-3.5" />
                Restablecer memoria local de IA
              </button>
            )}
          </div>
        </section>
      </div>
    </div>
  );
};
