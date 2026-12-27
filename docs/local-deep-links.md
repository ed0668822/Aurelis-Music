# Local Deep Links · Android

## Scope and behavior

The shared HTTPS URLs remain on `music.youtube.com`, including the informational
`source=aurelis` query parameter. Android chooses the receiving application before
Aurelis can parse that parameter. No new server, verified domain, custom redirect,
permission, UI, database migration or Replay behavior is introduced. The receiving
messenger/browser controls the preview and can choose to keep links in its own
web view. Aurelis does not guarantee a thumbnail or override external apps.

## Dependency map

- `AndroidManifest.xml`: explicitly scoped HTTP/HTTPS content paths for
  `music.youtube.com`, `youtube.com`, `www.youtube.com`, `m.youtube.com`, and
  `youtu.be`; no claim of ownership (`autoVerify` is not enabled).
- `playback/MusicLink.kt`: builds original share links, accepts VIEW and SEND,
  validates supported hosts and IDs, prefers the first supported link in shared
  text, and publishes one LinkRequest via the existing pending flow.
- `MainActivity.kt`: onCreate/onNewIntent consume the intent; onResume reads the
  current user's link authorization on Android 12+ (Logcat tag AurelisMusicLink,
  host/status only). The existing shared-source action re-enters MusicLink rather
  than launching a generic external ACTION_VIEW. The existing composition receives
  Track, Playlist, Page, Search or LocalFile and uses the existing navigation and
  playback contracts. Voice search, OAuth and room links remain separate.
- Android CI: the existing five-job `.github/workflows/android.yml`, including
  signed Release ARM64 and ARM32. No extra workflows or tests are added.

## User setup (Android 12+)

1. Open Android Settings → Apps → Aurelis Music → Open by default.
2. Enable Open supported links and select `music.youtube.com`. Optionally select
   `youtu.be`, `youtube.com`, `www.youtube.com` and `m.youtube.com` for regular
   YouTube links. Names vary by manufacturer.
3. If YouTube/YouTube Music controls those hosts, remove its conflicting
   assignments in its own Open by default settings and select Aurelis again.
4. Tap an actual shared link from an external app. A browser or messenger that
   handles URLs internally may require Open externally or Share → Aurelis.
5. Without Aurelis, the original HTTPS link continues to open in YouTube or a
   browser according to the recipient's settings.

Only Android and the receiving user may authorize these domains. A marker in a URL
cannot replace this authorization, and a new install may need setup again.

## Local diagnosis (no settings changes)

For a connected test device, inspect the installed flavor's own package (production
`com.music.aurelis`, debug `com.dev.aurelis`):

```sh
adb shell pm get-app-links --user cur com.music.aurelis
adb logcat -d -s AurelisMusicLink:I
```

Use an actual link that the tester owns or is authorized to access. Confirm
resolution outside Aurelis with Android Settings or `cmd package resolve-activity`,
then open it normally in the originating app. Check installed/authorized,
installed/not authorized, not installed, app cold/warm, and competing YouTube
handlers. Verify watch, short, playlist, album, artist and search URLs; test
unrelated URLs before a supported shared URL, invalid IDs and lookalike hosts.
Check that a shared-source action stays within Aurelis and that the link preview
is unchanged in the receiving app when supported. CI cannot certify another app's
preview behavior or a user's real phone selection. No device setup is performed
automatically.
