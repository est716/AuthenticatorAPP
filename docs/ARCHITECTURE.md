# 架構與資料模型

Flutter stable、Dart、Material 3、Riverpod MVVM。lib/features 放各功能，core 放主題、路由與錯誤，shared 放元件，l10n 放語系。Future/Stream 經 lib/platform 統一介面及 Platform Channels 接 Kotlin，保留 Swift/Keychain 移植空間。一般偏好可用 shared_preferences。型別介面建議 Pigeon。Android Gradle Kotlin DSL、Coroutines、CameraX、ZXing、AndroidX Biometric、JCA。只採用可離線運作、經維護及驗證的依賴。

原生層負責帳號、安全、相機、秘密輸入、密碼學及轉移。Flutter 只負責呈現與操作。兩者同一程序，沒有程序隔離。

## 原生帳號欄位

id UUID、issuer 與 accountName 字串、secret ByteArray、algorithm 列舉、digits、period、sortOrder 整數、createdAt 與 updatedAt 長整數。全欄位加密。

## TOTP

RFC 4226/6238、RFC 4648 Base32，JCA HMAC-SHA1、SHA256、SHA512，6 或 8 位。只收 otpauth://totp/，不開網址。解析 issuer、帳號、secret、algorithm、digits、period，選填缺省 SHA1、6 位、30 秒。建議先支援 30/60 秒。不支援或非法值明確拒絕。以 Unix Time 計算，前景恢復或系統時間變更重算，UI 倒數不決定換碼。

### v0.2.0 原生呼叫方式

- `OtpUri.parse(input).use { entry -> ... }` 僅供原生層使用。服務名稱可由標籤前綴或 issuer 提供，兩者並存時須一致。拒絕重複、未知參數及片段。Base32 接受大小寫與可選的標準填充。
- `entry.totp.snapshot(epochSeconds)` 接收 Unix 秒，回傳固定長度的 code、週期 period 及不含截止點的 validUntil（秒）。呼叫端每次以當前時間取樣。直接建立 Totp 時會複製金鑰，呼叫端仍應清除自己的陣列。
- 關閉 OtpUri 或 Totp 會清除持有的金鑰陣列並禁止再取碼。JVM 字串與 JCA 內部副本無法保證立即清除。禁止記錄輸入、例外原文或驗證碼。本版未新增平台通道方法。

## v0.3.0 帳號與加密檔

原生端在背景執行緒使用 `AccountStore.android(context)`。本版僅提供儲存層，啟動握手不讀取帳號、不建立金鑰。UI 與平台通道不接收秘密。單程序內同一把鎖序列化讀寫，禁止巢狀更新。

- `read()` 傳回的帳號由呼叫端在 finally 關閉。使用 `snapshot(epochSeconds)` 取得驗證碼。只有 `withSecret` 回呼可暫用金鑰副本，回呼結束即清除。
- `update { current -> next }` 先完整驗證舊檔。成功取得新清單後，儲存層負責關閉兩份清單中的帳號。回呼自行管理未傳回的物件和來源陣列。回呼內不等待 UI。
- 最多 10 筆。issuer、accountName 各限 1 至 1024 UTF-8 位元組，秘密限 1 至 1024 位元組。拒絕重複 UUID、完全相同的服務與帳號名稱或相同秘密及參數。取代或同秘密不同參數的互動確認由後續帳號操作層負責。
- `noBackupFilesDir/accounts` 只存密文。檔頭依序為 ASCII AUTH、資料格式版本 1、加密版本 1、金鑰版本 1（各一位元組）和 12 位元組 IV。整個檔頭列入 AAD，後接 AES-256-GCM 密文與 16 位元組驗證標籤。金鑰別名為 `authenticator.accounts.v1`，IV 由 Android Keystore 每次加密時產生。
- 明文為大端序筆數（1 位元組）及逐筆 UUID、建立與更新時間（Unix 毫秒）、排序、演算法代碼（0/1/2 對應 SHA1/256/512）、位數、秒數、服務、帳號與秘密。最後三欄各有 2 位元組長度。首次格式無舊帳號需遷移。未支援版本、解密或解碼錯誤一律停止，保留原檔。後續新增版本須保留舊版解碼器，驗證轉換後再原子寫入。
- 寫入前完成加密，透過 AtomicFile 暫存並同步，完成後核對密文。中斷時保留既有完整檔。首次寫入若僅留下暫存檔則拒絕自動初始化。此機制無法防範完整舊檔被回放。

## v0.5.0 裝置保護

未啟用 App 鎖時沿用 v0.3 的 AUTH 格式，舊檔可直接開啟。啟用時以 SecureRandom 產生 32 位元組資料金鑰，用 Android Keystore 的 RSA-2048 公鑰及 OAEP（SHA-256、MGF1-SHA1）包裝。私鑰每次解密必須使用 BiometricPrompt 的原始 CryptoObject，以強生物辨識或裝置憑證授權。啟用、解鎖及停用皆需系統驗證。

保護檔為 LOCK、版本 1、256 位元組包裝金鑰及 AES-256-GCM 資料。外層檔頭與內層 AUTH 檔頭一併驗證。保護狀態依檔頭判斷，不由顯示偏好決定。切換模式先解密並驗證帳號，再原子替換。取消、無法驗證、舊檔損毀或金鑰失效時不得重設檔案。若原子提交途中鎖定，下次依實際檔頭重新判定。

明文資料金鑰只在已授權工作階段暫存，鎖定會清除持有陣列並取消待處理的驗證。JVM 和加密提供者的暫存副本無法保證立即清除。此機制無法防禦已控制執行程序的攻擊者或完整舊檔回放。移除螢幕鎖可能讓私鑰永久失效。

背景時間由最後一個 Activity 停止時計算，採 elapsedRealtime，回前景重新檢查。螢幕關閉時立即撤銷授權。系統認證畫面交回前景前不能使用新的授權。所有帳號存取經共用 VaultLock。Root 提示只檢查部分系統標記和常見路徑，可能誤判或漏判。
