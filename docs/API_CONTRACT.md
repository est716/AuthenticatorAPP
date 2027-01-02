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

## v0.4.0

沿用平台通道與協定 1。握手後僅在前景可呼叫。所有時間均為 Unix 時間。原生錯誤僅回傳代碼，禁止回傳例外原文。

- getOtpSnapshot 無參數，回傳 items、sort、hidden。items 依自訂順序，每項包含 id、issuer、accountName、createdAt（毫秒）、code（固定長度字串）、period 和 validUntil（秒，不含截止點）。倒數由顯示層計算，到期及恢復前景時重新要求快照。
- openManualEntry、openAccountScanner 無參數。輸入、預覽與確認全在原生活動中進行，關閉後回傳 null，首頁重讀。
- updateAccount 接收 id、issuer、accountName。deleteAccount 和 copyOtp 僅接收 id。copyOtp 在原生重新取碼，回傳是否剩餘至多 5 秒。
- reorderAccounts 接收完整 ids 陣列。setPreferences 接收 sort（custom、az、za、newest、oldest）與 hidden 布林值。寫入成功回傳 null。

## v0.5.0

- getSecurityStatus 回傳 enabled、locked、secure、rooted、automatic 布林值與 delay 秒數。安全狀態讀取失敗時禁止顯示帳號。原生端獨立檢查前景、裝置與解密授權。
- authenticate 接收 action（enable、disable、unlock），系統提示與金鑰操作均在 Android。回傳布林成功狀態。lock 立即鎖定。setLockDelay 接收 seconds（0、15、30、60、300）。openTimeSettings 開啟系統日期與時間頁。
- 原生端以 securityChanged 通知鎖定或時間異動。回前景重新取得安全狀態，授權通過才重讀驗證碼。不得透過通道傳送認證憑證、金鑰或加密檔。

## v0.6.0

startTransfer 只接受布林 export。原生啟動不對外開放的 TransferActivity，返回後重新讀取帳號。不得從 Flutter 索取匯出授權或傳送轉移金鑰、QR、帳號選擇、驗證資料或轉移明文。取消由原生活動處理。
