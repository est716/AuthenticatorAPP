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
