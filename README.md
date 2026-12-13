<div align="center">
  <img src="docs/assets/morbify.svg" alt="Morbify" width="112" />
  <h1>Morbify</h1>
  <p>聴いた音楽を、自分の記録に。</p>
  <p>
    <img alt="Version 0.3.6" src="https://img.shields.io/badge/version-0.3.6-2563eb" />
    <img alt="Android 15+" src="https://img.shields.io/badge/Android-15%2B-34a853?logo=android&logoColor=white" />
    <img alt="Kotlin / Compose" src="https://img.shields.io/badge/Kotlin-Compose-7f52ff?logo=kotlin&logoColor=white" />
    <img alt="OneDrive" src="https://img.shields.io/badge/Sync-OneDrive-0078d4" />
    <img alt="Pre-release" src="https://img.shields.io/badge/release-Pre--release-d97706" />
  </p>
  <p><a href="https://github.com/morbachev/Morbify/releases/tag/v0.3.6"><strong>ダウンロード・リリース情報</strong></a> · <a href="#主な機能">主な機能</a> · <a href="#初期設定">初期設定</a></p>
</div>

---

## 概要

Morbify は、Android 上の Spotify の再生履歴を記録する個人利用向けアプリです。Android の通知リスナーと MediaSession を利用して楽曲の再生状態を観測し、履歴を端末内に保存します。必要に応じて、自分の Microsoft OneDrive に月別 JSON として同期・復元できます。

Spotify の通常楽曲だけでなく、Spotify 内で再生するローカル楽曲の記録にも対応しています。主な開発・検証対象は Samsung Galaxy S25 Ultra です。

現在の公開版は `0.3.6-phase2-transferfix`（versionCode 9）の **Pre-release** です。実機で未検証の項目を含むため、日常利用前に [実機チェックシート](docs/REAL_DEVICE_CHECKLIST.md)を確認してください。

## 主な機能

| 機能 | 内容 |
| :--- | :--- |
| 再生履歴 | 曲名・アーティスト・アルバム、観測した再生時間、再生状態などを記録 |
| 計測精度 | 複数MediaSession、古いPlaybackState、位置情報で裏付けられる長時間再生を考慮 |
| ローカル楽曲 | Spotify の local URI から取得可能なメタデータを欠損項目だけ補完 |
| 現在再生 | 現在の楽曲・収集状態を表示 |
| JSON エクスポート | 全期間・月・年・任意期間を指定して共有 |
| OneDrive 同期 | 利用者自身の App Folder へ月別 JSON を保存（Pre-release） |
| 履歴の復元 | クラウド履歴を UUID に基づいて統合（Pre-release） |
| 自動同期 | WorkManager による原則24時間間隔の同期（Pre-release） |
| 同期状態 | 未同期・同期済み・競合を区別して表示。競合は必要に応じて再確認 |
| 転送先保護 | Graphの正規転送先を完全一致で検証し、HTTPS・リダイレクト・Bearer token分離を維持 |
| 自動復旧 | 通知アクセスが有効な場合に Android 標準の再接続要求を使用 |
| 省電力設計 | 独自の WakeLock や常駐フォアグラウンドサービス、非再生中のポーリングを使用しない設計 |
| 操作性 | 期間・形式ラジオと設定スイッチをラベルを含む行全体から操作可能 |

統計・ランキング・グラフは実装していません。Spotify Web API を使用せず、Android が観測できる再生情報を利用するため、再生時間・リピート・バックグラウンド動作などに観測誤差や欠落が生じる場合があります。

## プライバシー

- 再生履歴は端末内の Room データベースに保存します。
- 通知アクセス権限は Android の仕様上広い権限です。Morbify は Spotify のパッケージを判定し、他のアプリの通知内容を収集しない設計です。
- Spotify の認証情報や Spotify Web API のアクセストークンは必要ありません。
- OneDrive 同期には Microsoft の認証と通信を使用します。Graph のデータ権限は `Files.ReadWrite.AppFolder` に限定します。
- 利用者自身の Entra アプリ登録を使用し、クライアントシークレットは不要です。
- Graph API以外の転送先へBearer tokenを送信しません。転送URLのクエリ、認証情報、個人情報を診断情報へ出力しません。
- OneDrive に保存する履歴はアプリ独自の暗号化を施していない JSON です。エクスポート・診断ファイルにも再生情報が含まれ得るため、第三者に共有する際は内容を確認してください。

## 動作環境

| 項目 | 内容 |
| :--- | :--- |
| 対応 OS | Android 15（API 35）以上（ビルド設定上） |
| 主な対象端末 | Samsung Galaxy S25 Ultra / One UI |
| 対象アプリ | Spotify Android（`com.spotify.music`） |
| OneDrive | 個人用 Microsoft アカウント・利用者自身の Microsoft Entra アプリ登録 |
| 配布形式 | 開発用署名済み APK（Pre-release） |
| application ID | `com.morbify.app` |
| Room | schema version 2 |

他の端末・OS・Spotify のバージョンについて広範な互換性検証は行っていません。Samsung の省電力設定や Android のバックグラウンド制限により、収集が中断される場合があります。

## ダウンロード・インストール

正式な配布物は [v0.3.6 Pre-release](https://github.com/morbachev/Morbify/releases/tag/v0.3.6) から取得してください。

- [Morbify-Phase2-debug.apk](https://github.com/morbachev/Morbify/releases/download/v0.3.6/Morbify-Phase2-debug.apk)
- [CHECKSUMS.sha256](https://github.com/morbachev/Morbify/releases/download/v0.3.6/CHECKSUMS.sha256)

APK SHA-256:

```text
34bf0dde629c9a662db482e160f9d73927d39c5d7718843b10ea7246f6f38388
```

1. 使用するAPKを Android 端末へ転送して開きます。
2. 必要に応じて、使用しているファイル管理アプリ等からのインストールを許可します。
3. 既存の Morbify は、署名が同じ場合はアンインストールせず上書きします。

ADBを使用する場合:

```bash
adb install -r Morbify-Phase2-debug.apk
```

`-r` はアプリデータを保持した上書きインストールです。アンインストールやアプリデータ消去は端末内履歴を削除するので、安易に行わないでください。Phase 1 APKと署名が異なる既存アプリには上書きできません。

## 初期設定

1. Morbify を開き、「通知へのアクセスを設定」から通知リスナーを許可します。
2. Spotify を再生し、現在再生表示や履歴を確認します。通常収集のために診断を開始する必要はありません。
3. OneDrive を利用する場合は [Microsoft Entra / OneDrive 設定手順](docs/ENTRA_ONEDRIVE_SETUP.md) に従ってアプリ登録を行います。
4. 設定から Application (client) ID を保存し、Microsoft アカウントへ接続します。
5. 同期先アカウントを確認してから手動同期を実行します。
6. JSONを共有する場合は、期間と形式を選びます。ラジオボタン本体だけでなく、ラベルを含む行全体をタップできます。

診断の開始・停止は追加調査用です。履歴収集やOneDrive同期のために診断を開始する必要はありません。通知アクセスが許可されたままAndroidから通知リスナーが切断された場合は、短時間の連続要求を抑制しながらAndroid標準の再接続要求を行います。OSの強制停止や権限取り消しを回避する機能ではありません。

## データ形式

OneDrive 同期先の構造は次のとおりです（年月は Asia/Tokyo を基準とします）。

```text
OneDrive/Apps/<Entraのアプリ表示名>/
└── YYYY/
    └── YYYY-MM.json
```

[履歴 JSON スキーマ](docs/HISTORY_JSON_SCHEMA.md) にデータ形式を記載しています。端末からの JSON 出力は Morbify 形式と Spotify 互換キー限定形式に対応しています。同期済み・未同期・部分記録を含み、`in_progress` は確定まで出力しません。

## 同期と省電力

再生履歴収集はイベント駆動方式です。非再生中のポーリング、独自 WakeLock、Alarm、常駐フォアグラウンドサービスはありません。再生中だけ、同じプロセスのLooperへ60秒の永続化チェックポイントを予約します。端末を起こす処理ではありません。

クラウド同期はWorkManagerの永続的・延期可能な処理です。自動同期は原則24時間ごとで、未同期履歴がなければ認証やGraph通信より前に終了します。曲ごとの通信は行いません。設定で非従量制通信だけ、または充電中だけに制限できます。

詳細は [Phase 2同期設計](docs/PHASE2_SYNC_DESIGN.md) と [OneDrive転送先修正報告](docs/PHASE2_0_3_6_TRANSFERFIX_REPORT.md) を参照してください。

## ローカルファイルのメタデータ

Spotify の `spotify:local:` URIに含まれるアーティスト名、アルバム名、曲名、楽曲の長さを正確にデコードし、MediaSessionで欠けた項目だけを補完します。URIに含まれない値は推測しません。Spotify Web APIや端末内ファイルの一括走査は使用しません。

## 技術構成

- Kotlin / Jetpack Compose / Material 3
- NotificationListenerService / MediaSession
- Room / Kotlin Coroutines / WorkManager
- MSAL Android / Microsoft Graph
- Gradle Kotlin DSL

Android SDK 37 と JDK 17 以上の対応環境を用意し、次のコマンドでビルドします。

```bash
./gradlew clean testDebugUnitTest lintDebug assembleDebug compileDebugAndroidTestKotlin
```

生成 APK: `app/build/outputs/apk/debug/app-debug.apk`

デバッグ署名は個人の直接インストール用であり、Play Store配布用ではありません。別の鍵でビルドした場合、OneDrive認証を利用するには、自分のAPK署名ハッシュに合わせてManifest、MSAL設定、Entra Androidプラットフォーム設定を整合させる必要があります。配布APKの秘密署名鍵は公開していません。

## 検証・開発状況

0.3.5で、複数MediaSessionの主セッション維持、古いPlaybackStateの除外、位置に裏付けられた長時間再生の計測、観測不能区間の上限、異常な再生位置の除外を実装しました。0.3.6では、Microsoft Graphが返す `my.microsoftpersonalcontent.com` を完全一致の正規転送先として許可し、ダウンロード・アップロード双方の転送先検証を修正しました。共有ダイアログと設定スイッチはラベルを含む行全体から操作できます。

保存済みビルドでは JVM単体テスト85件が成功、失敗0、エラー0、スキップ0、AndroidTestソースコンパイル成功、Lint 0 errorsを確認しています。LintにはAGP／Gradle更新案内のwarningが1件あります。APKのSHA-256は `34bf0dde629c9a662db482e160f9d73927d39c5d7718843b10ea7246f6f38388` です。[ビルド検証記録](docs/BUILD_VERIFICATION.md) と [最終監査記録](docs/PHASE2_0_3_6_FINAL_AUDIT_20261212.md) に詳細を記載しています。

Galaxy S25 Ultraへの0.3.6上書きインストール、実Microsoftアカウント同期、通知リスナー切断・再起動後の自動復旧、同一曲リピート、長時間画面消灯、Doze、Samsung独自省電力、Spotify Connect、実機でのUIタップ操作は、この開発環境では未検証です。未検証事項を成功扱いしていません。[Phase 2実機チェックシート](docs/REAL_DEVICE_CHECKLIST.md)で確認してください。

詳細な技術仕様、監査内容、認証設定、同期設計、JSONスキーマは、各種 [docs](docs/) の資料を参照してください。

Morbify は個人利用を目的とする独立したプロジェクトです。Spotify、Microsoft、Samsung の公式アプリではなく、これらの企業と提携していません。安定動作や継続的なサポートを約束するものではありません。

---

<div align="center">
  <sub>Morbify · Personal Android Project · 2026 · Pre-release</sub>
</div>
