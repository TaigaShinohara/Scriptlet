# 署名キー（SIGNING）

- このアプリ専用の鍵を debug / release の両方に使う。他のアプリやTemplateの鍵は使わない。
- 手元の配置: `.local/scriptlet.keystore` と `.local/signing.properties`（`.gitignore` 対象。コミットしない）。
- 正本の控え: 1Password の `Developer` 保管庫「scriptlet / Android署名 / 現役」。
- 証明書SHA-256: `b9ed9c181b3d2cb9d9b5674391d907d8f890ee43ce33771f13361a6da2581ba7`
- 鍵が手元にあり、指紋が違う場合、Gradle はビルドを拒否する（`app/build.gradle.kts`）。
- 鍵ファイルか設定ファイルが無い場合だけ、debug / release はそのマシンのデバッグ署名に落ちる。鍵があるときの署名は変えない。
- Play で配布する場合は Play App Signing を使う予定で、この鍵はアップロード鍵になる。

## 別のマシンや worktree で復元する

秘密値は表示・記録しない。

```bash
mkdir -p .local
op read "op://Developer/<項目ID>/keystore" --out-file .local/scriptlet.keystore
```

項目名に `/` を含み参照に使えないため、`<項目ID>` は `op item list --vault Developer` で調べて置き換える。続けて設定ファイルを作る。

```bash
umask 077
printf 'storePassword=%s\nkeyAlias=%s\nkeyPassword=%s\n' "$(op read "op://Developer/<項目ID>/credential")" "$(op read "op://Developer/<項目ID>/keyAlias")" "$(op read "op://Developer/<項目ID>/credential")" > .local/signing.properties
```

## 経緯

- ビルドマシン既定の debug 鍵はマシンごとに再生成され、上書き更新できなくなったため、v0.17.0 で `.local/` の固定鍵に移行した。
- その固定鍵は手元で見つからず、直近のAPKは Android Debug 鍵で署名されていたため、2026-12-06 に現在の専用鍵を作成した。
- 以前の署名のアプリが入っている端末は上書き更新できない。一度だけアンインストールが必要（アプリ内データは消える）。
