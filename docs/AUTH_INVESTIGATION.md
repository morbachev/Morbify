# Microsoft認証障害 調査・修正報告

調査日: 2026-12-05  
対象: `Morbify-Phase2-debug.apk` / `com.morbify.app`

## 結論

APK、ソースManifest、Merged Manifest、MSAL動的設定を照合した結果、署名ハッシュとredirect URIの実装値は一致していました。一方、同梱していたEntra設定手順には、Microsoft公式Androidクイックスタートが案内する「パブリック クライアント フローを許可する」を「はい」にする手順が欠けていました。利用者が旧手順だけに従った場合に認証を拒否され得る、具体的な設定不足です。手順書へ追加しました。

旧APKはすべての例外を「Microsoftアカウントへ接続できませんでした」に変換していたため、既に発生した失敗がこの設定不足によるものか、Entraの伝播待ち、対話認証、トークン、Graphのいずれによるものかを過去の情報だけで断定することはできません。修正版では、個人情報を記録せずに失敗段階とエラーコードを残します。

## 静的・成果物検証

| 確認項目 | 結果 |
| --- | --- |
| application ID | `com.morbify.app`、変更なし |
| APK certificate SHA-1 | `1c893ec8f2c4f951ec9af003ee8dfcd3c685202f` |
| SHA-1のBase64署名ハッシュ | `HIk+yPLE+VHsmvAD7o3808aFIC8=` |
| 手順書の署名ハッシュ | APKと一致 |
| Manifest redirect | `msauth://com.morbify.app/HIk+yPLE+VHsmvAD7o3808aFIC8=`（未エンコード） |
| MSAL JSON redirect | `msauth://com.morbify.app/HIk%2ByPLE%2BVHsmvAD7o3808aFIC8%3D`（URLエンコード済み） |
| Merged Manifest | `BrowserTabActivity`、`exported=true`、VIEW／DEFAULT／BROWSABLE、上記raw pathを確認 |
| Client ID | 利用者設定のUUIDからno-backup領域へMSAL JSONを動的・atomic生成 |
| Authority | `PersonalMicrosoftAccount`、`consumers` endpoint、default authority |
| account mode | JSON `SINGLE` と `createSingleAccountPublicClientApplication` が一致 |
| Graph delegated scope | `Files.ReadWrite.AppFolder` の1件だけ |
| Graph接続先 | `/me/drive/special/approot` |
| 広いFiles権限 | 追加なし |
| Room | schema version 2、変更なし、破壊的migrationなし |
| APK署名 | Phase 1／従来Phase 2と同じdebug証明書、v2署名有効 |

Microsoft公式FAQも、ManifestではBase64値をそのまま、MSAL JSONでは `+` と `=` をURLエンコードする構成を示しています。  
<https://learn.microsoft.com/en-us/entra/msal/android/frequently-asked-questions>

個人アカウントのみのaudienceは `PersonalMicrosoftAccount` で、`account_mode: SINGLE` とsingle-account初期化方式を一致させる必要があります。  
<https://learn.microsoft.com/en-us/entra/msal/android/msal-configuration>

## 修正内容

接続処理を次の順に検証するよう変更しました。

1. インストール済みAPKの署名ハッシュを端末上で再計算
2. MSAL redirect intentを `BrowserTabActivity` が処理できるか確認
3. Client IDからMSAL JSONをatomic生成
4. single-account MSAL初期化
5. 保存済みアカウント確認または対話型認証
6. 認証後のアカウント再確認
7. サイレントトークン取得
8. `Files.ReadWrite.AppFolder` tokenでGraph App Rootへ接続

各段階は `CONFIG_VALIDATION`、`CONFIG_GENERATION`、`MSAL_INITIALIZATION`、`ACCOUNT_LOOKUP`、`INTERACTIVE_AUTH`、`ACCOUNT_CONFIRMATION`、`SILENT_TOKEN`、`GRAPH_CONNECTIVITY` として記録されます。設定画面の「Microsoft認証診断」から表示・コピーできます。

診断へ保存するのは段階、分類済みエラーコード、MSAL error code、抽出できたAADSTS番号、Graph HTTP status、発生日時、公開設定の自己検査結果だけです。例外本文は保存・表示しません。アクセストークン、リフレッシュトークン、認証コード、メールアドレス、アカウントID、Client IDは含めません。

## Entraで再確認する設定

1. 対象アプリのサポートされるアカウントが「個人用Microsoftアカウントのみ」であること
2. Android platformのpackageが `com.morbify.app` であること
3. signature hashが `HIk+yPLE+VHsmvAD7o3808aFIC8=` であること
4. 「認証」→「詳細設定」→「パブリック クライアント フローを許可する」が「はい」であること
5. Microsoft Graphの委任されたアクセス許可が `Files.ReadWrite.AppFolder` であること
6. Client secretを作成・入力していないこと

Microsoft公式Androidクイックスタートにもpublic client flowを有効にする手順があります。  
<https://learn.microsoft.com/en-us/entra/identity-platform/quickstart-mobile-app-sign-in>

`Files.ReadWrite.AppFolder` は個人MicrosoftアカウントのApp Rootへ限定して使える権限です。  
<https://learn.microsoft.com/en-us/onedrive/developer/rest-api/concepts/permissions_reference?view=odsp-graph-online>  
<https://learn.microsoft.com/en-us/graph/onedrive-sharepoint-appfolder>

## 検証結果

- JVM unit tests: 60成功、失敗0（認証診断テスト4件を含む）
- Android Lint: error 0、warning 0
- Debug build: 成功
- Android migration test source: コンパイル成功
- APK signature verification: v2有効、signer 1件
- Microsoft実アカウントでの再試行: このビルド環境では未実施

認証設計は0.3.4 `0.3.4-phase2-stabilityfix`（versionCode 7）でも維持しています。同一application ID・同一署名のPhase 1／0.3.3から上書きインストールできます。既存Roomデータベースと再生履歴を削除する処理は追加していません。
