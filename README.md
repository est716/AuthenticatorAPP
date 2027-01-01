# Authenticator

完全離線的 Android 雙因子驗證器試作。目標為 Android 11 以上，Flutter 負責畫面，Kotlin 負責原生安全功能。

**v0.5.0 是功能測試版**。從首頁掃描 TOTP 設定 QR Code 或手動輸入 Base32 金鑰，核對預覽後確認儲存。點卡片複製驗證碼，長按改名，左滑確認刪除。從排序選單調整自訂順序，從更多選單切換隱藏模式或查看 Android 狀態。

從首頁更多選單開啟「App 安全性」。App 鎖預設關閉，啟用與停用皆須通過系統身分驗證。背景預設立即鎖定，可選最長 5 分鐘。關閉螢幕會立即鎖定。移除系統螢幕鎖可能讓已保護的帳號無法復原。

請只用測試資料並自行保存各網站的復原碼。此版尚未提供換機轉移，解除安裝或清除資料可能永久失去帳號。Debug 版為 Flutter 偵錯服務宣告網路權限。

## 開發

建議以 Flutter 3.35.7（Dart 3.9）、完整 JDK 17 或 21、Android SDK 36、對應建置工具及 NDK 27.0.12077973、CMake 3.22.1 及 Ninja 開始。專案使用 Gradle 9.6.0、AGP 9.5.3、Kotlin 2.4.20。鎖定檔需要 Flutter 3.47 以上才能原樣解析，使用較早 SDK 會重新解析相依版本。首次下載工具與依賴需要網路。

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

從首頁的更多選單開啟 Android 狀態，確認裝置 API 等級及協定 1。切換系統語言及深淺主題，檢查繁中、英文與跟隨系統的外觀。測試簽章限開發用。正式發布須另行配置安全簽章，不能將簽章金鑰加入 Git。

## 定案文件

- [產品規格](docs/PRODUCT_SPEC.md) · [介面](docs/UI_SPEC.md)
- [系統架構](docs/ARCHITECTURE.md) · [平台契約](docs/API_CONTRACT.md)
- [安全設計](docs/SECURITY.md) · [離線換機](docs/TRANSFER_PROTOCOL.md)
- [驗收](docs/TEST_PLAN.md) · [版本規劃](docs/ROADMAP.md) · [Agent 分工](docs/AGENT_ROLES.md)
- [版本紀錄](CHANGELOG.md)
