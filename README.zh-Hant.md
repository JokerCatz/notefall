<img src="docs/banner.jpg" width="100%" alt="notefall">

# notefall

[English](README.md) | 繁體中文 | [简体中文](README.zh-Hans.md)

練鋼琴用的 Android App：曲子以落下音符或捲動譜顯示，數位鋼琴透過藍牙 MIDI 一起演奏，你彈的內容可以評分或錄下來。App 本身不發聲，聽到的聲音都來自鋼琴。

## 畫面截圖

![落下音符](docs/screenshots/falling.png)

![捲動譜](docs/screenshots/sheet.png)

![練習中，附評分列](docs/screenshots/practice.png)

![自由彈奏與錄音](docs/screenshots/free-play.png)

![曲庫](docs/screenshots/library.png)

## 功能

- 落下音符或捲動大譜表，隨時切換。
- 右手、左手、伴奏各選「自己彈」、「鋼琴彈」或「靜音」。左右手由檔案推斷，也可以重新指定。
- 等待模式、評分（完美、好、漏、錯）、整小節循環、速度 50% 到 150%、倒數、可拖曳的進度條。
- 自由彈奏：在鋼琴或螢幕上彈的音往上飄；可錄音、重放、改名、刪除。
- 曲庫：曲包、搜尋、分類、長度篩選、排序、最近、最愛；也可以開啟單一 MIDI 檔。
- 可連任何 BLE-MIDI 裝置，記住常用的那台，有多台可選時會詢問。
- 英文、繁體中文、簡體中文。

## 需要什麼

- Android 9 以上的平板，橫向使用。
- 有藍牙 MIDI 的數位鋼琴，或 BLE-MIDI 轉接器。鋼琴一次只接受一條藍牙連線，請先關掉其他正在使用它的 App。

## 建置與安裝

需要 JDK 21（開發時使用的版本）和含 platform 36 的 Android SDK。Gradle wrapper 會取得 Gradle 9.4.1（Android Gradle plugin 9.2.1、Kotlin 2.3.21）。用 `ANDROID_HOME` 指定 SDK，或在 `local.properties` 寫 `sdk.dir=/path/to/Android/Sdk`。

```sh
make test   # 單元測試與 release 編譯
make apk    # debug APK，複製到 out/notefall-debug.apk
adb install -r out/notefall-debug.apk
```

`make release` 會把縮減過的 release APK 建置到 `out/`。簽章用的 keystore 寫在屬性檔 `$NOTEFALL_SIGNING`，或 `~/.config/notefall/signing.properties`（鍵名 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`）；沒有這個檔案時，APK 不簽章。

`tools/release.sh VERSION [--dry-run]` 會在 GitHub 發布版本，說明取自 [CHANGELOG.md](CHANGELOG.md)。

## 曲庫

**App 不附任何曲子，請自備 MIDI 檔。** 單一檔案可以直接在 App 裡開啟。要做成曲庫，資料夾結構如下：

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

曲包需要 `id` 和 `manifestUrl`，曲子需要 `id` 和 `file`，其他欄位可省略。`manifestUrl` 相對於曲庫資料夾，`file` 相對於 `packs/<id>/`。`duration` 單位是秒。細節見 [docs/design.md](docs/design.md)。用 adb 把資料夾複製到已連接的裝置：

```sh
tools/push-library.sh [-s SERIAL] LIBRARY_DIR
```

App 從 `/sdcard/Android/data/pro.ox1ab.notefall/files/library/` 讀取。解除安裝 App 會一併刪除。

## 目前狀態

在模擬器上測試過，並在一支手機上用兩個 BLE-MIDI 裝置短暫試過（自由彈奏：聲音和按鍵顯示正常）；曲子播放的時間精度、評分手感和平板版面尚未在實機上驗證。裝置選擇畫面和記住常用裝置是在那次測試之後寫的，只有挑選裝置的邏輯有單元測試。

## 尚未做的

- 延遲校正。
- 刻版樂譜與 MusicXML。
- App 內發聲。
- 節拍器。

## 隱私

App 唯一的網路請求是檢查新版本：啟動時每天最多一次，以及你手動檢查時，向 GitHub 讀取本儲存庫的最新版本；只有在你點「更新」時才從那裡下載。在設定裡關掉自動檢查後，除非你按下按鈕，否則不會連網。沒有任何分析追蹤，也不需要帳號。

## 授權

GPLv3，見 [LICENSE](LICENSE)。

## 致謝

notefall © 其貢獻者；見 [NOTICE](NOTICE)。

- 左右手推斷、評分與等待模式的規則移植自 [sightread](https://github.com/sightread/sightread)（GPLv3，© 其作者）；曲庫資料夾的結構沿用 sightread。
- 圖示與橫幅圖是用 AI 影像模型產生的。
- 使用的函式庫：Kotlin 與 AndroidX / Jetpack Compose（Apache 2.0）。
