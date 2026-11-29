# Scriptletのスクリーンショット検証

Paparazzi 1.3.5でPixel 5の画面をJVM上に描画し、基準画像と比較する。テストは `app/src/test/java/app/scriptlet/ScreenshotTest.kt` にある。

| テスト | 撮影する状態 |
| --- | --- |
| マイセット | 初回に保存される天気と年末カウントダウンの2本 |
| オンボーディング | 1ページ目 |
| 編集 | 保存済みの東京の天気テンプレート |
| フィード | 同梱のサンプルプレビューと、初回から保存済みの天気カード |

各テストは一時ストレージを使い、初回シードを固定IDで実行する。マイセットは配置済みウィジェットがない状態を撮影する。フィードは同梱のプレビューとCanvas描画を用意してから撮影する。JavaScriptの実行とネットワーク接続は不要。

## 実行

Gradle 8.9、JDK 17、Android SDK Platform 35・36をインストールする。アプリはAPI 36でコンパイルし、JVMテストではPaparazziが読み込めるAPI 35のスタブを使う。

```sh
gradle :app:verifyPaparazziDebug
```

差分画像は `app/build/paparazzi/failures/` に生成される。期待画像、差分、実際の描画を見比べて原因を確認する。

意図した画面変更を基準に反映するときは記録タスクを使う。基準画像は `app/src/test/snapshots/images/` にある。

```sh
gradle :app:recordPaparazziDebug
gradle :app:verifyPaparazziDebug
```

## 交付前チェック

途中のイテレーションではロジックテストと変更した画面を確認する。交付直前に全件を比較し、基準画像を目視して空白・崩れ・見切れを確認する。
