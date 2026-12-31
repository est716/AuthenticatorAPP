# 架構與資料模型

Flutter stable、Dart、Material 3、Riverpod MVVM。lib/features 放各功能，core 放主題、路由與錯誤，shared 放元件，l10n 放語系。Future/Stream 經 lib/platform 統一介面及 Platform Channels 接 Kotlin，保留 Swift/Keychain 移植空間。一般偏好可用 shared_preferences。型別介面建議 Pigeon。Android Gradle Kotlin DSL、Coroutines、CameraX、ZXing、AndroidX Biometric、JCA。只採用可離線運作、經維護及驗證的依賴。

原生層負責帳號、安全、相機、秘密輸入、密碼學及轉移。Flutter 只負責呈現與操作。兩者同一程序，沒有程序隔離。

## 原生帳號欄位

id UUID、issuer 與 accountName 字串、secret ByteArray、algorithm 列舉、digits、period、sortOrder 整數、createdAt 與 updatedAt 長整數。全欄位加密。

## TOTP

RFC 4226/6238、RFC 4648 Base32，JCA HMAC-SHA1、SHA256、SHA512，6 或 8 位。只收 otpauth://totp/，不開網址。解析 issuer、帳號、secret、algorithm、digits、period，選填缺省 SHA1、6 位、30 秒。建議先支援 30/60 秒。不支援或非法值明確拒絕。以 Unix Time 計算，前景恢復或系統時間變更重算，UI 倒數不決定換碼。
