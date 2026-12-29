# NPRO — Android V7.13 (All-in-One)

Clean YouTube-inspired redesign. Installs over v2.0/v1.0, history and
settings kept. Package com.npro.youtubedownloader, versionCode 20.

## Screens
- HOME: NPRO header, search/paste bar, YouTube/TikTok/Facebook/More
  platform cards, Trending Videos (real YouTube search results),
  Recently Downloaded
- EXPLORE: YouTube search + All/Music/Live/Gaming categories, video
  cards with thumbnail/duration/channel/views, three-dot menu
  (Download / Share / Open in YouTube)
- PLAYER: official YouTube embed player (quality/captions/fullscreen
  in its menu), Download / Share / YouTube actions, Up Next related
- DOWNLOAD VIDEO: summary card, quality radio list BEST AVAILABLE /
  2160p 4K (HDR badge when source is HDR) / 1440p 2K / 1080p / 720p /
  480p / 360p with real resolution + codec, unavailable disabled,
  MP4/MP3 format cards, size estimate, Download Now
- DOWNLOADING: big ring %, speed, downloaded/total, speed graph,
  Pause/Resume, Cancel, Download Details (format/quality/save path)
- DOWNLOADS: All/Videos/Audio categories with counts, search, sort,
  open/share/delete, Clear All, Open Folder, in-progress card
- HISTORY: Watched / Downloaded tabs, tap to replay/open, remove one,
  Clear History
- PROFILE: storage info + clear cache, download defaults, preferred
  playback speed, Light/Dark theme, accent color, notifications, About

## Sources (honest limits)
- YouTube: real search, official embed playback, download with real
  available resolutions only (H.264 / AV1 MP4 / VP9 WebM merged in-app).
  Never upscaled or faked. Private/age-restricted cannot download.
- TikTok / Facebook: paste a PUBLIC video link; the app extracts the
  public video file from the page. Private or login-only links fail
  with a plain message. No login, no DRM/protection bypass.
- More: paste a direct MP4/WebM/MP3/M4A file link.
- MP3: phone MP3 encoder when available, else honest M4A fallback.
- Download only videos you own or have permission to save.

## Build
Android Studio: open this folder, Gradle sync (AGP 8.5.2, Kotlin
1.9.24, compileSdk 34, minSdk 26), Run or Build APK.
Manual Linux build: ./build-apk.sh (aapt2 + kotlinc + d8).
Native Kotlin Views, zero third-party dependencies (no Compose/Media3),
ui / data / database / repository / viewmodel / model / utils packages.
