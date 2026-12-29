<img src="docs/banner.jpg" width="100%" alt="notefall">

# notefall

[English](README.md) | [繁體中文](README.zh-Hant.md) | 简体中文

练钢琴用的 Android 应用：曲子以下落音符或滚动乐谱显示，数码钢琴通过蓝牙 MIDI 一起演奏，你弹的内容可以评分或录下来。应用本身不发声，听到的声音都来自钢琴。

## 界面截图

![下落音符](docs/screenshots/falling.png)

![滚动乐谱](docs/screenshots/sheet.png)

![练习中，带评分栏](docs/screenshots/practice.png)

![自由弹奏与录音](docs/screenshots/free-play.png)

![曲库](docs/screenshots/library.png)

## 功能

- 下落音符或滚动大谱表，随时切换。
- 右手、左手、伴奏分别选择“自己弹”“钢琴弹”或“静音”。左右手根据文件推断，也可以重新指定。
- 等待模式、评分（完美、好、漏、错）、按整小节循环、速度 50% 到 150%、预备拍、可拖动的进度条。
- 自由弹奏：在钢琴或屏幕上弹的音向上飘；可以录音、回放、重命名、删除。
- 曲库：曲包、搜索、分类、时长筛选、排序、最近、收藏；也可以打开单个 MIDI 文件。
- 可连接任何 BLE-MIDI 设备，记住常用的那台，有多台可选时会询问。
- 英文、繁体中文、简体中文。

## 需要什么

- Android 9 及以上的平板，横屏使用。
- 带蓝牙 MIDI 的数码钢琴，或 BLE-MIDI 适配器。钢琴一次只接受一个蓝牙连接，请先关掉其他正在使用它的应用。

## 构建与安装

需要 JDK 21（开发时使用的版本）和包含 platform 36 的 Android SDK。Gradle wrapper 会下载 Gradle 9.4.1（Android Gradle plugin 9.2.1、Kotlin 2.3.21）。用 `ANDROID_HOME` 指定 SDK，或在 `local.properties` 里写 `sdk.dir=/path/to/Android/Sdk`。

```sh
make test   # 单元测试与 release 编译
make apk    # debug APK，复制到 out/notefall-debug.apk
adb install -r out/notefall-debug.apk
```

`make release` 会把缩减过的 release APK 构建到 `out/`。签名用的 keystore 写在属性文件 `$NOTEFALL_SIGNING`，或 `~/.config/notefall/signing.properties`（键名 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`）；没有这个文件时，APK 不签名。

`tools/release.sh VERSION [--dry-run]` 会在 GitHub 发布版本，说明取自 [CHANGELOG.md](CHANGELOG.md)。

## 曲库

**应用不附带任何曲子，请自备 MIDI 文件。** 单个文件可以直接在应用里打开。要做成曲库，文件夹结构如下：

```
index.json
packs/<id>/manifest.json
packs/<id>/songs/*.mid
```

```json
{"packs": [{"id": "starter", "title": "Starter", "level": 1, "songCount": 1,
            "manifestUrl": "packs/starter/manifest.json"}]}
```

```json
{"songs": [{"id": "s1", "file": "songs/s1.mid", "title": "Paper Boat", "difficulty": 1.5,
            "duration": 42, "category": "folk", "series": "", "composer": ""}]}
```

曲包需要 `id` 和 `manifestUrl`，曲子需要 `id` 和 `file`，其他字段可省略。`manifestUrl` 相对于曲库文件夹，`file` 相对于 `packs/<id>/`。`duration` 单位是秒。细节见 [docs/design.md](docs/design.md)。用 adb 把文件夹复制到已连接的设备：

```sh
tools/push-library.sh [-s SERIAL] LIBRARY_DIR
```

应用从 `/sdcard/Android/data/pro.ox1ab.notefall/files/library/` 读取。卸载应用会一并删除。

## 当前状态

在模拟器上测试过，并在一部手机上用两个 BLE-MIDI 设备短暂试过（自由弹奏：声音和按键显示正常）；曲子播放的时间精度、评分手感和平板布局尚未在实机上验证。设备选择界面和记住常用设备是在那次测试之后写的，只有挑选设备的逻辑有单元测试。

## 尚未实现

- 延迟校准。
- 刻版乐谱与 MusicXML。
- 应用内发声。
- 节拍器。

## 隐私

应用唯一的网络请求是检查新版本：启动时每天最多一次，以及你手动检查时，向 GitHub 读取本仓库的最新版本；只有在你点“更新”时才从那里下载。在设置里关掉自动检查后，除非你按下按钮，否则不会联网。没有任何分析追踪，也不需要账号。

## 许可证

GPLv3，见 [LICENSE](LICENSE)。

## 致谢

notefall © 其贡献者；见 [NOTICE](NOTICE)。

- 左右手推断、评分与等待模式的规则移植自 [sightread](https://github.com/sightread/sightread)（GPLv3，© 其作者）；曲库文件夹的结构沿用 sightread。
- 图标与横幅图是用 AI 图像模型生成的。
- 使用的库：Kotlin 与 AndroidX / Jetpack Compose（Apache 2.0）。
