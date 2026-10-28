# WakeUp

An Alarmy-style alarm clock for Android that can wake you up with a Spotify song or playlist.

- Spotify playback (via the official App Remote SDK) with fade-in and auto-resume if paused
- Falls back to the phone's alarm sound if Spotify can't start
- Missions to turn it off: math problems, shaking, scanning a barcode/QR code, walking steps, and photographing an item
- Snooze, repeat days, labels, vibration
- Share any song or playlist from Spotify to WakeUp to make an alarm with it

## Install

Every push to `main` builds a new APK. Open the repo's **Releases** page on your phone, download `WakeUp.apk` from the latest build, and open it.

## Spotify setup (one time)

Open WakeUp → Settings and follow the steps there. You'll create a free app in the Spotify Developer Dashboard and add:

- Redirect URI: `wakeup://callback`
- Android package: `com.shaun.wakeup`
- SHA-1: `D9:B0:29:E9:60:98:D2:20:75:3A:85:4B:BA:93:77:D5:E5:30:35:0E`

Then paste the Client ID into WakeUp and tap **Save & connect Spotify**. Spotify Premium is needed to play a specific song.
