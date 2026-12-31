# 版本紀錄

## 0.1.0（Debug 建置通過，待裝置驗收）

- 初始化 Flutter Android 專案及 Kotlin 平台通訊。
- 提供 Material 3 綠色明暗主題、繁中及英文啟動畫面。
- 加入平台版本檢查、通訊失敗重試與 Widget 測試。

### 驗收紀錄

- Flutter 3.35.7、Dart 3.9.2、JDK 17、SDK 36。靜態分析無問題，8 項 Widget 測試全數通過。測試以模擬通道回應驗證介面。
- Debug APK 建置與 v2 簽章驗證通過。套件識別碼、最低 API 30、版本 0.1.0+1 正確，未宣告 INTERNET。
- Android 11 軟體模擬器缺少 KVM 加速，系統主執行緒兩次觸發 Watchdog 重啟。安裝未確認成功，尚待穩定裝置驗證安裝、啟動及 Kotlin 實際回應。
