# Morbify 0.3.6 — OneDrive Transfer Fix

公開準備用リリースノート案です。commit、push、タグ作成、リリース公開は行っていません。

リリース区分: **Pre-release**

## 概要

実機の手動OneDrive同期で、Microsoft Graphが返した正規のダウンロード転送先 `my.microsoftpersonalcontent.com` を許可リストが認識せず、739件の未同期履歴を残したまま同期が停止する問題を修正しました。

## 変更内容

- `my.microsoftpersonalcontent.com` を転送先許可リストへ完全一致で追加しました。
- ダウンロードのリダイレクトとアップロードセッションの転送先を同じ許可ポリシーで検証します。
- HTTPS、標準ポート、userinfoなし、偽装ホスト拒否、許可外リダイレクト拒否を維持しました。
- Graph API要求以外の転送URLへBearerトークンを送信しない既存設計を維持しました。
- 同期失敗時に未同期レコードを保持し、成功確認時だけ同期済みへ進める既存動作を維持しました。
- 期間・形式のラジオ選択と設定スイッチを、コントロール本体だけでなくラベルを含む行全体から操作できるよう統一しました。

## 互換性

- application ID: `com.morbify.app`
- versionName: `0.3.6-phase2-transferfix`
- versionCode: `9`
- Room schema: version 2（migration変更なし）
- Graph権限: `Files.ReadWrite.AppFolder`のみ
- 既存のRoom履歴、MSAL状態、Client ID、OneDrive JSON構造、APK署名を維持
- アンインストール、データ消去、破壊的migrationなし

## 検証

- `./gradlew clean testDebugUnitTest lintDebug assembleDebug compileDebugAndroidTestKotlin` 成功
- JVM単体テスト: 85成功、0失敗、0エラー、0スキップ
- AndroidTestソースコンパイル成功
- Lint: 0 errors（AGP/Gradle更新案内warning 1件）
- APK SHA-256: `34bf0dde629c9a662db482e160f9d73927d39c5d7718843b10ea7246f6f38388`
- APK v2署名検証成功。既存APKと署名証明書一致
- Galaxy S25 Ultraへの上書きインストール、実Microsoftアカウント同期、通信断復旧は未実施
