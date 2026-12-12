import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Home,
  Library,
  ListMusic,
  SlidersHorizontal,
  Settings,
  Search,
  Play,
  Pause,
  SkipBack,
  SkipForward,
  Heart,
  Upload,
  Plus,
  Activity,
  MessageSquareQuote,
  Volume2,
  VolumeX,
  Shuffle,
  Trash2,
  ListPlus,
  X,
  Cloud,
  Sparkles,
} from 'lucide-react';
import {
  INITIAL_PLAYLISTS,
  INITIAL_TRACKS,
  Playlist,
  Track,
  computeTonePadGains,
  formatSampleRate,
  formatTime,
} from './data/library';
import { AurelisAudioEngine } from './audio/AurelisAudioEngine';
import { AurelisMark, ArtworkImage } from './components/AurelisLogo';
import { EqualizerState, EqualizerView } from './components/EqualizerView';
import { AudioPipelineModal } from './components/AudioPipelineModal';
import { NowPlayingPanel } from './components/NowPlayingPanel';
import { AppPreferences, SettingsView } from './components/SettingsView';
import { DriveAudioImportPayload, GoogleDriveView } from './components/GoogleDriveView';
import {
  DEFAULT_INTELLIGENCE_STATE,
  IntelligenceState,
  IntelligenceStudioView,
  scoreTrackWithUnifiedBrain,
} from './components/IntelligenceStudioView';

type NavSection = 'home' | 'library' | 'playlists' | 'intelligence' | 'drive' | 'equalizer' | 'settings';
type LibraryFilter = 'songs' | 'favorites' | 'albums' | 'artists';

const DEFAULT_EQ: EqualizerState = {
  enabled: false,
  mode: 'dynamic',
  toneX: 0,
  toneY: 0,
  focused: false,
  presetId: 'flat',
  manualGains: [0, 0, 0, 0, 0, 0, 0],
  balance: 0,
  spatialAudio: false,
};

const DEFAULT_PREFS: AppPreferences = {
  theme: 'dark',
  liquidGlass: true,
  crossfadeSec: 4,
  automixEnabled: true,
  automixMode: 'balanced',
  skipSilence: false,
  sleepTimerMin: null,
};

function guessFormat(filename: string): Track['format'] {
  const ext = filename.split('.').pop()?.toLowerCase();
  if (ext === 'flac') return 'FLAC';
  if (ext === 'm4a' || ext === 'alac') return 'ALAC';
  if (ext === 'wav') return 'WAV';
  if (ext === 'ogg' || ext === 'opus') return 'OPUS';
  if (ext === 'aac') return 'AAC';
  return 'MP3';
}

export function App() {
  const engineRef = useRef<AurelisAudioEngine | null>(null);
  if (!engineRef.current) {
    engineRef.current = new AurelisAudioEngine();
  }

  const [tracks, setTracks] = useState<Track[]>(INITIAL_TRACKS);
  const [playlists, setPlaylists] = useState<Playlist[]>(INITIAL_PLAYLISTS);
  const [activeNav, setActiveNav] = useState<NavSection>('home');
  const [libraryFilter, setLibraryFilter] = useState<LibraryFilter>('songs');
  const [selectedPlaylistId, setSelectedPlaylistId] = useState<string>(INITIAL_PLAYLISTS[0].id);
  const [searchQuery, setSearchQuery] = useState('');

  const [currentTrackId, setCurrentTrackId] = useState<string>(INITIAL_TRACKS[0].id);
  const [queueIds, setQueueIds] = useState<string[]>(INITIAL_TRACKS.map((t) => t.id));
  const [isPlaying, setIsPlaying] = useState(false);
  const [positionSec, setPositionSec] = useState(0);
  const [durationSec, setDurationSec] = useState(INITIAL_TRACKS[0].durationSec);
  const [volume, setVolume] = useState(0.82);
  const [shuffle, setShuffle] = useState(false);
  const [repeatMode, setRepeatMode] = useState<'off' | 'all' | 'one'>('off');

  const [eq, setEq] = useState<EqualizerState>(DEFAULT_EQ);
  const [prefs, setPrefs] = useState<AppPreferences>(DEFAULT_PREFS);
  const [intelligence, setIntelligence] = useState<IntelligenceState>(DEFAULT_INTELLIGENCE_STATE);
  const [nowPlayingOpen, setNowPlayingOpen] = useState(false);
  const [pipelineOpen, setPipelineOpen] = useState(false);
  const [newPlaylistName, setNewPlaylistName] = useState('');
  const [creatingPlaylist, setCreatingPlaylist] = useState(false);
  const [playlistPickerTrackId, setPlaylistPickerTrackId] = useState<string | null>(null);
  const [dragActive, setDragActive] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);

  const currentTrack = useMemo(
    () => tracks.find((t) => t.id === currentTrackId) ?? tracks[0],
    [tracks, currentTrackId],
  );

  const queueTracks = useMemo(
    () =>
      queueIds
        .map((id) => tracks.find((t) => t.id === id))
        .filter((t): t is Track => Boolean(t)),
    [queueIds, tracks],
  );

  const showNotice = (msg: string) => {
    setNotice(msg);
    window.setTimeout(() => {
      setNotice((prev) => (prev === msg ? null : prev));
    }, 2800);
  };

  // Sync theme classes on <html>
  useEffect(() => {
    const root = document.documentElement;
    root.classList.toggle('dark', prefs.theme !== 'light');
    root.classList.toggle('amoled', prefs.theme === 'amoled');
  }, [prefs.theme]);

  // Sync EQ & Spatial config to Web Audio Engine
  useEffect(() => {
    const gains =
      eq.mode === 'dynamic'
        ? computeTonePadGains(eq.toneX, eq.toneY, eq.focused)
        : eq.manualGains;
    engineRef.current?.setEqConfig({
      enabled: eq.enabled,
      gains,
      balance: eq.balance,
      spatialAudio: eq.spatialAudio,
    });
  }, [eq]);

  // Sync Volume
  useEffect(() => {
    engineRef.current?.setVolume(volume);
  }, [volume]);

  // Sleep Timer countdown
  useEffect(() => {
    if (prefs.sleepTimerMin === null || !isPlaying) return;
    const ms = prefs.sleepTimerMin * 60 * 1000;
    const id = window.setTimeout(() => {
      engineRef.current?.pause();
      setIsPlaying(false);
      setPrefs((p) => ({ ...p, sleepTimerMin: null }));
      showNotice('Sleep timer ended · playback paused');
    }, ms);
    return () => window.clearTimeout(id);
  }, [prefs.sleepTimerMin, isPlaying]);

  // Keep latest handlers in refs for audio engine callbacks
  const handleNextRef = useRef<() => void>(() => {});
  const playTrack = (track: Track, customQueueIds?: string[]) => {
    if (customQueueIds) {
      setQueueIds(customQueueIds);
    }
    setCurrentTrackId(track.id);
    setDurationSec(track.durationSec);
    setPositionSec(0);
    engineRef.current?.loadTrack(track, true);
    setIsPlaying(true);
    setIntelligence((prev) => ({
      ...prev,
      decisionsCount: prev.enabled ? prev.decisionsCount + 1 : prev.decisionsCount,
      playHistory: {
        ...prev.playHistory,
        [track.id]: (prev.playHistory[track.id] ?? 0) + 1,
      },
    }));
  };

  const handleNext = () => {
    if (repeatMode === 'one') {
      engineRef.current?.seek(0);
      engineRef.current?.play();
      setIsPlaying(true);
      return;
    }
    if (queueTracks.length === 0) return;
    const idx = queueTracks.findIndex((t) => t.id === currentTrack.id);
    let nextIdx = idx + 1;
    if (shuffle && queueTracks.length > 1) {
      do {
        nextIdx = Math.floor(Math.random() * queueTracks.length);
      } while (nextIdx === idx);
    } else if (nextIdx >= queueTracks.length) {
      if (repeatMode === 'all') {
        nextIdx = 0;
      } else if (intelligence.enabled && intelligence.lanes.autoPlay && tracks.length > 1) {
        const candidates = tracks
          .filter((t) => t.id !== currentTrack.id)
          .sort(
            (a, b) =>
              scoreTrackWithUnifiedBrain(b, currentTrack, intelligence.playHistory) -
              scoreTrackWithUnifiedBrain(a, currentTrack, intelligence.playHistory),
          );
        if (candidates.length > 0) {
          playTrack(candidates[0]);
          showNotice(`AutoPlay IA · Siguiente pista: ${candidates[0].title}`);
          return;
        }
        engineRef.current?.pause();
        setIsPlaying(false);
        setPositionSec(0);
        return;
      } else {
        engineRef.current?.pause();
        setIsPlaying(false);
        setPositionSec(0);
        return;
      }
    }
    playTrack(queueTracks[nextIdx]);
  };

  const handlePrev = () => {
    if (positionSec > 3) {
      engineRef.current?.seek(0);
      return;
    }
    if (queueTracks.length === 0) return;
    const idx = queueTracks.findIndex((t) => t.id === currentTrack.id);
    const prevIdx = idx > 0 ? idx - 1 : queueTracks.length - 1;
    playTrack(queueTracks[prevIdx]);
  };

  handleNextRef.current = handleNext;

  useEffect(() => {
    const engine = engineRef.current!;
    engine.loadTrack(INITIAL_TRACKS[0], false);
    engine.setCallbacks(
      (pos, dur) => {
        setPositionSec(pos);
        setDurationSec(dur);
      },
      () => {
        handleNextRef.current();
      },
    );
    return () => engine.dispose();
  }, []);

  const togglePlay = () => {
    if (isPlaying) {
      engineRef.current?.pause();
      setIsPlaying(false);
    } else {
      engineRef.current?.play();
      setIsPlaying(true);
    }
  };

  const toggleFavorite = (id: string) => {
    setTracks((prev) =>
      prev.map((t) => (t.id === id ? { ...t, favorite: !t.favorite } : t)),
    );
  };

  const handleImportFiles = (fileList: FileList | null) => {
    if (!fileList || fileList.length === 0) return;
    const files = Array.from(fileList).filter((f) => f.type.startsWith('audio/') || /\.(flac|mp3|wav|m4a|ogg|aac|opus)$/i.test(f.name));
    if (files.length === 0) {
      showNotice('No supported audio files found');
      return;
    }

    const added: Track[] = files.map((file, idx) => {
      const url = URL.createObjectURL(file);
      const cleanName = file.name.replace(/\.[^/.]+$/, '');
      const parts = cleanName.split(' - ');
      const artist = parts.length > 1 ? parts[0].trim() : 'Local Artist';
      const title = parts.length > 1 ? parts.slice(1).join(' - ').trim() : cleanName;
      const fmt = guessFormat(file.name);
      const isLossless = fmt === 'FLAC' || fmt === 'ALAC' || fmt === 'WAV';

      const trackId = `local-${Date.now()}-${idx}`;
      // Probe actual audio duration asynchronously
      const probe = new Audio(url);
      probe.addEventListener('loadedmetadata', () => {
        if (Number.isFinite(probe.duration) && probe.duration > 0) {
          setTracks((prev) =>
            prev.map((t) =>
              t.id === trackId ? { ...t, durationSec: Math.round(probe.duration) } : t,
            ),
          );
        }
      });

      return {
        id: trackId,
        title,
        artist,
        album: 'Local Imports',
        year: new Date().getFullYear(),
        genre: 'Local File',
        durationSec: 180,
        artwork: '',
        accentHex: '#FA2D48',
        format: fmt,
        bitDepth: isLossless ? 24 : 16,
        sampleRateHz: isLossless ? 48000 : 44100,
        bitrateKbps: isLossless ? 1411 : 320,
        channels: 2,
        source: 'Local Import',
        fileUrl: url,
        fileSizeMb: Number((file.size / (1024 * 1024)).toFixed(1)),
        favorite: false,
        bpm: 100,
        keyLabel: 'Unknown',
        lyrics: [],
      };
    });

    setTracks((prev) => [...added, ...prev]);
    setQueueIds((prev) => [...added.map((a) => a.id), ...prev]);
    showNotice(`Imported ${added.length} local audio ${added.length === 1 ? 'file' : 'files'}`);
  };

  const handleCreatePlaylist = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = newPlaylistName.trim();
    if (!trimmed) return;
    const pl: Playlist = {
      id: `pl-${Date.now()}`,
      name: trimmed,
      description: 'Custom local playlist.',
      trackIds: [],
      createdAt: new Date().toISOString().slice(0, 10),
    };
    setPlaylists((prev) => [pl, ...prev]);
    setSelectedPlaylistId(pl.id);
    setNewPlaylistName('');
    setCreatingPlaylist(false);
    showNotice(`Created playlist “${trimmed}”`);
  };

  const addTrackToPlaylist = (playlistId: string, trackId: string) => {
    setPlaylists((prev) =>
      prev.map((pl) =>
        pl.id === playlistId && !pl.trackIds.includes(trackId)
          ? { ...pl, trackIds: [...pl.trackIds, trackId] }
          : pl,
      ),
    );
    const target = playlists.find((p) => p.id === playlistId);
    setPlaylistPickerTrackId(null);
    if (target) showNotice(`Added to ${target.name}`);
  };

  const removeTrackFromPlaylist = (playlistId: string, trackId: string) => {
    setPlaylists((prev) =>
      prev.map((pl) =>
        pl.id === playlistId
          ? { ...pl, trackIds: pl.trackIds.filter((id) => id !== trackId) }
          : pl,
      ),
    );
  };

  const buildBackupPayload = () => ({
    app: 'Aurelis Music',
    exportedAt: new Date().toISOString(),
    preferences: prefs,
    equalizer: eq,
    playlists,
    favorites: tracks.filter((t) => t.favorite).map((t) => t.id),
  });

  const handleExportBackup = () => {
    const payload = buildBackupPayload();
    const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'aurelis-music-backup.json';
    a.click();
    URL.revokeObjectURL(url);
    showNotice('Exported aurelis-music-backup.json');
  };

  const handleImportDriveAudio = ({ id, name, blob, sizeBytes }: DriveAudioImportPayload) => {
    const url = URL.createObjectURL(blob);
    const cleanName = name.replace(/\.[^/.]+$/, '');
    const parts = cleanName.split(' - ');
    const artist = parts.length > 1 ? parts[0].trim() : 'Google Drive';
    const title = parts.length > 1 ? parts.slice(1).join(' - ').trim() : cleanName;
    const fmt = guessFormat(name);
    const isLossless = fmt === 'FLAC' || fmt === 'ALAC' || fmt === 'WAV';
    const trackId = `gdrive-${id}-${Date.now()}`;

    const probe = new Audio(url);
    probe.addEventListener('loadedmetadata', () => {
      if (Number.isFinite(probe.duration) && probe.duration > 0) {
        const rounded = Math.round(probe.duration);
        setTracks((prev) =>
          prev.map((t) => (t.id === trackId ? { ...t, durationSec: rounded } : t)),
        );
      }
    });

    const newTrack: Track = {
      id: trackId,
      title,
      artist,
      album: 'Google Drive',
      year: new Date().getFullYear(),
      genre: 'Cloud Audio',
      durationSec: 180,
      artwork: '',
      accentHex: '#FA2D48',
      format: fmt,
      bitDepth: isLossless ? 24 : 16,
      sampleRateHz: isLossless ? 48000 : 44100,
      bitrateKbps: isLossless ? 1411 : 320,
      channels: 2,
      source: 'Google Drive',
      fileUrl: url,
      fileSizeMb: Number((sizeBytes / (1024 * 1024)).toFixed(1)),
      favorite: false,
      bpm: 100,
      keyLabel: 'Unknown',
      lyrics: [],
    };

    setTracks((prev) => [newTrack, ...prev]);
    const nextQueue = [newTrack.id, ...queueIds];
    playTrack(newTrack, nextQueue);
    showNotice(`Playing "${title}" from Google Drive`);
  };

  const handleRestoreBackup = (payload: Record<string, unknown>) => {
    if (payload.preferences && typeof payload.preferences === 'object') {
      setPrefs((prev) => ({ ...prev, ...(payload.preferences as Partial<AppPreferences>) }));
    }
    if (payload.equalizer && typeof payload.equalizer === 'object') {
      setEq((prev) => ({ ...prev, ...(payload.equalizer as Partial<EqualizerState>) }));
    }
    if (Array.isArray(payload.playlists)) {
      setPlaylists(payload.playlists as Playlist[]);
    }
    if (Array.isArray(payload.favorites)) {
      const favSet = new Set(payload.favorites.filter((x): x is string => typeof x === 'string'));
      setTracks((prev) => prev.map((t) => ({ ...t, favorite: favSet.has(t.id) })));
    }
    showNotice('Restored Aurelis Music backup from Google Drive');
  };

  const homeOrderedTracks = useMemo(() => {
    if (!intelligence.enabled || !intelligence.lanes.home) return tracks;
    return [...tracks].sort(
      (a, b) =>
        scoreTrackWithUnifiedBrain(b, currentTrack, intelligence.playHistory) -
        scoreTrackWithUnifiedBrain(a, currentTrack, intelligence.playHistory),
    );
  }, [tracks, currentTrack, intelligence.enabled, intelligence.lanes.home, intelligence.playHistory]);

  const filteredTracks = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    const matched = tracks.filter((t) => {
      if (libraryFilter === 'favorites' && !t.favorite) return false;
      if (!q) return true;
      return (
        t.title.toLowerCase().includes(q) ||
        t.artist.toLowerCase().includes(q) ||
        t.album.toLowerCase().includes(q) ||
        t.genre.toLowerCase().includes(q)
      );
    });
    const shouldRank =
      intelligence.enabled && (q ? intelligence.lanes.search : intelligence.lanes.library);
    if (!shouldRank) return matched;
    return [...matched].sort(
      (a, b) =>
        scoreTrackWithUnifiedBrain(b, currentTrack, intelligence.playHistory) -
        scoreTrackWithUnifiedBrain(a, currentTrack, intelligence.playHistory),
    );
  }, [
    tracks,
    searchQuery,
    libraryFilter,
    currentTrack,
    intelligence.enabled,
    intelligence.lanes.search,
    intelligence.lanes.library,
    intelligence.playHistory,
  ]);

  const albums = useMemo(() => {
    const map = new Map<string, { album: string; artist: string; year: number; artwork: string; accentHex: string; tracks: Track[] }>();
    filteredTracks.forEach((t) => {
      const existing = map.get(t.album);
      if (existing) {
        existing.tracks.push(t);
      } else {
        map.set(t.album, {
          album: t.album,
          artist: t.artist,
          year: t.year,
          artwork: t.artwork,
          accentHex: t.accentHex,
          tracks: [t],
        });
      }
    });
    return Array.from(map.values());
  }, [filteredTracks]);

  const artists = useMemo(() => {
    const map = new Map<string, { artist: string; tracks: Track[]; artwork: string; accentHex: string }>();
    filteredTracks.forEach((t) => {
      const existing = map.get(t.artist);
      if (existing) {
        existing.tracks.push(t);
      } else {
        map.set(t.artist, {
          artist: t.artist,
          tracks: [t],
          artwork: t.artwork,
          accentHex: t.accentHex,
        });
      }
    });
    return Array.from(map.values());
  }, [filteredTracks]);

  const selectedPlaylist =
    playlists.find((p) => p.id === selectedPlaylistId) ?? playlists[0];

  const progressPct = durationSec > 0 ? Math.min(100, (positionSec / durationSec) * 100) : 0;

  const navItems: Array<{
    id: NavSection;
    label: string;
    shortLabel: string;
    icon: React.ComponentType<{ className?: string }>;
  }> = [
    { id: 'home', label: 'Listen Now', shortLabel: 'Home', icon: Home },
    { id: 'library', label: 'Library', shortLabel: 'Library', icon: Library },
    { id: 'playlists', label: 'Playlists', shortLabel: 'Lists', icon: ListMusic },
    { id: 'intelligence', label: 'Intelligence', shortLabel: 'IA', icon: Sparkles },
    { id: 'drive', label: 'Google Drive', shortLabel: 'Drive', icon: Cloud },
    { id: 'equalizer', label: 'Equalizer', shortLabel: 'EQ', icon: SlidersHorizontal },
    { id: 'settings', label: 'Settings', shortLabel: 'Config', icon: Settings },
  ];

  return (
    <div
      className="min-h-screen flex bg-[var(--surface-canvas)] text-black dark:text-white transition-colors"
      onDragOver={(e) => {
        e.preventDefault();
        setDragActive(true);
      }}
      onDragLeave={() => setDragActive(false)}
      onDrop={(e) => {
        e.preventDefault();
        setDragActive(false);
        handleImportFiles(e.dataTransfer.files);
      }}
    >
      {/* Drag-and-drop overlay */}
      {dragActive && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm pointer-events-none">
          <div className="px-8 py-6 rounded-2xl border border-white/25 bg-[#141416] text-white text-center">
            <Upload className="w-8 h-8 mx-auto mb-2 text-[#FA2D48]" />
            <div className="text-lg font-bold">Drop audio files to add to Aurelis</div>
            <div className="text-xs text-[#98989F] mt-1">FLAC, ALAC, WAV, MP3, M4A, OGG</div>
          </div>
        </div>
      )}

      {/* Left Sidebar (Desktop) */}
      <aside className="hidden md:flex md:w-64 shrink-0 flex-col border-r border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#0D0D0F] px-4 py-5 pb-28">
        <div className="flex items-center gap-3 px-2 mb-7">
          <AurelisMark size={30} className="rounded-lg shadow-sm shrink-0" />
          <span className="text-lg font-extrabold tracking-tight whitespace-nowrap">
            Aurelis Music
          </span>
        </div>

        <nav className="space-y-1" aria-label="Primary Navigation">
          {navItems.map((item) => {
            const Icon = item.icon;
            const active = activeNav === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setActiveNav(item.id)}
                className={`w-full flex items-center gap-3 px-3 py-2.5 rounded-xl text-sm font-semibold transition-colors whitespace-nowrap ${
                  active
                    ? 'bg-[#FA2D48]/12 text-[#FA2D48]'
                    : 'text-[#6E6E73] dark:text-[#98989F] hover:bg-black/5 dark:hover:bg-white/6 hover:text-black dark:hover:text-white'
                }`}
              >
                <Icon className="w-4 h-4 shrink-0" />
                {item.label}
              </button>
            );
          })}
        </nav>

        <div className="mt-8 pt-6 border-t border-black/10 dark:border-white/10 flex-1 overflow-y-auto">
          <div className="flex items-center justify-between px-3 mb-2">
            <span className="text-xs font-semibold text-[#6E6E73] dark:text-[#98989F]">
              Playlists
            </span>
            <button
              type="button"
              onClick={() => {
                setActiveNav('playlists');
                setCreatingPlaylist(true);
              }}
              aria-label="New playlist"
              className="p-1 rounded-md text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white hover:bg-black/5 dark:hover:bg-white/10"
            >
              <Plus className="w-3.5 h-3.5" />
            </button>
          </div>
          <div className="space-y-0.5">
            {playlists.map((pl) => (
              <button
                key={pl.id}
                type="button"
                onClick={() => {
                  setSelectedPlaylistId(pl.id);
                  setActiveNav('playlists');
                }}
                className={`w-full flex items-center justify-between px-3 py-2 rounded-lg text-xs font-medium transition-colors text-left ${
                  activeNav === 'playlists' && selectedPlaylistId === pl.id
                    ? 'bg-black/8 dark:bg-white/10 text-black dark:text-white'
                    : 'text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white'
                }`}
              >
                <span className="truncate">{pl.name}</span>
                <span className="font-mono tabular-nums text-[11px] opacity-60 ml-2">
                  {pl.trackIds.length}
                </span>
              </button>
            ))}
          </div>
        </div>
      </aside>

      {/* Main Content Area */}
      <div className="flex-1 flex flex-col min-w-0">
        {/* Top Bar */}
        <header className="sticky top-0 z-20 flex items-center justify-between gap-4 px-5 sm:px-8 py-3.5 border-b border-black/10 dark:border-white/10 bg-[var(--surface-canvas)]/90 backdrop-blur-xl">
          <div className="flex items-center gap-3 md:hidden shrink-0">
            <AurelisMark size={26} className="rounded-md" />
            <span className="text-base font-extrabold tracking-tight whitespace-nowrap">
              Aurelis
            </span>
          </div>

          <div className="relative flex-1 max-w-md">
            <Search className="w-4 h-4 text-[#6E6E73] dark:text-[#98989F] absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
            <input
              type="search"
              value={searchQuery}
              onChange={(e) => {
                setSearchQuery(e.target.value);
                if (activeNav !== 'library' && e.target.value.trim()) {
                  setActiveNav('library');
                }
              }}
              placeholder="Artists, Songs, Albums and Genres"
              aria-label="Search library"
              className="w-full pl-10 pr-4 py-2 rounded-xl bg-black/5 dark:bg-white/8 text-sm placeholder:text-[#6E6E73] dark:placeholder:text-[#98989F] focus:outline-none focus:ring-2 focus:ring-[#FA2D48]/60"
            />
          </div>

          <label className="inline-flex items-center gap-2 px-4 py-2 rounded-xl bg-black dark:bg-white text-white dark:text-black text-xs font-semibold cursor-pointer hover:opacity-90 transition-opacity whitespace-nowrap shrink-0">
            <Upload className="w-3.5 h-3.5" />
            Import Audio
            <input
              type="file"
              accept="audio/*"
              multiple
              className="hidden"
              onChange={(e) => {
                handleImportFiles(e.target.files);
                e.target.value = '';
              }}
            />
          </label>
        </header>

        {/* Scrollable Workspace Viewport */}
        <main className="flex-1 overflow-y-auto px-5 sm:px-8 py-6 pb-36 md:pb-28">
          {/* HOME / LISTEN NOW */}
          {activeNav === 'home' && (
            <div className="max-w-6xl mx-auto space-y-10">
              {/* Focal Hero Banner */}
              <section className="rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] p-6 sm:p-8 grid grid-cols-1 lg:grid-cols-12 gap-6 items-center">
                <div className="lg:col-span-4 flex justify-center lg:justify-start">
                  <div className="w-56 h-56 sm:w-64 sm:h-64 rounded-2xl overflow-hidden shadow-xl ring-1 ring-black/10 dark:ring-white/10">
                    <ArtworkImage
                      src={currentTrack.artwork}
                      alt={currentTrack.album}
                      accentHex={currentTrack.accentHex}
                      className="w-full h-full"
                    />
                  </div>
                </div>
                <div className="lg:col-span-8 space-y-4">
                  <div className="text-xs font-semibold text-[#FA2D48]">
                    Featured On-Device Master
                  </div>
                  <h1 className="text-3xl sm:text-4xl font-extrabold tracking-tight text-balance">
                    {currentTrack.title}
                  </h1>
                  <p className="text-sm text-[#6E6E73] dark:text-[#98989F]">
                    {currentTrack.artist} · {currentTrack.album} · {currentTrack.year} ·{' '}
                    <span className="font-mono tabular-nums">
                      {currentTrack.format} {currentTrack.bitDepth}-bit / {formatSampleRate(currentTrack.sampleRateHz)}
                    </span>
                  </p>
                  <div className="flex flex-wrap items-center gap-3 pt-1">
                    <button
                      type="button"
                      onClick={togglePlay}
                      className="inline-flex items-center gap-2 px-5 py-2.5 rounded-xl bg-[#FA2D48] text-white text-sm font-semibold hover:bg-[#e4243e] transition-colors whitespace-nowrap shrink-0"
                    >
                      {isPlaying ? (
                        <>
                          <Pause className="w-4 h-4 fill-current" />
                          Pause
                        </>
                      ) : (
                        <>
                          <Play className="w-4 h-4 fill-current" />
                          Play Now
                        </>
                      )}
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        const shuffled = [...tracks].sort(() => Math.random() - 0.5);
                        setShuffle(true);
                        playTrack(shuffled[0], shuffled.map((t) => t.id));
                      }}
                      className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl border border-black/12 dark:border-white/15 text-sm font-semibold hover:bg-black/5 dark:hover:bg-white/10 transition-colors whitespace-nowrap shrink-0"
                    >
                      <Shuffle className="w-4 h-4" />
                      Shuffle Library
                    </button>
                    <button
                      type="button"
                      onClick={() => setNowPlayingOpen(true)}
                      className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl border border-black/12 dark:border-white/15 text-sm font-semibold hover:bg-black/5 dark:hover:bg-white/10 transition-colors whitespace-nowrap shrink-0"
                    >
                      <MessageSquareQuote className="w-4 h-4" />
                      Synced Lyrics
                    </button>
                  </div>
                </div>
              </section>

              {/* Albums Grid */}
              <section className="space-y-4">
                <div className="flex items-baseline justify-between">
                  <h2 className="text-xl font-bold tracking-tight">On Device Albums</h2>
                  <button
                    type="button"
                    onClick={() => {
                      setLibraryFilter('albums');
                      setActiveNav('library');
                    }}
                    className="text-xs font-semibold text-[#FA2D48] hover:underline"
                  >
                    Show all
                  </button>
                </div>
                <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-4">
                  {homeOrderedTracks.slice(0, 6).map((item) => {
                    const active = item.id === currentTrack.id;
                    return (
                      <button
                        key={item.id}
                        type="button"
                        onClick={() => playTrack(item, homeOrderedTracks.map((t) => t.id))}
                        className="group text-left space-y-2 focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-[#FA2D48] rounded-xl"
                      >
                        <div className="relative aspect-square rounded-xl overflow-hidden bg-[#1C1C1E] ring-1 ring-black/8 dark:ring-white/10">
                          <ArtworkImage
                            src={item.artwork}
                            alt={item.album}
                            accentHex={item.accentHex}
                            className="w-full h-full group-hover:scale-105 transition-transform duration-300"
                          />
                          <div className="absolute inset-0 bg-black/30 opacity-0 group-hover:opacity-100 transition-opacity flex items-center justify-center">
                            <span className="w-10 h-10 rounded-full bg-white text-black flex items-center justify-center shadow-lg">
                              {active && isPlaying ? (
                                <Pause className="w-4 h-4 fill-current" />
                              ) : (
                                <Play className="w-4 h-4 fill-current ml-0.5" />
                              )}
                            </span>
                          </div>
                        </div>
                        <div className="min-w-0">
                          <div
                            className={`text-sm font-semibold truncate ${
                              active ? 'text-[#FA2D48]' : ''
                            }`}
                          >
                            {item.album}
                          </div>
                          <div className="text-xs text-[#6E6E73] dark:text-[#98989F] truncate">
                            {item.artist}
                          </div>
                        </div>
                      </button>
                    );
                  })}
                </div>
              </section>

              {/* Quick Picks List */}
              <section className="space-y-3">
                <div className="flex items-baseline justify-between">
                  <h2 className="text-xl font-bold tracking-tight">Quick Picks</h2>
                  <span className="text-xs font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                    {tracks.length} tracks · {tracks.reduce((sum, t) => sum + t.fileSizeMb, 0).toFixed(0)} MB on device
                  </span>
                </div>
                <div className="divide-y divide-black/8 dark:divide-white/10 border-t border-b border-black/8 dark:border-white/10">
                  {homeOrderedTracks.map((item) => {
                    const active = item.id === currentTrack.id;
                    return (
                      <div
                        key={item.id}
                        className="flex items-center gap-3.5 py-2.5 px-2 hover:bg-black/[0.03] dark:hover:bg-white/[0.04] transition-colors rounded-lg"
                      >
                        <button
                          type="button"
                          onClick={() => playTrack(item, homeOrderedTracks.map((t) => t.id))}
                          className="flex items-center gap-3.5 flex-1 min-w-0 text-left"
                        >
                          <ArtworkImage
                            src={item.artwork}
                            alt={item.title}
                            accentHex={item.accentHex}
                            className="w-11 h-11 rounded-lg shrink-0"
                          />
                          <div className="min-w-0 flex-1">
                            <div
                              className={`text-sm font-semibold truncate ${
                                active ? 'text-[#FA2D48]' : ''
                              }`}
                            >
                              {item.title}
                            </div>
                            <div className="text-xs text-[#6E6E73] dark:text-[#98989F] truncate">
                              {item.artist} · {item.album}
                            </div>
                          </div>
                        </button>
                        <span className="hidden sm:inline text-xs font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                          {item.format} · {item.bitDepth}-bit/{formatSampleRate(item.sampleRateHz)}
                        </span>
                        <button
                          type="button"
                          onClick={() => setPlaylistPickerTrackId(item.id)}
                          aria-label={`Add ${item.title} to playlist`}
                          className="p-2 text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white transition-colors"
                        >
                          <ListPlus className="w-4 h-4" />
                        </button>
                        <button
                          type="button"
                          onClick={() => toggleFavorite(item.id)}
                          aria-label={`Favorite ${item.title}`}
                          className="p-2 text-[#6E6E73] dark:text-[#98989F] hover:text-[#FA2D48] transition-colors"
                        >
                          <Heart
                            className={`w-4 h-4 ${
                              item.favorite ? 'fill-[#FA2D48] text-[#FA2D48]' : ''
                            }`}
                          />
                        </button>
                        <span className="w-11 text-right text-xs font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                          {formatTime(item.durationSec)}
                        </span>
                      </div>
                    );
                  })}
                </div>
              </section>
            </div>
          )}

          {/* LIBRARY */}
          {activeNav === 'library' && (
            <div className="max-w-6xl mx-auto space-y-6">
              <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4 border-b border-black/10 dark:border-white/10 pb-5">
                <div>
                  <h1 className="text-3xl font-extrabold tracking-tight">Library</h1>
                  <p className="text-sm text-[#6E6E73] dark:text-[#98989F] mt-1">
                    {filteredTracks.length} songs · drag and drop local audio files anywhere to import.
                  </p>
                </div>
                <div className="inline-flex p-1 rounded-xl bg-black/5 dark:bg-white/10 self-start sm:self-auto">
                  {(
                    [
                      ['songs', 'Songs'],
                      ['favorites', 'Favorites'],
                      ['albums', 'Albums'],
                      ['artists', 'Artists'],
                    ] as const
                  ).map(([id, label]) => (
                    <button
                      key={id}
                      type="button"
                      onClick={() => setLibraryFilter(id)}
                      className={`px-3.5 py-1.5 text-xs font-semibold rounded-lg transition-colors whitespace-nowrap shrink-0 ${
                        libraryFilter === id
                          ? 'bg-white dark:bg-[#2C2C2E] text-black dark:text-white shadow-sm'
                          : 'text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white'
                      }`}
                    >
                      {label}
                    </button>
                  ))}
                </div>
              </div>

              {filteredTracks.length === 0 ? (
                <div className="py-16 text-center space-y-3">
                  <p className="text-base font-semibold">No matching songs in your library</p>
                  <p className="text-sm text-[#6E6E73] dark:text-[#98989F]">
                    Clear your search filter or import local FLAC, WAV, or MP3 files.
                  </p>
                </div>
              ) : libraryFilter === 'albums' ? (
                <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-6">
                  {albums.map((alb) => (
                    <button
                      key={alb.album}
                      type="button"
                      onClick={() => playTrack(alb.tracks[0], alb.tracks.map((t) => t.id))}
                      className="text-left group space-y-2.5"
                    >
                      <div className="aspect-square rounded-2xl overflow-hidden bg-[#1C1C1E] ring-1 ring-black/10 dark:ring-white/10">
                        <ArtworkImage
                          src={alb.artwork}
                          alt={alb.album}
                          accentHex={alb.accentHex}
                          className="w-full h-full group-hover:scale-105 transition-transform duration-300"
                        />
                      </div>
                      <div>
                        <div className="text-sm font-bold truncate">{alb.album}</div>
                        <div className="text-xs text-[#6E6E73] dark:text-[#98989F] truncate">
                          {alb.artist} · {alb.year} · {alb.tracks.length} {alb.tracks.length === 1 ? 'track' : 'tracks'}
                        </div>
                      </div>
                    </button>
                  ))}
                </div>
              ) : libraryFilter === 'artists' ? (
                <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-6">
                  {artists.map((art) => (
                    <button
                      key={art.artist}
                      type="button"
                      onClick={() => playTrack(art.tracks[0], art.tracks.map((t) => t.id))}
                      className="flex flex-col items-center text-center group space-y-3 p-4 rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] hover:border-[#FA2D48]/40 transition-colors"
                    >
                      <div className="w-24 h-24 rounded-full overflow-hidden ring-1 ring-black/10 dark:ring-white/10">
                        <ArtworkImage
                          src={art.artwork}
                          alt={art.artist}
                          accentHex={art.accentHex}
                          className="w-full h-full"
                        />
                      </div>
                      <div className="min-w-0 w-full">
                        <div className="text-sm font-bold truncate">{art.artist}</div>
                        <div className="text-xs text-[#6E6E73] dark:text-[#98989F]">
                          {art.tracks.length} {art.tracks.length === 1 ? 'song' : 'songs'}
                        </div>
                      </div>
                    </button>
                  ))}
                </div>
              ) : (
                <div className="divide-y divide-black/8 dark:divide-white/10 border-t border-b border-black/8 dark:border-white/10">
                  {filteredTracks.map((item, idx) => {
                    const active = item.id === currentTrack.id;
                    return (
                      <div
                        key={item.id}
                        className="flex items-center gap-3.5 py-2.5 px-2 hover:bg-black/[0.03] dark:hover:bg-white/[0.04] transition-colors rounded-lg"
                      >
                        <span className="w-6 text-right text-xs font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                          {idx + 1}
                        </span>
                        <button
                          type="button"
                          onClick={() => playTrack(item, filteredTracks.map((t) => t.id))}
                          className="flex items-center gap-3 flex-1 min-w-0 text-left"
                        >
                          <ArtworkImage
                            src={item.artwork}
                            alt={item.title}
                            accentHex={item.accentHex}
                            className="w-10 h-10 rounded-lg shrink-0"
                          />
                          <div className="min-w-0 flex-1">
                            <div
                              className={`text-sm font-semibold truncate ${
                                active ? 'text-[#FA2D48]' : ''
                              }`}
                            >
                              {item.title}
                            </div>
                            <div className="text-xs text-[#6E6E73] dark:text-[#98989F] truncate">
                              {item.artist} · {item.album}
                            </div>
                          </div>
                        </button>
                        <span className="hidden md:inline text-xs font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                          {item.format} · {item.bitrateKbps} kbps
                        </span>
                        <button
                          type="button"
                          onClick={() => setPlaylistPickerTrackId(item.id)}
                          aria-label={`Add ${item.title} to playlist`}
                          className="p-2 text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white"
                        >
                          <ListPlus className="w-4 h-4" />
                        </button>
                        <button
                          type="button"
                          onClick={() => toggleFavorite(item.id)}
                          aria-label={`Favorite ${item.title}`}
                          className="p-2 text-[#6E6E73] dark:text-[#98989F] hover:text-[#FA2D48]"
                        >
                          <Heart
                            className={`w-4 h-4 ${
                              item.favorite ? 'fill-[#FA2D48] text-[#FA2D48]' : ''
                            }`}
                          />
                        </button>
                        <span className="w-11 text-right text-xs font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                          {formatTime(item.durationSec)}
                        </span>
                      </div>
                    );
                  })}
                </div>
              )}
            </div>
          )}

          {/* PLAYLISTS */}
          {activeNav === 'playlists' && (
            <div className="max-w-5xl mx-auto space-y-6">
              <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4 border-b border-black/10 dark:border-white/10 pb-5">
                <div>
                  <h1 className="text-3xl font-extrabold tracking-tight">Playlists</h1>
                  <p className="text-sm text-[#6E6E73] dark:text-[#98989F] mt-1">
                    Curate on-device collections and play them with AutoMix blending.
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => setCreatingPlaylist((v) => !v)}
                  className="inline-flex items-center gap-2 px-4 py-2 rounded-xl bg-[#FA2D48] text-white text-xs font-semibold hover:bg-[#e4243e] transition-colors whitespace-nowrap shrink-0 self-start sm:self-auto"
                >
                  <Plus className="w-4 h-4" />
                  New Playlist
                </button>
              </div>

              {creatingPlaylist && (
                <form
                  onSubmit={handleCreatePlaylist}
                  className="flex flex-wrap items-center gap-3 p-4 rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416]"
                >
                  <input
                    type="text"
                    value={newPlaylistName}
                    onChange={(e) => setNewPlaylistName(e.target.value)}
                    placeholder="Playlist title (e.g., Studio Reference)"
                    className="flex-1 min-w-[200px] px-3.5 py-2 rounded-xl bg-white dark:bg-black border border-black/10 dark:border-white/15 text-sm focus:outline-none focus:ring-2 focus:ring-[#FA2D48]"
                    autoFocus
                  />
                  <button
                    type="submit"
                    className="px-4 py-2 rounded-xl bg-black dark:bg-white text-white dark:text-black text-xs font-semibold"
                  >
                    Create
                  </button>
                  <button
                    type="button"
                    onClick={() => setCreatingPlaylist(false)}
                    className="px-3 py-2 text-xs font-semibold text-[#6E6E73] dark:text-[#98989F]"
                  >
                    Cancel
                  </button>
                </form>
              )}

              <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
                <div className="lg:col-span-4 space-y-2">
                  {playlists.map((pl) => (
                    <button
                      key={pl.id}
                      type="button"
                      onClick={() => setSelectedPlaylistId(pl.id)}
                      className={`w-full p-4 rounded-2xl border text-left transition-colors ${
                        selectedPlaylist?.id === pl.id
                          ? 'border-[#FA2D48] bg-[#FA2D48]/8'
                          : 'border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] hover:border-black/25 dark:hover:border-white/25'
                      }`}
                    >
                      <div className="text-sm font-bold">{pl.name}</div>
                      <div className="text-xs text-[#6E6E73] dark:text-[#98989F] mt-0.5 line-clamp-2">
                        {pl.description}
                      </div>
                      <div className="text-[11px] font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F] mt-2">
                        {pl.trackIds.length} tracks · Created {pl.createdAt}
                      </div>
                    </button>
                  ))}
                </div>

                {selectedPlaylist && (
                  <div className="lg:col-span-8 rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] p-5 space-y-4">
                    <div className="flex flex-wrap items-center justify-between gap-3">
                      <div>
                        <h2 className="text-xl font-bold">{selectedPlaylist.name}</h2>
                        <p className="text-xs text-[#6E6E73] dark:text-[#98989F] mt-0.5">
                          {selectedPlaylist.description}
                        </p>
                      </div>
                      {selectedPlaylist.trackIds.length > 0 && (
                        <button
                          type="button"
                          onClick={() => {
                            const first = tracks.find((t) => t.id === selectedPlaylist.trackIds[0]);
                            if (first) playTrack(first, selectedPlaylist.trackIds);
                          }}
                          className="inline-flex items-center gap-2 px-4 py-2 rounded-xl bg-[#FA2D48] text-white text-xs font-semibold whitespace-nowrap shrink-0"
                        >
                          <Play className="w-3.5 h-3.5 fill-current" />
                          Play Playlist
                        </button>
                      )}
                    </div>

                    {selectedPlaylist.trackIds.length === 0 ? (
                      <div className="py-10 text-center text-sm text-[#6E6E73] dark:text-[#98989F]">
                        No tracks in this playlist yet. Use the playlist button on any song in your Library to add tracks.
                      </div>
                    ) : (
                      <div className="divide-y divide-black/10 dark:divide-white/10">
                        {selectedPlaylist.trackIds.map((tid) => {
                          const item = tracks.find((t) => t.id === tid);
                          if (!item) return null;
                          return (
                            <div
                              key={tid}
                              className="flex items-center gap-3 py-2.5"
                            >
                              <button
                                type="button"
                                onClick={() => playTrack(item, selectedPlaylist.trackIds)}
                                className="flex items-center gap-3 flex-1 min-w-0 text-left"
                              >
                                <ArtworkImage
                                  src={item.artwork}
                                  alt={item.title}
                                  accentHex={item.accentHex}
                                  className="w-10 h-10 rounded-lg shrink-0"
                                />
                                <div className="min-w-0">
                                  <div className="text-sm font-semibold truncate">{item.title}</div>
                                  <div className="text-xs text-[#6E6E73] dark:text-[#98989F] truncate">
                                    {item.artist} · {item.format}
                                  </div>
                                </div>
                              </button>
                              <span className="text-xs font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                                {formatTime(item.durationSec)}
                              </span>
                              <button
                                type="button"
                                onClick={() => removeTrackFromPlaylist(selectedPlaylist.id, tid)}
                                aria-label={`Remove ${item.title} from playlist`}
                                className="p-2 text-[#6E6E73] dark:text-[#98989F] hover:text-[#FA2D48]"
                              >
                                <Trash2 className="w-4 h-4" />
                              </button>
                            </div>
                          );
                        })}
                      </div>
                    )}
                  </div>
                )}
              </div>
            </div>
          )}

          {/* INTELLIGENCE STUDIO */}
          {activeNav === 'intelligence' && (
            <IntelligenceStudioView
              intelligence={intelligence}
              onChange={setIntelligence}
              prefs={prefs}
              onChangePrefs={setPrefs}
              eq={eq}
              tracks={tracks}
              currentTrack={currentTrack}
              isPlaying={isPlaying}
              onPlayTrack={playTrack}
              onNotify={showNotice}
            />
          )}

          {/* GOOGLE DRIVE */}
          {activeNav === 'drive' && (
            <GoogleDriveView
              buildBackupPayload={buildBackupPayload}
              onImportDriveAudio={handleImportDriveAudio}
              onRestoreBackup={handleRestoreBackup}
              onNotify={showNotice}
            />
          )}

          {/* EQUALIZER */}
          {activeNav === 'equalizer' && (
            <EqualizerView
              eq={eq}
              onChange={setEq}
              getFrequencyBars={(count) => engineRef.current?.getFrequencyBars(count) ?? []}
              isPlaying={isPlaying}
            />
          )}

          {/* SETTINGS */}
          {activeNav === 'settings' && (
            <SettingsView
              prefs={prefs}
              onChange={setPrefs}
              tracks={tracks}
              onImportFiles={handleImportFiles}
              onExportBackup={handleExportBackup}
            />
          )}
        </main>
      </div>

      {/* Floating Bottom Playback Bar (Liquid Glass) */}
      <div
        className={`fixed bottom-14 md:bottom-4 left-3 right-3 md:left-[272px] md:right-6 z-30 rounded-2xl border border-black/12 dark:border-white/15 shadow-2xl px-4 py-2.5 transition-all ${
          prefs.liquidGlass
            ? 'liquid-glass bg-white/80 dark:bg-[#18181C]/78'
            : 'bg-[#F7F7F9] dark:bg-[#1C1C1E]'
        }`}
      >
        <div className="flex items-center gap-4">
          {/* Track info — opens Now Playing */}
          <button
            type="button"
            onClick={() => setNowPlayingOpen(true)}
            className="flex items-center gap-3 min-w-0 flex-1 md:flex-none md:w-64 text-left group"
          >
            <ArtworkImage
              src={currentTrack.artwork}
              alt={currentTrack.title}
              accentHex={currentTrack.accentHex}
              className="w-11 h-11 rounded-xl shrink-0 ring-1 ring-black/10 dark:ring-white/10"
            />
            <div className="min-w-0">
              <div className="text-sm font-bold truncate group-hover:text-[#FA2D48] transition-colors">
                {currentTrack.title}
              </div>
              <div className="text-xs text-[#6E6E73] dark:text-[#98989F] truncate">
                {currentTrack.artist} · {currentTrack.format}
              </div>
            </div>
          </button>

          {/* Center Transport + Scrub */}
          <div className="hidden md:flex flex-1 flex-col items-center max-w-xl mx-auto">
            <div className="flex items-center gap-3">
              <button
                type="button"
                onClick={handlePrev}
                aria-label="Previous"
                className="p-1.5 text-black/75 dark:text-white/75 hover:text-black dark:hover:text-white"
              >
                <SkipBack className="w-4 h-4 fill-current" />
              </button>
              <button
                type="button"
                onClick={togglePlay}
                aria-label={isPlaying ? 'Pause' : 'Play'}
                className="w-9 h-9 rounded-full bg-black dark:bg-white text-white dark:text-black flex items-center justify-center hover:scale-105 transition-transform"
              >
                {isPlaying ? (
                  <Pause className="w-4 h-4 fill-current" />
                ) : (
                  <Play className="w-4 h-4 fill-current ml-0.5" />
                )}
              </button>
              <button
                type="button"
                onClick={handleNext}
                aria-label="Next"
                className="p-1.5 text-black/75 dark:text-white/75 hover:text-black dark:hover:text-white"
              >
                <SkipForward className="w-4 h-4 fill-current" />
              </button>
            </div>
            <div className="w-full flex items-center gap-2.5 mt-1">
              <span className="text-[10px] font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F] w-8 text-right">
                {formatTime(positionSec)}
              </span>
              <input
                type="range"
                min={0}
                max={durationSec || 1}
                step={0.25}
                value={positionSec}
                aria-label="Playback progress"
                onChange={(e) => engineRef.current?.seek(parseFloat(e.target.value))}
                className="aurelis-range flex-1 text-[#FA2D48]"
                style={{
                  background: `linear-gradient(to right, #FA2D48 ${progressPct}%, rgba(152,152,159,0.3) ${progressPct}%)`,
                  height: '4px',
                  borderRadius: '999px',
                }}
              />
              <span className="text-[10px] font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F] w-8">
                {formatTime(durationSec)}
              </span>
            </div>
          </div>

          {/* Mobile Play/Next */}
          <div className="flex md:hidden items-center gap-1 shrink-0">
            <button
              type="button"
              onClick={togglePlay}
              aria-label={isPlaying ? 'Pause' : 'Play'}
              className="p-2.5 rounded-full bg-black dark:bg-white text-white dark:text-black"
            >
              {isPlaying ? (
                <Pause className="w-4 h-4 fill-current" />
              ) : (
                <Play className="w-4 h-4 fill-current ml-0.5" />
              )}
            </button>
            <button
              type="button"
              onClick={handleNext}
              aria-label="Next"
              className="p-2 text-black/75 dark:text-white/75"
            >
              <SkipForward className="w-4 h-4 fill-current" />
            </button>
          </div>

          {/* Right Utility Controls */}
          <div className="hidden lg:flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={() => setNowPlayingOpen(true)}
              title="Synced Lyrics & Queue"
              className="p-2 rounded-lg text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white hover:bg-black/5 dark:hover:bg-white/10"
            >
              <MessageSquareQuote className="w-4 h-4" />
            </button>
            <button
              type="button"
              onClick={() => setPipelineOpen(true)}
              title="Audio Pipeline Inspector"
              className="p-2 rounded-lg text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white hover:bg-black/5 dark:hover:bg-white/10"
            >
              <Activity className="w-4 h-4" />
            </button>
            <button
              type="button"
              onClick={() => setActiveNav('equalizer')}
              title="Equalizer"
              className={`p-2 rounded-lg transition-colors ${
                eq.enabled
                  ? 'text-[#FA2D48] bg-[#FA2D48]/10'
                  : 'text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white hover:bg-black/5 dark:hover:bg-white/10'
              }`}
            >
              <SlidersHorizontal className="w-4 h-4" />
            </button>
            <div className="flex items-center gap-2 pl-2 border-l border-black/10 dark:border-white/10">
              <button
                type="button"
                onClick={() => setVolume(volume > 0 ? 0 : 0.82)}
                aria-label="Toggle mute"
                className="text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white"
              >
                {volume === 0 ? <VolumeX className="w-4 h-4" /> : <Volume2 className="w-4 h-4" />}
              </button>
              <input
                type="range"
                min={0}
                max={1}
                step={0.01}
                value={volume}
                aria-label="Volume"
                onChange={(e) => setVolume(parseFloat(e.target.value))}
                className="aurelis-range w-20 text-black dark:text-white"
                style={{
                  background: `linear-gradient(to right, currentColor ${volume * 100}%, rgba(152,152,159,0.3) ${volume * 100}%)`,
                  height: '4px',
                  borderRadius: '999px',
                }}
              />
            </div>
          </div>
        </div>
      </div>

      {/* Mobile Bottom Tab Bar */}
      <nav
        className="fixed bottom-0 inset-x-0 z-30 flex md:hidden items-center justify-around h-12 border-t border-black/10 dark:border-white/10 bg-[var(--surface-canvas)]/95 backdrop-blur-xl px-2"
        aria-label="Mobile Navigation"
      >
        {navItems.map((item) => {
          const Icon = item.icon;
          const active = activeNav === item.id;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => setActiveNav(item.id)}
              className={`flex flex-col items-center justify-center gap-0.5 px-2 py-1 text-[10px] font-semibold ${
                active ? 'text-[#FA2D48]' : 'text-[#6E6E73] dark:text-[#98989F]'
              }`}
            >
              <Icon className="w-4 h-4" />
              <span className="whitespace-nowrap">{item.shortLabel}</span>
            </button>
          );
        })}
      </nav>

      {/* Add to Playlist Picker Modal */}
      {playlistPickerTrackId && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/65 backdrop-blur-sm"
          onClick={() => setPlaylistPickerTrackId(null)}
        >
          <div
            className="w-full max-w-sm rounded-2xl border border-black/10 dark:border-white/15 bg-white dark:bg-[#18181C] p-5 space-y-4 shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between">
              <h3 className="text-base font-bold">Add to Playlist</h3>
              <button
                type="button"
                onClick={() => setPlaylistPickerTrackId(null)}
                aria-label="Close playlist picker"
                className="p-1.5 rounded-full hover:bg-black/5 dark:hover:bg-white/10"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <div className="space-y-1.5">
              {playlists.map((pl) => (
                <button
                  key={pl.id}
                  type="button"
                  onClick={() => addTrackToPlaylist(pl.id, playlistPickerTrackId)}
                  className="w-full flex items-center justify-between px-3.5 py-2.5 rounded-xl bg-black/[0.03] dark:bg-white/[0.06] hover:bg-[#FA2D48]/12 hover:text-[#FA2D48] text-sm font-semibold transition-colors"
                >
                  <span className="truncate">{pl.name}</span>
                  <span className="text-xs font-mono opacity-60">{pl.trackIds.length}</span>
                </button>
              ))}
            </div>
          </div>
        </div>
      )}

      {/* Full Now Playing Overlay */}
      {nowPlayingOpen && (
        <NowPlayingPanel
          track={currentTrack}
          isPlaying={isPlaying}
          positionSec={positionSec}
          durationSec={durationSec}
          volume={volume}
          shuffle={shuffle}
          repeatMode={repeatMode}
          automixEnabled={prefs.automixEnabled}
          sleepTimerMin={prefs.sleepTimerMin}
          queue={queueTracks}
          onTogglePlay={togglePlay}
          onPrev={handlePrev}
          onNext={handleNext}
          onSeek={(sec) => engineRef.current?.seek(sec)}
          onVolumeChange={setVolume}
          onToggleFavorite={toggleFavorite}
          onToggleShuffle={() => setShuffle((s) => !s)}
          onCycleRepeat={() =>
            setRepeatMode((m) => (m === 'off' ? 'all' : m === 'all' ? 'one' : 'off'))
          }
          onSelectTrack={(t) => playTrack(t)}
          onOpenPipeline={() => setPipelineOpen(true)}
          onOpenEqualizer={() => setActiveNav('equalizer')}
          onClose={() => setNowPlayingOpen(false)}
        />
      )}

      {/* Audio Pipeline Modal */}
      <AudioPipelineModal
        open={pipelineOpen}
        onClose={() => setPipelineOpen(false)}
        track={currentTrack}
        eq={eq}
        outputSampleRate={engineRef.current?.getSampleRate() ?? 48000}
        crossfadeSec={prefs.crossfadeSec}
      />

      {/* Ephemeral Action Toast */}
      {notice && (
        <div
          role="status"
          className="fixed top-16 right-6 z-50 px-4 py-2.5 rounded-xl bg-black dark:bg-white text-white dark:text-black text-xs font-semibold shadow-xl"
        >
          {notice}
        </div>
      )}
    </div>
  );
}

export default App;
