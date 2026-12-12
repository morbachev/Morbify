# Morbify 0.3.5 Phase 2 再検証記録

検証日: 2026-12-12  
基準: `0.3.5-phase2-measurefix` / versionCode 8

## 基準ソースの確認

- 作業対象: `/outputs/Morbify/` 配下のローカル0.3.5成果物
- versionName: `0.3.5-phase2-measurefix`
- versionCode: `8`
- application ID: `com.morbify.app`
- Room schema: version 2
- Gitルート／HEAD／`git status --short`: 成果物ディレクトリにGitメタデータが存在せず、取得し直しや未コミット差分の破棄は行っていない
- 既存の0.3.5修正: 主MediaSession固定、古いPlaybackState除外、位置差分による長間隔計測、長時間観測不能区間の上限、異常位置除外をソース上で確認

## 今回の判断

指示書の完了条件に従い、0.3.5で既に実装されていた修正をやり直さなかった。今回確認したソースと回帰テストには、さらに修正が必要な再現可能な欠陥は見つからなかったため、versionCodeを9へ上げるソース変更は行っていない。

確認済みの回帰対象:

- 複数MediaSessionの主セッション維持と停止・消失時の切替
- A→B移行後に遅れて届く古いAイベントの無視
- 同一サンプル再通知による履歴増殖の抑制
- 正当な短時間再生・高速選曲・A→B→Aの記録を一律除外しないこと
- 75秒超の観測間隔で位置差分がある場合の計測
- 位置裏付けなしの長時間観測不能区間の安全上限
- 一時停止・再開、前後シーク、リピート候補
- 曲長を超える位置を開始／終了位置へ採用しないこと
- OneDrive同期、Room復元、MSAL、Graph権限、署名の既存回帰

## 実行結果

```bash
./gradlew clean testDebugUnitTest lintDebug assembleDebug compileDebugAndroidTestKotlin
```

- JVM unit tests: 82成功、0失敗、0エラー、0スキップ
- AndroidTestソースコンパイル: 成功
- Android Lint: 0 errors、0 warnings
- APK: `com.morbify.app` / `0.3.5-phase2-measurefix` / versionCode 8
- APKサイズ: 43,673,350 bytes
- APK SHA-256: `94a1f9d7b18461dd863a3c75d276032dfff40b29660c807720b909cbce6ce0df`
- APK v2署名: 成功
- 署名証明書SHA-256: `5c093a3f7b66471f5a3d6b47b4bd879e08d4daac28a2fe80f2d226ebd4f05ad8`
- Merged Manifest: `BrowserTabActivity`と`msauth`リダイレクトpathを確認
- `CHECKSUMS.sha256`: Phase 0／Phase 1／Phase 2すべて`OK`

## 未実施・未提供

- ADB接続端末なし。Galaxy S25 Ultra上の上書きインストール未実施
- Spotify実再生での複数MediaSession、画面消灯、Doze、Samsung省電力、再起動、Spotify Connect未実施
- 実MicrosoftアカウントによるOneDrive同期・復元未実施
- 指示書に記載されたSpotify公式履歴10 JSONとRead Me First PDFは作業領域へ提供されていないため、Morbify出力との期間照合・件数比較は未実施
- 公式履歴をアプリへインポートする機能、統計・ランキング・新UIは追加していない

公式履歴が提供された場合も、UTCで対応付けし、対象Android端末・楽曲だけを候補として、曖昧な一致を無理に確定しない比較を別工程で行う。既存履歴の一括削除・補正は行わない。

## 既存データ保護

- application ID、APK署名、Room schema version 2、既存migration、Room DB、履歴、MSAL状態、Client ID、OneDrive構造を維持
- `Files.ReadWrite.AppFolder`のみのGraph権限を維持
- Spotify Web API、IPアドレス収集、秘密署名鍵、実履歴の公開登録なし
- commit、push、PR、タグ、リリース公開なし
