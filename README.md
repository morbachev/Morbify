# Morbify — Phase 2 / 0.3.6 OneDrive Transfer Fix

Morbifyは、Android上のSpotify再生をイベント駆動で観測し、端末内Roomデータベースへ保存した履歴を、利用者が接続した個人用OneDriveのアプリ専用フォルダへ低頻度で同期する個人用アプリです。

この版は `0.3.6-phase2-transferfix`（versionCode 9）です。application ID `com.morbify.app`、Phase 1／0.3.3／0.3.4／0.3.5と同じデバッグ署名、既存の `morbify.db` を維持しているため、同梱APKは上書きインストールできます。Roomはv1からv2へ明示的に移行し、破壊的マイグレーションを使用しません。

リリース区分: **Pre-release**。実機で未検証の項目を含むため、日常利用前にチェックシートの確認を行ってください。

## Phase 2でできること

- MSALによる個人Microsoftアカウント認証。クライアントシークレットは使用しません。
- Microsoft Graphの委任権限 `Files.ReadWrite.AppFolder` だけを要求し、OneDriveのアプリ専用フォルダへ限定してアクセスします。
- `年/YYYY-MM.json` の月別Morbify JSONとして同期します。年月判定は端末利用を想定したAsia/Tokyoです。
- レコードUUIDで端末・クラウドを統合します。同一UUID・同一内容は重複させず、同一UUID・異なる内容は上書きせず競合として端末に保持します。
- クラウドJSONが破損、重複UUID、未対応スキーマの場合はファイル全体を上書きしません。
- ETag付きアップロードセッションを使い、同時更新時は再取得・再マージします。正常完了応答が確認できたアップロードは追加の一覧取得・ダウンロードを行わず、応答消失など曖昧な結果だけを内容照合します。
- 24時間間隔・1時間flexのWorkManager自動同期、手動同期、通信・サーバー障害時の指数バックオフ再試行に対応します。
- 未同期・競合データはRoomに永続保持されます。認証切れや通信不能でも再生履歴収集は継続します。
- Graphのコンテンツ転送先としてMicrosoft Graphが返す正規の `my.microsoftpersonalcontent.com` を完全一致で許可し、HTTPS・許可リスト・リダイレクト検証と転送先へのBearerトークン非送信を維持します。
- 期間・形式のラジオ選択と設定スイッチは、コントロール本体だけでなくラベルを含む行全体をタップして操作できます。
- OneDrive上の全月別JSONを検証してから履歴を復元します。現在の端末履歴を削除・上書きしません。
- 全期間、今月、先月、今年、昨年、任意日付範囲のJSONを共有できます。同期済み・未同期・部分記録を含み、進行中だけを除外します。
- 常時黒基調のホーム／設定画面で、現在の曲・アーティスト・アルバム、収集状態、累計・未同期件数、OneDrive状態、最終同期日時を確認できます。
- `spotify:local:{artist}:{album}:{title}:{seconds}` を正確にデコードし、MediaSessionで欠けた項目だけを補完します。URIにない値は推測しません。

分析、ランキング、グラフ、楽曲検索、曲ごとの通信は実装していません。

## APKの導入

成果物ルートの `Morbify-Phase2-debug.apk` を端末へ転送して開くか、ADBで次を実行します。

```bash
adb install -r Morbify-Phase2-debug.apk
```

`-r` はアプリデータを保持した上書きインストールです。アンインストールすると端末内Room履歴も削除されるため、上書きできない場合に安易にアンインストールしないでください。Phase 1 APKと署名が異なる既存アプリには上書きできません。

必要環境:

- Android 15（API 35）以上
- Spotify Androidアプリ（`com.spotify.music`）
- 個人Microsoftアカウントと、利用者自身のMicrosoft Entraアプリ登録
- 主な実機対象: Galaxy S25 Ultra / One UI

## 初期設定

1. Morbifyを上書きインストールして開きます。
2. 「通知へのアクセスを設定」から「Morbify Spotify履歴」を許可します。
3. [Microsoft Entra / OneDrive設定手順](docs/ENTRA_ONEDRIVE_SETUP.md)に従ってアプリを登録します。
4. Morbifyの「設定」でApplication (client) IDを入力し、「設定を保存」します。
5. 「Microsoftアカウントへ接続」で個人Microsoftアカウントへサインインします。
6. 既存履歴がある場合は、誤ったアカウントへの送信を防ぐ確認画面で「このアカウントを同期先に設定」を押します。
7. ホームの「今すぐ同期」を実行し、最終同期日時と未同期件数を確認します。

診断の開始・停止は追加調査用です。履歴収集やOneDrive同期のために診断を開始する必要はありません。通知アクセスが許可されたままAndroidから通知リスナーが切断された場合は、短時間の連続要求を抑制しながらAndroid標準の再接続要求を行います。OSの強制停止や権限取り消しを回避する機能ではありません。

## 同期と省電力

再生履歴収集はPhase 1の方式を維持しています。非再生中のポーリング、独自WakeLock、Alarm、常駐フォアグラウンドサービスはありません。再生中だけ、同じプロセスのLooperへ60秒の永続化チェックポイントを予約します。端末を起こす処理ではありません。

クラウド同期はWorkManagerの永続的・延期可能な処理です。自動同期は原則24時間ごとで、未同期履歴がなければ認証やGraph通信より前に終了します。曲ごとの通信は行いません。設定で非従量制通信だけ、または充電中だけに制限できます。

設計の詳細は [Phase 2同期設計](docs/PHASE2_SYNC_DESIGN.md) を参照してください。

## ローカルファイルのメタデータ

提供された診断ログのローカルURIは次の構造でした。

```text
spotify:local:<artist>::<title>:<seconds>
```

アルバム区間は実際に空だったため、このログからアルバム名を復元することはできません。Phase 2は今後のURIにアルバム値が含まれる場合だけURLデコードして利用します。MediaSessionに既存値がある場合は上書きせず、URIにないalbum artistなどを推測しません。Spotify Web APIや端末内ファイルの一括走査は使用しません。

## JSON出力とクラウド配置

端末共有はMorbify形式とSpotify互換キー限定形式を選べます。クラウド同期と復元はUUIDや完全性情報を持つMorbify形式だけを使用します。

```text
OneDrive/Apps/<Entraのアプリ表示名>/
└── 2026/
    ├── 2026-11.json
    └── 2026-12.json
```

各ファイルはUTF-8 JSON配列です。確定済みの `complete` と `partial` を含み、`in_progress` は含みません。詳細は [履歴JSONスキーマ](docs/HISTORY_JSON_SCHEMA.md) を参照してください。

## ビルド

JDK 17とAndroid SDKを設定して実行します。

```bash
./gradlew clean testDebugUnitTest lintDebug assembleDebug compileDebugAndroidTestKotlin
```

主な構成:

- Android Gradle Plugin 9.3.1 / Gradle 9.9.3
- Kotlin / Compose compiler plugin 2.3.21
- Room 2.8.5 / WorkManager 2.12.0 / MSAL Android 8.7.1
- compileSdk / targetSdk 37、minSdk 35

生成APKは `app/build/outputs/apk/debug/app-debug.apk` です。デバッグ署名は個人の直接インストール用であり、Play Store配布用ではありません。リリース署名へ移行する場合は同じリリース鍵を以後継続し、その署名ハッシュをEntraのAndroidプラットフォームへ追加してください。

## 検証範囲

JVM単体テスト、同期統合コアの異常系テスト、Room v1→v2移行テストのコンパイル、Android Lint、APKビルド、署名・パッケージ情報を検証します。最終結果とSHA-256は [ビルド検証記録](docs/BUILD_VERIFICATION.md) に記録します。

Galaxy S25 UltraでのPhase 1基本動作は利用者確認済みです。一方、Phase 2のMicrosoft実アカウント同期、通知リスナー切断・再起動後の自動復旧、監査対象となった複数セッション切替、同一曲リピート、長時間画面消灯、Doze、Samsung独自省電力、Spotify Connect等はこの開発環境では実機検証していません。[Phase 2実機チェックシート](docs/REAL_DEVICE_CHECKLIST.md)で日常利用と総合検証を行ってください。0.3.6をOneDrive転送先修正後のPhase 2版とし、以降の変更要否は実運用結果で判断します。

## 参考API

- [Spotify: local files in playlists](https://developer.spotify.com/documentation/web-api/concepts/playlists)
- [Microsoft Graph app folder](https://learn.microsoft.com/en-us/graph/onedrive-sharepoint-appfolder)
- [MSAL Android](https://learn.microsoft.com/en-us/entra/msal/android/)
- [WorkManager](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)
- [Room release notes](https://developer.android.com/jetpack/androidx/releases/room)
