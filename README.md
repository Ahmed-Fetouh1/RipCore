<h1 align="center">RipCore</h1>
<p align="center">Free, open-source video, reel, story, sound and photo saver for Android 10+.</p>
<p align="center"><a href="https://github.com/Ahmed-Fetouh1/RipCore/releases/latest/download/RipCore.apk"><b>⬇️ Download the APK</b></a></p>

## Features
- Control center tile and share menu with a small floating panel
- YouTube, Facebook, Instagram and many other sites
- Instagram posts, reels, stories and sounds (after signing in on your phone)
- MP4 in several qualities, MP3, M4A and photos
- In-app updates, problem reports and feature requests

## Install
1. Download the APK and open it.
2. Allow installing from your browser when Android asks.
3. Add the **RipCore** tile to your control center.

## Limits
Private or DRM-protected content does not download. Sites change often, so some links may fail. Telegram stories are not supported.
Save only content you own or have permission to keep, and follow each platform's terms.

## Developer
**Ahmed Fetouh** (BatMan.EG): [Instagram](https://www.instagram.com/core.f80/) · [LinkedIn](https://www.linkedin.com/in/ahmed-fetouh/) · [GitHub](https://github.com/Ahmed-Fetouh1)

## Make a signing key (once, Windows PowerShell with a JDK installed)
    keytool -genkeypair -keystore key.jks -alias smartsaver -keyalg RSA -keysize 2048 -validity 10000
    [Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\key.jks")) | Set-Clipboard

In GitHub, open Settings → Secrets and variables → Actions. Add `KEYSTORE_B64` (paste) and `KEYSTORE_PASSWORD`.
Keep `key.jks` private and backed up. Never upload it to the repository.

## License
GPL-3.0
