# 版本紀錄

## 0.3.0+3（原生帳號模型與加密儲存）

- A03 完成帳號模型、二進位格式、重複與容量檢查。A00 整合 Android Keystore、AES-256-GCM、AtomicFile 和同程序讀寫鎖。A04 加入備份與系統移轉排除規則。未新增平台通道或帳號操作介面。
- A06 的 4 項 Android 裝置測試在 API 30 模擬器通過，涵蓋不可匯出金鑰、密文往返、寫入中斷、竄改、金鑰遺失與拒絕覆蓋。使用隔離的測試檔案和金鑰。
- Gradle 9.6.0 Debug APK 與測試 APK 建置通過，Debug 簽章及版本確認。26 項 Kotlin 單元測試、9 項 Flutter 元件測試及 3 項備份設定檢查通過，Flutter 3.35.7 靜態分析無問題。Release 合併清單未宣告 INTERNET。
- 尚待實機硬體保護、系統備份與移轉、實際磁碟耗盡驗證。v0.2.0 無帳號檔可遷移。首次格式拒絕未知版本。

## 0.2.0 啟動修正

- Android 啟動背景顯示圖示，首頁首次布局後才開始 5 秒握手。僅 Debug 加入 Flutter 偵錯所需的 INTERNET，Release 合併清單未宣告該權限。
- Android 11 API 30 軟體模擬器以 ADB 冷啟動，首次進入即顯示 Android ready。9 項 Flutter 與 14 項 Kotlin 測試通過，未驗證 Android Studio 啟動。
## 0.2.0+2（原生核心與標準測試通過）

- 新增 Kotlin TOTP、Base32 與 otpauth URI 解析。支援 SHA1、SHA256、SHA512，6 或 8 位及 30 或 60 秒。未新增帳號儲存、首頁或通道方法。
- 保留 Gradle 9.6.0、AGP 9.5.3、Kotlin 2.4.20，在停用內建 Kotlin 的 app 模組套用既有 Kotlin 外掛，新增 JUnit 4.13.2 測試依賴。
- A02 標準測試與 A00 整合驗證共 14 項全數通過，涵蓋 TOTP-01～10、RFC 6238 的 18 組向量、URI 與關閉後拒絕取碼。A01、A03 完成顯示與金鑰生命週期審閱。
- Flutter 3.35.7 重新解析相容依賴後，8 項元件測試及靜態分析通過。保留遠端原鎖定檔，尚未以其指定的 Flutter 3.47+ 驗證。
- Gradle 9.6.0 建置 Debug APK、版本及簽章驗證通過。仍有舊版 Gradle API 警告，未執行實機測試。

## 0.1.0（Debug 建置通過，待裝置驗收）

- 初始化 Flutter Android 專案及 Kotlin 平台通訊。
- 提供 Material 3 綠色明暗主題、繁中及英文啟動畫面。
- 加入平台版本檢查、通訊失敗重試與 Widget 測試。

### 驗收紀錄

- Flutter 3.35.7、Dart 3.9.2、JDK 17、SDK 36。靜態分析無問題，8 項 Widget 測試全數通過。測試以模擬通道回應驗證介面。
- Debug APK 建置與 v2 簽章驗證通過。套件識別碼、最低 API 30、版本 0.1.0+1 正確，未宣告 INTERNET。
- Android 11 軟體模擬器缺少 KVM 加速，系統主執行緒兩次觸發 Watchdog 重啟。安裝未確認成功，尚待穩定裝置驗證安裝、啟動及 Kotlin 實際回應。
