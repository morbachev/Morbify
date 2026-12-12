# 選択UIのタップ領域改善記録

検証日: 2026-12-12

## 修正内容

期間指定JSON共有ダイアログの期間・形式選択を、`RadioButton`本体だけでなくラベルを含む行全体で操作できるようにしました。行にはラジオボタンとしてのSemantics roleを付与し、ラジオ本体は親行の選択処理へ委譲しています。

同じ操作感を設定画面にも適用しました。

- 「24時間ごとの自動同期」
- 「Wi-Fi相当の非従量制通信だけ」
- 「充電中だけ」

これらはスイッチ本体だけでなくラベルを含む行全体をタップでき、Switch roleのtoggleableとして認識されます。

## 変更範囲

- `app/src/main/java/com/morbify/app/ui/MorbifyDiagnosticScreen.kt`
- 期間・形式ラジオ行へ`selectable`を追加
- 設定スイッチ行へ`toggleable`を追加
- 再生計測、同期ロジック、Room schema、OneDrive権限、JSON形式は変更なし

## 検証

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug compileDebugAndroidTestKotlin
```

- JVM単体テスト: 85成功、0失敗、0エラー、0スキップ
- AndroidTestソースコンパイル: 成功
- Lint: 0 errors（AGP／Gradle更新案内warning 1件）
- APK: `0.3.6-phase2-transferfix` / versionCode 9
- APK SHA-256: `34bf0dde629c9a662db482e160f9d73927d39c5d7718843b10ea7246f6f38388`

実機の画面タップ確認はADB接続端末がないため未実施です。端末上では共有ダイアログのラベル部分、設定スイッチのラベル部分をタップして状態が変わることを確認してください。
