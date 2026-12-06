# Morbify 0.3.3 Phase 2 改修報告

改修日: 2026-12-06  
対象: `0.3.2-phase2-auditfix` から `0.3.3-phase2-syncfix` への上書き更新

## 結果

RoomのSQLパーサーが拒否していた集計SQLを、Roomが解析できる相関サブクエリ形式へ置き換えた。Room schema、既存の`playback_records`、application ID、デバッグ署名、Microsoft認証状態を破壊する変更は行っていない。

単体テストは78件成功、失敗0、エラー0、スキップ0。Android instrumented-testソースのコンパイル、Lint、Debug APK生成、APK署名検証も成功した。接続されたAndroid実機がこの環境にはなかったため、Galaxy S25 Ultra上のインストール、Microsoft個人アカウント、実OneDrive通信、Samsung省電力下の挙動は未検証として扱う。

## 自動復旧・同期の修正

- 通常の手動同期／24時間周期の自動同期は、未同期レコードを含む年月だけを対象にする。全年月の無用な再検証を行わない。
- 競合レコードは通常同期へ混在させず、設定画面の「競合を再確認」から明示的に再評価する。
- 最終チャンクのHTTP 202、通信切断、未完成driveItem、サイズ不一致、409競合を同期成功にしない。
- upload完了応答を失った場合は同じファイルを無条件に再送せず、Graphの対象ファイル一覧取得と内容ダウンロードでUUID・意味内容を検証する。検証できた場合のみRoomの同期状態を`synced`へ変更する。
- 失敗時は未同期・競合状態とローカル履歴を保持する。429のRetry-After、5xx、セッション期限切れ等はOneTimeWorkの指数バックオフへ渡し、永久失敗・認証失敗・転送先拒否は安全な診断結果としてUIに表示する。
- 自動復旧の再試行には待機期限を持たせ、同じ失敗を即時に無限再試行しない。
- 同期サマリーは、新規アップロード、既存一致、未解決競合、再解決競合、未同期残数、無効ファイル数を分離する。

## JSON・復元・競合

- `ts`、`ms_played`、`morbify`等の必須項目を共通パーサーで検証する。
- UUID一致だけで同一内容とみなさず、出力対象の意味フィールドを比較する。数値表現、キー順、JSON空白の違いは同一と扱う。
- 未知のトップレベル項目と`morbify`内の未知項目はクラウドJSONに残し、勝手に破棄しない。
- 同一UUIDで内容が異なる場合は`conflict`を保持し、差分フィールド名だけを安全な診断情報へ記録する。アクセストークン、リフレッシュトークン、認証コード、メールアドレス、アカウントID、Client ID、曲名やURIは同期診断へ含めない。
- OneDriveからの復元ではクラウド側の未知項目を保持したままローカルへ取り込み、重複UUIDや壊れた年月JSONは無効ファイルとして集計する。

## 再生履歴エンジン

- 古い`MediaSession`状態の重複通知をシーク判定へ使わない。
- 状態遷移の到着時刻と`lastPositionUpdateTime`を分離し、古い状態のtimestampで現在の再生時間を巻き戻さない。
- 末尾イベントが観測できない場合は、末尾5秒への到達を実測したとは扱わず、位置・速度からの`position_wrap_candidate`に留める。
- 観測不能なPLAYING区間は、既存のチェックポイント間隔＋遅延許容を超えて加算しない。長時間停止後に過大な再生時間を作らない。
- 常時ポーリング、独自WakeLock、常駐フォアグラウンドサービス、曲ごとの通信は追加していない。

## 通信先と権限

- Graph bearer token付き要求は正規のHTTPS `graph.microsoft.com:443`だけに制限する。
- Graphが返すpre-authenticated transfer URLは、HTTPSかつ既知のOneDrive／SharePoint／Azure Storage転送ホストだけを許可する。転送URLにはGraphアクセストークンを付けない。
- 委任スコープは`Files.ReadWrite.AppFolder`だけを維持する。`Files.ReadWrite`や`Files.ReadWrite.All`への拡大は行っていない。
- Microsoft Graphのアップロードセッションは、途中202と最終200/201＋完成driveItemを区別する。これはGraph公式のupload session仕様（途中応答の`nextExpectedRanges`、最終driveItem、チャンクサイズ制約）に基づく。

仕様参照: [Microsoft Graph driveItem: createUploadSession](https://learn.microsoft.com/en-us/graph/api/driveitem-createuploadsession?view=graph-rest-1.0)

## 検証結果

| 項目 | 結果 |
| --- | --- |
| Room互換SQL／Kotlinコンパイル | 成功 |
| JVM unit tests | 78成功、0失敗、0エラー、0スキップ |
| Android instrumented-testソースコンパイル | 成功 |
| Android Lint | 0 errors、0 warnings |
| APK | `0.3.3-phase2-syncfix` / versionCode 6 |
| application ID | `com.morbify.app` |
| APK SHA-256 | `9feccb0191e8927f0b050e34fbf91030757161a1a2068f9e6efbd37bf96a29bd` |
| APK署名 | v2有効、Android Debug証明書 |
| Phase 1証明書との一致 | SHA-256 `5c093a3f...f05ad8`、SHA-1 `1c893e...5202f`で一致 |
| 実機インストール／実OneDrive | 未実施（接続端末なし） |

## 成果物

- `Morbify-Phase2-debug.apk`: 既存アプリへ`adb install -r`可能なDebug APK
- `CHECKSUMS.sha256`: APKチェックサム
- `docs/BUILD_VERIFICATION.md`: ビルド・テスト・署名の実測記録
- `docs/AUTH_FIX_INSTALL_AND_RETRY.md`: Entra設定確認と診断再試行手順

実機で接続が失敗した場合は、アプリの「安全な同期診断」または「Microsoft認証診断」をコピーする。診断には秘密情報を含めず、失敗段階、固定コード、HTTPステータス、Retry-After、転送先の安全化済みホスト、件数だけを記録する。
