# music player

MidnightPlayer は、Android 端末内の音声ファイルを再生する音楽プレーヤーです。ダークテーマの画面から曲を探し、プレイリストや再生キューを管理できます。

## 主な機能

- 曲名・ファイル名による検索
- アルバム・アーティスト別の一覧
- プレイリストの作成、名称変更、削除、並べ替え
- 再生キューの編集と複数曲の選択
- 全曲ループ、1 曲ループ、シャッフル
- バックグラウンド再生、通知からの操作、アプリ内音量調整
- スワイプによる画面の切り替え

## インストール

配布 APK は [Releases](../../releases) からダウンロードしてください。Android 8.0 以上に対応しています。

1. APK を Android 端末にダウンロードして開きます。
2. 必要に応じて、端末の設定でダウンロード元アプリに「不明なアプリのインストール」を許可します。
3. インストール後、初回起動時に音声ファイルへのアクセスを許可します。

端末内の曲が表示されない場合は、アプリの権限と端末のメディア登録状況を確認してください。

## ソースからビルド

JDK 17、Android SDK Platform 36、Build Tools 35.0.0 が必要です。Android Studio でプロジェクトを開いてビルドすることもできます。

Windows の PowerShell では次を実行します。

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug
```

macOS / Linux では次を実行します。

```bash
chmod +x gradlew
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintDebug
```

APK は `app/build/outputs/apk/debug/` に生成されます。Gradle Wrapper は 8.13、Android Gradle Plugin は 8.13.2 を使用しています。

## 制作

本アプリは OpenAI の Codex によって制作されました。

## ライセンス

現時点ではライセンスを指定していません。再利用・再配布の条件については、リポジトリのライセンス情報を確認してください。