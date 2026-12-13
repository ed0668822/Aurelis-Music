import albumNocturneGlass from '../assets/images/album_nocturne_glass_1796521345339.jpg';
import albumVelvetHorizon from '../assets/images/album_velvet_horizon_1796521346735.jpg';
import albumKineticPulse from '../assets/images/album_kinetic_pulse_1796521346880.jpg';
import albumAmberSession from '../assets/images/album_amber_session_1796521347950.jpg';
import albumNordicDrift from '../assets/images/album_nordic_drift_1796521348090.jpg';
import albumCrimsonEcho from '../assets/images/album_crimson_echo_1796521348974.jpg';

export interface LyricWord {
  text: string;
  startSec: number;
  endSec: number;
}

export interface LyricLine {
  startSec: number;
  endSec: number;
  words: LyricWord[];
}

export interface SynthRecipe {
  bpm: number;
  rootMidi: number;
  chords: number[][];
  arpPattern: number[];
  waveform: OscillatorType;
  padWarmthHz: number;
  pulseGain: number;
}

export interface Track {
  id: string;
  title: string;
  artist: string;
  album: string;
  year: number;
  genre: string;
  durationSec: number;
  artwork: string;
  accentHex: string;
  format: 'FLAC' | 'ALAC' | 'WAV' | 'MP3' | 'AAC' | 'OPUS';
  bitDepth: number;
  sampleRateHz: number;
  bitrateKbps: number;
  channels: number;
  source: 'On Device' | 'Local Import';
  fileUrl?: string;
  fileSizeMb: number;
  favorite: boolean;
  bpm: number;
  keyLabel: string;
  lyrics: LyricLine[];
  synth?: SynthRecipe;
}

export interface Playlist {
  id: string;
  name: string;
  description: string;
  trackIds: string[];
  createdAt: string;
}

export interface EqPreset {
  id: string;
  label: string;
  gains: [number, number, number, number, number, number, number];
}

export const EQ_BANDS = [
  { freq: 60, label: '60 Hz' },
  { freq: 150, label: '150 Hz' },
  { freq: 400, label: '400 Hz' },
  { freq: 1000, label: '1 kHz' },
  { freq: 2400, label: '2.4 kHz' },
  { freq: 6000, label: '6 kHz' },
  { freq: 15000, label: '15 kHz' },
] as const;

export const EQ_PRESETS: EqPreset[] = [
  { id: 'flat', label: 'Flat', gains: [0, 0, 0, 0, 0, 0, 0] },
  { id: 'acoustic', label: 'Acoustic', gains: [2.2, 1.5, 0.8, 0.4, 1.8, 2.4, 1.6] },
  { id: 'bass_boost', label: 'Bass boost', gains: [5.5, 4.2, 1.8, 0, -0.4, 0, 0.5] },
  { id: 'bass_cut', label: 'Bass cut', gains: [-5.0, -3.5, -1.2, 0, 0.5, 0.8, 0.8] },
  { id: 'vocal', label: 'Vocal', gains: [-1.5, -0.8, 1.4, 3.6, 3.2, 1.2, -0.6] },
  { id: 'treble_boost', label: 'Treble boost', gains: [0, 0, 0, 0.8, 2.5, 4.5, 5.2] },
  { id: 'loudness', label: 'Loudness', gains: [4.2, 2.8, -0.5, -1.2, 0.4, 3.0, 4.0] },
  { id: 'electronic', label: 'Electronic', gains: [4.6, 3.0, 0.2, -1.0, 1.6, 3.4, 4.2] },
  { id: 'rock', label: 'Rock', gains: [3.4, 2.0, -0.8, -0.4, 1.8, 3.2, 2.6] },
  { id: 'hip_hop', label: 'Hip-hop', gains: [5.0, 3.8, 0.6, -0.8, 1.0, 2.0, 2.8] },
  { id: 'jazz', label: 'Jazz', gains: [1.8, 1.2, 0.8, 1.6, 0.6, 1.4, 2.0] },
  { id: 'classical', label: 'Classical', gains: [1.2, 0.6, -0.4, 0, 0.8, 2.0, 2.8] },
  { id: 'late_night', label: 'Late night', gains: [-2.8, -1.4, 1.0, 2.2, 1.6, -0.6, -2.0] },
];

function buildTimedLines(lines: Array<{ start: number; end: number; text: string }>): LyricLine[] {
  return lines.map((line) => {
    const rawWords = line.text.split(' ');
    const span = Math.max(0.4, line.end - line.start);
    const step = span / rawWords.length;
    return {
      startSec: line.start,
      endSec: line.end,
      words: rawWords.map((word, idx) => ({
        text: word,
        startSec: Number((line.start + idx * step).toFixed(2)),
        endSec: Number((line.start + (idx + 1) * step).toFixed(2)),
      })),
    };
  });
}

export const INITIAL_TRACKS: Track[] = [
  {
    id: 'tr-nocturne-glass',
    title: 'Glass Refraction',
    artist: 'Soren Lindqvist',
    album: 'Nocturne Architecture',
    year: 2026,
    genre: 'Ambient Electronic',
    durationSec: 214,
    artwork: albumNocturneGlass,
    accentHex: '#7A8B9C',
    format: 'FLAC',
    bitDepth: 24,
    sampleRateHz: 96000,
    bitrateKbps: 2840,
    channels: 2,
    source: 'On Device',
    fileSizeMb: 48.2,
    favorite: true,
    bpm: 92,
    keyLabel: 'D Minor',
    synth: {
      bpm: 92,
      rootMidi: 50,
      chords: [
        [50, 57, 62, 65, 69],
        [46, 53, 58, 62, 65],
        [48, 55, 60, 64, 67],
        [45, 52, 57, 60, 64],
      ],
      arpPattern: [0, 2, 3, 4, 2, 3, 1, 4],
      waveform: 'triangle',
      padWarmthHz: 1100,
      pulseGain: 0.08,
    },
    lyrics: buildTimedLines([
      { start: 2, end: 8, text: 'Moonlight settles through the dark obsidian pane' },
      { start: 9, end: 15, text: 'Quiet angles holding every drop of midnight rain' },
      { start: 16, end: 23, text: 'Wait beneath the archway where the silver echoes bend' },
      { start: 24, end: 31, text: 'Every frequency returns before the night can end' },
      { start: 33, end: 40, text: 'Glass refraction in the stillness of the room' },
      { start: 41, end: 48, text: 'Low harmonics glowing soft across the silent gloom' },
      { start: 50, end: 58, text: 'Step inside the resonance and let the edges clear' },
      { start: 59, end: 68, text: 'Only pure vibrations left when everything is near' },
    ]),
  },
  {
    id: 'tr-velvet-horizon',
    title: 'Afterglow Tide',
    artist: 'Elena Morales',
    album: 'Velvet Horizon',
    year: 2025,
    genre: 'Dream Pop',
    durationSec: 238,
    artwork: albumVelvetHorizon,
    accentHex: '#C94A38',
    format: 'FLAC',
    bitDepth: 24,
    sampleRateHz: 48000,
    bitrateKbps: 1620,
    channels: 2,
    source: 'On Device',
    fileSizeMb: 34.6,
    favorite: true,
    bpm: 84,
    keyLabel: 'F Major',
    synth: {
      bpm: 84,
      rootMidi: 53,
      chords: [
        [53, 60, 65, 69, 72],
        [50, 57, 62, 65, 69],
        [46, 53, 58, 62, 65],
        [48, 55, 60, 64, 67],
      ],
      arpPattern: [0, 1, 2, 4, 3, 2, 1, 3],
      waveform: 'sine',
      padWarmthHz: 950,
      pulseGain: 0.06,
    },
    lyrics: buildTimedLines([
      { start: 2, end: 9, text: 'Crimson ribbon burning at the edge of evening tide' },
      { start: 10, end: 17, text: 'Salt air drifting slowly where the ocean meets the sky' },
      { start: 18, end: 25, text: 'Hold the last horizon before shadows pull it down' },
      { start: 26, end: 34, text: 'Distant harbor lights are humming softly over town' },
      { start: 36, end: 43, text: 'We are weightless in the amber of the fading shore' },
      { start: 44, end: 52, text: 'Every quiet wave remembers what we waited for' },
    ]),
  },
  {
    id: 'tr-kinetic-pulse',
    title: 'Anodized',
    artist: 'Kaito Takahashi',
    album: 'Kinetic Louvers',
    year: 2026,
    genre: 'Minimal Techno',
    durationSec: 196,
    artwork: albumKineticPulse,
    accentHex: '#D19152',
    format: 'ALAC',
    bitDepth: 24,
    sampleRateHz: 96000,
    bitrateKbps: 2690,
    channels: 2,
    source: 'On Device',
    fileSizeMb: 41.8,
    favorite: false,
    bpm: 118,
    keyLabel: 'A Minor',
    synth: {
      bpm: 118,
      rootMidi: 45,
      chords: [
        [45, 52, 57, 60, 64],
        [41, 48, 53, 57, 60],
        [43, 50, 55, 59, 62],
        [40, 47, 52, 55, 59],
      ],
      arpPattern: [0, 3, 1, 4, 2, 3, 0, 4],
      waveform: 'sawtooth',
      padWarmthHz: 1450,
      pulseGain: 0.12,
    },
    lyrics: buildTimedLines([
      { start: 3, end: 9, text: 'Brushed aluminum catching light along the frame' },
      { start: 10, end: 16, text: 'Precision rhythm cycling without a single name' },
      { start: 17, end: 24, text: 'Tungsten warmth across the dark acoustic steel' },
      { start: 25, end: 32, text: 'Feel the transient align on every turning wheel' },
      { start: 34, end: 42, text: 'Phase locked in motion clear and razor tight' },
      { start: 43, end: 51, text: 'Pulse reverberating deep into the night' },
    ]),
  },
  {
    id: 'tr-amber-session',
    title: 'Tape Reel Midnight',
    artist: 'Marcus Vance Quartet',
    album: 'Amber Sessions (Studio Master)',
    year: 2024,
    genre: 'Modern Jazz',
    durationSec: 264,
    artwork: albumAmberSession,
    accentHex: '#B68546',
    format: 'FLAC',
    bitDepth: 24,
    sampleRateHz: 192000,
    bitrateKbps: 5120,
    channels: 2,
    source: 'On Device',
    fileSizeMb: 98.4,
    favorite: true,
    bpm: 76,
    keyLabel: 'Bb Major 7',
    synth: {
      bpm: 76,
      rootMidi: 46,
      chords: [
        [46, 53, 57, 60, 62],
        [43, 50, 53, 57, 60],
        [48, 55, 58, 62, 65],
        [41, 48, 51, 55, 57],
      ],
      arpPattern: [0, 2, 4, 3, 1, 2, 4, 2],
      waveform: 'triangle',
      padWarmthHz: 880,
      pulseGain: 0.05,
    },
    lyrics: buildTimedLines([
      { start: 2, end: 10, text: 'Two inch magnetic tape begins to gently spin' },
      { start: 11, end: 19, text: 'Warm brass settles low before the brushed drums come in' },
      { start: 20, end: 28, text: 'VU needles swaying in the amber studio glow' },
      { start: 29, end: 38, text: 'No edits on the master just the breathing slow' },
      { start: 40, end: 49, text: 'Midnight in the booth with every chord suspended wide' },
      { start: 50, end: 60, text: 'Room tone lingering after the final notes subside' },
    ]),
  },
  {
    id: 'tr-nordic-drift',
    title: 'Basalt & Glacier',
    artist: 'Freja Halvorsen',
    album: 'Nordic Drift',
    year: 2025,
    genre: 'Neo-Classical',
    durationSec: 246,
    artwork: albumNordicDrift,
    accentHex: '#7A97A8',
    format: 'FLAC',
    bitDepth: 24,
    sampleRateHz: 96000,
    bitrateKbps: 2410,
    channels: 2,
    source: 'On Device',
    fileSizeMb: 51.3,
    favorite: false,
    bpm: 68,
    keyLabel: 'C Minor',
    synth: {
      bpm: 68,
      rootMidi: 48,
      chords: [
        [48, 55, 60, 63, 67],
        [44, 51, 56, 60, 63],
        [46, 53, 58, 62, 65],
        [43, 50, 55, 58, 62],
      ],
      arpPattern: [0, 1, 3, 4, 3, 2, 1, 0],
      waveform: 'sine',
      padWarmthHz: 1050,
      pulseGain: 0.04,
    },
    lyrics: buildTimedLines([
      { start: 2, end: 11, text: 'Pale ridges carved above the dark volcanic sand' },
      { start: 12, end: 21, text: 'Winter light moving slowly over quiet northern land' },
      { start: 22, end: 31, text: 'Strings breathing softly like the cold coastal air' },
      { start: 32, end: 42, text: 'Every distant harmonic hanging crystal clear' },
    ]),
  },
  {
    id: 'tr-crimson-echo',
    title: 'Silk & Chiaroscuro',
    artist: 'Camille Laurent',
    album: 'Crimson Echo',
    year: 2026,
    genre: 'Chamber Pop',
    durationSec: 208,
    artwork: albumCrimsonEcho,
    accentHex: '#FA2D48',
    format: 'FLAC',
    bitDepth: 16,
    sampleRateHz: 44100,
    bitrateKbps: 1040,
    channels: 2,
    source: 'On Device',
    fileSizeMb: 26.4,
    favorite: true,
    bpm: 102,
    keyLabel: 'E Minor',
    synth: {
      bpm: 102,
      rootMidi: 52,
      chords: [
        [52, 59, 64, 67, 71],
        [48, 55, 60, 64, 67],
        [50, 57, 62, 66, 69],
        [47, 54, 59, 62, 66],
      ],
      arpPattern: [0, 2, 4, 2, 3, 1, 4, 2],
      waveform: 'triangle',
      padWarmthHz: 1280,
      pulseGain: 0.09,
    },
    lyrics: buildTimedLines([
      { start: 2, end: 8, text: 'Crimson silk suspended in the studio shadow' },
      { start: 9, end: 15, text: 'Soft voice echoing across the velvet hollow' },
      { start: 16, end: 23, text: 'Turn the fader gently till the overtones bloom' },
      { start: 24, end: 31, text: 'Every heartbeat steady in the listening room' },
      { start: 33, end: 41, text: 'Caught between the silence and the ruby glow' },
      { start: 42, end: 50, text: 'Let the final chorus carry all we know' },
    ]),
  },
];

export const INITIAL_PLAYLISTS: Playlist[] = [
  {
    id: 'pl-late-night',
    name: 'Late Night Reference',
    description: 'High-dynamic-range tracks curated for studio headphones and evening listening.',
    trackIds: ['tr-nocturne-glass', 'tr-amber-session', 'tr-nordic-drift'],
    createdAt: '2026-03-14',
  },
  {
    id: 'pl-lossless-test',
    name: 'Lossless Showcase',
    description: '24-bit studio masters for verifying equalizer curves and AutoMix transitions.',
    trackIds: ['tr-amber-session', 'tr-kinetic-pulse', 'tr-velvet-horizon', 'tr-crimson-echo'],
    createdAt: '2026-04-02',
  },
];

export function formatTime(seconds: number): string {
  if (!Number.isFinite(seconds) || seconds < 0) return '0:00';
  const total = Math.floor(seconds);
  const mins = Math.floor(total / 60);
  const secs = total % 60;
  return `${mins}:${secs.toString().padStart(2, '0')}`;
}

export function formatSampleRate(hz: number): string {
  return `${(hz / 1000).toFixed(hz % 1000 === 0 ? 0 : 1)} kHz`;
}

/**
 * Computes the 7-band EQ gain curve from Aurelis's Dynamic Tone Pad (x: tilt -1..1, y: contour -1..1).
 * Matches EqualizerScreen.kt: left = warmer, right = brighter, down = scooped mids, up = forward mids.
 */
export function computeTonePadGains(
  x: number,
  y: number,
  focused: boolean,
): [number, number, number, number, number, number, number] {
  const tiltWeights = focused
    ? [-0.95, -0.55, -0.15, 0, 0.15, 0.55, 0.95]
    : [-1.0, -0.72, -0.35, 0, 0.35, 0.72, 1.0];
  const contourWeights = focused
    ? [-0.15, 0.1, 0.65, 1.0, 0.65, 0.1, -0.15]
    : [-0.45, 0.1, 0.7, 1.0, 0.7, 0.1, -0.45];

  const maxDb = 6.0;
  return tiltWeights.map((tw, i) => {
    const raw = (x * tw + y * contourWeights[i]) * maxDb;
    return Number(Math.max(-9, Math.min(9, raw)).toFixed(1));
  }) as [number, number, number, number, number, number, number];
}
