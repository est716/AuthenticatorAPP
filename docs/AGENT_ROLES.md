# 分工與交付

|代號|責任|主要範圍|
|---|---|---|
|A00|架構、派工、整合、測試與建置|共用設定、依賴、入口、bridge、platform、API 契約、版本文件|
|A01|Flutter UI、主題、教學、語系與元件測試|features、shared、core/theme、l10n、assets|
|A02|TOTP、Base32、URI、官方向量|Kotlin totp 及測試|
|A03|Keystore、AES、原子寫入、資料遷移及帳號管理|crypto、keystore、storage、account|
|A04|身分驗證、鎖定、生命週期、剪貼簿、裝置防護|biometric、device、session|
|A05|原生輸入、CameraX、ZXing、HPKE 轉移|scanner、entry、transfer|
|A06|獨立整合、回歸、相容性及發布驗收|integration_test、整合測試及報告|
|A07|獨立唯讀審查資料流、金鑰、依賴、權限與建置|SECURITY_REVIEW、DEPENDENCY_AUDIT 報告|

派工列出 ID、版本、目標、範圍、依賴、限制及驗收條件。回報變更檔案、測試結果、已知問題及相依需求。主控記錄待開始、開發中、等待整合、測試中、阻礙或已驗收。A07 交原負責人修正再複審，Critical 禁止發布，High 修正後發布，Medium 評估記錄，Low 納入維護。不能取代獨立專業稽核。
