# 認証修正版の上書きインストールと再試行

## 1. Microsoft Entra設定を1項目追加

1. [Microsoft Entra管理センター](https://entra.microsoft.com/)でMorbifyのアプリ登録を開きます。
2. 「認証」→「詳細設定」を開きます。
3. 「パブリック クライアント フローを許可する」を **はい** にして保存します。
4. Android platformが次の値であることも確認します。
   - package name: `com.morbify.app`
   - signature hash: `HIk+yPLE+VHsmvAD7o3808aFIC8=`
5. 「APIのアクセス許可」に、委任された `Files.ReadWrite.AppFolder` だけがあることを確認します。

Client secretは作成しません。`Files.ReadWrite` や `Files.ReadWrite.All` は追加しません。

## 2. APKを上書きインストール

使用するAPK: `Morbify-Phase2-debug.apk`

- version: `0.3.4-phase2-stabilityfix`（versionCode 7）
- SHA-256: `bcdc8291a691ad372f4b5b5aa75c4cffc8b8e5c41b2e43ae7435688ccc775a85`

既存Morbifyをアンインストールせず、そのままAPKを開いて更新してください。application IDと署名はPhase 1と同じです。アンインストール、アプリデータ消去、ストレージ消去は行わないでください。

ADBを使う場合:

```bash
adb install -r Morbify-Phase2-debug.apk
```

## 3. 接続を再試行

1. Morbifyを開きます。
2. 「設定」で既存のApplication (client) IDを確認し、「設定を保存」を押します。
3. 「Microsoftアカウントへ接続」を押します。
4. 個人Microsoftアカウントでサインインし、App Folder権限へ同意します。
5. 成功時は、認証後にGraphの `/me/drive/special/approot` まで確認してから「OneDriveへ接続しました」と表示します。

## 4. まだ失敗する場合

1. 「設定」→「Microsoft認証診断」を開きます。
2. 表示された「段階」と「コード」を確認します。
3. 「安全な認証診断をコピー」を押します。
4. コピーした内容をそのまま開発者へ渡します。

診断にはアクセストークン、リフレッシュトークン、認証コード、メールアドレス、アカウントID、Client IDを含めません。Microsoftのサインイン画面やメールアドレスをスクリーンショットで共有する必要はありません。

主な段階:

| 段階 | 意味 |
| --- | --- |
| `CONFIG_VALIDATION` | APK署名、application ID、Manifest callback handler |
| `CONFIG_GENERATION` | 入力Client IDからのMSAL JSON生成 |
| `MSAL_INITIALIZATION` | single-account MSAL初期化 |
| `ACCOUNT_LOOKUP` | 保存済みアカウント確認 |
| `INTERACTIVE_AUTH` | ブラウザでの対話型認証 |
| `ACCOUNT_CONFIRMATION` | 認証後アカウントの再確認 |
| `SILENT_TOKEN` | `Files.ReadWrite.AppFolder` token取得 |
| `GRAPH_CONNECTIVITY` | OneDrive App RootへのGraph接続 |
