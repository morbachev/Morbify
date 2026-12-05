# Phase 2 OneDrive同期設計

## 権限境界

MorbifyはMSALの単一アカウントモードで個人Microsoftアカウントへ接続し、Microsoft Graphの委任権限 `Files.ReadWrite.AppFolder` だけを要求します。Graph呼び出しは `/me/drive/special/approot` を起点とし、任意のOneDriveパスや共有ファイルへアクセスするUI・コードはありません。

MSALのアクセストークンはメモリ上でGraph要求にだけ渡します。ログ、Room、設定、クラウドJSONへ保存しません。Graphのコンテンツダウンロードが302を返した場合、Microsoft Graph用Bearerトークンをリダイレクト先へ転送しません。

## 保存単位

確定済みレコードの `ended_at`、終了不明の部分記録は `last_observed_at` をAsia/Tokyoへ変換し、年／月へ割り当てます。

```text
approot/
└── YYYY/
    └── YYYY-MM.json
```

月別ファイルはMorbify履歴JSON v1の配列です。進行中レコードは同期しません。月内は実効時刻とUUIDで安定ソートします。

## マージ規則

| クラウド | 端末 | 動作 |
| --- | --- | --- |
| UUIDなし | UUIDあり | 端末レコードを追加し、アップロード成功後だけ `synced` |
| 同一UUID・同一内容 | 同一UUID・同一内容 | 重複追加せず端末を `synced` |
| 同一UUID・異なる内容 | 同一UUID・異なる内容 | どちらも上書きせず、端末を `conflict` |
| 重複UUID、非object、未対応／不正スキーマ | 任意 | 月ファイルを上書きせずエラー |

「同一内容」の比較はJSONオブジェクトのキー順に依存しない正規化比較です。端末の同期状態はクラウドJSONへ含まれないため比較対象外です。

アップロードは大きなアップロードセッションを使い、既存ファイルには取得済みETagを `If-Match` として渡します。412／409は最大3回、最新ファイルを取得し直してUUIDマージします。最終応答が失われた場合も、次回同期は同じUUID・内容を検出して端末を同期済みにできます。

## 自動同期と再試行

- 一意なPeriodicWorkを24時間間隔、1時間flex、初回24時間後として登録します。
- 必須条件はネットワーク接続です。利用者設定で非従量制通信、充電中だけを追加できます。
- 未同期／競合レコードが0件なら、MSALやGraphへ触れる前に終了します。
- HTTP 429は `Retry-After` を保存し、それ以前のGraph通信を抑止します。
- 409／412、5xx、通信I/O失敗はWorkManagerの指数バックオフ（初期30分）で再試行します。
- 手動同期の一時失敗は、同じ条件を持つ一回Workを予約します。
- 401／403やMSALサイレント認証失敗は利用者の再接続が必要な状態として保持します。
- 4xx恒久エラー、破損クラウドJSON、月ファイル安全上限超過は自動上書きせず画面へ表示します。

再生履歴収集と同期は独立しています。Graph通信が失敗してもNotificationListener／MediaSession観測、Roomへの保存、未同期件数の増加は継続します。

## 復元

復元はapproot直下の4桁年フォルダと、年に一致する `YYYY-MM.json` だけを対象にします。

1. 対象ファイルをすべて読み、各配列・各レコード・UUIDを検証します。
2. 全ファイルの検証完了前はRoomへ書きません。
3. 端末にないUUIDだけ追加します。
4. 同一UUID・同一内容は変更しません。
5. 同一UUID・異なる内容は既存端末レコードを上書きせず `conflict` とします。
6. 復元で端末レコードを削除しません。

## 既存データ移行

Phase 1のRoom schema v1に、同期試行・成功・復元時刻、エラー、レート制限待機時刻を持つ `sync_metadata` テーブルだけを追加してschema v2へ移行します。`playback_records` の定義と行は変更しません。`fallbackToDestructiveMigration` は使用していません。

Phase 1と同じapplication IDとAPK署名を維持します。Phase 1 APKへ `adb install -r` で上書きすれば、Androidが同じアプリデータ領域を使用し、Roomがv1→v2移行を実行します。

## サイズ・安全上限

- Graph JSON応答の通常上限: 2 MiB
- 月別履歴ファイルの上限: 50 MiB
- アップロードチャンク: 5 MiB（320 KiBの整数倍）
- HTTP接続タイムアウト: 15秒
- HTTP読取りタイムアウト: 30秒

上限超過を理由に既存クラウドファイルを切り詰めたり上書きしたりしません。
