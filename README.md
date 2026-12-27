# コエノート

コエノートは会話を録音しながら発言者つきの日本語の文章にするアプリです。iOSとAndroidで動きます。音声の解析はすべて端末の中で行い、音声も文章も外部へ送りません。Androidのアプリは通信の権限を宣言していません。

## できること

- 録音ボタンを押すと話した内容が少し遅れて順に文字になります。
- 画面をロックしていてもほかのアプリを使っていても録音と文字起こしが続きます。
- 話者分離の結果を発言者として表示します。発言者の名前はまとめて変更できます。
- よく出る人名や用語を登録すると、次の録音からその言葉になりやすくなります。
- 会話の全文を見ながら、押した発言をその場で直せます。発言を分けることも、前の発言につなぐこともできます。直した内容は、その録音の画面を離れるまで1つずつ元に戻せます。
- 音声を再生すると、話している発言に色が付き、画面が追いかけます。
- 発言ごとに本文の修正、発言者の付け替え、2つへの分割ができます。同じ人が別々の発言者になったときは、1人にまとめてください。
- 発言を押すとその位置から音声を再生します。
- 起動したときと背面から戻ったときに、Face IDや指紋、端末のパスコードで認証します。ユーザー登録は不要です。

## 動作環境

| OS | バージョン | メモリ |
|---|---|---|
| iOS | 17以上 | 6GB以上 |
| Android | 10以上（arm64） | 6GB以上 |

アプリの容量は約550MBで、大部分がモデルです。Androidでは初回の起動でモデルを複製するため、約1GBの空きを用意してください。録音の容量は1時間あたり約115MBです。

## 使っているモデル

文字起こしには[Kanaria v1.0](https://huggingface.co/Parakeet-Inc/kanaria)、話者分離には[Nemotron 3 Diarization](https://huggingface.co/nvidia/Nemotron-3-Diarization)を使います。句読点は[japanese-punctuation-onnx](https://huggingface.co/AstroNier/japanese-punctuation-onnx)で補います。推論は[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)が担当します。

声の似た人どうしが、1人の発言者にまとまることがあります。文字の誤りも残るので、大事な内容は音声を聞いて確かめてください。

## 構成

| 場所 | 役割 |
|---|---|
| `core` | 音声の切り出し、発言の組み立て、編集、保存、録音の状態管理 |
| `shared` | Compose Multiplatformの画面と、iOSのマイクや認証 |
| `androidApp` | Androidのマイク、サービス、認証 |
| `iosApp` | iOSアプリの起動部分 |
| `native` | 発話の判定、文字起こし、話者分離をまとめたC++層 |
| `models` | モデルの設定 |

録音側の仕事は音声をファイルに書き足すことだけです。文字起こし側はそのファイルを最長15秒ずつ読み、文字を保存したら音声をメモリから捨てます。処理した位置も記録するので、途中でアプリが終了しても次の起動で続きから再開できます。

設計の全体と技術を選んだ理由は[設計書](docs/design.md)にあります。

## ビルドの準備

macOSとXcode、JDK 21、Android SDK、NDK 28.2、CMake、[XcodeGen](https://github.com/yonaskolb/XcodeGen)が必要です。最初にモデルを取得し、推論エンジンをビルドしてください。取得したファイルはSHA-256で照合します。

```bash
scripts/fetch-models.sh
scripts/build-native.sh
```

### Android

```bash
./gradlew :androidApp:installDebug
```

### iOS

`iosApp/Config.xcconfig.example`を`iosApp/Config.xcconfig`にコピーし、`DEVELOPMENT_TEAM`に自分のチームIDを書きます。

```bash
scripts/prepare-models.sh
cd iosApp
xcodegen
open Koenote.xcodeproj
```

## モデルの差し替え

`models`の下にフォルダーを作り、`model.json`とモデルのファイルを置きます。

```json
{
  "id": "kanaria-v1.0-q8",
  "type": "transducer",
  "files": {
    "encoder": "encoder.q8.onnx",
    "decoder": "decoder.onnx",
    "joiner": "joiner.onnx",
    "tokens": "tokens.txt"
  },
  "featureDim": 80,
  "threads": 2,
  "addPunctuation": true,
  "chunk": {
    "maxSeconds": 15,
    "silenceSeconds": 0.4,
    "searchSeconds": 6,
    "speechThreshold": 0.4
  }
}
```

| 項目 | 意味 | 範囲 |
|---|---|---|
| `type` | モデルの種類。`transducer`、`nemo_transducer`、`sense_voice`に対応 | — |
| `files` | ファイル名。`sense_voice`では`model`と`tokens`だけを書く | — |
| `featureDim` | 音響特徴量の次元数 | 1〜512 |
| `threads` | 推論に使うスレッド数 | 1〜8 |
| `wordScore` | 登録した言葉を優先する強さ。`transducer`だけで使い、省くと3になる | 0.5〜10 |
| `addPunctuation` | 句読点を付け直すかどうか。モデルが句読点を出すなら書かない | `true`、`false` |
| `maxSeconds` | 1回に文字にする音声の上限 | 1〜60 |
| `silenceSeconds` | 発言の区切りとみなす無音の長さ | 0.1〜5 |
| `searchSeconds` | 上限に達したとき、切る位置を探す範囲 | 0.5〜`maxSeconds` |
| `speechThreshold` | 声とみなす強さ。小さいほど小声も拾う | 0.05〜0.95 |

`maxSeconds`には使うモデルが受け付ける長さ以下の値を書いてください。Kanariaは60秒を超える音声を処理できません。話者分離の設定は`models/diarization/diarization.json`にあります。

ビルドでは使うフォルダーの名前を指定します。

```bash
./gradlew :androidApp:installDebug -Pkoenote.model=フォルダー名
xcodebuild -project iosApp/Koenote.xcodeproj -scheme Koenote build KOENOTE_MODEL=フォルダー名
```

設定に誤りがあると、アプリが理由を表示します。その間も録音はできます。

## テスト

```bash
./gradlew :core:jvmTest :shared:jvmTest
scripts/test-native.sh
```

テストが実装の誤りを見つけられるかは、変異テストで確かめます。

```bash
./gradlew :core:mutationTest
python3 scripts/surviving-mutants.py core/build/reports/pitest/mutations.xml core/src/commonMain/kotlin
```

Androidの端末では、録音中の回転や連打も試します。端末のロックを解除してから実行してください。普段使うアプリとは別のアプリとして入るので、録音には触れません。

```bash
./gradlew :androidApp:connectedDeviceTestAndroidTest
```

## ライセンス

このリポジトリのソースコードは[MITライセンス](LICENSE)です。

同梱するモデルとライブラリのライセンスは、`licenses`とアプリの「ライセンス」画面にあります。テスト用の音声には[JVNVコーパス](https://sites.google.com/site/shinnosuketakamichi/research-topics/jvnv_corpus)（CC BY-SA 4.0）の一部を使っています。この音声はアプリに入っていません。
