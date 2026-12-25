# Lock screen player

Adapted on 2026-12-25 from [TeamBitChord/BitChord, revision 7709344](https://github.com/TeamBitChord/BitChord/tree/7709344e7a1210945693155a7d61649e04b7bb0e), by the BitChord contributors, under [GNU GPL v3](../LICENSE). The port includes the four Android ui/lockscreen files, sharedUi LockScreenNowPlaying, the screen receiver in PlaybackService, the manifest activity, AppSettings preferences, SettingsSheet rows and lock_screen translations.

Aurelis supplies the existing session, favorite command, lyrics providers, Coil and Canvas rendering. The activity has its own task and releases playback observers when stopped. Android retains the keyguard and can reject background starts even with overlay access. No full-screen notification, accessibility service or second audio session is required.
