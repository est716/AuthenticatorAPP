# 驗收計畫

各版本分別記錄通過、失敗、略過、未執行。不得用模擬結果代替實機結果。

- v0.1.0 建置 APK、安裝啟動、亮暗主題、繁中英文及語言回退、原生握手成功與錯誤、API 30 及識別碼。
- TOTP-01～10 依序驗證 RFC 6238 三種官方向量、6 位、8 位、前導零、週期邊界、時區、非法 Base32、不支援參數。
- FR-001～021 逐項依產品及 UI 規格測試，涵蓋相機拒絕、取代與已滿、左滑取消、排序持久化、隱藏及即將過期、跳過教學仍需風險確認。
- SEC-001～014 依安全規格驗證。檢查檔案明文、竄改拒讀、保留舊檔、關鎖驗證、背景及裝置鎖定、預覽、截圖、剪貼簿不誤清、日誌和通訊無秘密、無螢幕鎖拒絕匯出、正式權限、備份排除及更新解密。
- ERR-001～017 逐項重現，確認異常不清除資料。
- 雙實機換機測 1 與 10 組、容量超限、兩端碼一致、錯誤接收者、過期、完整性、背景中斷、重複及超量、原機保留、新機獨立金鑰。
- Android 11 至最新穩定版逐版驗證。不同解析度、字體、語言、主題、無生物辨識、飛航模式、實機及同簽章升級。
- 建議指定基準裝置測冷啟動 2 秒內（不計驗證等待）、10 組運算 100ms、儲存 500ms、複製回饋 200ms 內。無常駐服務及網路請求。

### Android Studio 啟動檢查（v0.2.0）

- 使用 Flutter 執行設定，入口為 `lib/main.dart`。停止舊程序後分別執行 Run 與 Debug，確認主控台顯示 Dart VM Service 已連線，畫面出現 Authenticator、開發預覽版及 Android 已就緒。若停在斷點，按 Resume 後再檢查。
- 若畫面空白，從模擬器桌面獨立啟動同一個 APK，比對結果。保存 API 等級、啟動方式與去識別化後的 Flutter、AndroidRuntime、EGL 錯誤。若只有 IDE 啟動失敗，優先檢查 VM 服務連線。
- Debug APK 應含 INTERNET 供偵錯使用。檢查 Release 合併清單及正式 APK 均無 INTERNET。

### v0.3.0 原生帳號儲存

1. 專案根目錄執行 `python3 tools/test_backup_rules.py`、`flutter test` 與 `flutter analyze`。
2. 在 android 目錄執行 `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:processReleaseMainManifest`。確認 Release 合併清單排除備份、移轉及 INTERNET。
3. 在專用測試裝置執行 `./gradlew :app:connectedDebugAndroidTest`。使用隨機測試別名與隔離檔，驗證 Keystore、重開、重新加密、寫入中斷、竄改及遺失金鑰。測試不可使用真實帳號。
4. 另在 Android 12 以上裝置實測系統備份及換機排除，在支援硬體金鑰的裝置確認安全等級。模擬器測試不涵蓋上述項目。主機測試中的空間不足使用注入的寫入例外。
