# 履歴JSONスキーマ v1

Morbify Phase 2は、確定済み／部分記録をUTF-8 JSON配列として出力します。進行中 (`in_progress`) の記録は含みません。端末共有の期間指定JSONには同期済み・未同期・競合のすべてを含めます。OneDrive月別ファイルも同じMorbify形式を使用します。出力順は、終了日時があれば終了日時、なければ最後の観測日時、同時刻ならUUIDの昇順です。

## 共通のSpotify互換キー

| キー | 型 | Morbifyでの値 |
| --- | --- | --- |
| `ts` | string/null | 観測できた終了日時（UTC ISO 8601）。観測中断で終了不明ならnull |
| `platform` | string | `android` |
| `ms_played` | number | `PLAYING` と観測した単調時計の累積ms |
| `conn_country` | null | 未取得 |
| `ip_addr` | null | 収集しない |
| `master_metadata_track_name` | string/null | 曲名 |
| `master_metadata_album_artist_name` | string/null | album artist。曲artistで代用しない |
| `master_metadata_album_album_name` | string/null | アルバム名 |
| `spotify_track_uri` | string/null | 安全化した `spotify:track:` または `spotify:local:` |
| `episode_name` / `episode_show_name` / `spotify_episode_uri` | null | Phase 1では識別未実装 |
| `audiobook_*` | null | Phase 1では識別未実装 |
| `reason_start` / `reason_end` | null | 根拠不足のため断定しない |
| `shuffle` / `skipped` | null | 根拠不足のため断定しない |
| `offline` / `offline_timestamp` | null | 機内モードとオフライン再生を同一視しない |
| `incognito_mode` | null | 取得しない |

Spotify互換形式はこのキーだけを含みます。Spotify公式エクスポートと似た形ですが、Spotify自身が生成したファイルではなく、すべての第三者インポーターとの互換性を保証するものではありません。

## Morbify独自オブジェクト

Morbify形式では、各要素に次の `morbify` オブジェクトを追加します。

| キー | 型 | 意味 |
| --- | --- | --- |
| `schema_version` | number | 現在は1 |
| `record_id` | string | レコードUUID。将来の同期・重複排除キー |
| `artist_name` | string/null | 実際の曲アーティスト |
| `started_at` | string | Morbifyが `PLAYING` を最初に観測したUTC日時 |
| `duration_ms` | number/null | 最後に取得した楽曲duration |
| `pause_count` | number | `PAUSED` への遷移回数 |
| `paused_ms` | number | 観測した一時停止時間 |
| `seek_count` | number | 予測位置との差が2秒を超えた回数 |
| `start_position_ms` | number/null | 最初に観測した再生位置 |
| `end_position_ms` | number/null | 最後に観測した再生位置 |
| `is_local_file` | boolean/null | `spotify:local:` ならtrue、`spotify:track:`ならfalse、それ以外はnull |
| `playback_type` | string/null | Android出力経路の `local` / `remote`。ローカルファイル判定ではない |
| `airplane_mode_at_start` | boolean | 開始観測時の端末機内モード |
| `recording_status` | string | `complete` または `partial` |
| `last_observed_at` | string | 最後に観測できたUTC日時 |
| `boundary_reason` | string/null | 下表の観測境界 |

`complete` はMorbifyが開始から境界まで連続観測できたことを表し、曲を最後まで聴いた意味ではありません。開始時点が曲途中だった記録は、後で境界を観測しても `partial` のままです。

## `boundary_reason`

| 値 | 意味 |
| --- | --- |
| `track_change` | 別の楽曲識別子を観測 |
| `playback_stopped` | MediaSessionのSTOPPEDを観測 |
| `position_wrap_candidate` | 同一曲の末尾付近→先頭付近を観測。リピートとは断定しない |
| `session_interrupted` | 主Spotifyセッション消失／破棄 |
| `service_disconnected` | Notification Listener／収集サービス切断 |
| `process_interrupted` | 次回起動時に残存 `in_progress` を回収 |

## Morbify形式の例

```json
[
  {
    "ts": "2026-12-05T02:03:04Z",
    "platform": "android",
    "ms_played": 183420,
    "conn_country": null,
    "ip_addr": null,
    "master_metadata_track_name": "Example Track",
    "master_metadata_album_artist_name": "Example Album Artist",
    "master_metadata_album_album_name": "Example Album",
    "spotify_track_uri": "spotify:track:example",
    "episode_name": null,
    "episode_show_name": null,
    "spotify_episode_uri": null,
    "audiobook_title": null,
    "audiobook_uri": null,
    "audiobook_chapter_uri": null,
    "audiobook_chapter_title": null,
    "reason_start": null,
    "reason_end": null,
    "shuffle": null,
    "skipped": null,
    "offline": null,
    "offline_timestamp": null,
    "incognito_mode": null,
    "morbify": {
      "schema_version": 1,
      "record_id": "00000000-0000-0000-0000-000000000000",
      "artist_name": "Example Track Artist",
      "started_at": "2026-12-05T02:00:00Z",
      "duration_ms": 210000,
      "pause_count": 1,
      "paused_ms": 20000,
      "seek_count": 1,
      "start_position_ms": 0,
      "end_position_ms": 190000,
      "is_local_file": false,
      "playback_type": "local",
      "airplane_mode_at_start": false,
      "recording_status": "complete",
      "last_observed_at": "2026-12-05T02:03:04Z",
      "boundary_reason": "track_change"
    }
  }
]
```

例の値は架空です。
