# SmartSaver
Open-source video, reel and photo downloader for Android 10+ (arm64), built on yt-dlp. License: GPL-3.0.

## Build the APK (no PC tools needed)
1. Create a public GitHub repository and upload these files, including the `.github` folder.
2. Open **Actions → Release → Run workflow**.
3. Download the `SmartSaver` artifact, unzip it and install the APK.

## Publish updates
Before the first release, create one signing key and keep it safe:

    keytool -genkeypair -keystore key.jks -alias smartsaver -keyalg RSA -validity 10000
    base64 -w0 key.jks

Add the output as the repository secret `KEYSTORE_B64` and the password as `KEYSTORE_PASSWORD`.
Then push a tag such as `v1.0.1`. Without the key, new APKs cannot install over old ones.

## Use
- Sign in to Instagram in the app to get full carousels and reels. The session stays on your phone.
- Share a link from any app to SmartSaver.
- Or copy a link and tap the **Save copied link** tile (edit your control center to add it).

## Limits
- Private, login-only and DRM-protected content does not download.
- All photos of a post: signed-in Instagram only. Elsewhere, one preview image.
- Only download content you own or have permission to save. Some platforms forbid downloading in their terms.

Support: open a GitHub issue.
