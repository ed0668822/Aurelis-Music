# Lock screen player

Adapted on 2026-12-25 from [TeamBitChord/BitChord, revision 7709344](https://github.com/TeamBitChord/BitChord/tree/7709344e7a1210945693155a7d61649e04b7bb0e), by the BitChord contributors, under [GNU GPL v3](../LICENSE). The port includes the four Android ui/lockscreen files, sharedUi LockScreenNowPlaying, the screen receiver in PlaybackService, the manifest activity, AppSettings preferences, SettingsSheet rows and lock_screen translations.

Aurelis supplies the existing session, favorite command, lyrics providers, Coil and Canvas rendering. The activity has its own task and releases playback observers when stopped. Android retains the keyguard and can reject background starts even with overlay access. No full-screen notification, accessibility service or second audio session is required.

## Release review

The existing DEFAULT preset uses Plus Jakarta Sans and Inter (SIL Open Font License). LEGACY still selects the bundled SF Pro Display weights. Their embedded Apple license does not establish Android redistribution rights. Before distributing an APK, confirm a separate grant or replace those files with licensed alternatives. No new font binaries are included in this change.

On physical devices, compare system controls with the custom setting off, with overlay access denied and after granting it. Check delayed locks, fingerprint unlock, cancellation, the torch, headset commands, pausing, AutoMix transitions, synced lyrics, Canvas and screen-off battery use. Repeat on stock Android, One UI and HyperOS. Verify both presets at system accessibility scales, RTL layout, and persistence after process recreation.
