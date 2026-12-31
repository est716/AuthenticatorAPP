# 原生介面

平台服務以非同步方法傳送型別明確的摘要、有效時間、顯示碼、安全狀態與錯誤代碼。禁止傳遞原始秘密、私密金鑰、完整 URI、解密檔或轉移明文。每次操作由原生層檢查授權。

- v0.1.0 啟動握手 getPlatformInfo，回傳 Android API 等級及通訊協定版本，失敗顯示本地化錯誤。
- 後續 getAccounts、getOtpSnapshot、copyOtp 僅傳 ID 或必要顯示資料。
- openAccountScanner、openManualEntry 建立原生暫存，confirmAccount 確認後寫入。取消時釋放。
- updateAccount 只接受名稱，deleteAccount 需確認，reorderAccounts 接收 ID 順序。
- authenticate、lock、getSecurityStatus 管理原生安全狀態。
- startTransfer、cancelTransfer 由原生管理工作階段。

變更先由 A00 更新契約及測試，然後同步兩端。

v0.1.0 透過 MethodChannel `io.github.est716.authenticator/platform` 無參數呼叫 getPlatformInfo。回應 Map 的 apiLevel 須為整數 ≥ 30，protocolVersion 須為整數 1。缺欄、型別不符、版本不合、平台例外或 5 秒逾時顯示通用錯誤及手動重試，不公開原生錯誤內容。
