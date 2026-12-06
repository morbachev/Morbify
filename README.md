<div align="center">
  <img src="docs/assets/morbify.svg" alt="Morbify" width="112" />
  <h1>Morbify</h1>
  <p>聴いた音楽を、自分の記録に。</p>
  <p>
    <img alt="Version 0.3.4" src="https://img.shields.io/badge/version-0.3.4-2563eb" />
    <img alt="Android 15+" src="https://img.shields.io/badge/Android-15%2B-34a853?logo=android&logoColor=white" />
    <img alt="Kotlin / Compose" src="https://img.shields.io/badge/Kotlin-Compose-7f52ff?logo=kotlin&logoColor=white" />
    <img alt="OneDrive" src="https://img.shields.io/badge/Sync-OneDrive-0078d4" />
    <img alt="Development" src="https://img.shields.io/badge/開発-Preview-d97706" />
  </p>
  <p><a href="https://github.com/morbachev/Morbify/releases"><strong>ダウンロード・リリース情報</strong></a> · <a href="#主な機能">主な機能</a> · <a href="#初期設定">初期設定</a></p>
</div>

---

## 概要

Morbify は、Android 上の Spotify の再生履歴を記録する個人開発アプリです。Android の通知リスナーと MediaSession を利用して楽曲の再生状態を観測し、履歴を端末内に保存します。必要に応じて、自分の Microsoft OneDrive に月別 JSON として同期・復元できます。

Spotify の通常楽曲だけでなく、Spotify 内で再生するローカル楽曲の記録にも対応しています。主な開発・検証対象は Samsung Galaxy S25 Ultra です。

## 主な機能

| 機能 | 内容 |
| :--- | :--- |
| 再生履歴 | 曲名・アーティスト・アルバム、観測した再生時間などを記録 |
| ローカル楽曲 | Spotify の local URI から取得可能なメタデータを補完 |
| 現在再生 | 現在の楽曲・収集状態を表示 |
| JSON エクスポート | 全期間・月・年・任意期間を指定して共有 |
| OneDrive 同期 | 利用者自身の App Folder へ月別 JSON を保存（プレビュー） |
| 履歴の復元 | クラウド履歴を UUID に基づいて統合（プレビュー） |
| 自動同期 | WorkManager による原則24時間間隔の同期（プレビュー） |
| 同期状態 | 未同期・同期済み・競合を区別して表示。競合は必要に応じて再確認 |
| 自動復旧 | 通知アクセスが有効な場合に Android 標準の再接続要求を使用 |
| 省電力設計 | 独自の WakeLock や常駐フォアグラウンドサービス、非再生中のポーリングを使用しない設計 |

統計・ランキング・グラフは現在未実装です。Spotify Web API を使用せず、Android が観測できる再生情報を利用するため、再生時間・リピート・バックグラウンド動作などに観測誤差や欠落が生じる場合があります。

## プライバシー

- 再生履歴は端末内の Room データベースに保存します。
- 通知アクセス権限は Android の仕様上広い権限です。Morbify は Spotify のパッケージを判定し、他のアプリの通知内容を収集しない設計です。
- Spotify の認証情報や Spotify Web API のアクセストークンは必要ありません。
- OneDrive 同期には Microsoft の認証と通信を使用します。Graph のデータ権限は `Files.ReadWrite.AppFolder` に限定します。
- 利用者自身の Entra アプリ登録を使用し、クライアントシークレットは不要です。
- OneDrive に保存する履歴はアプリ独自の暗号化を施していない JSON です。エクスポート・診断ファイルにも再生情報が含まれ得るため、第三者に共有する際は内容を確認してください。

## 動作環境

| 項目 | 内容 |
| :--- | :--- |
| 対応 OS | Android 15（API 35）以上（ビルド設定上） |
| 主な対象端末 | Samsung Galaxy S25 Ultra / One UI |
| 対象アプリ | Spotify Android（`com.spotify.music`） |
| OneDrive | 個人用 Microsoft アカウント・利用者自身の Microsoft Entra アプリ登録 |
| 配布形式 | 開発用署名済み APK（Preview） |

他の端末・OS・Spotify のバージョンについて広範な互換性検証は行っていません。Samsung の省電力設定や Android のバックグラウンド制限により、収集が中断される場合があります。

## ダウンロード・インストール

[Releases](https://github.com/morbachev/Morbify/releases) でバージョン、既知の問題、APK、SHA-256 を確認してください。Google Play での配布は行っていません。

1. 使用するバージョンの APK を Android 端末へ転送して開きます。
2. 必要に応じて、使用しているファイル管理アプリ等からのインストールを許可します。
3. 既存の Morbify は、署名が同じ場合はアンインストールせず上書きします。

ADB を使用する場合は `adb install -r <APKファイル名>` です。アンインストールやアプリデータ消去は端末内履歴を削除するので、安易に行わないでください。

## 初期設定

1. Morbify を開き、「通知へのアクセスを設定」から通知リスナーを許可します。
2. Spotify を再生し、現在再生表示や履歴を確認します。通常収集のために診断を開始する必要はありません。
3. OneDrive を利用する場合は [Microsoft Entra / OneDrive 設定手順](docs/ENTRA_ONEDRIVE_SETUP.md) に従ってアプリ登録を行います。
4. 設定から Client ID を保存し、Microsoft アカウントへ接続します。
5. 同期先アカウントを確認してから手動同期を実行します。

## データ形式

OneDrive 同期先の構造は次のとおりです（年月は Asia/Tokyo を基準とします）。

```text
OneDrive/Apps/<Entraのアプリ表示名>/
└── YYYY/
    └── YYYY-MM.json
```

[履歴 JSON スキーマ](docs/HISTORY_JSON_SCHEMA.md) にデータ形式を記載しています。端末からの JSON 出力は Morbify 形式と Spotify 互換キー限定形式に対応しています。

## 技術構成

- Kotlin / Jetpack Compose / Material 3
- NotificationListenerService / MediaSession
- Room / Kotlin Coroutines / WorkManager
- MSAL Android / Microsoft Graph
- Gradle Kotlin DSL

Android SDK 37 と JDK 17 以上の対応環境を用意し、次のコマンドでビルドします。

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug compileDebugAndroidTestKotlin
```

生成 APK: `app/build/outputs/apk/debug/app-debug.apk`

### 自分でビルドする場合の署名

現行コードは配布 APK の署名ハッシュを MSAL 設定と Manifest で使用しています。別の鍵でビルドした場合、OneDrive 認証を利用するには、自分の APK の署名ハッシュに合わせて `AndroidManifest.xml`、`MicrosoftAuthManager.kt`、関連表示・テストと Entra Android プラットフォーム設定を整合させる必要があります。配布 APK の秘密署名鍵は公開していません。異なる鍵で署名した APK を既存の配布 APK に上書きすることはできません。

## 開発状況

現在のソースは `0.3.4-phase2-stabilityfix`（versionCode 7）です。Phase 2 の実装を一旦凍結し、以降は実運用結果を基に改善します。0.3.3 は個別配布せず、0.3.2 からの変更をこの版にまとめています。

0.3.2 で報告された同期・ローディング・未同期／競合表示の問題に対する修正、再生時間の計算改善、同期診断の改善、正常アップロード後の不要な再取得の廃止、JSON処理の効率化、自動再接続要求を含みます。

保存済みビルド記録では JVM 単体テスト79件成功、Lint指摘0件、APK署名検証成功。AndroidTest ソースはコンパイル済みですが、0.3.4 の実機同期、再起動、長時間画面消灯、復元などは未検証です。大量復元時のSQL変数上限と再接続要求に応答がない場合の復旧には改善余地があります。引き続きプレビューとして扱います。

詳細は [ビルド記録](docs/BUILD_VERIFICATION.md)、[0.3.3 改修報告](docs/PHASE2_0_3_3_SYNCFIX_REPORT.md)、[0.3.4 改修報告](docs/PHASE2_0_3_4_STABILITYFIX_REPORT.md) を参照してください。

Morbify は個人利用を目的とする独立したプロジェクトです。Spotify、Microsoft、Samsung の公式アプリではなく、これらの企業と提携していません。安定動作や継続的なサポートを約束するものではありません。

---

<div align="center">
  <sub>Morbify · Personal Android Project · 2026</sub>
</div>
