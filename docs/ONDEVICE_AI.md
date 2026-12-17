# 端末AI（ONDEVICE_AI）— v0.30.0

スクリプトから端末AI（Gemini Nano）を使えるようにした組み込みの正本。
設計は「端末AI組み込みガイド_ホリホリからカオスTODOへ」（アイデアホリホリで
実機動作している方式）と、personal-color-check v1.9.x の Kotlin ネイティブ
実装の実績に沿う。Scriptlet は Kotlin ネイティブなので、ガイドの
「プラグイン＋1ファイル集約」を ML Kit GenAI の薄いラッパー＋状態機械として
読み替えた。

## JS API

```js
const text = await AI.generate("プロンプト");
```

- 成功すると生成テキスト（文字列）が返る。
- 使えない端末・モデル未準備・生成失敗はすべて例外になる。スクリプトは
  try/catch で囲み、失敗時は代わりの表示（定型文など）に倒すのが約束。
- モデルはスクリプト実行中には絶対にダウンロードしない。準備はヘルプ画面の
  「端末AIの診断」からだけ。

## 構成

- `engine/OnDeviceAi.kt` に全部集約:
  - `AiTextClient`（抽象）＋ `MlKitAiClient`（ML Kit GenAI Prompt
    `com.google.mlkit:genai-prompt:1.0.0` の薄いラッパー）
  - `OnDeviceAi`（状態機械）: 状態は AVAILABLE / NEEDS_DOWNLOAD /
    DOWNLOADING / UNAVAILABLE / CHECK_FAILED の5値（ガイドの4値＋
    ダウンロード中）。確定状態はプロセス内にキャッシュ。
  - タイムアウト: 状態確認 6秒 / モデルDL 120秒 / 生成 12秒（1回あたり）。
    AICore の呼び出しが返ってこなくても必ず結果かエラーになる。
  - probe: 状態確認が失敗（CHECK_FAILED）しても生成を直接試し、成功したら
    AVAILABLE に昇格させる。
  - 生成失敗は1秒置いて1回だけ再試行（AICore の初回ウォームアップ失敗対策）。
  - プロンプト上限 4,000 文字。失敗の詳細（例外クラス＋メッセージ、300字まで）は
    `lastErrorDetail` に保全し、ヘルプの診断で読める。
- `engine/ScriptEngine.kt`: `__aiGenerate` を QuickJS の asyncFunction として登録。
- `engine/Prelude.kt`: `AI.generate` の JS 側定義。
- ヘルプ画面（MainActivity の HelpScreen）に診断3点セット:
  状態を確認 / モデルを準備 / 生成を試す。

## Google Playで配るための決まり（v0.30.2）

- 対象年齢は18歳以上。ML Kit GenAIの追加規約が、18歳未満が使う可能性の高いアプリでの利用を禁じているため。
- 生成した文章は、アプリを離れずに報告できること（Google Playの生成AIポリシー）。`ui/AiReport.kt` がGoogleフォームをダイアログの中に表示する。入口はヘルプの「端末AIの診断」と、`AI.generate` を使うスクリプトのプレビューの下。直近の生成文（`OnDeviceAi.lastOutput`、保存しない）を最初から入れておく。
- フォームの質問を作り直すと項目番号（`entry.…`）が変わる。変えたら `AiReport` も直す。
- ML Kitは識別子・診断・利用状況をGoogleへ送る。公開しているプライバシーポリシーとデータセーフティの回答を、これに合わせておく。

## ビルド設定の注意（ガイド最大の罠）

- release は R8 を有効にしている（Google Playが2027-02-15から、10MBを超えるDEXに
  圧縮・最適化・難読化を求めるため）。端末AIが通るクラス（ML Kit・Play services・
  送信部品）は `app/proguard-rules.pro` で丸ごと保持し、変換させない。
- 以前は「R8 が ML Kit GenAI のクラスを変換すると、実機で生成だけが静かに死ぬ」
  という報告のため切っていた。エミュレータには AICore が無く、この壊れ方は見えない。
  **R8・保持ルール・`genai-prompt` の版を変えたら、配る前に対応機種の release 版で
  ヘルプの「生成を試す」を実行する。**
- 確認済み: 2026-12-17、Pixel 10 Pro（Android 17、AICore 26.11.12.4）、0.31.0（55）の
  R8有効のrelease版（アプリIDだけ検証用に変更）、`genai-prompt` 1.0.0。「状態を確認」
  「生成を試す」と、見本「🤖 AIのひとこと」で生成できた。
- minSdk 26（既存のまま）。

## サンプル

- プリセット「🤖 AIのひとこと」（キー `ai-hitokoto`）: 端末AIに今日の
  ひとことを生成させ、使えない端末では日替わり定型文に倒れる実例。
  フィードのサンプル表示は生成スタブの文面で固定（feed_previews.json）。

## テスト

- `OnDeviceAiTest`（フェイククライアントで状態機械を検証）: 生成成功 /
  probe / 1回再試行 / 2回失敗で例外＋詳細保全 / NEEDS_DOWNLOAD・UNAVAILABLE の
  fail-fast / モデル準備後の生成 / 空・長すぎるプロンプトの拒否。
- 実機での生成そのもの（Nano の実挙動・モデルのDL可否）は実機待ち行列。
  状態はヘルプの診断3点セットで本人が確認できる。
