import React, { useState, useRef, useEffect } from 'react';
import {
  Play,
  Pause,
  SkipBack,
  SkipForward,
  Heart,
  Shuffle,
  Repeat,
  Repeat1,
  SlidersHorizontal,
  Activity,
  ListMusic,
  MessageSquareQuote,
  Volume2,
  VolumeX,
  ChevronDown,
  Clock,
  Minus,
  Plus,
} from 'lucide-react';
import { Track, formatTime, formatSampleRate } from '../data/library';
import { ArtworkImage } from './AurelisLogo';

interface NowPlayingPanelProps {
  track: Track;
  isPlaying: boolean;
  positionSec: number;
  durationSec: number;
  volume: number;
  shuffle: boolean;
  repeatMode: 'off' | 'all' | 'one';
  automixEnabled: boolean;
  sleepTimerMin: number | null;
  queue: Track[];
  onTogglePlay: () => void;
  onPrev: () => void;
  onNext: () => void;
  onSeek: (sec: number) => void;
  onVolumeChange: (vol: number) => void;
  onToggleFavorite: (id: string) => void;
  onToggleShuffle: () => void;
  onCycleRepeat: () => void;
  onSelectTrack: (track: Track) => void;
  onOpenPipeline: () => void;
  onOpenEqualizer: () => void;
  onClose: () => void;
}

export const NowPlayingPanel: React.FC<NowPlayingPanelProps> = ({
  track,
  isPlaying,
  positionSec,
  durationSec,
  volume,
  shuffle,
  repeatMode,
  automixEnabled,
  sleepTimerMin,
  queue,
  onTogglePlay,
  onPrev,
  onNext,
  onSeek,
  onVolumeChange,
  onToggleFavorite,
  onToggleShuffle,
  onCycleRepeat,
  onSelectTrack,
  onOpenPipeline,
  onOpenEqualizer,
  onClose,
}) => {
  const [rightTab, setRightTab] = useState<'lyrics' | 'queue'>('lyrics');
  const [lyricsOffset, setLyricsOffset] = useState(0);
  const activeLineRef = useRef<HTMLButtonElement | null>(null);

  const effectiveTime = positionSec + lyricsOffset;
  const activeLineIndex = track.lyrics.findIndex(
    (line) => effectiveTime >= line.startSec && effectiveTime <= line.endSec + 0.6,
  );

  useEffect(() => {
    if (rightTab === 'lyrics' && activeLineRef.current) {
      activeLineRef.current.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }
  }, [activeLineIndex, rightTab]);

  const currentIdx = queue.findIndex((t) => t.id === track.id);
  const upNext = currentIdx >= 0 ? queue.slice(currentIdx + 1) : queue;
  const nextTrack = upNext[0];
  const progressPct = durationSec > 0 ? Math.min(100, (positionSec / durationSec) * 100) : 0;

  return (
    <div
      className="fixed inset-0 z-40 flex flex-col text-white overflow-hidden"
      style={{
        background: `radial-gradient(circle at 22% 24%, ${track.accentHex}55 0%, #101013 52%, #060608 100%)`,
      }}
    >
      {/* Top Bar */}
      <div className="flex items-center justify-between px-6 sm:px-10 py-4 border-b border-white/10">
        <button
          type="button"
          onClick={onClose}
          className="inline-flex items-center gap-2 text-sm font-semibold text-white/80 hover:text-white transition-colors"
        >
          <ChevronDown className="w-5 h-5" />
          Now Playing
        </button>

        <div className="flex items-center gap-2">
          <div className="inline-flex p-1 rounded-xl bg-white/10">
            <button
              type="button"
              onClick={() => setRightTab('lyrics')}
              className={`inline-flex items-center gap-1.5 px-3 py-1 text-xs font-semibold rounded-lg transition-colors ${
                rightTab === 'lyrics'
                  ? 'bg-white text-black'
                  : 'text-white/75 hover:text-white'
              }`}
            >
              <MessageSquareQuote className="w-3.5 h-3.5" />
              Lyrics
            </button>
            <button
              type="button"
              onClick={() => setRightTab('queue')}
              className={`inline-flex items-center gap-1.5 px-3 py-1 text-xs font-semibold rounded-lg transition-colors ${
                rightTab === 'queue'
                  ? 'bg-white text-black'
                  : 'text-white/75 hover:text-white'
              }`}
            >
              <ListMusic className="w-3.5 h-3.5" />
              Queue ({upNext.length})
            </button>
          </div>
        </div>
      </div>

      {/* Main Split Content */}
      <div className="flex-1 overflow-y-auto grid grid-cols-1 lg:grid-cols-12 gap-8 px-6 sm:px-12 py-8 max-w-6xl w-full mx-auto items-center">
        {/* Left: Artwork & Transport */}
        <div className="lg:col-span-5 flex flex-col items-center lg:items-start">
          <div className="w-full max-w-[360px] aspect-square rounded-2xl overflow-hidden shadow-2xl ring-1 ring-white/15">
            <ArtworkImage
              src={track.artwork}
              alt={`${track.album} cover art`}
              accentHex={track.accentHex}
              className="w-full h-full"
            />
          </div>

          <div className="w-full max-w-[360px] mt-6">
            <div className="flex items-start justify-between gap-3">
              <div className="min-w-0">
                <h2 className="text-2xl font-extrabold tracking-tight truncate">
                  {track.title}
                </h2>
                <p className="text-sm text-white/70 truncate mt-0.5">
                  {track.artist} · {track.album}
                </p>
              </div>
              <button
                type="button"
                onClick={() => onToggleFavorite(track.id)}
                aria-label={track.favorite ? 'Remove from favorites' : 'Add to favorites'}
                className="p-2 rounded-full hover:bg-white/10 transition-colors shrink-0"
              >
                <Heart
                  className={`w-5 h-5 ${
                    track.favorite ? 'fill-[#FA2D48] text-[#FA2D48]' : 'text-white/70'
                  }`}
                />
              </button>
            </div>

            {/* Clean unboxed audio spec line */}
            <div className="flex items-center gap-2 text-xs font-mono tabular-nums text-white/60 mt-2">
              <button
                type="button"
                onClick={onOpenPipeline}
                className="hover:text-white underline decoration-white/30 underline-offset-4 transition-colors"
              >
                {track.format} · {track.bitDepth}-bit / {formatSampleRate(track.sampleRateHz)}
              </button>
              <span aria-hidden="true">·</span>
              <span>{track.bitrateKbps} kbps</span>
              {sleepTimerMin !== null && (
                <>
                  <span aria-hidden="true">·</span>
                  <span className="inline-flex items-center gap-1 text-white/80">
                    <Clock className="w-3 h-3" /> {sleepTimerMin}m
                  </span>
                </>
              )}
            </div>

            {/* Scrub Bar */}
            <div className="mt-5">
              <input
                type="range"
                min={0}
                max={durationSec || 1}
                step={0.25}
                value={positionSec}
                aria-label="Seek track position"
                onChange={(e) => onSeek(parseFloat(e.target.value))}
                className="aurelis-range w-full text-white"
                style={{
                  background: `linear-gradient(to right, #ffffff ${progressPct}%, rgba(255,255,255,0.22) ${progressPct}%)`,
                  height: '4px',
                  borderRadius: '999px',
                }}
              />
              <div className="flex items-center justify-between text-[11px] font-mono tabular-nums text-white/60 mt-1.5">
                <span>{formatTime(positionSec)}</span>
                <span>-{formatTime(Math.max(0, durationSec - positionSec))}</span>
              </div>
            </div>

            {/* Transport Controls */}
            <div className="flex items-center justify-between mt-4">
              <button
                type="button"
                onClick={onToggleShuffle}
                aria-label="Toggle shuffle"
                className={`p-2 rounded-full transition-colors ${
                  shuffle ? 'text-[#FA2D48]' : 'text-white/60 hover:text-white'
                }`}
              >
                <Shuffle className="w-4 h-4" />
              </button>

              <div className="flex items-center gap-4">
                <button
                  type="button"
                  onClick={onPrev}
                  aria-label="Previous track"
                  className="p-2.5 rounded-full text-white/85 hover:text-white hover:bg-white/10 transition-colors"
                >
                  <SkipBack className="w-6 h-6 fill-current" />
                </button>
                <button
                  type="button"
                  onClick={onTogglePlay}
                  aria-label={isPlaying ? 'Pause' : 'Play'}
                  className="w-14 h-14 rounded-full bg-white text-black flex items-center justify-center hover:scale-105 active:scale-95 transition-transform shadow-lg"
                >
                  {isPlaying ? (
                    <Pause className="w-6 h-6 fill-current" />
                  ) : (
                    <Play className="w-6 h-6 fill-current ml-0.5" />
                  )}
                </button>
                <button
                  type="button"
                  onClick={onNext}
                  aria-label="Next track"
                  className="p-2.5 rounded-full text-white/85 hover:text-white hover:bg-white/10 transition-colors"
                >
                  <SkipForward className="w-6 h-6 fill-current" />
                </button>
              </div>

              <button
                type="button"
                onClick={onCycleRepeat}
                aria-label="Cycle repeat mode"
                className={`p-2 rounded-full transition-colors ${
                  repeatMode !== 'off' ? 'text-[#FA2D48]' : 'text-white/60 hover:text-white'
                }`}
              >
                {repeatMode === 'one' ? (
                  <Repeat1 className="w-4 h-4" />
                ) : (
                  <Repeat className="w-4 h-4" />
                )}
              </button>
            </div>

            {/* Volume & Audio Tools */}
            <div className="flex items-center gap-3 mt-5 pt-4 border-t border-white/10">
              <button
                type="button"
                onClick={() => onVolumeChange(volume > 0 ? 0 : 0.8)}
                aria-label="Mute or unmute"
                className="text-white/70 hover:text-white"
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
                onChange={(e) => onVolumeChange(parseFloat(e.target.value))}
                className="aurelis-range flex-1 text-white"
                style={{
                  background: `linear-gradient(to right, #ffffff ${volume * 100}%, rgba(255,255,255,0.22) ${volume * 100}%)`,
                  height: '4px',
                  borderRadius: '999px',
                }}
              />
              <button
                type="button"
                onClick={onOpenPipeline}
                title="Audio Pipeline"
                className="p-2 rounded-lg text-white/75 hover:text-white hover:bg-white/10 transition-colors"
              >
                <Activity className="w-4 h-4" />
              </button>
              <button
                type="button"
                onClick={() => {
                  onClose();
                  onOpenEqualizer();
                }}
                title="Equalizer"
                className="p-2 rounded-lg text-white/75 hover:text-white hover:bg-white/10 transition-colors"
              >
                <SlidersHorizontal className="w-4 h-4" />
              </button>
            </div>
          </div>
        </div>

        {/* Right: Word-Synced Lyrics OR Queue + AutoMix */}
        <div className="lg:col-span-7 h-[460px] lg:h-[540px] flex flex-col">
          {rightTab === 'lyrics' ? (
            <>
              <div className="flex items-center justify-between mb-3 text-xs text-white/60">
                <span>Word-synced lyrics · click any line to jump</span>
                <div className="inline-flex items-center gap-1.5 font-mono tabular-nums">
                  <span>Offset</span>
                  <button
                    type="button"
                    onClick={() => setLyricsOffset((v) => Number((v - 0.5).toFixed(1)))}
                    aria-label="Decrease lyrics offset"
                    className="p-1 rounded hover:bg-white/10 text-white/80"
                  >
                    <Minus className="w-3 h-3" />
                  </button>
                  <span className="w-11 text-center text-white">
                    {lyricsOffset > 0 ? `+${lyricsOffset}s` : `${lyricsOffset}s`}
                  </span>
                  <button
                    type="button"
                    onClick={() => setLyricsOffset((v) => Number((v + 0.5).toFixed(1)))}
                    aria-label="Increase lyrics offset"
                    className="p-1 rounded hover:bg-white/10 text-white/80"
                  >
                    <Plus className="w-3 h-3" />
                  </button>
                </div>
              </div>

              {track.lyrics.length === 0 ? (
                <div className="flex-1 flex flex-col items-center justify-center text-center text-white/55 px-6">
                  <p className="text-base font-semibold text-white/80">
                    No synced lyrics embedded
                  </p>
                  <p className="text-sm mt-1">
                    Local files with LRC timestamps will light up word-by-word here.
                  </p>
                </div>
              ) : (
                <div className="flex-1 overflow-y-auto space-y-5 pr-3 py-4">
                  {track.lyrics.map((line, lineIdx) => {
                    const isActive = lineIdx === activeLineIndex;
                    const isPast = effectiveTime > line.endSec;
                    return (
                      <button
                        key={`${line.startSec}-${lineIdx}`}
                        ref={isActive ? activeLineRef : undefined}
                        type="button"
                        onClick={() => onSeek(Math.max(0, line.startSec - lyricsOffset))}
                        className={`block text-left transition-all duration-200 leading-snug ${
                          isActive
                            ? 'text-2xl sm:text-3xl font-extrabold text-white'
                            : isPast
                              ? 'text-xl sm:text-2xl font-bold text-white/40 hover:text-white/75'
                              : 'text-xl sm:text-2xl font-bold text-white/55 hover:text-white/85'
                        }`}
                      >
                        {line.words.map((w, wIdx) => {
                          const lit = isActive && effectiveTime >= w.startSec;
                          return (
                            <span
                              key={wIdx}
                              className={`inline-block mr-2 transition-opacity duration-150 ${
                                isActive
                                  ? lit
                                    ? 'opacity-100'
                                    : 'opacity-45'
                                  : ''
                              }`}
                            >
                              {w.text}
                            </span>
                          );
                        })}
                      </button>
                    );
                  })}
                </div>
              )}
            </>
          ) : (
            <div className="flex-1 flex flex-col overflow-hidden">
              {automixEnabled && nextTrack && (
                <div className="mb-4 p-4 rounded-xl bg-white/8 border border-white/10">
                  <div className="text-xs font-semibold text-white/70">
                    AutoMix Transition Ready
                  </div>
                  <div className="text-sm font-semibold mt-1">
                    {track.title} ({track.bpm} BPM · {track.keyLabel}) → {nextTrack.title} ({nextTrack.bpm} BPM · {nextTrack.keyLabel})
                  </div>
                  <div className="text-xs text-white/60 mt-1">
                    Phase-aligned beat crossfade queued for the final 6 seconds.
                  </div>
                </div>
              )}

              <div className="text-xs font-semibold text-white/60 mb-2">
                Up Next · {upNext.length} tracks
              </div>
              <div className="flex-1 overflow-y-auto divide-y divide-white/10 pr-2">
                {upNext.length === 0 ? (
                  <div className="py-12 text-center text-sm text-white/60">
                    End of queue. Enable Repeat or pick another album.
                  </div>
                ) : (
                  upNext.map((item) => (
                    <button
                      key={item.id}
                      type="button"
                      onClick={() => onSelectTrack(item)}
                      className="w-full flex items-center gap-3 py-2.5 px-2 rounded-lg hover:bg-white/10 transition-colors text-left"
                    >
                      <ArtworkImage
                        src={item.artwork}
                        alt={item.title}
                        accentHex={item.accentHex}
                        className="w-10 h-10 rounded-lg shrink-0"
                      />
                      <div className="min-w-0 flex-1">
                        <div className="text-sm font-semibold truncate">{item.title}</div>
                        <div className="text-xs text-white/60 truncate">
                          {item.artist} · {item.format}
                        </div>
                      </div>
                      <span className="text-xs font-mono tabular-nums text-white/60">
                        {formatTime(item.durationSec)}
                      </span>
                    </button>
                  ))
                )}
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
