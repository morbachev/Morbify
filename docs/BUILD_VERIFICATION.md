# Phase 2 build verification

検証日: 2026-12-05

## 最終ビルド

実行コマンド:

```bash
JAVA_HOME="$JAVA_HOME" \
ANDROID_HOME="$ANDROID_HOME" \
./gradlew clean testDebugUnitTest lintDebug assembleDebug compileDebugAndroidTestKotlin
```

結果:

| 項目 | 結果 |
| --- | --- |
| Gradle build | 成功 (`BUILD SUCCESSFUL`) |
| JVM unit tests | 60成功、0失敗、0エラー、0スキップ |
| Android Lint | 0 errors、0 warnings |
| Android tests | Room migration／認証自己検査を含むソースのコンパイル成功。接続端末なしのため実行は未実施 |
| Debug APK | 生成成功 |
| Application ID | `com.morbify.app` |
| Version | `0.3.2-phase2-auditfix` (versionCode 5) |
| minSdk | 35 |
| targetSdk / compileSdk | 37 / 37 |
| APK size | 43,525,894 bytes |
| APK SHA-256 | `87fcb48caa520c456d6b47bcf60089383b20edb754bab7c01c65e2e1c6f2d6b5` |
| APK署名 | v2有効、signer 1件、Android Debug証明書 |
| Phase 1との証明書一致 | SHA-256／SHA-1とも完全一致 |
| Galaxy／Microsoft実アカウント試験 | 未実施 |

## APKメタデータと署名

Android SDK Build Tools 36.0.0で確認した値:

```text
package: name='com.morbify.app' versionCode='5' versionName='0.3.2-phase2-auditfix'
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

Phase 1 APKも同一証明書である。application IDも同じでversionCodeを4から5へ上げたため、Androidの署名・パッケージ・version条件上は `adb install -r` で上書き可能。接続端末がなかったため、実際の上書きインストールは未実施。

## 単体テスト内訳

| 分類 | 件数 | 主な検証 |
| --- | ---: | --- |
| 再生履歴エンジン | 17 | 曲境界、pause、buffering、seek、stale重複、リピート候補、非音楽境界、観測中断上限 |
| Spotify収集対象 | 4 | track/local許可、episode等除外、URIなし楽曲、remote playback |
| 診断JSON／安全化 | 7 | JSON型、escape、NaN、パス伏字、Spotify URI |
| Spotify local URI | 4 | 公式構造、URLデコード、空album、既存MediaSession値優先、不正URI |
| クラウドUUIDマージ | 6 | 追加、冪等、内容競合、重複UUID、不正JSON、安全な復元 |
| 年月分割 | 2 | Asia/Tokyo月境界、ファイル名検証 |
| 期間指定出力 | 3 | JST境界、終了日包含、逆転日付拒否 |
| 認証診断 | 4 | 段階分類、Graph 403、安全な伏字、redirect encoding／最小権限 |
| アップロードプロトコル | 8 | 最終202拒否、完成driveItem、サイズ、409、通信切断、途中range |
| 通信先検証 | 2 | Graph exact origin、Microsoft transfer domain、悪性suffix／userinfo拒否 |
| 有界イベントバッファ | 3 | 容量上限、中断境界優先、重複集約、retry上限 |
| 合計 | 60 | すべて成功 |

Microsoft Graphの実サービス応答、429／412、ネットワーク断からの実復旧はMicrosoftアカウントを使う統合試験が別途必要。単体テストでは最終チャンクのHTTP 202、HTTP 409、`IOException`を成功扱いせず、同期済み更新へ進ませない前提を検証した。

## 監査指摘に対する確認

- `spotify:track:` と `spotify:local:` は収集し、URIなしの通常楽曲も除外しない。episode、show、chapter、audiobook、podcast、ad等をURIで識別できる場合だけ除外する。
- upload sessionの途中202は `nextExpectedRanges` を検証し、最終200/201と完成driveItemのid／file／sizeを確認した場合だけ成功とする。
- positionはMediaSessionの `lastPositionUpdateTime` 時点の値として比較し、古い・同一サンプルをseek判定や保存位置更新に使わない。
- 観測不能なPLAYING時間は1回の区間につき最大75秒までとし、長時間中断を無条件に加算しない。
- 診断停止中は診断専用通知本文、音量、MediaSessionペイロードを生成しない。Spotify以外はpackage判定直後に返す。
- bearer token付き通信は正確なHTTPS `graph.microsoft.com:443` のみに限定し、転送URLにはtokenを付けない。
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

- `Morbify-Phase2-debug.apk`: Phase 2監査修正版の上書きインストール用APK
- `Morbify-Phase1-debug.apk`: 直前版（証明書比較用）
- `Morbify-Phase0-debug.apk`: 旧診断版
- `CHECKSUMS.sha256`: 3 APKのSHA-256
- `docs/INDEPENDENT_AUDIT_FIX_REPORT.md`: 指摘別の修正内容・制約
- `docs/ENTRA_ONEDRIVE_SETUP.md`: 利用者側のEntra設定
- `docs/REAL_DEVICE_CHECKLIST.md`: 未検証事項を含む総合実機確認

3 APKは `shasum -a 256 -c CHECKSUMS.sha256` ですべて `OK` を確認した。
