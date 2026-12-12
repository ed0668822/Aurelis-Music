import React from 'react';
import { X, Disc3, Cpu, Waves, SlidersHorizontal, Volume2 } from 'lucide-react';
import { Track, formatSampleRate, EQ_PRESETS } from '../data/library';
import { EqualizerState } from './EqualizerView';

interface AudioPipelineModalProps {
  open: boolean;
  onClose: () => void;
  track: Track;
  eq: EqualizerState;
  outputSampleRate: number;
  crossfadeSec: number;
}

export const AudioPipelineModal: React.FC<AudioPipelineModalProps> = ({
  open,
  onClose,
  track,
  eq,
  outputSampleRate,
  crossfadeSec,
}) => {
  if (!open) return null;

  const isLossless = track.format === 'FLAC' || track.format === 'ALAC' || track.format === 'WAV';
  const resampled = track.sampleRateHz !== outputSampleRate;

  // Ported directly from AudioPipelineDialog.kt bitExactVerdict precedence
  let verdict = 'Yes — integer-exact PCM path';
  let verdictTone: 'exact' | 'altered' = 'exact';
  if (!isLossless) {
    verdict = `No — lossy source (${track.format})`;
    verdictTone = 'altered';
  } else if (eq.enabled) {
    verdict = 'No — equalizer active';
    verdictTone = 'altered';
  } else if (eq.spatialAudio) {
    verdict = 'No — spatial audio active';
    verdictTone = 'altered';
  } else if (resampled) {
    verdict = `No — resampled to ${formatSampleRate(outputSampleRate)} by browser audio mixer`;
    verdictTone = 'altered';
  }

  const presetLabel =
    eq.mode === 'dynamic'
      ? `Dynamic (${eq.focused ? 'Focused' : 'Broad'})`
      : EQ_PRESETS.find((p) => p.id === eq.presetId)?.label ?? 'Custom';

  const stages = [
    {
      icon: Disc3,
      title: 'Track Info',
      rows: [
        ['Source', track.source],
        ['Format', `${track.format} · ${isLossless ? 'Lossless' : 'Lossy'}`],
        ['Bit Depth', `${track.bitDepth}-bit`],
        ['Sample Rate', formatSampleRate(track.sampleRateHz)],
        ['Bitrate', `${track.bitrateKbps.toLocaleString()} kbps`],
        ['Channels', track.channels === 2 ? 'Stereo (2.0)' : 'Mono'],
      ],
    },
    {
      icon: Cpu,
      title: 'Decoder',
      rows: [
        ['Decoder Name', track.fileUrl ? 'Web Audio MediaElement Decoder' : 'Aurelis Studio Float32 Engine'],
        ['PCM Format', '32-bit Float Internal'],
      ],
    },
    {
      icon: Waves,
      title: 'Resampler',
      rows: [
        ['I/O Rate', `${formatSampleRate(track.sampleRateHz)} → ${formatSampleRate(outputSampleRate)}`],
        ['Status', resampled ? 'Active (Linear Phase)' : 'Bypassed (Rate Matched)'],
      ],
    },
    {
      icon: SlidersHorizontal,
      title: 'DSP',
      rows: [
        ['EQ Preset', eq.enabled ? presetLabel : 'Bypassed'],
        ['Stereo Expand', eq.spatialAudio ? 'Active' : 'Off'],
        ['Crossfade', crossfadeSec > 0 ? `${crossfadeSec}s AutoMix Blend` : 'Off'],
      ],
    },
    {
      icon: Volume2,
      title: 'Output Device',
      rows: [
        ['Output API', 'Web Audio API (AudioContext)'],
        ['Hardware Rate', formatSampleRate(outputSampleRate)],
        ['Bit-Exact Verdict', verdict],
      ],
    },
  ];

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 backdrop-blur-md"
      role="dialog"
      aria-modal="true"
      aria-labelledby="audio-pipeline-title"
      onClick={onClose}
    >
      <div
        className="w-full max-w-lg max-h-[86vh] flex flex-col rounded-2xl border border-white/15 bg-[#121215]/95 text-white shadow-2xl overflow-hidden"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-start justify-between px-6 py-5 border-b border-white/10">
          <div>
            <h2 id="audio-pipeline-title" className="text-lg font-bold tracking-tight">
              Audio Pipeline
            </h2>
            <p className="text-xs text-[#98989F] mt-0.5">
              Live signal path, decoder to output
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close Audio Pipeline"
            className="p-2 -mr-2 rounded-full text-white/70 hover:text-white hover:bg-white/10 transition-colors"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="overflow-y-auto px-6 py-4 space-y-5">
          {stages.map((stage, stageIdx) => {
            const Icon = stage.icon;
            return (
              <div key={stage.title} className="relative">
                {stageIdx < stages.length - 1 && (
                  <div className="absolute left-3.5 top-8 bottom-[-20px] w-px bg-white/12" />
                )}
                <div className="flex items-center gap-3 mb-2">
                  <div className="w-7 h-7 rounded-full bg-white/10 flex items-center justify-center shrink-0">
                    <Icon className="w-3.5 h-3.5 text-white/80" />
                  </div>
                  <h3 className="text-sm font-semibold text-white">{stage.title}</h3>
                </div>
                <div className="pl-10 space-y-1.5">
                  {stage.rows.map(([label, val]) => (
                    <div key={label} className="flex items-baseline justify-between gap-4 text-xs">
                      <span className="text-[#98989F] shrink-0">{label}</span>
                      <span
                        className={`text-right font-mono tabular-nums ${
                          label === 'Bit-Exact Verdict'
                            ? verdictTone === 'exact'
                              ? 'text-[#34C759]'
                              : 'text-amber-400'
                            : 'text-white/90'
                        }`}
                      >
                        {val}
                      </span>
                    </div>
                  ))}
                </div>
              </div>
            );
          })}
        </div>

        <div className="px-6 py-4 border-t border-white/10">
          <button
            type="button"
            onClick={onClose}
            className="w-full py-2.5 rounded-xl bg-white text-black text-sm font-semibold hover:bg-white/90 transition-colors"
          >
            Done
          </button>
        </div>
      </div>
    </div>
  );
};
