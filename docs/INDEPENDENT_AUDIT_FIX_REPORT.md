# Phase 2 独立監査 修正報告

対象: `0.3.1-phase2-authfix`  
修正版: `0.3.2-phase2-auditfix`  
修正日: 2026-12-05

## 修正範囲

監査で指定された7項目だけを修正した。application ID、APK署名、Room schema、保存済み履歴、Microsoft認証設定、Graph scope、24時間同期、黒基調UIには変更を加えていない。

## 1. Spotify内の収集対象

- `spotify:track:` と `spotify:local:` は引き続き収集する。
- `spotify:episode:`、`spotify:show:`、`spotify:chapter:`、`spotify:audiobook:`、`spotify:podcast:`を識別できた場合は収集しない。
- `spotify:ad:` と `spotify:advertisement:`を識別できた場合は広告として収集しない。
- 音楽記録中に上記URIへ切り替わった場合、直前の音楽記録を `non_music_content` 境界で終了し、非音楽レコードは開始しない。
- URIがnullでも曲名がある通常楽曲は除外しない。未知のSpotify URI種別も、根拠なく非音楽と推測して除外しない。
- Spotify Connectは出力先がremoteであることだけを理由に除外しない。remote/localは `playback_type` として保持する。Spotify Connect時のMediaSession精度は実機未検証のままである。

## 2. OneDriveアップロード完了判定

Microsoft Graph仕様に合わせ、途中チャンクは `202 Accepted` と `nextExpectedRanges` を確認し、最終チャンクは `200 OK` または `201 Created` と完成driveItemの `id`、`file` facet、正確な `size` を確認した場合だけ成功とする。

最終チャンクの`202`、不完全なdriveItem、サイズ不一致、通信切断、409競合は成功として返さない。`CloudSyncCoordinator`は `uploadSafely` が正常終了した後にだけUUIDを同期済みへ変更するため、これらの失敗ではRoom上の未同期状態が維持される。

仕様根拠: <https://learn.microsoft.com/en-us/graph/api/driveitem-createuploadsession?view=graph-rest-1.0>

## 3. リピート・シーク判定

- MediaSessionのpositionは `lastPositionUpdateTime` 時点の値として比較する。
- 同じtimestamp／positionを持つ古い状態の重複取得はシークに数えず、保存位置を巻き戻さない。
- 古いstate timestampで到着した状態遷移は、現在状態を上書きしない。
- 末尾5秒のイベントを観測できなくても、直前位置、経過時間、再生速度から末尾到達が可能で、その後5秒以内へ戻った場合は従来どおり `position_wrap_candidate` として分割する。
- これは「リピート確定」ではなく、シークと完全には区別できない候補判定である。常時ポーリング、WakeLock、追加通信は導入していない。

判定精度は単体テスト上の合成観測で確認したもので、Galaxy／Spotify Connect／同一曲リピートの実機精度は保証していない。

## 4. 観測中断時の再生時間

PLAYING観測間隔は、既存60秒チェックポイントに15秒の遅延許容を加えた最大75秒までしか再生時間へ加算しない。サービス切断、長時間停止、古いイベントなどで1時間後に中断通知が来ても、1時間を無条件に再生済みとして計上しない。

観測不能部分を推測で埋めないため、長時間のOS停止中に実際は再生が継続していても過少計上となる場合がある。省電力要件を優先し、追加ポーリングは行わない。

## 5. 診断停止中の処理

- 診断停止中は通知本文、MediaSession診断ペイロード、音量、AudioAttributesを取得・生成しない。
- Spotify以外はpackage name判定直後に返し、通知内容を読まない。
- Spotify通知でもMediaSession tokenまたはtransport categoryを持つ再生通知だけを診断対象とする。
- 通常の再生履歴収集、現在再生UI、MediaSession callbackは維持する。
- 診断停止中はログappendと診断統計再計算を行わない。

## 6. 通信先検証

- Authorization bearer tokenを持つ要求は、HTTPSの正確な `graph.microsoft.com:443` originだけに制限した。
- `graph.microsoft.com.evil.example`、userinfo、HTTP、非標準portを拒否する。
- Graphが返すpreauthenticated upload URL／download redirectは、HTTPSかつ既知のMicrosoft OneDrive／SharePoint／Azure Storage転送domainだけを許可する。
- transfer URLへGraphアクセストークンを付けない既存設計を維持し、自動redirectも無効のままとした。

## 7. 永続化失敗

- `Channel.UNLIMITED`を廃止した。
- 入力イベントは最大2,048件の固定上限とした。古い同一timestamp／positionの末尾重複は1件へ集約する。
- 上限到達時は中断境界を優先保持し、古い通常観測から退避する。既にRoomへ保存された履歴を削除することはない。
- DB再試行は1秒から指数的に後退し、最大15分間隔とした。長期DB障害時に毎分起床し続けない。
- 上限到達はUIへ保存エラーとして通知する。

2,048件を超えるイベントがDB障害中に継続した場合、一部の古い中間観測は保持できない。無制限メモリ増加を避けながら、中断境界と新しい状態を優先する安全側の制限であり、履歴完全性を保証するものではない。

## テスト

- JVM unit tests: 60件（最終集計はビルド検証書を参照）
- 最終202拒否、完成driveItem、サイズ不一致、途中201拒否
- upload通信切断、最終409競合
- Graph origin／transfer origin検証
- episode等の除外、URIなし楽曲、remote playback
- stale position重複、末尾イベント欠落時のwrap候補、長時間中断上限
- 有界イベントバッファ、中断境界優先、重複集約、15分backoff上限

Android Lint、APKビルド、Androidテストソースコンパイル、APK署名検証を実施してすべて成功した。ADB接続端末がなかったため、実機テストは未実施として扱う。
