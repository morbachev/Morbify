# Phase 2 build verification

検証日: 2026-12-12（0.3.6転送先修正）

リリース区分: **Pre-release**

## 最終ビルド

実行コマンド:

```bash
JAVA_HOME="${JAVA_HOME:?Set JAVA_HOME to a JDK 17+ installation}" \
ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}" \
./gradlew clean testDebugUnitTest lintDebug assembleDebug compileDebugAndroidTestKotlin
```

結果:

| 項目 | 結果 |
| --- | --- |
| Gradle build | 成功 (`BUILD SUCCESSFUL`) |
| JVM unit tests | 85成功、0失敗、0エラー、0スキップ |
| Android Lint | 0 errors、AGP/Gradle更新案内のwarning 1件 |
| Android tests | Room migration／認証自己検査を含むソースのコンパイル成功。接続端末なしのため実行は未実施 |
| Debug APK | 生成成功 |
| Application ID | `com.morbify.app` |
| Version | `0.3.6-phase2-transferfix` (versionCode 9) |
| minSdk | 35 |
| targetSdk / compileSdk | 37 / 37 |
| APK size | 43,673,354 bytes |
| APK SHA-256 | `34bf0dde629c9a662db482e160f9d73927d39c5d7718843b10ea7246f6f38388` |
| APK署名 | v2有効、signer 1件、Android Debug証明書 |
| Phase 1との証明書一致 | SHA-256／SHA-1とも完全一致 |
| Galaxy／Microsoft実アカウント試験 | 未実施 |

0.3.5を基準に、転送先許可リストへ `my.microsoftpersonalcontent.com` の完全一致許可を追加し、ダウンロード／アップロード双方のBearerトークン非送信を回帰テストで確認した。さらに、共有ダイアログのラジオ選択と設定スイッチを行全体のタップ操作へ統一した。再生計測、統計、インポート、Room schemaは変更していない。

## APKメタデータと署名

Android SDK Build Tools 36.0.0で確認した値:

```text
package: name='com.morbify.app' versionCode='9' versionName='0.3.6-phase2-transferfix'
compileSdkVersion='37'
minSdkVersion:'35'
targetSdkVersion:'37'
```

`apksigner verify --verbose --print-certs` の主要結果:

```text
Verifies
Verified using v2 scheme: true
Number of signers: 1
Signer certificate: C=US, O=Android, CN=Android Debug
SHA-256: 5c093a3f7b66471f5a3d6b47b4bd879e08d4daac28a2fe80f2d226ebd4f05ad8
SHA-1:   1c893ec8f2c4f951ec9af003ee8dfcd3c685202f
```

Phase 1／0.3.3／0.3.4／0.3.5 APKも同一証明書である。application IDも同じでversionCodeを8から9へ上げたため、Androidの署名・パッケージ・version条件上は `adb install -r` で上書き可能。接続端末がなかったため、実際の上書きインストールは未実施。

## 単体テスト内訳

JUnit XMLを集計し、85テストが成功、失敗0、エラー0、スキップ0だった。対象には、再生履歴エンジン、Spotify収集対象、local URI補完、クラウドUUIDマージと復元、Graph upload完了判定・競合・再試行、転送先検証、認証診断、同期診断安全化、アップロード完了後の内容検証、同期サマリー、Room互換DAOクエリ、通知リスナー再接続要求の抑制、古い楽曲イベント・長い連続再生・位置不整合の回帰、Microsoft Personal Content転送先のダウンロード／アップロードを含む。

Microsoft Graphの実サービス応答、429／412、ネットワーク断からの実復旧はMicrosoftアカウントを使う統合試験が別途必要。単体テストでは最終チャンクのHTTP 202、HTTP 409、`IOException`を成功扱いせず、同期済み更新へ進ませない前提を検証した。

## 監査指摘に対する確認

- `spotify:track:` と `spotify:local:` は収集し、URIなしの通常楽曲も除外しない。episode、show、chapter、audiobook、podcast、ad等をURIで識別できる場合だけ除外する。
- upload sessionの途中202は `nextExpectedRanges` を検証し、最終200/201と完成driveItemのid／file／sizeを確認した場合だけ成功とする。
- positionはMediaSessionの `lastPositionUpdateTime` 時点の値として比較し、古い・同一サンプルをseek判定や保存位置更新に使わない。
- 位置サンプルで連続再生を裏付けられない観測不能なPLAYING時間は1回の区間につき最大75秒までとし、長時間中断を無条件に加算しない。位置差分で裏付けられる連続再生は実測差分を使う。
- 診断停止中は診断専用通知本文、音量、MediaSessionペイロードを生成しない。Spotify以外はpackage判定直後に返す。
- bearer token付き通信は正確なHTTPS `graph.microsoft.com:443` のみに限定し、転送URLにはtokenを付けない。Graphが返す `my.microsoftpersonalcontent.com` は完全一致で許可し、HTTP、非標準port、userinfo、偽装ホスト、許可外リダイレクトを拒否する。
- DB失敗時キューは最大2,048件、retryは1秒から最大15分まで指数backoffする。Roomに保存済みの履歴を削除しない。

詳細は `docs/INDEPENDENT_AUDIT_FIX_REPORT.md` を参照。

## Room・既存データ

- Room schemaはversion 2のまま変更なし。
- v1とv2 schemaを `app/schemas/com.morbify.app.history.data.MorbifyDatabase/` に保持。
- v2は既存 `playback_records` を変更せず、`sync_metadata`だけを追加する既存migrationを維持。
- `fallbackToDestructiveMigration`は使用していない。
- Microsoft Client ID、MSALの認証キャッシュ、既存Roomデータを消去する処理は追加していない。

## 権限・省電力・同期

- Graph delegated scopeは `Files.ReadWrite.AppFolder` の1件だけ。
- 24時間PeriodicWorkと一時失敗時のOneTimeWorkという既存方式を維持。
- 非再生中のポーリング、独自WakeLock、AlarmManager、常駐foreground service、曲ごとの通信は追加していない。
- WorkManager由来のManifest権限は存在するが、MorbifyコードはWakeLock APIやforeground化APIを呼ばない。
- Merged Manifestの`BrowserTabActivity`、raw Base64署名path、single-account MSAL動的構成を維持。

以上は静的確認とローカルテストである。実際のWakeLock時間、通信量、24時間同期、Samsung省電力下、同一曲リピート、Spotify Connect、実OneDrive復元は実機未検証。

## 成果物

- `Morbify-Phase2-debug.apk`: Phase 2 0.3.6 OneDrive転送先修正版の上書きインストール用APK
- `Morbify-Phase1-debug.apk`: 直前版（証明書比較用）
- `Morbify-Phase0-debug.apk`: 旧診断版
- `CHECKSUMS.sha256`: 3 APKのSHA-256
- `docs/PHASE2_0_3_4_STABILITYFIX_REPORT.md`: 0.3.4指摘別の修正内容・制約
- `docs/PHASE2_0_3_5_MEASUREFIX_REPORT.md`: 0.3.5計測精度改修の根本原因・検証結果
- `docs/PHASE2_0_3_6_TRANSFERFIX_REPORT.md`: 0.3.6 OneDrive転送先修正の原因・検証結果
- `docs/PHASE2_0_3_6_FINAL_AUDIT_20261212.md`: 0.3.6最終監査、公開対象、Gitコミット判断
- `docs/RELEASE_NOTES_0.3.5.md`: 公開用リリースノート案
- `docs/RELEASE_NOTES_0.3.4.md`: 公開用リリースノート案
- `docs/ENTRA_ONEDRIVE_SETUP.md`: 利用者側のEntra設定
- `docs/REAL_DEVICE_CHECKLIST.md`: 未検証事項を含む総合実機確認

3 APKは `shasum -a 256 -c CHECKSUMS.sha256` ですべて `OK` を確認した。
