# Scriptlet

JavaScript を書くと、そのまま Android のホーム画面ウィジェットになる基盤アプリ。

スクリプトは描画ツリー（JSON）を返すだけ。描画はアプリ側が Jetpack Glance で行うので、スクリプトは表示内容に集中できる。fetch によるデータ取得、Canvas 描画、端末内ストレージ（読み書き）もスクリプトから使える。

## できること

- 見本を選んで、ホーム画面に置く（プログラムを書かなくても始められる）
- 地域・日付・名前などを入力欄で変えて、その場で見た目を確かめる
- ほしいものを言葉で書いて、ふだん使っているAIアプリに作ってもらう
- ウィジェットごとの見た目設定（背景色・余白・角丸・文字サイズ）と、設定画面での外枠つきライブプレビュー
- 初回の案内（作りたいものに合わせて、置く見本が変わる）

## 仕組み

- JS エンジン: QuickJS（quickjs-kt）
- スクリプトは描画ツリー（JSON）を返し、アプリが Glance / RemoteViews へ変換して描画する
- データ取得口は差し替え可能な設計で、特定サービスの固有処理は本体に入れていない

## 入力欄を作る

定数の上に `// @edit 種類 ラベル | ひとこと` と書くと、アプリの編集画面に入力欄が出る。

```js
// @edit place 地域
const PLACE = {"name":"東京","lat":35.6762,"lon":139.6503};
```

種類は `place` `text` `number` `count` `day` `date` `monthday` `lines` `week` `deadlines`。

## ビルド

必要なもの: JDK 21、Gradle 8.9、Android SDK（compileSdk 36）。

```sh
gradle assembleDebug
```

（Gradle Wrapper は未同梱。Gradle 8.9 を直接使う。）

## 設計ドキュメント

- `docs/ART_DIRECTION.md` — UI のアート方針（色の役割・形・余白の決め事）
- `docs/EXPERIENCE_SCORE.md` — 体験の採点表（50項目・固定）
- `docs/UI_CATALOG.md` — UI パーツのカタログと流用ルール

## ライセンス

MIT License

## 署名

配布用の鍵は1Passwordの「scriptlet / Android署名 / 現役」にある。鍵が手元にあるときは、その鍵以外ではビルドできない。
鍵が無いチェックアウトは、そのマシンのデバッグ署名に落ちる。既存の鍵があるビルドの署名は変えない。
証明書SHA-256: `b9ed9c181b3d2cb9d9b5674391d907d8f890ee43ce33771f13361a6da2581ba7`
復元手順は [docs/SIGNING.md](docs/SIGNING.md)。
