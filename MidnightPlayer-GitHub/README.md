# music player

Android 端末内の音声を再生する音楽プレーヤーです。プロジェクト名は MidnightPlayer です。

## 主な機能

- 端末内の音声一覧と曲名・ファイル名検索
- アルバム、アーティスト別の表示
- プレイリストの作成、編集、並べ替え
- 再生キューの表示と編集、複数曲の選択
- ループ、1曲ループ、シャッフル
- バックグラウンド再生、通知からの操作、アプリ内音量調整
- ダークテーマと画面のスワイプ切り替え

## APK をインストールする

配布 APK が GitHub Releases に添付されている場合は、Releases から APK をダウンロードして Android 端末で開いてください。端末によっては、ダウンロード元アプリに「不明なアプリのインストール」の許可が必要です。信頼できる配布元か確認してから許可してください。

Android 8.0 以上に対応しています。初回起動時は音声ファイルへのアクセス許可が必要です。端末内の曲を読み込めない場合は、端末のアプリ権限とメディアの登録状況を確認してください。

## ソースからビルドする

JDK 17 と Android SDK Platform 36、Build Tools 35.0.0 を用意してください。Android Studio でこのフォルダーを開いてビルドすることもできます。

Windows の PowerShell では次のコマンドを実行します。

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

APK は `app/build/outputs/apk/debug/` に生成されます。Gradle Wrapper は 8.13、Android Gradle Plugin は 8.13.2 です。

## 広告について

広告 SDK と UMP を含みます。既定では Google のテスト広告 ID を使用します。本番の AdMob ID を利用する場合は、同意メッセージなど必要な設定を済ませてからビルド時に ID を指定してください。

```powershell
.\gradlew.bat :app:assembleRelease -PADMOB_APP_ID=ca-app-pub-XXXXXXXXXXXXXXXX~YYYYYYYYYY -PADMOB_BANNER_ID=ca-app-pub-XXXXXXXXXXXXXXXX/YYYYYYYYYY
```

リリース APK を配布する場合は、自分の署名鍵で署名したものを使用してください。Gradle の署名設定には環境変数 `PLAY_KEYSTORE`、`PLAY_KEY_ALIAS`、`PLAY_STORE_PASSWORD`、`PLAY_KEY_PASSWORD` を使用できます。鍵やパスワードはリポジトリに含めないでください。

## 配布とライセンス

ソースコードの閲覧用です。ライセンスはまだ指定されていません。再利用や再配布の条件を設けたい場合は、公開前に適切な LICENSE を追加してください。Google Play での公開は前提としていません。
