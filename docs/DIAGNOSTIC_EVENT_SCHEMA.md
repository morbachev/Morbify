# 診断イベントスキーマ v1

診断ログはUTF-8 JSON配列です。各要素は1つの観測イベントであり、再生履歴1件ではありません。取得不能な値は `null` です。

## 共通フィールド

| キー | 型 | 意味 |
| --- | --- | --- |
| `schema_version` | number | 診断スキーマ。現在は1 |
| `capture_id` | string | 「診断を開始」ごとに生成するUUID |
| `sequence` | number | 端末内ログで単調増加するイベント番号 |
| `wall_clock_utc` | string | UTC ISO 8601の壁時計 |
| `elapsed_realtime_ms` | number | 起動後の単調増加時計 |
| `event_type` | string | 下記イベント種類 |
| `session_id` | string/null | MediaSession tokenへプロセス内で割り当てた一時UUID。token自体は保存しない |
| `source_package` | string | 常に `com.spotify.music` |

## MediaSessionフィールド

| キー | 型 | 取得元 |
| --- | --- | --- |
| `track_name` | string/null | `METADATA_KEY_TITLE` |
| `artist_name` | string/null | `METADATA_KEY_ARTIST` |
| `album_name` | string/null | `METADATA_KEY_ALBUM` |
| `album_artist_name` | string/null | `METADATA_KEY_ALBUM_ARTIST` |
| `media_id` | string/null | `METADATA_KEY_MEDIA_ID`。パスは伏字 |
| `media_uri` | string/null | `METADATA_KEY_MEDIA_URI`。file/content URIは伏字 |
| `duration_ms` | number/null | `METADATA_KEY_DURATION` |
| `playback_state` | string/null | `PlaybackState.state`の名称 |
| `position_ms` | number/null | 状態更新時点の再生位置 |
| `playback_update_elapsed_ms` | number/null | `lastPositionUpdateTime`（単調時計） |
| `speed` | number/null | 再生速度 |
| `actions` | number/null | 対応アクションのビットマスク |
| `active_queue_item_id` | number/null | 公開されている現在のキューID |
| `playback_type` | string/null | `local` / `remote` / unknown |
| `volume_control` | number/null | `PlaybackInfo.volumeControl` |
| `current_volume` | number/null | `PlaybackInfo.currentVolume` |
| `max_volume` | number/null | `PlaybackInfo.maxVolume` |
| `audio_usage` | number/null | `AudioAttributes.usage` |
| `audio_content_type` | number/null | `AudioAttributes.contentType` |

## Spotify通知フィールド

| キー | 型 | 意味 |
| --- | --- | --- |
| `notification_title` | string/null | `Notification.EXTRA_TITLE` |
| `notification_text` | string/null | `Notification.EXTRA_TEXT` |
| `notification_sub_text` | string/null | `Notification.EXTRA_SUB_TEXT` |
| `notification_removal_reason` | number/null | Androidが通知削除時に渡す理由。再生終了とは断定しない |

生の通知extras、通知キー、他アプリの通知、画像、アクション、PendingIntentは保存しません。

## 主なイベント種類

| `event_type` | 発生条件 |
| --- | --- |
| `capture_started` / `capture_stopped` | ユーザーによる診断開始／停止 |
| `listener_connected` / `listener_disconnected` | Notification Listener接続状態 |
| `active_session_added` / `active_session_removed` | Spotify MediaSessionの追加／消失 |
| `session_destroyed` | Spotifyがセッション破棄を通知 |
| `metadata_changed` | MediaControllerのメタデータ変更 |
| `playback_state_changed` | 再生状態／位置等の変更 |
| `audio_info_changed` | ローカル／リモート出力等の変更 |
| `queue_changed` | キュー変更。キュー本文は保存しない |
| `session_event` | Spotifyセッションイベント。イベント名のみ、extrasは保存しない |
| `notification_posted` / `notification_removed` | Spotify通知の投稿／削除 |
| `notification_snapshot` | サービス接続時の既存Spotify通知 |
| `manual_session_snapshot` | ユーザーが手動記録 |
| `diagnostic_error` | 診断処理内の例外または権限エラー |

## 容量とプライバシー

- 保存場所は `noBackupFilesDir` です。
- 2 MiBまたは5,000イベントを超えると、古いイベントを捨てて新しい2,500イベントを保持します。
- 文字列は制御文字を空白化し、512文字へ制限します。
- 絶対パス、`file://` URI、`content://` URIは伏字にします。
- `spotify:` identifierはそのまま保持し、ローカルファイルだからという理由で架空URIを生成しません。
