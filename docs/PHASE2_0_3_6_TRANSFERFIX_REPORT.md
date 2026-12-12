# Morbify 0.3.6 Phase 2 OneDrive転送先修正報告

検証日: 2026-12-12  
基準: ローカル `0.3.5-phase2-measurefix` / versionCode 8

リリース区分: **Pre-release**

## 事象

実機の手動同期で次の診断結果を確認した。

```text
operation=manual_sync
outcome=permanent_failure
stage=download
code=transfer_origin_rejected
transfer_host=my.microsoftpersonalcontent.com
uploaded_files=0
remaining_unsynced=739
remaining_conflicts=0
invalid_files=0
```

`OneDriveGraphClient.download()` はGraph `/content` 応答のリダイレクト先を `CloudUrlPolicy.requireMicrosoftTransfer()` で検証していた。既存許可リストには1drv.com、OneDrive、SharePoint、Azure Blob系の転送ドメインが含まれていたが、Graphが返す `my.microsoftpersonalcontent.com` が含まれていなかったため、正規転送先を拒否していた。

## 修正

`CloudUrlPolicy`へ次の完全一致ホストを追加した。

```text
my.microsoftpersonalcontent.com
```

既存の動的OneDrive転送ホストに対する許可リスト規則は変更していない。新しいホストはサブドメインや末尾一致ではなく、`URI.host` の完全一致でのみ許可する。

ダウンロードのリダイレクトだけでなく、`createUploadSession` が返す `uploadUrl` も同じ `requireMicrosoftTransfer()` を通ることをソース上で確認した。したがってアップロード側も同一の許可ポリシーで検証される。

## セキュリティ維持

- 転送先はHTTPSのみ。
- ポートは未指定または443のみ。
- userinfoとfragmentを拒否。
- `my.microsoftpersonalcontent.com` の偽装サブドメイン、末尾偽装ドメインを拒否。
- 許可外のリダイレクト先を拒否。
- Graph Bearer tokenはGraph API originへの要求だけに付与する。
- 事前認証済み転送URLへの要求は`accessToken = null`で送信する。
- 転送URLのクエリ、認証情報、個人情報を診断へ出力しない既存設計を維持。
- TLS証明書検証、Graph origin検証、`Files.ReadWrite.AppFolder`権限を維持。

## 回帰テスト

追加・確認したテスト:

- `https://my.microsoftpersonalcontent.com/` を許可。
- HTTP、非標準ポート、userinfoを拒否。
- `evil.my.microsoftpersonalcontent.com` と `my.microsoftpersonalcontent.com.evil.example` を拒否。
- ダウンロードの正規リダイレクトを許可。
- 許可外ダウンロードリダイレクトを転送要求前に拒否。
- ダウンロード／アップロードの転送要求へGraph Bearer tokenを渡さない。
- 既存 `1drv.com` 転送先を引き続き許可。
- 既存の最終チャンク未完了、競合、通信断、内容未確認時の未同期維持テストを維持。

## 変更範囲と互換性

- 変更したソース: `CloudUrlPolicy.kt`
- 追加・更新した単体テスト: 転送先ポリシー、OneDrive download redirect、upload session transfer
- versionName: `0.3.6-phase2-transferfix`
- versionCode: `9`
- application ID: `com.morbify.app`
- Room schema version 2、migration、既存Room DB、再生履歴、MSAL状態、Client ID、OneDrive保存構造、JSONスキーマを維持。
- 再生計測処理、UI、統計、インポート機能は変更していない。
- アンインストール、データ消去、破壊的migrationは行っていない。

## 検証結果

実行コマンド:

```bash
./gradlew clean testDebugUnitTest lintDebug assembleDebug compileDebugAndroidTestKotlin
```

- JVM単体テスト: 85成功、0失敗、0エラー、0スキップ
- AndroidTestソースコンパイル: 成功
- Lint: 0 errors、AGP/Gradle更新案内warning 1件
- APK: `com.morbify.app` / `0.3.6-phase2-transferfix` / versionCode 9
- APKサイズ: 43,673,354 bytes
- APK SHA-256: `34bf0dde629c9a662db482e160f9d73927d39c5d7718843b10ea7246f6f38388`
- APK v2署名: 成功
- 既存APKとの証明書一致: SHA-256 `5c093a3f7b66471f5a3d6b47b4bd879e08d4daac28a2fe80f2d226ebd4f05ad8`
- `CHECKSUMS.sha256`: Phase 0／Phase 1／Phase 2すべてOK

## 未検証事項

ADB接続端末がないため、Galaxy S25 Ultraへの実際の上書きインストール、実Microsoftアカウントを使用した正規転送先での手動同期、通信断・429・412からの実復旧は未検証である。実機で739件の未同期履歴を含む同期を行う場合も、アンインストールやデータ消去は行わず、次のように上書きインストールする。

```bash
adb install -r Morbify-Phase2-debug.apk
```

commit、push、PR、タグ作成、リリース公開は行っていない。
