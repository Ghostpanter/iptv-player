# IPTV Player

A lightweight Android IPTV player for phones, tablets, and Android TV boxes.

**License:** [MIT](LICENSE) · **minSdk 19** · **targetSdk 35** · **Kotlin** · **ExoPlayer 2.18**

中文说明见下方。

## Features

- Launch straight into playback and resume the last channel
- M3U / M3U8 playlists (remote URL or local file import)
- Optional XMLTV EPG (remote or local `.xml` / `.xml.gz`)
- Remote-friendly OK channel menu (groups · channels · programme)
- Translucent EPG grid overlay (MENU) over live video
- Channel up/down with neighbour preload
- Adjustable menu backing opacity
- Safe-area padding for non-standard 1080p / ultra-wide panels
- Server addresses are masked in the UI (placeholders only)

## Build

Requirements: JDK 17, Android SDK (compile SDK 35).

```bash
./gradlew :app:assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

Debug:

```bash
./gradlew :app:assembleDebug
```

The release build in this repository is signed with the debug keystore for convenience. Replace the signing config before distributing a store build.

## Import a local playlist

1. Open **Settings → Import local file**, or add/edit a playlist and choose **Import local playlist**.
2. Pick an `.m3u` / `.m3u8` file (UTF-8 or GBK). `#EXTM3U` is optional.
3. Optionally import a local XMLTV EPG and attach it to the same playlist.
4. Files are copied into app-private storage so they keep working after the picker grant expires.

Example remote placeholders used in the UI (replace with your own server):

- `http://example.com/jsott`
- `http://nas.example.com:8088`

## Icon

Launcher artwork lives under [`art/`](art/) (1024×1024 master) and [`branding/`](branding/). The mark uses the in-app forest-dark palette (`#0C1210` / `#161E1B` bezel, `#2BB673` play triangle, thin `#E6B84D` cue). Adaptive + legacy mipmaps are in `app/src/main/res/mipmap-*`.

## Privacy note

The UI never shows your real playlist host. Lists, toasts, and errors use placeholders such as `http://example.com/jsott`. The real URL is stored only on-device for requests.

---

## 中文

轻量 Android IPTV 播放器，适配手机、平板和电视盒子。

### 功能概览

- 启动即播，续播上次频道
- 支持网址或本地导入 M3U / M3U8，以及可选 XMLTV 节目单
- 遥控器确认键打开三列频道菜单；菜单键打开透明节目单网格
- 上下换台预加载；菜单背景深浅可调；非标分辨率安全边距
- 界面地址脱敏，只显示占位地址

### 编译

需要 JDK 17 与 Android SDK（compileSdk 35）：

```bash
./gradlew :app:assembleRelease
```

### 本地导入

设置 →「导入本地文件」，选择 `.m3u` / `.m3u8`（支持 UTF-8 / GBK），可选导入本地 XMLTV。文件会复制到应用私有目录。

本项目以 **MIT** 协议开源。
