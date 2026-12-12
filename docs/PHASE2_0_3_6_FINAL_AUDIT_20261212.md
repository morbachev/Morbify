# Morbify 0.3.6 最終監査記録

監査日: 2026-12-12  
基準: `0.3.6-phase2-transferfix` / versionCode 9  
リリース区分: **Pre-release**

## 実装確認

- `my.microsoftpersonalcontent.com` をMicrosoft Graph転送先として完全一致で許可。
- HTTPS、ポート、userinfo、偽装ホスト、許可外リダイレクトの検証を維持。
- ダウンロードとアップロードセッションの両方を同一ポリシーで検証。
- 転送先要求へGraph Bearer tokenを渡さない設計を維持。
- 同期失敗時の未同期履歴保持、成功確認時のみ同期済みへ進める処理を維持。
- 共有ダイアログの期間・形式ラジオと設定スイッチは、ラベルを含む行全体をタップ可能に統一。
- application ID、Room schema version 2、MSAL状態、Client ID、OneDrive構造、JSON schema、`Files.ReadWrite.AppFolder`を維持。
- 0.3.5の再生計測精度修正を変更していない。

## ビルド・テスト

実行コマンド:

```bash
./gradlew clean testDebugUnitTest lintDebug assembleDebug compileDebugAndroidTestKotlin
```

- Gradle: `BUILD SUCCESSFUL`
- JVM単体テスト: 85成功、0失敗、0エラー、0スキップ（既存82件＋転送先回帰3件）
- AndroidTestソースコンパイル: 成功
- Lint: 0 errors。AGP／Gradle更新案内warning 1件のみ
- APK package: `com.morbify.app`
- APK versionName: `0.3.6-phase2-transferfix`
- APK versionCode: `9`
- APKサイズ: 43,673,354 bytes
- APK SHA-256: `34bf0dde629c9a662db482e160f9d73927d39c5d7718843b10ea7246f6f38388`
- APK v2署名: 成功
- 署名証明書SHA-256: `5c093a3f7b66471f5a3d6b47b4bd879e08d4daac28a2fe80f2d226ebd4f05ad8`
- Phase 1 APKとの署名証明書一致: 確認済み
- `CHECKSUMS.sha256`: Phase 0／Phase 1／Phase 2すべてOK

## セキュリティ・公開対象監査

- Gitleaksをソース、テスト、ドキュメント、Gradle設定、スキーマに対して実行し、リーク0件。
- 個人ホームディレクトリ、端末固有パス、メールアドレス、Client secret、アクセストークン、リフレッシュトークン、keystore、秘密鍵、署名付き転送URLの実値は公開対象から検出されなかった。
- テストコードにあるメールアドレス・トークン文字列は診断情報のマスキング試験用の合成値であり、実ユーザー情報ではない。
- `*.apk`、`build/`、`app/build/`、`.gradle/`、`.kotlin/`、keystore、`local.properties`を`.gitignore`で除外。
- `.DS_Store`を追加で除外。
- APKは成果物として提示するが、Git管理対象へ無条件に追加しない方針を維持。
- 依存ライブラリの専用CVEスキャナは環境に存在しなかったため、依存宣言の目視確認のみ実施。依存バージョンの更新は今回の範囲外。

## Git・コミット判断

作業対象ディレクトリ、その親ディレクトリ、`/Users/okuryota/Documents/Codex`、`/Users/okuryota`配下を確認したが、MorbifyのGitメタデータは存在しなかった。見つかった`.git`はCodexプラグイン用であり、Morbifyソースとは無関係だった。

そのため、以下は実行していない。

- Gitの新規初期化
- 既存履歴のリセット・破棄
- 無関係なリポジトリへの移動
- `git add`、ステージング、コミット
- push、タグ作成、GitHub Release公開

ブランチ、HEAD、remote、コミットハッシュ、最終`git status`は、正しいMorbify Gitリポジトリが提供されるまで取得不能である。誤ったリポジトリへコミットしないことを優先し、コミットは保留した。

## 実機検証

ADB接続端末がないため、Galaxy S25 Ultraへの上書きインストール、739件の未同期履歴を含む実OneDrive同期、通信断・429・412からの実復旧、UIラベルタップの実機確認は未実施である。未検証を成功扱いしていない。

APKは既存データを保持したまま次のように上書きインストールできる。

```bash
adb install -r Morbify-Phase2-debug.apk
```
