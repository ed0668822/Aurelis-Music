import React, { useRef, useEffect, useState } from 'react';
import { RotateCcw } from 'lucide-react';
import {
  EQ_BANDS,
  EQ_PRESETS,
  computeTonePadGains,
} from '../data/library';

export interface EqualizerState {
  enabled: boolean;
  mode: 'dynamic' | 'manual';
  toneX: number; // -1..1 (Warmer..Brighter)
  toneY: number; // -1..1 (Scooped..Forward)
  focused: boolean;
  presetId: string;
  manualGains: [number, number, number, number, number, number, number];
  balance: number; // -1..1
  spatialAudio: boolean;
}

interface EqualizerViewProps {
  eq: EqualizerState;
  onChange: (next: EqualizerState) => void;
  getFrequencyBars: (count: number) => number[];
  isPlaying: boolean;
}

export const EqualizerView: React.FC<EqualizerViewProps> = ({
  eq,
  onChange,
  getFrequencyBars,
  isPlaying,
}) => {
  const padRef = useRef<HTMLDivElement | null>(null);
  const [dragging, setDragging] = useState(false);
  const [spectrum, setSpectrum] = useState<number[]>(() => Array(28).fill(0.06));

  const activeGains =
    eq.mode === 'dynamic'
      ? computeTonePadGains(eq.toneX, eq.toneY, eq.focused)
      : eq.manualGains;

  useEffect(() => {
    let raf = 0;
    const loop = () => {
      setSpectrum(getFrequencyBars(28));
      raf = window.requestAnimationFrame(loop);
    };
    if (isPlaying) {
      raf = window.requestAnimationFrame(loop);
    } else {
      setSpectrum(Array(28).fill(0.06));
    }
    return () => window.cancelAnimationFrame(raf);
  }, [isPlaying, getFrequencyBars]);

  const updateToneFromPointer = (clientX: number, clientY: number) => {
    if (!padRef.current || !eq.enabled) return;
    const rect = padRef.current.getBoundingClientRect();
    const nx = Math.max(-1, Math.min(1, ((clientX - rect.left) / rect.width) * 2 - 1));
    const ny = Math.max(-1, Math.min(1, -(((clientY - rect.top) / rect.height) * 2 - 1)));
    onChange({
      ...eq,
      toneX: Number(nx.toFixed(2)),
      toneY: Number(ny.toFixed(2)),
    });
  };

  const handleBandChange = (index: number, val: number) => {
    const next = [...eq.manualGains] as [number, number, number, number, number, number, number];
    next[index] = val;
    onChange({
      ...eq,
      presetId: 'custom',
      manualGains: next,
    });
  };

  const handlePresetSelect = (presetId: string) => {
    const found = EQ_PRESETS.find((p) => p.id === presetId);
    if (!found) return;
    onChange({
      ...eq,
      presetId: found.id,
      manualGains: [...found.gains] as [number, number, number, number, number, number, number],
    });
  };

  const resetBands = () => {
    if (eq.mode === 'dynamic') {
      onChange({ ...eq, toneX: 0, toneY: 0 });
    } else {
      onChange({ ...eq, presetId: 'flat', manualGains: [0, 0, 0, 0, 0, 0, 0] });
    }
  };

  // Build smooth SVG response curve path from 7 bands
  const curvePoints = activeGains.map((g, i) => {
    const x = 16 + (i / (activeGains.length - 1)) * 568;
    const y = 70 - (g / 12) * 56;
    return { x, y };
  });
  const curvePath = curvePoints
    .map((pt, i) => {
      if (i === 0) return `M ${pt.x} ${pt.y}`;
      const prev = curvePoints[i - 1];
      const cx = (prev.x + pt.x) / 2;
      return `C ${cx} ${prev.y}, ${cx} ${pt.y}, ${pt.x} ${pt.y}`;
    })
    .join(' ');

  return (
    <div className="max-w-4xl mx-auto space-y-8 pb-10">
      {/* Header & Master Toggle */}
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4 border-b border-black/10 dark:border-white/10 pb-5">
        <div>
          <h1 className="text-3xl font-extrabold tracking-tight text-black dark:text-white">
            Equalizer
          </h1>
          <p className="text-sm text-[#6E6E73] dark:text-[#98989F] mt-1">
            Shapes the sound inside Aurelis before it reaches your system output.
          </p>
        </div>
        <div className="flex items-center gap-3 shrink-0">
          <span className="text-sm font-medium text-[#6E6E73] dark:text-[#98989F]">
            {eq.enabled ? 'Active' : 'Bypassed'}
          </span>
          <button
            type="button"
            role="switch"
            aria-checked={eq.enabled}
            aria-label="Enable Equalizer"
            onClick={() => onChange({ ...eq, enabled: !eq.enabled })}
            className={`relative w-12 h-7 rounded-full transition-colors duration-200 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FA2D48] ${
              eq.enabled ? 'bg-[#34C759]' : 'bg-black/15 dark:bg-white/20'
            }`}
          >
            <span
              className={`block w-5.5 h-5.5 rounded-full bg-white shadow-sm transform transition-transform duration-200 ${
                eq.enabled ? 'translate-x-5.5' : 'translate-x-0.5'
              }`}
            />
          </button>
        </div>
      </div>

      {/* Live Response Curve & Spectrum */}
      <div className="rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] p-5">
        <div className="flex items-center justify-between mb-3">
          <span className="text-xs font-semibold text-[#6E6E73] dark:text-[#98989F]">
            Live Frequency Response
          </span>
          <span className="text-xs font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
            {eq.enabled
              ? `${eq.mode === 'dynamic' ? (eq.focused ? 'Dynamic · Focused' : 'Dynamic · Broad') : `Manual · ${EQ_PRESETS.find((p) => p.id === eq.presetId)?.label ?? 'Custom'}`}`
              : 'Bit-Exact Bypass'}
          </span>
        </div>

        <div className="relative h-36 w-full overflow-hidden rounded-xl bg-white dark:bg-black/70 border border-black/5 dark:border-white/5">
          {/* Background FFT bars */}
          <div className="absolute inset-0 flex items-end justify-between px-4 pb-2 gap-1 pointer-events-none">
            {spectrum.map((val, idx) => (
              <div
                key={idx}
                className="flex-1 rounded-t-sm bg-black/8 dark:bg-white/12 transition-transform duration-75 origin-bottom"
                style={{
                  height: '100%',
                  transform: `scaleY(${Math.max(0.04, val * 0.85)})`,
                }}
              />
            ))}
          </div>

          {/* EQ Curve SVG */}
          <svg
            viewBox="0 0 600 140"
            preserveAspectRatio="none"
            className="absolute inset-0 w-full h-full"
          >
            <line
              x1="0"
              y1="70"
              x2="600"
              y2="70"
              stroke="currentColor"
              strokeOpacity="0.16"
              strokeDasharray="4 4"
            />
            <path
              d={curvePath}
              fill="none"
              stroke={eq.enabled ? '#FA2D48' : '#98989F'}
              strokeWidth="2.5"
              strokeLinecap="round"
              opacity={eq.enabled ? 1 : 0.45}
            />
            {curvePoints.map((pt, i) => (
              <circle
                key={i}
                cx={pt.x}
                cy={pt.y}
                r="4"
                fill={eq.enabled ? '#FA2D48' : '#98989F'}
                opacity={eq.enabled ? 1 : 0.45}
              />
            ))}
          </svg>
        </div>

        <div className="grid grid-cols-7 text-center mt-2">
          {EQ_BANDS.map((b, idx) => (
            <div key={b.freq} className="text-[11px] font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
              <div>{b.label}</div>
              <div className="text-black dark:text-white font-medium">
                {eq.enabled ? `${activeGains[idx] > 0 ? '+' : ''}${activeGains[idx].toFixed(1)}` : '0.0'} dB
              </div>
            </div>
          ))}
        </div>
      </div>

      {/* Mode Switcher & Controls */}
      <div className={`space-y-6 transition-opacity duration-200 ${eq.enabled ? 'opacity-100' : 'opacity-45 pointer-events-none'}`}>
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div className="inline-flex p-1 rounded-xl bg-black/5 dark:bg-white/10">
            <button
              type="button"
              onClick={() => onChange({ ...eq, mode: 'dynamic' })}
              className={`px-4 py-1.5 text-sm font-semibold rounded-lg transition-colors whitespace-nowrap shrink-0 ${
                eq.mode === 'dynamic'
                  ? 'bg-white dark:bg-[#2C2C2E] text-black dark:text-white shadow-sm'
                  : 'text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white'
              }`}
            >
              Dynamic
            </button>
            <button
              type="button"
              onClick={() => onChange({ ...eq, mode: 'manual' })}
              className={`px-4 py-1.5 text-sm font-semibold rounded-lg transition-colors whitespace-nowrap shrink-0 ${
                eq.mode === 'manual'
                  ? 'bg-white dark:bg-[#2C2C2E] text-black dark:text-white shadow-sm'
                  : 'text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white'
              }`}
            >
              Manual
            </button>
          </div>

          <button
            type="button"
            onClick={resetBands}
            className="inline-flex items-center gap-2 px-3.5 py-2 text-xs font-semibold rounded-lg border border-black/10 dark:border-white/15 hover:bg-black/5 dark:hover:bg-white/10 transition-colors whitespace-nowrap shrink-0"
          >
            <RotateCcw className="w-3.5 h-3.5" />
            Reset all bands
          </button>
        </div>

        {eq.mode === 'dynamic' ? (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
            {/* 2D Tone Pad */}
            <div className="lg:col-span-7 rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] p-5">
              <div className="flex items-center justify-between text-xs text-[#6E6E73] dark:text-[#98989F] mb-3">
                <span>Tone Pad</span>
                <span className="font-mono tabular-nums">
                  Tilt {eq.toneX > 0 ? '+' : ''}{Math.round(eq.toneX * 100)}% · Contour {eq.toneY > 0 ? '+' : ''}{Math.round(eq.toneY * 100)}%
                </span>
              </div>

              <div
                ref={padRef}
                onPointerDown={(e) => {
                  e.currentTarget.setPointerCapture(e.pointerId);
                  setDragging(true);
                  updateToneFromPointer(e.clientX, e.clientY);
                }}
                onPointerMove={(e) => {
                  if (dragging) updateToneFromPointer(e.clientX, e.clientY);
                }}
                onPointerUp={() => setDragging(false)}
                className="relative h-64 w-full rounded-xl bg-white dark:bg-black border border-black/10 dark:border-white/10 select-none touch-none cursor-crosshair overflow-hidden"
                style={{
                  backgroundImage:
                    'radial-gradient(circle, rgba(152,152,159,0.3) 1px, transparent 1px)',
                  backgroundSize: '20px 20px',
                }}
              >
                {/* Crosshair guides */}
                <div className="absolute inset-x-0 top-1/2 h-px bg-black/10 dark:bg-white/10 pointer-events-none" />
                <div className="absolute inset-y-0 left-1/2 w-px bg-black/10 dark:bg-white/10 pointer-events-none" />

                {/* Axis labels */}
                <span className="absolute top-2.5 left-1/2 -translate-x-1/2 text-[11px] font-medium text-[#6E6E73] dark:text-[#98989F] pointer-events-none">
                  Forward Mids
                </span>
                <span className="absolute bottom-2.5 left-1/2 -translate-x-1/2 text-[11px] font-medium text-[#6E6E73] dark:text-[#98989F] pointer-events-none">
                  Scooped Mids
                </span>
                <span className="absolute left-3 top-1/2 -translate-y-1/2 text-[11px] font-medium text-[#6E6E73] dark:text-[#98989F] pointer-events-none">
                  Warmer
                </span>
                <span className="absolute right-3 top-1/2 -translate-y-1/2 text-[11px] font-medium text-[#6E6E73] dark:text-[#98989F] pointer-events-none">
                  Brighter
                </span>

                {/* Interactive Puck */}
                <div
                  className="absolute w-7 h-7 -ml-3.5 -mt-3.5 rounded-full bg-[#FA2D48] shadow-lg ring-4 ring-[#FA2D48]/25 transition-transform duration-75 pointer-events-none"
                  style={{
                    left: `${((eq.toneX + 1) / 2) * 100}%`,
                    top: `${((1 - eq.toneY) / 2) * 100}%`,
                    transform: dragging ? 'scale(1.15)' : 'scale(1)',
                  }}
                />
              </div>
            </div>

            {/* Broad vs Focused Curve Width */}
            <div className="lg:col-span-5 space-y-4">
              <div className="rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] divide-y divide-black/10 dark:divide-white/10">
                <button
                  type="button"
                  onClick={() => onChange({ ...eq, focused: false })}
                  className="w-full flex items-center justify-between px-4 py-3.5 text-left hover:bg-black/[0.03] dark:hover:bg-white/[0.04] transition-colors"
                >
                  <div>
                    <div className="text-sm font-semibold">Broad</div>
                    <div className="text-xs text-[#6E6E73] dark:text-[#98989F] mt-0.5">
                      Moves wide stretches of the spectrum together.
                    </div>
                  </div>
                  <span
                    className={`w-4 h-4 rounded-full border-2 shrink-0 ${
                      !eq.focused
                        ? 'border-[#FA2D48] bg-[#FA2D48]'
                        : 'border-[#6E6E73] dark:border-[#98989F]'
                    }`}
                  />
                </button>
                <button
                  type="button"
                  onClick={() => onChange({ ...eq, focused: true })}
                  className="w-full flex items-center justify-between px-4 py-3.5 text-left hover:bg-black/[0.03] dark:hover:bg-white/[0.04] transition-colors"
                >
                  <div>
                    <div className="text-sm font-semibold">Focused</div>
                    <div className="text-xs text-[#6E6E73] dark:text-[#98989F] mt-0.5">
                      Works on narrower bands so adjacent frequencies stay cleaner.
                    </div>
                  </div>
                  <span
                    className={`w-4 h-4 rounded-full border-2 shrink-0 ${
                      eq.focused
                        ? 'border-[#FA2D48] bg-[#FA2D48]'
                        : 'border-[#6E6E73] dark:border-[#98989F]'
                    }`}
                  />
                </button>
              </div>
              <p className="text-xs leading-relaxed text-[#6E6E73] dark:text-[#98989F] px-1">
                Drag left for a warmer sound and right for a brighter one; down scoops the middle, up brings vocals forward.
              </p>
            </div>
          </div>
        ) : (
          <div className="space-y-6">
            {/* Preset Selector */}
            <div className="flex flex-wrap gap-2">
              {EQ_PRESETS.map((preset) => {
                const active = eq.presetId === preset.id;
                return (
                  <button
                    key={preset.id}
                    type="button"
                    onClick={() => handlePresetSelect(preset.id)}
                    className={`px-3 py-1.5 text-xs font-semibold rounded-lg border transition-colors whitespace-nowrap shrink-0 ${
                      active
                        ? 'bg-[#FA2D48] border-[#FA2D48] text-white'
                        : 'border-black/10 dark:border-white/12 bg-[#F7F7F9] dark:bg-[#141416] text-black dark:text-white hover:bg-black/5 dark:hover:bg-white/10'
                    }`}
                  >
                    {preset.label}
                  </button>
                );
              })}
            </div>

            {/* 7-Band Sliders */}
            <div className="rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] p-6">
              <div className="grid grid-cols-7 gap-3 sm:gap-5">
                {EQ_BANDS.map((band, i) => (
                  <div key={band.freq} className="flex flex-col items-center gap-3">
                    <span className="text-[11px] font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                      {eq.manualGains[i] > 0 ? '+' : ''}
                      {eq.manualGains[i].toFixed(1)}
                    </span>
                    <div className="h-40 flex items-center justify-center">
                      <input
                        type="range"
                        min={-12}
                        max={12}
                        step={0.5}
                        value={eq.manualGains[i]}
                        aria-label={`${band.label} band gain`}
                        onChange={(e) => handleBandChange(i, parseFloat(e.target.value))}
                        className="aurelis-range w-36 -rotate-90 text-[#FA2D48]"
                        style={{
                          background: `linear-gradient(to right, rgba(152,152,159,0.28) 0%, rgba(152,152,159,0.28) 100%)`,
                          height: '4px',
                          borderRadius: '999px',
                        }}
                      />
                    </div>
                    <span className="text-xs font-medium text-black dark:text-white">
                      {band.label}
                    </span>
                  </div>
                ))}
              </div>
              <p className="text-xs text-[#6E6E73] dark:text-[#98989F] mt-5">
                Moving any band leaves the active preset behind and shapes a custom curve.
              </p>
            </div>
          </div>
        )}

        {/* Balance & Spatial Audio */}
        <div className="grid grid-cols-1 md:grid-cols-2 gap-6">
          <div className="rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] p-5 space-y-3">
            <div className="flex items-center justify-between">
              <span className="text-sm font-semibold">Stereo Balance</span>
              <span className="text-xs font-mono tabular-nums text-[#6E6E73] dark:text-[#98989F]">
                {eq.balance === 0
                  ? 'Center'
                  : eq.balance < 0
                    ? `L ${Math.round(Math.abs(eq.balance) * 100)}%`
                    : `R ${Math.round(eq.balance * 100)}%`}
              </span>
            </div>
            <div className="flex items-center gap-3">
              <span className="text-xs font-semibold text-[#6E6E73] dark:text-[#98989F]">L</span>
              <input
                type="range"
                min={-1}
                max={1}
                step={0.05}
                value={eq.balance}
                aria-label="Stereo Balance"
                onChange={(e) => onChange({ ...eq, balance: parseFloat(e.target.value) })}
                className="aurelis-range flex-1 text-black dark:text-white bg-black/15 dark:bg-white/20 h-1 rounded-full"
              />
              <span className="text-xs font-semibold text-[#6E6E73] dark:text-[#98989F]">R</span>
            </div>
            <p className="text-xs text-[#6E6E73] dark:text-[#98989F]">
              Shifts the stereo image towards one ear by attenuating the opposite channel.
            </p>
          </div>

          <div className="rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] p-5 flex items-center justify-between gap-4">
            <div>
              <div className="text-sm font-semibold">Spatial Audio</div>
              <p className="text-xs text-[#6E6E73] dark:text-[#98989F] mt-1">
                Widens stereo tracks with subtle acoustic cross-delay for a larger soundstage.
              </p>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={eq.spatialAudio}
              aria-label="Toggle Spatial Audio"
              onClick={() => onChange({ ...eq, spatialAudio: !eq.spatialAudio })}
              className={`relative w-12 h-7 rounded-full shrink-0 transition-colors duration-200 ${
                eq.spatialAudio ? 'bg-[#34C759]' : 'bg-black/15 dark:bg-white/20'
              }`}
            >
              <span
                className={`block w-5.5 h-5.5 rounded-full bg-white shadow-sm transform transition-transform duration-200 ${
                  eq.spatialAudio ? 'translate-x-5.5' : 'translate-x-0.5'
                }`}
              />
            </button>
          </div>
        </div>
      </div>
    </div>
  );
};
