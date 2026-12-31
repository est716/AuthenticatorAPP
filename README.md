# Authenticator

完全離線的 Android 雙因子驗證器試作。目標為 Android 11 以上，Flutter 負責畫面，Kotlin 負責原生安全功能。

**v0.1.0 是啟動驗證版**，僅顯示平台連線結果，不接受帳號或金鑰，也不會產生驗證碼。

## 開發

建議以 Flutter 3.35.7（Dart 3.9）、完整 JDK 17 或 21、Android SDK 36、對應建置工具及 NDK 27.0.12077973、CMake 3.22.1 及 Ninja 開始。Gradle 8.12、AGP 8.9.1、Kotlin 2.1.0 採該 Flutter 版範本組合。首次下載工具與依賴需要網路。

在專案根目錄執行以下指令。請保留已提交的 pubspec.lock。

```sh
flutter doctor -v
flutter pub get
flutter gen-l10n
flutter analyze
flutter test
flutter build apk --debug
```

接上已授權的 Android 測試裝置後執行以下指令。

```sh
adb install -r build/app/outputs/flutter-apk/app-debug.apk
adb shell am start -W -n io.github.est716.authenticator/.MainActivity
```

確認畫面顯示裝置 API 等級及協定 1。切換系統語言及深淺主題，檢查繁中、英文與跟隨系統的外觀。測試簽章限開發用。正式發布須另行配置安全簽章，不能將簽章金鑰加入 Git。

## 定案文件

- [產品規格](docs/PRODUCT_SPEC.md) · [介面](docs/UI_SPEC.md)
- [系統架構](docs/ARCHITECTURE.md) · [平台契約](docs/API_CONTRACT.md)
- [安全設計](docs/SECURITY.md) · [離線換機](docs/TRANSFER_PROTOCOL.md)
- [驗收](docs/TEST_PLAN.md) · [版本規劃](docs/ROADMAP.md) · [Agent 分工](docs/AGENT_ROLES.md)
- [版本紀錄](CHANGELOG.md)
