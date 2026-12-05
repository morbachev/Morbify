# Microsoft Entra / OneDrive設定手順

Morbify Phase 2のOneDrive同期には、利用者自身のMicrosoft Entraアプリ登録が必要です。MorbifyへMicrosoftのクライアントシークレットを埋め込む必要はありません。登録後に入力するのは公開情報であるApplication (client) IDだけです。

以下は同梱のデバッグAPK `Morbify-Phase2-debug.apk` 用です。

## 1. アプリ登録

1. [Microsoft Entra管理センター](https://entra.microsoft.com/)へ、同期先にする個人Microsoftアカウントでサインインします。
2. 「ID」→「アプリケーション」→「アプリの登録」→「新規登録」を開きます。
3. 名前を `Morbify` にします。この表示名がOneDriveの `Apps` 配下のアプリフォルダ名に使用されます。
4. サポートされるアカウントの種類は「個人用Microsoftアカウントのみ」を選びます。
5. Web用リダイレクトURIは空のまま登録します。
6. 概要画面の「アプリケーション (クライアント) ID」を控えます。「ディレクトリ (テナント) ID」ではありません。

## 2. Androidプラットフォーム

1. アプリ登録の「認証」→「プラットフォームを追加」→「Android」を選びます。
2. パッケージ名に `com.morbify.app` を入力します。
3. 署名ハッシュに `HIk+yPLE+VHsmvAD7o3808aFIC8=` を入力します。これは同梱Phase 0／1／2デバッグAPKで共通です。
4. 構成を保存します。対応するリダイレクトURIは `msauth://com.morbify.app/HIk%2ByPLE%2BVHsmvAD7o3808aFIC8%3D` です。
5. 同じ「認証」画面の「詳細設定」で「パブリック クライアント フローを許可する」を **はい** にして保存します。Androidネイティブアプリを公開クライアントとして認証するための設定であり、Graphのファイル権限を拡大する設定ではありません。
6. クライアントシークレットは作成しません。Androidアプリは秘密を安全に保持できない公開クライアントです。

独自のリリース鍵で署名したAPKへ切り替える場合、同じパッケージ名と新しい署名ハッシュのAndroidプラットフォーム構成を追加し、ManifestのMSALリダイレクトも同じ値へ更新してからビルドする必要があります。同梱APKの署名ハッシュをリリース鍵へ流用してはいけません。

## 3. Microsoft Graph権限

1. 「APIのアクセス許可」→「アクセス許可の追加」→「Microsoft Graph」を選びます。
2. 「委任されたアクセス許可」を選びます。
3. `Files.ReadWrite.AppFolder` を検索して追加します。
4. Morbifyに不要な広いファイル権限（`Files.ReadWrite`、`Files.ReadWrite.All`等）は追加しません。
5. 組織ポリシー等で要求される場合だけ管理者の同意を行います。個人アカウントでは通常、初回サインイン時に利用者本人が同意します。

MSALが認証用に扱う標準OpenIDスコープとは別に、MorbifyがGraphへ要求するデータ権限は `Files.ReadWrite.AppFolder` だけです。

## 4. Morbifyへの設定

1. Morbifyを開き、「設定」を選びます。
2. Application (client) IDをUUID形式で貼り付け、「設定を保存」を押します。
3. 「Microsoftアカウントへ接続」を押します。
4. 登録に使用した個人Microsoftアカウントを選び、表示される権限を確認して同意します。
5. 既存のPhase 1履歴がある場合、「このアカウントを同期先に設定」を押します。この確認を行うまで既存履歴は送信されません。
6. ホームへ戻り「今すぐ同期」を押します。
7. OneDriveに `Apps/Morbify/<年>/<年-月>.json` が作成されることを確認します。

## 5. トラブルシュート

### サインイン画面からアプリへ戻れない

- Entraのパッケージ名が `com.morbify.app` と完全一致するか確認します。
- 同梱APKでは署名ハッシュが `HIk+yPLE+VHsmvAD7o3808aFIC8=` か確認します。
- EntraのAndroidプラットフォームを削除・再作成した直後は、反映を待ってから再試行します。
- 「認証」→「詳細設定」→「パブリック クライアント フローを許可する」が「はい」か確認します。

### 「接続失敗」と表示される

- Morbifyの「設定」→「Microsoft認証診断」で、失敗した段階とエラーコードを確認します。
- 「安全な認証診断をコピー」で、APK署名、Manifestのリダイレクトハンドラ、MSAL設定方式、要求スコープ、直近の段階別エラーをコピーできます。
- 診断にはアクセストークン、リフレッシュトークン、認証コード、メールアドレス、アカウントID、Client IDを含めません。
- `CONFIG_VALIDATION` はAPK署名またはManifest、`MSAL_INITIALIZATION` はMSAL設定、`INTERACTIVE_AUTH` はブラウザ認証、`SILENT_TOKEN` はトークン取得、`GRAPH_CONNECTIVITY` はApp FolderへのGraph接続の段階を表します。

### 権限エラーになる

- Microsoft Graphの「委任されたアクセス許可」に `Files.ReadWrite.AppFolder` があるか確認します。
- 個人Microsoftアカウント用として登録されているか確認します。
- Morbifyで一度切断し、再接続して同意画面をやり直します。切断しても端末内履歴は削除されません。

### 同期に失敗する

- 認証切れはホーム／設定画面に表示されます。再接続してください。
- 通信・Graph一時障害は未同期データをRoomへ残したままWorkManagerで再試行します。手動同期失敗時も、一時障害なら30分以降の一回限りの再試行を予約します。
- 競合・破損エラーではクラウドJSONを上書きしません。OneDrive上の対象月JSONを退避し、内容を確認してから対応してください。
- Morbify設定の自動同期、非従量制通信、充電中だけの条件を確認します。

## 認証情報の扱い

アクセストークン等の認証情報はMSALのトークンキャッシュへ任せ、Morbify独自JSONやRoomへ保存しません。Morbifyの設定にはClient ID、同期条件、接続先アカウントを照合する不可逆SHA-256値だけを保存します。Graph要求・診断ログへトークンやアカウント識別情報を出力しません。
