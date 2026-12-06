# Morbify 0.3.4 Phase 2 安定化改修報告

改修対象: `0.3.3-phase2-syncfix`（versionCode 6）  
改修版: `0.3.4-phase2-stabilityfix`（versionCode 7）  
改修日: 2026-12-06

今回の変更をPhase 2の実装凍結版とする。以降の変更要否は、実機での同期結果と一定期間の実運用データに基づいて判断する。0.3.3で正常に動作していた認証、Graph権限、Room schema、再生履歴収集、JSON形式、同期競合処理の基本設計は維持した。

## 1. 正常アップロード後の不要な再取得を廃止

`UploadCommitRecovery`のuploadコールバックが`UploadResult`を返すように変更した。最終200/201と完成driveItemのid、file facet、サイズを確認できた`completionMetadataConfirmed=true`の場合は、そのアップロードを確定し、追加の一覧取得・月JSONダウンロードを行わない。

最終応答消失、未完成メタデータなど`completionMetadataConfirmed=false`または`UploadOutcomeUnknown`の場合だけ、従来の`verifyUploadedContent()`で対象ファイルの内容を1回照合する。照合失敗は未同期のまま維持し、同じ内容を無条件に再送しない。HTTP 202、409/412、認証失敗、転送先拒否、キャンセルなど明確な失敗を成功扱いする変更はない。

`UploadCommitRecoveryTest`は、正常完了で検証0回、応答消失で検証1回、検証失敗で例外維持を確認する。

## 2. JSONソート時の再解析を廃止

`CloudHistoryMerger`は解析済みの`ParsedCloudRecord`を保持する`remoteById`をそのままソートするよう変更した。ソート比較中に`JSONObject`を再解析しない。出力時は保持していた`raw`を使用するため、クラウド側の未知トップレベル項目と未知`morbify`項目は従来どおり保持される。

UUID重複検査、意味内容比較、競合判定、数値表現の正規化、決定的な終了時刻・UUID順は維持した。

## 3. 復元時の一致UNSYNCEDレコード

OneDriveのUUIDと端末側の意味内容が一致する既存レコードについて、`UNSYNCED`と`CONFLICT`を同期済みへ更新できるようにした。新規復元件数、既存一致件数、新規アップロード件数、競合解消件数は別々に集計する。

DB更新前に現在のレコードを再取得し、比較時の内容と一致し、かつ記録中でない場合だけ同期状態を変更する。比較後に再生収集側で内容が更新された場合は同期済みへ変更しない。`IN_PROGRESS`レコードは復元による上書き・同期状態変更・競合化の対象外とした。

既存の新規履歴復元、不正JSON除外、アカウント紐付け、非破壊性、重複UUID防止は維持した。DB schema変更は行っていない。

## 4. 通知リスナーの自動復旧

通知アクセスが許可されている状態で`onListenerDisconnected()`が呼ばれた場合、Android標準の`NotificationListenerService.requestRebind()`を利用して再接続を要求する。権限がない場合は要求しない。

再接続要求には15秒の簡潔な抑制と保留中フラグを設け、短時間の連続切断で要求を連打しない。接続成功時は既存の`onListenerConnected()`、`coordinator.start()`、現在Spotifyセッションの再取得経路を使う。新しい常駐サービス、WakeLock、ポーリング、BootReceiver、監視タスク、追加通信は導入していない。

Androidの強制停止、通知アクセス権の取り消し、端末メーカーによるサービス停止を回避する機能ではない。端末再起動、画面消灯、Doze、Samsung独自省電力環境での実際の復旧は未検証である。

## 5. 公開資料

- READMEを0.3.4の凍結版情報へ更新した。
- `docs/RELEASE_NOTES_0.3.4.md`に公開用リリースノート案を追加した。
- `docs/BUILD_VERIFICATION.md`のSDK絶対パスを`$HOME`ベースの匿名化表記へ変更した。
- 公開資料へ実ユーザー名、個人ホームディレクトリ、Client ID、認証情報、診断ログ、実再生履歴を追加していない。
- GitHubへのコミット、push、タグ作成、リリース公開は行っていない。

## 検証結果

実行コマンド:

```bash
./gradlew clean testDebugUnitTest lintDebug assembleDebug compileDebugAndroidTestKotlin
```

| 項目 | 結果 |
| --- | --- |
| JVM unit tests | 79成功、0失敗、0エラー、0スキップ |
| Android instrumented-testソースコンパイル | 成功 |
| Android Lint | 0 errors、0 warnings |
| application ID | `com.morbify.app` |
| versionName / versionCode | `0.3.4-phase2-stabilityfix` / `7` |
| Debug APK | 43,673,354 bytes |
| APK SHA-256 | `bcdc8291a691ad372f4b5b5aa75c4cffc8b8e5c41b2e43ae7435688ccc775a85` |
| APK署名 | v2有効、Android Debug証明書、signer 1件 |
| Phase 1／0.3.3との署名 | SHA-256 `5c093a3f...f05ad8`、SHA-1 `1c893ec8...5202f`で一致を確認 |
| Merged Manifest | `BrowserTabActivity`、未エンコードMSAL署名pathを確認 |
| 実機インストール | 未実施（ADB接続端末なし） |
| 実Microsoftアカウント同期 | 未実施 |
| 再起動後の自動復旧 | 未実施 |

ビルド時にAndroidX native libraryのstrip不可をパッケージ維持へフォールバックするGradleメッセージが出るが、ビルドおよびLintの失敗ではない。

## 既存データと上書き互換性

- application ID `com.morbify.app`を維持。
- Room schema version 2、既存migration、既存Room DB、再生履歴を維持。
- APK署名証明書をPhase 1／0.3.3から変更していない。
- MSAL状態、Client ID、OneDrive保存構造、`Files.ReadWrite.AppFolder`権限を維持。
- アンインストール、データ消去、破壊的migration、署名鍵交換は行っていない。

## 成果物

- `Morbify-Phase2-debug.apk`
- `CHECKSUMS.sha256`
- `docs/BUILD_VERIFICATION.md`
- `docs/PHASE2_0_3_4_STABILITYFIX_REPORT.md`
- `docs/RELEASE_NOTES_0.3.4.md`
