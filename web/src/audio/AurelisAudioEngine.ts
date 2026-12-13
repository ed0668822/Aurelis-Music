import { EQ_BANDS, Track } from '../data/library';

export interface EqRuntimeConfig {
  enabled: boolean;
  gains: [number, number, number, number, number, number, number];
  balance: number; // -1..1
  spatialAudio: boolean;
}

function midiToFreq(midi: number): number {
  return 440 * Math.pow(2, (midi - 69) / 12);
}

/**
 * Real Web Audio API engine for Aurelis Music Web.
 * - Plays local uploaded audio files via HTMLAudioElement -> MediaElementAudioSourceNode
 * - Plays built-in studio tracks via a musical Web Audio polyphonic synthesizer
 * - Routes BOTH through the exact same 7-band BiquadFilterNode EQ, StereoPannerNode balance,
 *   master GainNode, and FFT AnalyserNode.
 */
export class AurelisAudioEngine {
  private ctx: AudioContext | null = null;
  private filters: BiquadFilterNode[] = [];
  private panner: StereoPannerNode | null = null;
  private masterGain: GainNode | null = null;
  private spatialDelay: DelayNode | null = null;
  private spatialGain: GainNode | null = null;
  private analyser: AnalyserNode | null = null;

  private audioEl: HTMLAudioElement | null = null;
  private mediaSource: MediaElementAudioSourceNode | null = null;

  private currentTrack: Track | null = null;
  private isPlaying = false;
  private positionSec = 0;
  private volume = 0.82;
  private eqConfig: EqRuntimeConfig = {
    enabled: false,
    gains: [0, 0, 0, 0, 0, 0, 0],
    balance: 0,
    spatialAudio: false,
  };

  private synthTimer: number | null = null;
  private synthStep = 0;
  private lastTickTime = 0;
  private onProgressCb: ((pos: number, dur: number) => void) | null = null;
  private onEndedCb: (() => void) | null = null;
  private onPlaybackErrorCb: ((message: string) => void) | null = null;
  private rafId: number | null = null;

  private ensureContext(): AudioContext {
    if (!this.ctx) {
      const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      this.ctx = new AudioCtx();

      this.filters = EQ_BANDS.map((band, idx) => {
        const filter = this.ctx!.createBiquadFilter();
        filter.frequency.value = band.freq;
        filter.type = idx === 0 ? 'lowshelf' : idx === EQ_BANDS.length - 1 ? 'highshelf' : 'peaking';
        filter.Q.value = 1.25;
        filter.gain.value = 0;
        return filter;
      });

      this.panner = this.ctx.createStereoPanner();
      this.masterGain = this.ctx.createGain();
      this.masterGain.gain.value = this.volume;

      this.spatialDelay = this.ctx.createDelay(0.1);
      this.spatialDelay.delayTime.value = 0.018;
      this.spatialGain = this.ctx.createGain();
      this.spatialGain.gain.value = 0;

      this.analyser = this.ctx.createAnalyser();
      this.analyser.fftSize = 128;
      this.analyser.smoothingTimeConstant = 0.82;

      for (let i = 0; i < this.filters.length - 1; i++) {
        this.filters[i].connect(this.filters[i + 1]);
      }

      const lastFilter = this.filters[this.filters.length - 1];
      lastFilter.connect(this.panner);
      lastFilter.connect(this.spatialDelay);
      this.spatialDelay.connect(this.spatialGain);
      this.spatialGain.connect(this.panner);

      this.panner.connect(this.masterGain);
      this.masterGain.connect(this.analyser);
      this.analyser.connect(this.ctx.destination);

      this.applyEqConfig();
    }

    if (this.ctx.state === 'suspended') {
      void this.ctx.resume();
    }
    return this.ctx;
  }

  private getInputNode(): AudioNode {
    this.ensureContext();
    return this.filters[0];
  }

  public getSampleRate(): number {
    return this.ctx?.sampleRate ?? 48000;
  }

  public setCallbacks(
    onProgress: (pos: number, dur: number) => void,
    onEnded: () => void,
    onPlaybackError?: (message: string) => void,
  ): void {
    this.onProgressCb = onProgress;
    this.onEndedCb = onEnded;
    this.onPlaybackErrorCb = onPlaybackError ?? null;
  }

  public setVolume(vol: number): void {
    this.volume = Math.max(0, Math.min(1, vol));
    if (this.masterGain && this.ctx) {
      this.masterGain.gain.setTargetAtTime(this.volume, this.ctx.currentTime, 0.02);
    }
  }

  public setEqConfig(config: EqRuntimeConfig): void {
    this.eqConfig = config;
    this.applyEqConfig();
  }

  private applyEqConfig(): void {
    if (!this.ctx) return;
    const now = this.ctx.currentTime;
    this.filters.forEach((filter, i) => {
      const targetGain = this.eqConfig.enabled ? this.eqConfig.gains[i] : 0;
      filter.gain.setTargetAtTime(targetGain, now, 0.03);
    });
    if (this.panner) {
      this.panner.pan.setTargetAtTime(
        this.eqConfig.enabled ? this.eqConfig.balance : 0,
        now,
        0.03,
      );
    }
    if (this.spatialGain) {
      this.spatialGain.gain.setTargetAtTime(this.eqConfig.spatialAudio ? 0.28 : 0, now, 0.05);
    }
  }

  public loadTrack(track: Track, autoPlay: boolean): void {
    this.stopSynth();
    this.stopMediaElement();
    this.currentTrack = track;
    this.positionSec = 0;
    this.synthStep = 0;

    if (track.fileUrl) {
      this.ensureContext();
      if (!this.audioEl) {
        this.audioEl = new Audio();
        this.audioEl.crossOrigin = 'anonymous';
        this.audioEl.addEventListener('ended', () => {
          this.isPlaying = false;
          this.onEndedCb?.();
        });
        this.mediaSource = this.ctx!.createMediaElementSource(this.audioEl);
        this.mediaSource.connect(this.getInputNode());
      }
      this.audioEl.src = track.fileUrl;
      this.audioEl.currentTime = 0;
    }

    if (autoPlay) {
      this.play();
    } else {
      this.isPlaying = false;
      this.onProgressCb?.(0, track.durationSec);
    }
  }

  public play(): void {
    if (!this.currentTrack) return;
    this.ensureContext();
    this.isPlaying = true;
    this.lastTickTime = performance.now();

    if (this.currentTrack.fileUrl && this.audioEl) {
      const expectedTrackId = this.currentTrack.id;
      const expectedTitle = this.currentTrack.title;
      void this.audioEl.play().catch((err: unknown) => {
        if (this.currentTrack?.id !== expectedTrackId) return;
        this.isPlaying = false;
        this.stopProgressLoop();
        const reason =
          err instanceof Error && err.message
            ? err.message
            : 'Playback blocked or unsupported format';
        this.onPlaybackErrorCb?.(`Unable to play "${expectedTitle}": ${reason}`);
      });
    } else {
      this.startSynth();
    }
    this.startProgressLoop();
  }

  public pause(): void {
    this.isPlaying = false;
    this.stopSynth();
    if (this.audioEl && !this.audioEl.paused) {
      this.audioEl.pause();
    }
    this.stopProgressLoop();
  }

  public seek(sec: number): void {
    if (!this.currentTrack) return;
    const clamped = Math.max(0, Math.min(this.currentTrack.durationSec, sec));
    this.positionSec = clamped;
    if (this.currentTrack.fileUrl && this.audioEl) {
      this.audioEl.currentTime = clamped;
    }
    this.onProgressCb?.(clamped, this.currentTrack.durationSec);
  }

  public getFrequencyBars(barCount = 24): number[] {
    if (!this.analyser || !this.isPlaying) {
      return Array.from({ length: barCount }, () => 0.06);
    }
    const data = new Uint8Array(this.analyser.frequencyBinCount);
    this.analyser.getByteFrequencyData(data);
    const result: number[] = [];
    const stride = Math.max(1, Math.floor(data.length / barCount));
    for (let i = 0; i < barCount; i++) {
      const value = data[Math.min(data.length - 1, i * stride)] / 255;
      result.push(Math.max(0.08, value));
    }
    return result;
  }

  private startSynth(): void {
    this.stopSynth();
    if (!this.currentTrack?.synth || !this.ctx) return;

    const recipe = this.currentTrack.synth;
    const stepMs = (60 / recipe.bpm / 2) * 1000; // eighth-note pulse

    const triggerStep = () => {
      if (!this.ctx || !this.isPlaying || !this.currentTrack?.synth) return;
      const now = this.ctx.currentTime;
      const chordIdx = Math.floor(this.synthStep / 8) % recipe.chords.length;
      const chord = recipe.chords[chordIdx];
      const input = this.getInputNode();

      // Warm sustained chord pad on bar downbeat
      if (this.synthStep % 8 === 0) {
        const chordDur = (stepMs * 8) / 1000;
        chord.forEach((midi, idx) => {
          const osc = this.ctx!.createOscillator();
          const lp = this.ctx!.createBiquadFilter();
          const env = this.ctx!.createGain();

          osc.type = idx === 0 ? 'sine' : recipe.waveform;
          osc.frequency.value = midiToFreq(midi);
          osc.detune.value = (idx - 2) * 3.5;

          lp.type = 'lowpass';
          lp.frequency.value = recipe.padWarmthHz;

          const peak = idx === 0 ? 0.14 : 0.052;
          env.gain.setValueAtTime(0.0001, now);
          env.gain.linearRampToValueAtTime(peak, now + 0.18);
          env.gain.exponentialRampToValueAtTime(0.0008, now + chordDur * 0.98);

          osc.connect(lp);
          lp.connect(env);
          env.connect(input);

          osc.start(now);
          osc.stop(now + chordDur);
        });
      }

      // Expressive plucked arpeggio voice
      const arpNoteIdx = recipe.arpPattern[this.synthStep % recipe.arpPattern.length] % chord.length;
      const arpMidi = chord[arpNoteIdx] + 12;
      const arpOsc = this.ctx.createOscillator();
      const arpEnv = this.ctx.createGain();
      arpOsc.type = 'sine';
      arpOsc.frequency.value = midiToFreq(arpMidi);

      arpEnv.gain.setValueAtTime(0.0001, now);
      arpEnv.gain.linearRampToValueAtTime(recipe.pulseGain, now + 0.015);
      arpEnv.gain.exponentialRampToValueAtTime(0.0005, now + (stepMs / 1000) * 1.45);

      arpOsc.connect(arpEnv);
      arpEnv.connect(input);
      arpOsc.start(now);
      arpOsc.stop(now + (stepMs / 1000) * 1.5);

      // Gentle low pulse on quarter beats
      if (this.synthStep % 2 === 0) {
        const kick = this.ctx.createOscillator();
        const kickEnv = this.ctx.createGain();
        kick.type = 'sine';
        kick.frequency.setValueAtTime(115, now);
        kick.frequency.exponentialRampToValueAtTime(42, now + 0.12);

        kickEnv.gain.setValueAtTime(0.0001, now);
        kickEnv.gain.linearRampToValueAtTime(recipe.pulseGain * 1.35, now + 0.008);
        kickEnv.gain.exponentialRampToValueAtTime(0.0005, now + 0.19);

        kick.connect(kickEnv);
        kickEnv.connect(input);
        kick.start(now);
        kick.stop(now + 0.21);
      }

      this.synthStep += 1;
    };

    triggerStep();
    this.synthTimer = window.setInterval(triggerStep, stepMs);
  }

  private stopSynth(): void {
    if (this.synthTimer !== null) {
      window.clearInterval(this.synthTimer);
      this.synthTimer = null;
    }
  }

  private stopMediaElement(): void {
    if (this.audioEl) {
      this.audioEl.pause();
    }
  }

  private startProgressLoop(): void {
    this.stopProgressLoop();
    const tick = (now: number) => {
      if (!this.isPlaying || !this.currentTrack) return;

      if (this.currentTrack.fileUrl && this.audioEl) {
        this.positionSec = this.audioEl.currentTime;
        const dur = Number.isFinite(this.audioEl.duration) && this.audioEl.duration > 0
          ? this.audioEl.duration
          : this.currentTrack.durationSec;
        this.onProgressCb?.(this.positionSec, dur);
      } else {
        const deltaSec = (now - this.lastTickTime) / 1000;
        this.lastTickTime = now;
        this.positionSec += deltaSec;
        if (this.positionSec >= this.currentTrack.durationSec) {
          this.positionSec = 0;
          this.stopSynth();
          this.isPlaying = false;
          this.onEndedCb?.();
          return;
        }
        this.onProgressCb?.(this.positionSec, this.currentTrack.durationSec);
      }

      this.rafId = window.requestAnimationFrame(tick);
    };
    this.rafId = window.requestAnimationFrame(tick);
  }

  private stopProgressLoop(): void {
    if (this.rafId !== null) {
      window.cancelAnimationFrame(this.rafId);
      this.rafId = null;
    }
  }

  public dispose(): void {
    this.pause();
    if (this.ctx) {
      void this.ctx.close();
      this.ctx = null;
    }
  }
}
