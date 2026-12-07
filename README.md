# IPTV Player

A lightweight Android IPTV player for phones, tablets, and Android TV boxes.

**License:** [MIT](LICENSE) · **minSdk 19** · **targetSdk 35** · **Kotlin** · **ExoPlayer 2.18**


## 中文

轻量 Android IPTV 播放器，适配手机、平板和电视盒子以及Android4.4.2-17。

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
