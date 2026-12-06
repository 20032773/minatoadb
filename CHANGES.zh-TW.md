# MinatoADB：修改說明

MinatoADB 是以 [AdAway](https://github.com/AdAway/AdAway) 為基礎的個人廣告阻擋 App，基於官方 6.1.4 之後的 master
（最後一個官方提交 `928cda71`），主要目的是讓它在 **Android 17** 上正常運作，並修正一些官方長期沒修的問題。
授權仍為 GPL-3.0，與官方相同。7.0.0 以前叫做「AdAway A17」（版本 6.1.4-a17.N）。

> 這不是官方版本，也不是官方發布。APK 用的是開發者自己的 debug 簽章。
> 從 7.0.0 起套件 ID 是 `com.minatoadb`，和官方 AdAway（`org.adaway`）是不同的 App，可以同時安裝，但只用其中一個擋廣告。

各項修改都可以在提交紀錄中看到對應的程式碼差異（`git log 928cda71..`）。

---

## 7.2.3：主畫面開啟計時回歸 + M3E 多邊形旋轉變形徽章
- **主畫面「已開啟計時」回歸（Root / VPN 雙模式支援）**：
  - 首頁狀態卡恢復顯示「VPN 模式・已開啟 1:23:45」／「Root 模式・已開啟 0:12」，透過 `repeatOnLifecycle(STARTED)` 只在畫面可見時每秒更新，退到背景零耗電；暫停時不歸零、關閉或重開機才重置。
- **開啟狀態 M3E 多邊形旋轉變形徽章**：
  - 廣告阻擋開啟且未暫停時，首頁 88dp 徽章底層切換為官方 Material 3 Expressive `LoadingIndicator`，以 7 種對稱 M3E 多邊形（`Cookie12Sided` → `Sunny` → `Cookie9Sided` → `SoftBurst` → `Flower` → `Cookie7Sided` → `VerySunny`）持續旋轉與彈簧變形，正中央的鴿子圖示保持靜止不動；暫停與關閉時柔和過渡回靜態形狀。

---

## 7.2.2：官方 Material 3 Expressive 全面升級 + 資料庫原子交易與底層加固
- **全面對齊 Google 官方 Material 3 Expressive（`androidx.compose.material3:1.5.0`）**：
  - `MinatoTheme` 升級為官方 `MaterialExpressiveTheme` + `MotionScheme.expressive()`（啟用 M3E 彈簧物理動態曲線），補齊 AdAway 紅備援色票的完整 Tonal Surface Container 階層。
  - `ExpressiveShapes` 改用官方 `MaterialShapes`（`Circle`、`Cookie9Sided`、`Cookie12Sided`、`SoftBurst`、`Heart`、`Sunny`），`MorphingExpressiveBadge` 改由 `MaterialTheme.motionScheme.slowSpatialSpec()` 彈簧驅動變形。
  - 全 App 10 個畫面全面替換為官方 `LinearWavyProgressIndicator`（波浪進度條）與 `LoadingIndicator` / `ContainedLoadingIndicator`（幾何變形載入器），取代舊版靜態進度條與轉圈圈。
  - 首頁、更新頁、支持頁加入 M3E 按壓變形按鈕（`ButtonDefaults.shapes()`）、更新頁 32dp 狀態卡與 `Cookie12Sided` ↔ `SoftBurst` 變形徽章、支持頁 `Cookie9Sided` ↔ `Heart` 變形愛心徽章。
- **資料庫原子性與底層穩定度加固**：
  - `HostEntryDao.sync()` 與 `HostsSourceDao.toggleEnabled()` 補齊 `@Transaction`，消除同步重整期間短暫空表與開關不同步的風險。
  - `SourceModel.parseSourceInputStream()` 將清除舊規則與串流寫入包進單一資料庫交易，若大清單下載途中斷線將自動回滾並保留原本可用規則。
  - `SourceModel` 的 OkHttp 快取獨立移至 `cache/hosts_http_cache`（不再與 `cache/updates` 共用根目錄），並補齊執行緒同步與連線/讀取逾時。
  - `DohClient` 的 Bootstrap DNS 快取改為依 `hostname` 索引（支援重導向），並為 UDP 接收迴圈加上總截止時間上限。

---

## 7.2.1：轉場動畫、HomeViewModel、Type-Safe Navigation 與底層串流/協程優化
- **消除二級頁面返回主頁動畫跳動**：
  - 新增 `HomeViewModel` 以 `SharingStarted.Eagerly` 快取阻擋/允許/導向統計數、來源狀態與私人 DNS 偵測，返回主頁第一幀即呈現正確數值與版面。
  - `MinatoApp` 改為對稱 Material 3 Shared-Axis X 轉場動畫（相容 Android 15–17 預測性返回），並在 `HomeActivity` 外層加上純色 `Surface` 托底消除閃爍。
- **Type-Safe Navigation 與響應式設定**：
  - 全部路由遷移至 `@Serializable` 強型別 `AppRoute`，`PreferenceHelper` 新增 `observeAdBlockMethod`（`callbackFlow`）。
- **底層效能優化與隱患修復**：
  - `SourceLoader` 改以 256 KB 原始 UTF-8 `InputStream` 直接串流進 Rust，消除 UTF-16 轉碼與中間拷貝；`RootModel` 改用 64 KB 緩衝區且消除逐行字串分配，並修正 `revertHostFile()` 串流未關閉即複製檔案的隱患。
  - 移除 `AdBlockModel`、`VpnService`（業務排程）與 `DiagnosticLog` 殘留的 `Handler` / `ExecutorService`，統一改為 Coroutines 並修正診斷紀錄停用時的執行緒洩漏與模型切換生命週期釋放。

---

## 7.2.0：全面現代化 — Rust 核心擴充 + 純 Kotlin + Jetpack Compose + Kotlin DSL
- **Rust 核心擴充（`dnscore/`，函式庫 `minato_dns`）**：
  - 補齊 `SERVFAIL`、DNS Bootstrap 查詢建構與 A/AAAA 回應解析，徹底移除 `dnsjava` 與 `slf4j-android`。
  - 新增高速串流 Hosts / AdBlock / 白名單解析與網域/IP 驗證（`hosts.rs`），取代原本多執行緒無界佇列 `SourceLoader`、`RegexUtils` 與 `Guava`，消除大清單 OOM 風險。
  - 新增記憶體內高速規則比對引擎（`matcher.rs`）與單次呼叫快速路徑 `process_vpn_packet`，每個封包僅需 1 次 JNI 往返即完成解析、規則比對與回應建構，不再逐次查詢 SQLite。
  - 修正 `redirected_answer` 在 A/AAAA 查詢型別與導向 IP 家族不符時改回傳 NODATA（NOERROR + SOA）。
- **VPN、底層併發與既有 Bug 修正**：
  - 移除 `DohClient` 每次查詢開兩個 loopback `DatagramSocket` 的舊作法，改用非阻塞喚醒管線直接回寫 `VpnWorker`。
  - `SourceLoader` 改以原始 UTF-8 `InputStream` 256 KB 區塊串流送入 Rust，免除 UTF-16 ↔ UTF-8 轉碼與中間字串拷貝；`RootModel` 改用 64 KB 緩衝區且消除逐行字串分配，並修正 `revertHostFile()` 串流未關閉前即複製檔案的隱患。
  - 移除 `AdBlockModel`、`VpnService`（業務排程）與 `DiagnosticLog` 殘留的 `Handler` / `ExecutorService`，統一改為 Coroutines 並修正診斷紀錄停用時的執行緒洩漏與模型切換生命週期釋放。
  - 補齊 `proguard-rules.pro` 的 JNI `-keep` 規則，避免 Release R8 最佳化導致 `UnsatisfiedLinkError`。
  - 修正 `AdAwayApplication.adBlockModel` 執行緒安全、`VpnModel` observer 洩漏、`AppDatabase` 首次初始化競態，以及 `NotificationHelper` 的通知頻道描述與通知 ID 錯誤。
  - 移除 `sentrystub` 模組與 `AndroidManifest.xml` 中殘留的上游 Sentry DSN。
- **全面轉為純 Kotlin + Jetpack Compose（Material 3 Expressive）**：
  - `app/src/main/java` 與 `app/src/test` / `androidTest` 全數遷移或以 Kotlin + Compose 取代（0 個 Java 原始碼檔）。
  - Room 全面切換為 **KSP** 並新增 `Flow` 查詢，完整保留既有資料庫與 `SharedPreferences` 相容性（可自 7.1.0 無痛升級）。
  - 全部 12 個舊 Activity、43 個 XML layout、5 個 Preference XML 全數移除，改為單一 `HomeActivity` + Type-Safe Navigation Compose（`@Serializable`）+ Material 3 Expressive（支援動態配色與 AdAway Red 備援主題、Edge-to-Edge、對稱 M3 Shared-Axis X 轉場與 `HomeViewModel` 狀態快取消除返回跳動）。
  - 移除 `viewBinding`、`constraintlayout`、`fragment`、`preference`、`recyclerview`、`swiperefreshlayout`、`guava`、`dnsjava`、`slf4j-android`、`sentrystub` 依賴。
  - 支援 `-PrustAbis=arm64-v8a` 參數加速本機開發編譯；預設與 Release 建置維持全 4 種 ABI 16 KB 對齊編譯。

---

## 7.1.0：DNS 封包處理改用 Rust
- VPN 模式的 DNS 封包處理改用 **Rust**（`dnscore/`，函式庫 `minato_dns`，Rust 1.100）：讀取 App 送進通道的 DNS 查詢、
  產生阻擋 / 重新導向的回應、把上游回應包回 IP / UDP 封包，都由 Rust 處理，透過 JNI（`NativeDns`）呼叫；
  要不要阻擋仍由 Java 決定。
- 取代 pcap4j（整個移除）與封包路徑上的 dnsjava（DoH 用戶端仍使用 dnsjava）。Rust 的解析不會越界讀取、不會 panic，
  也不會讓例外跨過 JNI；AdAway Community 分支用模糊測試找到的「格式錯誤封包讓 VPN 停止」這類問題從根本上不會發生。
- Gradle 用 NDK 的 clang 為 4 種 ABI 交叉編譯（Android 12、16 KB 對齊），另外編一份電腦版給 JVM 單元測試載入。
- 測試：Rust 12 個（含 10 萬個隨機封包）、Java 53 個（含透過 Rust 處理的 4 萬個隨機封包）；APK 約 29.3 MB（少了 pcap4j）。
- 阻擋回應的 SOA 名稱改為 `minatoadb.vpn.invalid`；回應只帶原本的問題，不再帶回查詢的 EDNS 記錄。
- 實機（OnePlus / ColorOS，Android 17）：VPN 模式阻擋、統計與 App 辨識、Wi-Fi ↔ 行動網路切換都正常，沒有崩潰；Root 模式不受影響。

---

## 7.0.0 更新總覽（相對於 AdAway A17 6.1.4-a17.10）

這一版是改名後的第一版，內容整理如下；各項的原因與細節在下方各章節與提交紀錄中。

### 改名與基本變更
- App 改名為 **MinatoADB**，版本 **7.0.0**（versionCode 7000000），Release 標籤改為 `vX.Y.Z`。
- 套件 ID 改為 **`com.minatoadb`**：和 AdAway（`org.adaway`）是不同的 App，可以同時安裝；舊版不會自動更新到 7.0.0，要手動安裝一次。
- 最低支援 **Android 12**（原本 Android 8）。
- GitHub 專案改名為 [20032773/minatoadb](https://github.com/20032773/minatoadb)，App 內更新與連結都改用新網址。

### 新增功能
- **DNS 記錄顯示 App**（VPN 模式）：每個網域下顯示是哪個 App 查詢的（圖示與名稱），可以用 App 名稱搜尋。
- **統計頁**：今天與近 30 天的查詢 / 阻擋次數、近 7 天長條圖、最常被阻擋的網域、被阻擋最多次的 App；只存次數，不存查詢內容。
- **網域檢查頁**：輸入網域或網址，顯示阻擋 / 允許 / 重新導向，以及符合哪個來源的哪條規則（含 `*.網域` 萬用字元、已停用規則），
  可直接加入允許 / 阻擋清單或移除自己的規則；在統計頁點網域也會開啟。
- **在指定的 Wi-Fi 暫停**：連上清單中的 Wi-Fi（例如家裡已有 Pi-hole）時不阻擋，離開後自動恢復，可一鍵加入目前的 Wi-Fi。
- **背景執行引導**：首次設定與 VPN 設定加入電池最佳化狀態與設定，以及 ColorOS / MIUI / One UI 等其他背景限制的入口。
- **診斷紀錄**（預設關閉）：把 App 事件記錄在手機上，可分享或清除。
- hosts 來源下載失敗時，錯誤對話框可以直接「重新同步」。

### 修正（VPN 與同步穩定性，參考 AdAway Community 分支）
- 格式錯誤的 DNS 封包不再讓 VPN 停止。
- 網路切換時新舊 VPN 執行緒不會同時執行、互相破壞佇列。
- 只有實際使用的網路或 DNS 伺服器改變才重建通道：Wi-Fi 開著時行動網路閃斷不再重連；同一網路 DNS 變更會跟上。
- 網路暫時沒有 DNS 時，依可連線的 IP 版本選備用 DNS（純 IPv6 網路用 IPv6）。
- 「監控連線」不再把閒置當成斷線；ColorOS 上不再每 10 秒誤判斷線重啟 VPN。
- VPN 被省電管理強制關閉後，開啟首頁會自動恢復；被系統收回但仍有授權時保留開啟狀態。
- hosts 來源下載或匯入到一半失敗，不再被標成「已同步」；錯誤說明改為來源暫時連不到。
- 網域檢查：輸入欄固定英文鍵盤，全形字元（注音輸入法）與中文網域都能正確處理。

### 優化與清理
- **移除 Root 模式的網頁伺服器**（mongoose + OpenSSL）：Root 模式照常用 hosts 阻擋，被擋的連線會立即被拒絕；
  APK 由約 41.8 MB 降到約 30.5 MB，也不再有以 root 常駐、佔用 80/443 埠的程式。
- 刪除 Android 8 到 11 的相容程式碼，以及新 App 用不到的舊資料升級程式（資料庫 1→7 升級、舊下載清理、舊同步錯誤修補）。
- 開始改用 **Kotlin 2.5.0**（加上 coroutines 1.11.0）：統計頁與網域檢查頁已改寫，其他程式之後逐步改。
- 約 40 種語言的介面文字、說明頁、通知、VPN 名稱、hosts 標頭改為 MinatoADB；指原專案與 AdAway 官方清單的地方保留 AdAway。
- 單元測試由 38 個增加到 51 個。

---

## 1. 建置環境與 Android 17 對齊

| 項目 | 官方 | 本版 |
|---|---|---|
| compileSdk / targetSdk | 34 / 33 | **37 / 37**（Android 17） |
| Android Gradle Plugin | 9.5.1 | 9.5.3 |
| Gradle Wrapper | 9.8.2 | 9.9.3 |
| NDK | 27.2 | 30.0.16248370 |
| SonarQube 外掛 | 7.5 | 7.6.0.18749 |

- **16 KB 記憶體分頁對齊**：所有原生執行檔（網頁伺服器、tcpdump）都是 16 KB 對齊，Android 17 不會再用相容模式執行 App。
- **AndroidX / Material / WorkManager / Room 等函式庫**全部升到目前最新版；Guava 33.8、OkHttp 5.5.1、dnsjava 3.7.1、org.json 20260814。
- **前景服務類型**：VPN 服務宣告為 `specialUse`（Android 14 起強制要求，否則無法啟動）。
- **Edge-to-edge**：Android 15 起強制全螢幕繪製，新增 `EdgeToEdgeInsets` 讓內容不被狀態列、導覽列蓋住。
- **下載完成廣播**：`UpdateModel` 改用 `ContextCompat.registerReceiver(..., RECEIVER_EXPORTED)`，符合 Android 14+ 規定。
- **不傳送當機報告**：一律使用 `sentrystub`，不會把任何資料送到官方的 Sentry。
- **單元測試**：修正 JVM 測試因 slf4j-android 呼叫 `android.util.Log` 而失敗的問題。
- 移除沒用到的 `okhttp-dnsoverhttps` 依賴，以及已停止維護的 OpenSSL 1.1.1 prefab 套件。

## 2. 原生元件升級

| 元件 | 官方 | 本版 |
|---|---|---|
| OpenSSL（網頁伺服器 HTTPS） | 1.1.1q（已終止支援） | **3.5.10 LTS**，自行編譯、靜態連結（7.0.0 隨網頁伺服器移除） |
| mongoose（網頁伺服器） | 7.19 | **7.24**（7.0.0 隨網頁伺服器移除） |
| tcpdump（root 模式 DNS 記錄） | 4.7.4（2015 年） | **4.99.7** |
| libpcap | 1.7.4 | **1.10.7** |

- OpenSSL 編譯方式與腳本：`webserver/jni/openssl/README.md`、`webserver/jni/openssl/scripts/`（7.0.0 已隨網頁伺服器刪除，可在 git 歷史中找到）。
- tcpdump / libpcap 來源與建置方式：`tcpdump/jni/README.md`（官方簽章驗證過的原始碼 + Google AOSP 的設定檔）。
- **修正 AGP 9 打包錯誤**：在 AGP 9 下，APK 裡的 `libtcpdump_exec.so` / `libwebserver_exec.so` 其實是空殼 stub，
  網頁伺服器和 tcpdump 根本無法執行。現在由 `tcpdump/build.gradle`、`webserver/build.gradle` 把真正的執行檔放進 APK。

### 網頁伺服器（root 模式）
- 合併官方 PR #4268：限制最多 256 個連線、閒置 10 秒自動關閉、回應後不保持連線，修正長時間 CPU 異常（issue #4174）。
- 修正 `webserver.c` 的字串緩衝區溢位風險（`strcpy` → `snprintf`）、憑證讀取失敗檢查、檔案沒有關閉的問題。

## 3. VPN 模式

### 新功能
- **上游 DNS 設定**（設定 → VPN → 上游 DNS）：沒有被阻擋的查詢要交給誰解析
  - 網路提供的 DNS（預設，跟官方一樣）
  - 自訂 DNS 伺服器（例如 `1.1.1.1, 1.0.0.1`，可用全形逗號、頓號分隔）
  - DNS over HTTPS（DoH，預設 Cloudflare `https://cloudflare-dns.com/dns-query`）
  - 實作：`vpn/dns/DohClient.java`（新）、`DnsServerMapper.java`。官方留下但沒有用到的 `DohPacketProxy.java` 已刪除。
- **私人 DNS 警告**：系統「私人 DNS」設成指定伺服器時，VPN 阻擋會完全失效；首頁會跳出警告並可直接開啟網路設定（`PrivateDnsUtils.java`）。
- 改了上游 DNS 或排除的 App 之後，VPN 會**立即在原地重新連線**套用（官方的「停止再啟動」其實沒有作用）。

### 修正
- 合併官方 PR #4299 / #4296：DNS 回應超過 1024 位元組會被截斷、每次查詢都外洩一個檔案描述元（fd）。
- 手動合併官方 PR #4300：網路切換與服務狀態轉換時的 VPN 穩定性。
- **VPN 重連時舊的工作執行緒永遠卡住**：換網路、改設定時，舊執行緒卡在 `Os.poll` 不會結束（看門狗關閉時逾時為無限），
  可能與新執行緒同時運作。新增喚醒管道（pipe），停止時立即結束。
- **重連時錯誤顯示「VPN 已停止」通知**：只有真的停止才會顯示。
- **被其他 VPN App 取代時首頁仍顯示阻擋中**：`VpnModel` 現在會跟隨 VPN 服務的實際狀態。
- **更新 App 後 VPN 不會自動恢復**：`VpnServiceControls.isRunning()` 原本會把「使用者要開 VPN」的設定覆寫成已停止，
  導致 App 被系統殺掉（更新、記憶體不足）後，每 15 分鐘的自動恢復也失效。現在只有使用者關閉或被其他 VPN 取代時才清除；
  更新後會由 `UpdateReceiver` 立即重新啟動。
- **DNS 請求記錄可能閃退**：記錄同時被 VPN 執行緒寫入、UI 讀取，沒有同步，且會無限增長。改為執行緒安全，最多 5000 筆。
- **未阻擋的網域每次都查資料庫**：快取原本不保存「允許」的結果（大部分流量），現在也會快取。快取未命中率的公式原本也寫錯。
- 切換網路後 DoH 會清掉舊網路的連線與伺服器位址快取。
- 連線監控在工作執行緒重啟後沒有重新啟用。
- **間歇性「沒有網路」**：VPN 可能拿到行動網路中 IMS（通話用、不能上網）網路的 DNS，查詢全部失敗。
  現在只採用具備網際網路能力的網路的 DNS（參考 antoxa78/adaway-custom 的發現）。
- 建立 VPN 介面失敗（權限被撤銷、其他永遠開啟的 VPN）時，工作執行緒原本因 NullPointerException 直接死掉；
  現在當成網路錯誤處理並重試（參考 athanasso/AdAway）。
- 從背景啟動 VPN 前景服務被系統拒絕時不再閃退。
- 看門狗（預設關閉）只在有查詢等待回應時才判定逾時，網路閒置不再誤判斷線。

## 4. 主機清單：支援 AdBlock 格式

- 支援 AdBlock 風格的 `||example.com^` 規則（會封鎖網域與**所有子網域**），以及 `@@||example.com^` 例外規則（加入允許清單）。
  很多新的清單（例如 HaGeZi、OISD 的 AdBlock 版本）只提供這種格式。
- 儲存為 `example.com` + `*.example.com`；VPN 模式在 `VpnModel.findWildcardEntry` 比對子網域（不會比對到整個頂級網域）。
- **支援純網域清單**（一行一個網域，沒有 IP），例如 HaGeZi 的 domains 格式。
  網域後面可接空白加註解；`example.com##.banner` 這類 AdBlock 外觀規則不會被誤當成網域。
- 合併官方 PR #4298：允許清單項目後面的註解會一起被當成網域，現在會去掉。
- 合併官方 PR #4295：hosts 檔一行有多個主機名稱時，原本只匯入第一個，現在全部匯入。
- 相關測試：`SourceLoaderTest`。

## 5. 內建清單與清單更新

### 新增 4 個內建清單（預設關閉，自己挑要開的）
| 清單 | 筆數（2026-12） | 用途 |
|---|---|---|
| HaGeZi Multi Normal | 約 39 萬 | 全方位廣告、追蹤、惡意網域，誤擋少（建議） |
| HaGeZi Multi Pro | 約 51 萬 | 比 Normal 更嚴格（Normal 是 Pro 的子集，擇一即可） |
| EasyPrivacy | 約 4 萬 | 追蹤器 |
| EasyList China + EasyList | 約 5 萬 | 中文網站廣告 |

- 都是 hosts 格式，root 模式和 VPN 模式都能用（root 模式的 hosts 檔不支援萬用字元）。
- 選擇依據：仍有維護（每天更新）、與原本三個清單重複不多（各自 93–98% 是新網域）、
  不會擋常用的短網址 / 購物連結。HaGeZi 的 hosts 格式已移到 `hagezi/dns-blocklists-legacy`（舊網址已 404）。
- 沒有加入：HaGeZi OPPO/OnePlus 原生追蹤清單（會擋到 HeyTap 雲端相簿、主題商店）、
  1Hosts Lite（三個月沒更新）、OISD / AdGuard DNS（只有 AdBlock 格式，root 模式無法使用）。
- 已安裝的 App 更新後會自動出現在清單中（只加一次，刪掉不會再加回來）；
  首次設定時只會開啟原本的三個清單。
- 原本的三個清單維持不變。StevenBlack 已包含幾乎全部 AdAway 官方與 Pete Lowe 的網域，留著也不衝突。

### 修正：AdAway 官方清單從來沒有下載成功（官方 bug）
- 檢查更新時會先記錄伺服器的最後修改時間，下載時卻用這個時間送出 `If-Modified-Since`，
  adaway.org 因此回應「沒有修改」，清單一直是 0 筆；之後的真正更新也會被略過。
- 現在只在確實下載過內容時才送條件請求，並改用上次下載的時間；
  已經卡住（0 筆、標示為最新）的清單會自動重新下載。

## 6. 新功能與修正（第三輪）

- **App 內更新改為檢查本分支的 GitHub Release**（`20032773/adaway-a17`）：
  官方更新伺服器只會提供官方簽章的 APK，裝不上去。版本號由 Release 標籤計算，
  例如 `v6.1.4-a17.2` → versionCode `6010402`；不再把版本、SDK、商店等資訊當查詢參數送出。
  「包含測試版」設定改為可用（對應 GitHub 的 pre-release）。
- **大型清單匯入加快約 2.4 倍**：原本每 100 筆就提交一次交易，每次提交都會讓首頁重新計算
  整張表的 `COUNT(DISTINCT host)`；改為每 2 萬筆提交一次。HaGeZi Normal（39 萬筆）76 秒 → 32 秒（模擬器）。
- **DNS 請求記錄**：新增搜尋（輸入即篩選）與分享 / 匯出（每行「網域 + 狀態」）。
- **暫停 5 分鐘**：首頁與 VPN 通知都有「暫停 5 分鐘」，時間到自動恢復，也可「立即恢復」。
  VPN 模式暫停期間不阻擋任何查詢（通道不中斷）；root 模式暫停時還原預設 hosts，結束後重新套用。
  注意：系統可能已快取被阻擋網域的查詢結果，暫停後要一小段時間才會生效。
- **快速設定圖塊**：修正觀察者永遠無法移除（`this::updateTile` 每次是不同物件）造成的累積與當機風險、
  未初始化時的 null 拆箱當機；VPN 需要授權或背景無法啟動時改為打開 App（Android 14+ 使用 PendingIntent）；
  暫停時顯示「已暫停」。
- 首頁工具列的「更新」「DNS 記錄」按鈕原本沒有任何作用（官方 bug），現在可用。
- 深色模式預設改為「跟隨系統」（官方預設永遠深色）。

## 7. 介面：Material You + Material 3 Expressive

- 全部改用 `Theme.Material3Expressive`（Material Components 1.14）。
- **動態色彩（Material You）**：預設使用桌布顏色；可在設定關閉，改用由 AdAway 紅色產生的完整 M3 色調
  （Android 12+ 執行時產生；更舊的系統使用內建的紅色色票）。
- **首頁重新設計**：
  - 大圓角狀態卡：開啟 / 關閉 / 暫停三種色調。
  - 狀態徽章使用 Expressive 形狀並會**變形動畫**：圓形 → 餅乾形 → 爆炸形。
  - 「開啟 / 關閉」與「暫停 5 分鐘」按鈕。
  - 統計卡、主機來源卡（Expressive 波浪進度條）、捷徑卡。
- 所有卡片改為 MaterialCardView（M3 色調、大圓角）、文字改用 M3 字級、設定頁改用 M3 開關、
  平面的 M3 標題列、Expressive FAB；歡迎畫面保留紅色品牌風格。

### 第四輪：導覽、設定與其他畫面
- App 名稱改為 **AdAway A17**，避免和官方版混淆。
- 左上角選單改為**從左側滑出的導覽抽屜**（M3 modal navigation drawer）：
  首頁、主機來源、你的清單、DNS 請求、設定、檢查 App 更新、說明、支持、GitHub 專案。
- **設定頁**改為 Android 16 風格：每個分類是一組圓角卡片，圖示放在彩色圓形中（依分類換色），所有子頁都有圖示。
- **支持頁**：會在餅乾形與愛心之間變形的徽章、原作者捐款卡片（說明捐款直接給原作者 Bruce BUJON）、本分支 GitHub 卡片。
- **App 更新頁**：改為一般主題、狀態卡（有新版時變形為爆炸形）、版本資訊，更新說明會正確顯示 Markdown（標題、項目、連結）。
- 新增來源等表單：圓角輸入框、M3 分段按鈕。

### 第五輪：語言、模式切換、倒數與全面換新
- **語言切換**：設定 →「語言」可選擇 App 語言（各語言以自己的文字顯示），
  同時支援 Android 13+ 系統的「應用程式資訊 → 語言」，兩邊同步（Android 12 以下由 AppCompat 儲存）。
- **暫停倒數**：首頁顯示「剩餘 4:32・17:23 恢復」與縮短的進度條；VPN 通知顯示系統倒數計時與「立即恢復」按鈕。
- **設定中切換 Root / VPN 模式**：切到 Root 會先確認 root 權限，切到 VPN 會先取得 VPN 授權；
  原本開著阻擋的話，會自動關閉舊方式（含停止網頁伺服器 / tcpdump）並用新方式重新開啟。
- **全面換新**：歡迎畫面改用動態色彩與色調卡片、同步時使用 M3 Expressive 變形載入指示器；
  所有對話框輸入框改為 M3 圓角外框；排除 App 清單改用 M3 開關。
- **自己寫的部分改良**：Expressive 形狀改用公開的 AndroidX graphics-shapes API 自行建立
  （Material 的 MaterialShapes 是函式庫內部 API，lint 會報錯）；設定頁卡片分組不再使用 AndroidX 內部 API。
- **函式庫**：直接使用但原本只經由相依取得的舊版本，改為明確使用最新版：
  androidx.core 1.19.1、activity 1.13.0、lifecycle 2.11.1、graphics-shapes 1.1.0、annotation 1.11.0；
  移除不再使用的 cardview。其餘相依均已是最新穩定版（slf4j 維持 1.7.36，因 Android 綁定只支援 1.7）。

### 第六輪：說明與提示重寫
- 「顯示說明與提示」全部重寫為 Android 13–17 的內容（英文、繁體中文、簡體中文）：
  - **常見問題**：運作原理、Root 與 VPN 的差別、清單選擇、封鎖 / 放行網站、暫停、上游 DNS、語言、App 更新、隱私。
  - **疑難排解**：私人 DNS、Chrome / Edge / Firefox 的安全 DNS、DNS 快取、擋不掉的廣告、App 壞掉時的處理、VPN 被停止、
    Root 模式無法寫入 hosts（Magisk / KernelSU / APatch / bindhosts）、更新與清單問題。
  - **Root 與 VPN**（取代早已不適用的 HTC「S-ON/S-OFF」頁）：兩種模式的需求、設定步驟與選項。
- 每個主題改為可展開的 M3 卡片，步驟會自動編號。
- 其他語言原本的說明內容已過時（Android 4.4、Chrome 精簡模式、手動改 hosts 路徑等），已移除並改顯示新的英文說明。
- 修正說明頁的分頁重複使用同一個 Fragment 實例，畫面重建時可能閃退的問題。

### 第七輪：設定對話框與程式整理
- **設定裡的選單與輸入框改為 Material 3 對話框**：阻擋方式、深色主題、上游 DNS、排除系統 App 等選單，
  以及自訂 DNS、DoH 網址、重新導向 IP 等輸入框，原本是 AndroidX Preference 內建的舊式 AppCompat 對話框；
  清單類設定也會在標題下顯示目前的選擇。
- **修正「開啟 hosts 檔案」在新版 Android 會閃退**（以 file:// 開啟檔案，Android 7+ 不允許），
  而且原本會把系統分割區重新掛載為可寫入只為了檢視；改為 App 內檢視器，透過 root 讀取系統實際使用的 hosts 檔，不再重新掛載。
- **root 指令不再在主執行緒執行**：開關網頁伺服器、歡迎畫面的 root 檢查改到背景，避免畫面卡住。
- **移除所有已淘汰（deprecated）API 的使用**（編譯警告由 20 個降到 0）：
  NetworkInfo → NetworkCapabilities、PackageInfo.versionCode → PackageInfoCompat、ACTION_INSTALL_PACKAGE、
  stopForeground(boolean)、overridePendingTransition、setTargetFragment、ActivityManager.getRunningServices
  （VPN 心跳改用 VPN 網路狀態判斷，完成官方留下的 TODO）、系統列顏色屬性。
  無直接替代的 getAllNetworks() 保留並註明原因。
- **移除已淘汰的 LocalBroadcastManager**：VPN 狀態改用程序內的 LiveData 傳遞，並移除該函式庫。
- 編譯時預設顯示淘汰 API 警告；debug 版開啟 StrictMode 記錄主執行緒的磁碟 / 網路存取與資源洩漏。

### 實機測試修正（Android 17、KernelSU + bindhosts）
- hosts 檔案檢視器：內容很長時「關閉」按鈕被擠出畫面，改為限制內容高度。
- 暫停 5 分鐘在 Root 模式實際要約 7 分鐘才恢復（系統排程會延後背景工作），
  改為 App 內精準計時、背景工作作為備援，實測 5 分鐘準時恢復；恢復工作也不再取消自己。

### VPN 開啟時間
- VPN 通知顯示已開啟多久（例如 1:23:45）：由系統的通知計時器顯示，App 不用每秒更新，不耗電。
- 首頁狀態卡顯示「VPN 模式・已開啟 1:23:45」，每秒更新，只在畫面看得到時計時（暫停倒數也改成離開畫面就停）。
- 從使用者開啟時開始算：系統重新啟動服務、斷線重連、暫停都不歸零；關閉再開啟或手機重開機會重新計時。

### App 更新頁：重新檢查
- 打開「檢查 App 更新」時一定重新讀取 GitHub Releases（原本只在 App 啟動時檢查，要重開 App 才看得到新版）。
- 新增「重新檢查」按鈕；檢查時圖示旋轉、顯示「正在檢查更新…」。
- 連不上 GitHub 時顯示「無法檢查更新」與提示，不再誤報「已是最新版本」；已知的新版仍可直接更新。
- 修正：下載失敗時更新頁會當掉，現在會恢復按鈕讓你重試。

### 更新安裝檔清理與版本清單
- App 內更新原本不會刪掉下載的安裝檔（系統下載管理員會一直留在快取裡，每個約 28 MB）。
  現在更新完成後會自動刪除 App 下載過的所有安裝檔（含下載失敗的記錄），開始新的下載前也會先清掉舊的。
- 更新頁新增「版本與安裝檔」：列出 GitHub 上的版本（標示「目前使用」「最新」與發佈日期），
  以及還留在手機上的安裝檔大小；每個安裝檔可以單獨刪除，也可以「刪除全部安裝檔」。
- 已下載但還沒安裝的新版可以直接按「安裝」，不用重新下載。Android 不允許用舊版覆蓋新版，所以舊版只顯示、不提供安裝。
- 只會處理 App 自己下載的更新檔，不會動手機「下載」資料夾裡的檔案。

### 實機測試修正：VPN 模式下載更新、切換阻擋方式
- VPN 模式下無法下載更新：系統下載管理員在 VPN 開著時查 github.com 會立刻失敗（查詢沒有送到 VPN，
  實機 OnePlus / Android 17 重現；模擬器正常）。改為 App 自己下載安裝檔到 App 快取（`cache/updates`），
  下載完先確認套件名稱與版本號正確才交給安裝程式（FileProvider）。舊版留在系統下載管理員的檔案一併清除。
- 在設定切換阻擋方式後，「阻擋方式」仍顯示舊的模式，看起來像沒切換：這個選項不會自動儲存，頁面重建時被還原成舊值。
  改為切換完直接更新畫面，不再重建頁面。
- 切換時要產生 hosts（約 45 萬行）或第一次取得 Root 權限，需要 2～3 秒且畫面沒有反應，像是卡住。
  現在會顯示「正在切換為 Root 模式…」的進度對話框。

### VPN 與同步穩定性（參考 AdAway Community 分支）
參考 [Victor-root/AdAway-Community](https://github.com/Victor-root/AdAway-Community)（同為 GPL-3.0）找到的問題，
對照本分支的程式碼重新實作：
- 任何 App 送出格式錯誤的 DNS 封包時，VPN 執行緒不再停止（丟掉該封包）；加入模糊測試的單元測試。
- 網路切換時，舊的 VPN 執行緒不會與新的同時執行（以執行編號區分），佇列改為執行緒安全，重建通道時清空舊查詢。
- 網路變動改為比對「實際使用的網路與 DNS 伺服器」：只有換了網路或 DNS 才重建通道。
  Wi-Fi 開著時行動網路閃斷、訊號強度變化不再觸發重連；同一網路 DNS 變更（DHCP 續約、漫遊、登入頁面）會跟上。
- 網路沒有 DNS 伺服器時，依手機實際能連的 IP 版本選備用 DNS（純 IPv6 的行動網路用 IPv6），網路有 DNS 後自動換回。
- 「監控連線」不再把閒置當成斷線；逾時沒回應的查詢會被清掉。
- 通道監控改為檢查 tun 介面是否存在，避免 ColorOS 上 `isUp()` 誤報造成每 10 秒重啟 VPN。
- 是否執行中改看 VPN 服務本身是否存活（而不是「有任何 VPN」）；被省電管理強制關閉後，開啟 App 首頁會自動重啟。
  系統收回 VPN 但 App 仍有授權時，保留「要開 VPN」的狀態以便自動恢復；被其他 VPN App 取代時才視為關閉。
- hosts 來源下載或匯入到一半失敗，不再被標成「已同步」；下載失敗的說明改為「來源暫時連不到」，
  並可在錯誤對話框直接「重新同步」。

### DNS 記錄顯示 App、統計、網域檢查
- VPN 模式的 DNS 記錄在每個網域下顯示是哪個 App 查詢的（圖示與名稱），搜尋也可以用 App 名稱；分享的文字多一欄套件名稱。
  （Android 10 以上，由系統提供查詢的來源 App；系統元件顯示為「Android 系統」。）
- 新增「統計」頁（導覽抽屜）：今天與近 30 天的查詢 / 阻擋次數、近 7 天長條圖、最常被阻擋的網域、被阻擋最多次的 App。
  只保存次數（最多 30 天、1000 個網域），不保存查詢歷史；可以重設。只在 VPN 模式記錄。
- 新增「網域檢查」頁（導覽抽屜，或在統計頁點網域）：輸入網域或網址，顯示阻擋 / 允許 / 重新導向，
  以及符合哪個來源的哪條規則（包含 `*.網域` 萬用字元、已停用的規則）；可直接加入允許 / 阻擋清單或移除自己的規則。

### 背景執行、在 Wi-Fi 暫停、診斷紀錄
- 首次設定選 VPN 時，若 App 受電池最佳化限制，會顯示「允許在背景執行」卡片。
  VPN 設定新增「背景執行」：電池最佳化狀態與設定、其他背景限制（ColorOS / MIUI / One UI 的應用程式資訊）。
- VPN 設定新增「在指定的 Wi-Fi 暫停」：連上清單中的 Wi-Fi 時不阻擋（例如家裡已有 Pi-hole / AdGuard Home），
  離開後自動恢復，通知會顯示「在某 Wi-Fi 暫停中」。可一鍵加入目前的 Wi-Fi。
  Android 規定讀取 Wi-Fi 名稱需要位置權限（VPN 在背景時需「一律允許」）與開啟定位，只有打開這個功能才會請求。
- 設定的「偵錯」新增「診斷紀錄」（預設關閉）：把 App 的事件（資訊、警告、錯誤）記錄在手機上，最多約 1 MB，
  可分享或清除。內容包含查詢過的網域名稱，分享前會提醒。

### 7.0.0：改名 MinatoADB、清掉舊的相容程式碼
- App 名稱改為 **MinatoADB**，版本號改為 **7.0.0**（版本代碼 = 主版本 × 1000000 + 次版本 × 10000 + 修訂 × 100，
  7.0.0 是 7000000），Release 標籤改為 `v7.0.0` 這種格式；GitHub 專案改名為 `20032773/minatoadb`。
- 套件 ID 改為 `com.minatoadb`：成為新的 App，不能覆蓋舊的 AdAway A17（`org.adaway`），設定與清單要重新設定，
  或用舊版的「備份 / 還原阻擋規則」搬過來。外部 App 送指令的 action 與權限改為
  `com.minatoadb.action.SEND_COMMAND` / `com.minatoadb.permission.SEND_COMMAND`。
- 最低支援版本由 Android 8 提高到 **Android 12**，刪掉 Android 8 到 11 的相容分支（舊的簽章讀法、Android 11 以前的憑證安裝、
  Wi-Fi 名稱的舊讀法等）。
- 因為是新的 App，刪除舊資料用不到的程式：資料庫 1→7 的升級腳本（資料庫重新從版本 1 開始）、
  清除舊版系統下載管理員安裝檔、修補舊版同步錯誤的檢查。
- 畫面、說明頁、通知、VPN 名稱、hosts 檔標頭、安裝檔與診斷紀錄的檔名都改為 MinatoADB；
  指原專案與 AdAway 官方清單的地方保留 AdAway（例如「AdAway 官方 hosts」、支持原作者的說明）。
- 程式內部的 Java 套件名稱仍是 `org.adaway`，以便和原專案對照。

### 開始改用 Kotlin
- 建置加入 Kotlin 2.5.0（Android Gradle 外掛內建的 Kotlin 支援）與 kotlinx-coroutines 1.11.0。
- 統計頁（含長條圖）與網域檢查頁改用 Kotlin 寫：背景工作改用協程（`lifecycleScope`），
  統計頁只在畫面顯示時每 3 秒更新；網域名稱的整理移到獨立的 `DomainNames`，測試也改成 Kotlin。
- 其他程式仍是 Java，之後改到哪個檔再逐步換成 Kotlin，兩者可以混用。

### 移除 Root 模式的網頁伺服器
- 刪掉 `webserver` 模組（mongoose 7.24 + 靜態連結的 OpenSSL 3.5）、`WebServerUtils`、內建的 localhost 憑證與測試頁，
  以及設定裡的網頁伺服器選項（開關、測試、安裝憑證、顯示圖示）和約 40 種語言的相關字串。
- 原因：現在的廣告幾乎都走 HTTPS，App 不信任使用者安裝的憑證，連到它的 HTTPS 只會握手失敗，效果和直接拒絕連線一樣；
  它卻要以 root 常駐、佔用 80/443 埠，並帶著兩套要追安全更新的 C 程式。
- Root 模式照常運作：被擋的網域仍導向 127.0.0.1，連線會立即被拒絕，不會讓 App 變慢；DNS 記錄（tcpdump）不受影響。
  唯一差別是少數 HTTP 廣告的位置可能顯示破圖或連線錯誤，而不是空白。
- APK 由約 41.8 MB 降到約 30.5 MB。說明頁改為建議用「網域檢查」或 DNS 記錄找出 App 需要的網域再允許。

## 8. 授權

- 本分支與官方相同，以 GPL-3.0 授權；修改內容依 GPL-3.0 第 5(a) 條標示於本文件與提交紀錄。
- 內附的第三方元件與授權列在 [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md)：
  tcpdump / libpcap（BSD）等。7.0.0 移除網頁伺服器後，不再內附 OpenSSL 與 mongoose。
- 內建清單只在執行時下載，不隨 App 散布，各自保有原本的授權。

## 9. Root 模式

- **相容 KernelSU / SukiSU + bindhosts 等「無系統」hosts 模組**：root 指令改在全域掛載命名空間執行（`su --mount-master`）。
  原本在 KernelSU 的 kernel umount 模式下，App 看不到模組的 hosts 掛載，結果把**真正的系統分割區** hosts 檔重新掛載為可寫並寫入，
  而系統 DNS（netd）實際讀的是模組的檔案，所以阻擋無效。
- **背景更新來源時不會擅自開啟阻擋**：只有阻擋本來就開著時，自動更新才會套用新的主機清單。
- **更新 App 後自動換掉舊版的網頁伺服器 / tcpdump**：舊版程式原本會從已刪除的舊 APK 一直執行到重開機。
  現在更新後會停掉舊的並用新版重新啟動（`ShellUtils.killStaleBundledExecutable`）。
- tcpdump 加上 `-n` 參數：不再自己做反查，DNS 記錄不會混入 tcpdump 自己產生的 PTR 查詢。

## 10. 翻譯

- 新功能的字串加入英文、繁體中文（`values-zh-rTW`）、簡體中文（`values-zh`）。
- 繁中用語統一為 App 原本的「阻擋」；修正 Android 字串資源中換行被吃掉的問題（改用 `\n\n`）。

---

## 測試狀況（2026-12）

- 51 個單元測試（其中 2 個需連線 GitHub API），lint 沒有錯誤（只有官方原本就有的翻譯/資源警告）。
- Android 17 模擬器（16 KB 分頁）：
  - VPN 阻擋、萬用字元阻擋、自訂 DNS、DoH、私人 DNS 警告、網路切換、更新後自動恢復。
  - 內建清單（新安裝與舊安裝）、AdAway 官方清單修復、HaGeZi 大清單匯入。
  - 暫停 5 分鐘與立即恢復、DNS 記錄搜尋與分享、快速設定圖塊、App 內更新讀取 GitHub Release。
  - 新介面：淺色 / 深色、Material You 開與關、導覽抽屜、設定頁、支持頁、更新頁、首次設定流程。
  - Wi-Fi ↔ 行動網路切換各只重連一次、飛航模式等待網路後恢復；DNS 記錄顯示 App、統計頁、網域檢查、
    在指定 Wi-Fi 暫停（離開後恢復）、診斷紀錄分享。
- Android 17 實機（OnePlus、KernelSU / SukiSU + bindhosts）：
  - 第一版：root 模式寫入模組 hosts、網頁伺服器 HTTP/HTTPS、tcpdump DNS 記錄。
  - a17.5：更新後自動換新版網頁伺服器、45 萬行 hosts（HaGeZi Normal）阻擋正常、hosts 檔案檢視器、
    Root 模式暫停（立即還原預設 hosts）、立即恢復（約 1 秒）與 5 分鐘自動恢復、Material You 首頁。
  - a17 後續版（VPN 模式）：統計與 App 辨識、Wi-Fi ↔ 行動網路切換各只重連一次、一分鐘內無誤判重啟、
    強制關閉後開啟首頁自動恢復 VPN。
  - 7.0.0（Root 模式，全新安裝 `com.minatoadb`）：寫入 bindhosts 模組 hosts（46 萬行，含 HaGeZi Normal）、
    tcpdump DNS 記錄、暫停與立即恢復、Root 設定頁、hosts 檢視器、網域檢查；80/443 埠沒有程式監聽。

## 自行編譯

```sh
./gradlew assembleDebug
```

需要 Android SDK 37 與 NDK 30.0.16248370。產出：`app/build/outputs/apk/debug/app-debug.apk`。
