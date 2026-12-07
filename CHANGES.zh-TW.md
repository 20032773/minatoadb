# MinatoADB：與官方 AdAway 完整差異與修改明細

MinatoADB 是以 [AdAway](https://github.com/AdAway/AdAway) 為基礎重構與現代化的個人廣告阻擋 App，衍生自官方 6.1.4 之後的 master（最後一個官方提交 `928cda71`），專為 **Android 12～17**（含原生 **16 KB 記憶體分頁**）設計，並徹底翻新了底層引擎、併發模型、資料庫安全與 Material 3 Expressive 介面。

- **授權條款**：與官方相同，採 **GPL-3.0**；所有修改均依 GPL-3.0 第 5(a) 條詳實記錄於本文件與 git 提交歷史。
- **獨立安裝**：套件 ID 為 **`com.minatoadb`**（官方 AdAway 為 `org.adaway`），可與官方版並存（僅需啟用其中一個）。外部控制指令與權限同步改為 `com.minatoadb.action.SEND_COMMAND` / `com.minatoadb.permission.SEND_COMMAND`。
- **簽章與升級**：本專案為非官方個人發布，APK 採開發者個人簽章（debug keystore）；自 `7.0.0` 起所有 `7.x` 版本皆可直接覆蓋安裝並完整保留設定與規則清單。

---

## 總覽對照表（官方 AdAway 6.1.4 vs MinatoADB 7.2.3）

| 項目 | 官方原版 AdAway 6.1.4（`928cda71`） | MinatoADB 7.2.5 |
|---|---|---|
| **最低 / 目標 Android** | Android 8（API 26）/ Android 13（targetSdk 33） | **Android 12（API 31）/ Android 17（compileSdk / targetSdk 37）** |
| **16 KB 記憶體分頁** | 未全面對齊（Android 15+ 需相容模式） | **全原生元件（`libminato_dns.so`、`libtcpdump_exec.so`）原生 16 KB 對齊** |
| **建置工具與腳本** | AGP 9.5.1 / Gradle 9.8.2 / NDK 27.2 / Groovy（`.gradle`） | **AGP 9.5.3 / Gradle 9.9.3 / NDK 30.0.16248370 / 全專案 Kotlin DSL（`.kts`）** |
| **主程式與測試語言** | Java 為主（~150 支 `.java`） | **100% 純 Kotlin 2.5.0**（`app/src/` 共 **95 支 `.kt`、0 支 `.java`**，含全部 15 支測試檔）+ **Rust 核心（`dnscore/`）** |
| **UI 架構** | 12 個 Activity + 43 個 XML Layout + 5 個 Preference XML + 9 個 Menu XML + Material 2 | **單一 `HomeActivity` + Jetpack Compose + Google 官方 Material 3 Expressive（`material3 1.5.0`）** |
| **導覽與動畫** | Activity 跳轉 / Fragment 切換 | **`@Serializable` Type-Safe Navigation Compose + 對稱 M3 Shared-Axis X + 彈簧物理 `MotionScheme.expressive()`** |
| **狀態與併發模型** | `LiveData` + `AppExecutors` + `Handler` + `LocalBroadcastManager` | **純 `StateFlow` + Kotlin Coroutines + Room `Flow` + 響應式 `callbackFlow`** |
| **資料庫編譯與交易** | Room Java APT；部分多步寫入未包交易 | **Room 2.8.5 KSP + `Flow`**；同步重整、來源開關、串流匯入全面原子化 `@Transaction` / 斷線自動回滾 |
| **VPN DNS 處理** | `pcap4j` + `dnsjava` + Java 逐包查 SQLite | **Rust `dnscore`**：單次 JNI `process_vpn_packet` 完成拆包、Arena 記憶體比對、建包 |
| **清單解析與驗證** | Java 多執行緒無界佇列 `SourceLoader` + `RegexUtils` + `Guava` | **Rust 串流解析器 `hosts.rs`**：256 KB 原始 UTF-8 `InputStream` 直送 Rust，零 UTF-16 轉碼 |
| **Root 網頁伺服器** | 內建 mongoose 7.19 + OpenSSL 1.1.1q（root 常駐 80/443 埠） | **已徹底移除**（更安全且大幅瘦身，Root hosts 阻擋照常運作） |
| **tcpdump / libpcap** | 4.7.4（2015 年）/ 1.7.4（AGP 9 打包為空殼無法執行） | **4.99.7 / 1.10.7**（修正 AGP 9 打包、支援 `-n` 不反查與更新後自動替換舊程序） |
| **隱私與當機回報** | 內含 Sentry DSN 設定 | **完全移除 Sentry 與 `sentrystub` 模組**，零遙測外傳 |
| **APK 體積** | 約 30～42 MB | **8.40 MB**（全 4 ABI + R8 壓縮） |

---

## 1. 建置系統、Android 17 對齊與依賴瘦身

### 1.1 建置環境與工具鏈升級
- **Gradle Kotlin DSL 全面遷移**：`settings.gradle.kts`、`build.gradle.kts`、`app/build.gradle.kts`、`tcpdump/build.gradle.kts` 全面由 Groovy 轉為強型別 Kotlin DSL，統一由 `gradle/libs.versions.toml` 管理版本。
- **Android 17（API 37）完整適配**：
  - `compileSdk = 37`、`targetSdk = 37`、`minSdk = 31`（Android 12）。
  - VPN 前景服務宣告 `foregroundServiceType="specialUse"`（Android 14+ 強制要求，官方版在 Android 14+ 啟動會直接閃退）。
  - 全面啟用 `enableEdgeToEdge()` 全螢幕邊距適配，內容不被狀態列與手勢列遮擋。
  - 廣播註冊符合 Android 14+ 規定（明確標註 `RECEIVER_EXPORTED` / `RECEIVER_NOT_EXPORTED`）。
  - 移除全部 20+ 個已淘汰 API 的使用（`NetworkInfo` → `NetworkCapabilities`、`PackageInfoCompat`、`stopForeground`、`ActivityManager.getRunningServices` → VPN 網路狀態偵測、`LocalBroadcastManager` → 行程內 `StateFlow` 等）。
- **Rust 交叉編譯整合**：`app/build.gradle.kts` 自動透過 NDK 30 clang 為 `arm64-v8a`、`armeabi-v7a`、`x86`、`x86_64` 四種 ABI 編譯 16 KB 對齊的 `libminato_dns.so`，並同步編譯主機版動態庫供 JVM 單元測試載入；支援 `-PrustAbis=arm64-v8a` 參數加速本機開發編譯。
- **R8 壓縮與 ProGuard 保護**：Release 啟用 `isMinifyEnabled = true` 與 `isShrinkResources = true`，於 `app/proguard-rules.pro` 補齊 `NativeDns` 所有 JNI native 方法 `-keep` 規則，避免 Release 版出現 `UnsatisfiedLinkError`。

### 1.2 移除的舊模組與肥大依賴
- **移除模組**：`webserver/`（mongoose + OpenSSL）、`sentrystub/`（Sentry 佔位模組）。
- **移除第三方函式庫**：`pcap4j`、`dnsjava`、`guava`、`slf4j-android`、`okhttp-dnsoverhttps`、OpenSSL 1.1.1 prefab、`LocalBroadcastManager`。
- **移除舊版 AndroidX View 套件**：`viewBinding`、`constraintlayout`、`fragment`、`preference`、`recyclerview`、`swiperefreshlayout`、`cardview`、`lifecycle-livedata`。

### 1.3 新增與升級的現代依賴
- **Jetpack Compose**：Compose BOM `2026.08.00` + **`androidx.compose.material3:material3:1.5.0`**（官方 Material 3 Expressive 正式版）、`navigation-compose:2.10.2`、`activity-compose:1.13.0`、`lifecycle-runtime-compose:2.11.1`、`lifecycle-viewmodel-compose:2.11.1`、`graphics-shapes:1.1.0`。
- **Kotlin 與資料層**：Kotlin `2.5.0`（含 Compose Compiler 與 Serialization 外掛）、`kotlinx-coroutines-android:1.11.0`、KSP `2.3.15`、Room `2.8.5`（runtime / ktx / paging / compiler）、WorkManager `2.12.0`、OkHttp `5.5.1`、libsu `6.0.0`、Timber `5.0.1`。

---

## 2. Rust 核心引擎（`dnscore/`，`libminato_dns.so`）

相較於官方使用 Java 的 `pcap4j`、`dnsjava`、`Guava` 與正則表達式，MinatoADB 將所有封包處理、清單解析、網域驗證與規則比對全部遷入 **Rust**，共有 5 支模組：

1. **`dnscore/src/packet.rs`（IPv4 / IPv6 / UDP 封包解析與組裝）**
   - 零越界讀取 IPv4 / IPv6 與 UDP 標頭、處理 IPv6 擴充標頭、計算 IPv4 標頭與 UDP 校驗和、將上游或阻擋 DNS 回應包回完整 IP/UDP 回傳封包。
   - 徹底取代 `pcap4j`，畸形封包直接安全丟棄，絕不造成 VPN 執行緒崩潰。
2. **`dnscore/src/dns.rs`（DNS 協定解析與建構）**
   - 解析 DNS Question（含壓縮指標與安全迴圈防護）、建構阻擋回應（SOA 名稱改為 `minatoadb.vpn.invalid`，不再帶回查詢 EDNS 記錄）。
   - 建構導向回應並修正 A/AAAA 型別不符問題（查詢型別與導向 IP 家族不符時正確回傳 NODATA：`NOERROR` + `SOA`）。
   - 補齊 `servfail_answer`、`build_query`（DoH Bootstrap A/AAAA 查詢封包）與 `parse_ip_answers`（解析上游 A/AAAA 回應），徹底移除 `dnsjava` 與 `slf4j-android`。
3. **`dnscore/src/hosts.rs`（高速串流 Hosts / AdBlock 解析與驗證）**
   - 單次掃描解析標準 hosts（`0.0.0.0` / `127.0.0.1` / `::1` 及一行多主機）、純網域清單、AdBlock 風格 `||domain^`（自動展開精確與 `*.domain` 子網域規則）與 `@@||domain^` 例外規則、白名單行尾註解剝離、自動忽略 `##.banner` 外觀規則。
   - 實作 RFC / Guava 相容的嚴格網域名稱、萬用字元（`*` / `?`）與 IPv4 / IPv6 驗證，徹底移除 `Guava` 與 `RegexUtils` 昂貴正則。
4. **`dnscore/src/matcher.rs`（緊湊型記憶體內規則比對引擎）**
   - 精確阻擋網域存放在**單一連續 `Vec<u8>` Arena + 排序 `(u32, u16)` Span 表**中進行 $O(\log N)$ 二分搜尋，8 萬條規則僅佔約 **6.1 MB Native Heap**（相較 `HashSet<String>` 節省超過 70% 記憶體），搭配萬用字元、導向 IP 與白名單規則引擎。
   - 透過全域 `OnceLock<RwLock<RuleEngine>>` 支援無鎖併發讀取與原子規則熱更新；提供 `clear_global_rules()` 於切換模式或釋放時立即歸還原生記憶體。
5. **`dnscore/src/lib.rs`（單次呼叫熱路徑與 FFI 安全邊界）**
   - 新增 `process_vpn_packet(packet, paused)`：VPN 收到 DNS 封包後，**只需 1 次 JNI 往返**即完成 IP/UDP/DNS 拆包、Rust 記憶體規則比對與阻擋/導向封包建構，查詢熱路徑**零 SQLite I/O**。
   - 全部正式程式碼 **0 個 `unwrap()` / `panic!`**，所有 JNI 入口皆以 `panic::catch_unwind` 保護，確保任何錯誤都不會跨越 FFI 邊界導致 App 閃退。

---

## 3. 純 Kotlin、Coroutines / StateFlow 與資料庫原子性

- **100% 純 Kotlin**：`app/src/main/java` 共 95 支 `.kt`、`app/src/test` 共 11 支 `.kt`、`app/src/androidTest` 共 4 支 `.kt`（全專案 **0 支 `.java`**）。
- **全面協程化，清除舊式併發**：
  - 徹底移除 `LiveData`、`MutableLiveData`、`observeForever`、`AppExecutors`、`LocalBroadcastManager`。
  - 移除 `AdBlockModel`、`VpnService`（業務排程與防抖）與 `DiagnosticLog` 殘留的 `Handler` / `ExecutorService`，統一改用 `CoroutineScope`、`StateFlow`、`delay` 與 `Dispatchers.IO.limitedParallelism(1)`，並修正 `DiagnosticLog` 停用時的執行緒洩漏。
  - 統一 `AdBlockModel.release()` 生命週期：切換 Root ↔ VPN 模式時確實取消舊模型的背景協程、清除 `VpnModel` 監聽並呼叫 `NativeDns.clearRules()` 釋放原生記憶體；修正 `AdAwayApplication.adBlockModel` 執行緒安全。
  - `PreferenceHelper` 新增響應式 `observeAdBlockMethod` 與 `observeStartedAt`（`callbackFlow`），讓設定變更自動流向 UI，避免 Composable 重組時同步讀磁碟。
- **Room KSP + 資料庫穩定度加固**：
  - 資料庫 Schema 100% 維持與 7.0.0 / 7.1.0 相容（明確標註 `@ColumnInfo` 欄位名）。
  - `AppDatabase.onCreate` 改為**同步播種預設來源**，徹底修復全新安裝首次同步時因非同步寫入尚未完成導致抓到 0 條規則的競態條件。
  - `HostEntryDao.sync()` 與 `HostsSourceDao.toggleEnabled()` 補齊 **`@Transaction`**，避免重整期間短暫出現空表或來源開關與規則表不同步。
  - `SourceModel.parseSourceInputStream()` 將「清除該來源舊規則 + 串流寫入新規則」包進**單一資料庫交易**，若下載大清單中途斷線會自動回滾並完整保留舊規則。

---

## 4. VPN 模式：新功能、引擎重構與穩定性修正

### 4.1 原版沒有的新功能
- **上游 DNS 設定**（設定 → VPN → 上游 DNS）：支援「網路預設 DNS」、「自訂 DNS（支援全形逗號/頓號）」與 **DNS over HTTPS（DoH，RFC 8484，預設 Cloudflare）**，修改後原地熱重連立即生效。
- **DNS 記錄顯示來源 App**：Android 10+ 透過系統取得查詢來源 UID，在每筆網域下顯示 App 圖示與名稱，支援依 App 名稱搜尋與分享匯出（含套件名），執行緒安全且上限 5000 筆防無限成長。
- **統計頁（`StatsScreen` / `DnsStats`）**：今日與近 30 天查詢/阻擋數、Compose Canvas 近 7 天長條圖、最常被擋網域與最常被擋 App 排行（只存計數、不存查詢歷史，支援重設）。
- **指定 Wi-Fi 自動暫停（`WifiPauseTracker`）**：連上指定 Wi-Fi（如家裡已有 Pi-hole / AdGuard Home）自動暫停阻擋、離開後自動恢復，可一鍵加入目前 Wi-Fi，通知同步顯示狀態。
- **系統私人 DNS 警告（`PrivateDnsUtils`）**：偵測到系統設定指定私人 DNS（會繞過本機 VPN）時於首頁顯示警告卡片並可直接開啟網路設定。
- **背景執行與電池最佳化引導（`BatteryOptimizationHelper`）**：首次設定與 VPN 設定提供電池最佳化狀態檢查與 ColorOS / MIUI / One UI 背景設定入口。
- **VPN 開啟計時**：通知使用系統原生 `Chronometer`（不喚醒 App、零耗電），首頁狀態卡只在畫面可見時每秒更新，跨斷線重連與暫停不歸零。

### 4.2 修復的原版長期 Bug 與底層重構
- **移除 `DohClient` 雙 loopback Socket 舊作法**：改由 `VpnWorker` 非阻塞喚醒管線（`writeSignalFd`）直接回寫回應；DoH Bootstrap DNS 快取改依 `hostname` 索引（支援重導向），UDP 接收迴圈加上總截止時間上限，網路切換時自動清空連線池與位址快取。
- **封包與連線穩定性**（部分參考 [Victor-root/AdAway-Community](https://github.com/Victor-root/AdAway-Community) 發現並依本專案架構重新實作）：
  - 合併/重寫官方 PR #4296 / #4299 / #4300：修正 DNS 回應超過 1024 bytes 截斷、每次查詢外洩 fd、網路切換時狀態轉換競態。
  - 網路切換時以執行編號隔離新舊 `VpnWorker`，加上喚醒管道讓舊執行緒立即結束、不再卡死於 `Os.poll` 互搶佇列。
  - 比對「實際使用網路與 DNS 指紋」：Wi-Fi 開著時行動網路閃斷不再誤觸重連；同一網路 DHCP 換 DNS 會自動跟上；無 DNS 時依實際 IPv4/IPv6 連通性選備用 DNS。
  - 過濾行動網路中無法上網的 IMS 網路 DNS，消除間歇性斷網。
  - 修正 ColorOS 上 `NetworkInterface.isUp()` 誤報導致每 10 秒重啟 VPN（改檢查 `tun` 介面是否存在）。
  - 看門狗只在有查詢等待回應時計時，網路閒置不再誤判斷線。
  - 建立 VPN 介面失敗不再拋出 `NullPointerException`；被其他 VPN 取代時正確同步關閉狀態；被系統省電殺掉但仍有授權時保留開啟意圖，更新 App 後（`UpdateReceiver`）或打開首頁自動恢復。
  - 修正未阻擋網域不快取與快取命中率公式錯誤。

---

## 5. Root 模式：KernelSU 相容、移除網頁伺服器與寫檔優化

- **相容 KernelSU / SukiSU + bindhosts 無系統 hosts 模組**：Root 指令改以全域掛載命名空間執行（`su --mount-master`），解決 kernel umount 模式下寫入到無效分割區導致阻擋無效的問題。
- **移除 Root 模式網頁伺服器（`webserver/`）**：移除 mongoose、OpenSSL 與 localhost 憑證相關設定及多語系字串；現代廣告多為 HTTPS，移除後不再有 root 常駐佔用 80/443 埠與安全維護負擔，被擋網域依舊導向 `127.0.0.1` 立即拒絕連線。
- **升級 tcpdump 4.99.7 / libpcap 1.10.7**：
  - 修正 AGP 9 打包時 `libtcpdump_exec.so` 變成空殼無法執行的嚴重問題。
  - 加上 `-n` 參數，避免 tcpdump 自己做 PTR 反查污染 DNS 記錄。
  - App 更新後透過 `ShellUtils.killStaleBundledExecutable` 自動停止殘留於舊 APK 路徑的舊版 `tcpdump` 並換用新版。
- **寫檔加速與安全性修復（`RootModel.kt`）**：
  - `createNewHostsFile()` 改用 64 KB `BufferedWriter` 且消除逐行字串插值（46 萬行少配置 46 萬～92 萬個暫時字串）。
  - 修正 `revertHostFile()` 原本在輸出串流尚未關閉前就執行 root `dd` 複製的隱患。
  - Root 指令改於背景協程執行，絕不卡住主執行緒；背景自動更新來源時若阻擋原本關閉，不再擅自開啟。
  - 「開啟 hosts 檔案」改為 App 內檢視器（透過 root 唯讀檢視），修正 Android 7+ `file://` 閃退且不再為檢視而重新掛載系統分割區為 RW。
  - 同步支援 Root 模式開啟時間紀錄（暫停保留、關閉或重開機歸零）。

---

## 6. 主機清單解析、內建清單與匯入機制

- **原始 UTF-8 位元組串流進 Rust**：`SourceLoader.parse(InputStream)` 直接以 256 KB raw `ByteArray` 按 `\n` 切分送進 Rust，省去整份清單的 UTF-16 `StringBuilder` 轉碼與 GC 壓力。
- **批次資料庫提交提速約 2.4 倍**：由每 100 筆提交改為每 **20,000 筆**提交（並外包單一交易支援斷線回滾），39 萬筆大清單匯入速度大幅提升。
- **修復 AdAway 官方清單永遠 0 筆（官方長期 Bug）**：原版檢查更新就寫入時間戳導致下載時送出 `If-Modified-Since` 收到 304 略過；改為僅在實際下載過內容後才使用上次本地下載時間發送條件請求，並自動重抓卡住的 0 筆清單。
- **OkHttp 快取隔離**：主機清單 HTTP 快取獨立置於 `cache/hosts_http_cache`（不再與 `cache/updates` 共用根目錄），補上 `@Synchronized` 與 15s 連線 / 30s 讀取逾時。
- **支援格式擴充**：標準 hosts（含一行多主機）、純網域清單、AdBlock `||example.com^` / `@@||example.com^`、正確剝離行尾註解。
- **新增 4 個選用內建清單（預設關閉，首次安裝僅開原本 3 個）**：
  - `HaGeZi Multi Normal`（約 39 萬筆，綜合推薦）
  - `HaGeZi Multi Pro`（約 51 萬筆，更嚴格）
  - `EasyPrivacy`（約 4 萬筆，追蹤器）
  - `EasyList China + EasyList`（約 5 萬筆，中文網站廣告）

---

## 7. 全新介面：Jetpack Compose + Google 官方 Material 3 Expressive（`1.5.0`）

### 7.1 主題、動態物理與轉場架構
- **單一 Activity + Type-Safe Navigation**：移除全部 12 個舊 Activity 與 57 個舊 XML 資源，改為 `HomeActivity`（純色 `Surface` 托底防底色閃爍）+ `MinatoApp`（`@Serializable` `AppRoute` 強型別路由，保留通知深層連結相容）。
- **Google 官方 Material 3 Expressive 主題與物理動態（`MinatoTheme.kt`）**：
  - 採用官方 **`MaterialExpressiveTheme`** + **`MotionScheme.expressive()`**（彈簧物理曲線）。
  - 支援 Android 12+ 桌布動態色彩（Material You）與完整的 AdAway 紅備援色票（含 `surfaceContainerLowest`～`surfaceContainerHighest` 全色階）；深色主題預設改為「跟隨系統」。
- **零跳動返回動畫**：
  - `MinatoApp` 採對稱 **Material 3 Shared-Axis X**（前頁 90ms `FastOutLinearInEasing` 淡出 + 後頁延遲 90ms 後 210ms `LinearOutSlowInEasing` 淡入 + 同步 ±12% 300ms 滑動），相容 Android 15–17 預測性返回手勢。
  - 新增 `HomeViewModel`（`SharingStarted.Eagerly`）快取首頁所有統計數、來源狀態、私人 DNS 與開啟時間，返回首頁第一幀即顯示正確數值與高度，徹底消除 `0 → 460,827` 閃跳。

### 7.2 官方 M3E 元件與全畫面升級
- **官方 `MaterialShapes` 與首頁動態徽章（`ExpressiveShapes.kt` / `HomeScreen.kt`）**：
  - 廣告阻擋開啟且未暫停時，首頁 88dp 徽章底層切換為官方 **`LoadingIndicator`**，以 7 種對稱 M3E 多邊形（`Cookie12Sided` → `Sunny` → `Cookie9Sided` → `SoftBurst` → `Flower` → `Cookie7Sided` → `VerySunny`）持續旋轉與彈簧變形，**中央鴿子圖示固定不動**；暫停時過渡回靜態 `Cookie9Sided`，關閉時過渡回 `Circle`。
- **全 App 10 個畫面全面換用官方 M3E 進度條與載入器**：
  - 官方 **`LinearWavyProgressIndicator`**（動態波浪進度條）：首頁暫停倒數 / 忙碌 / 來源同步、更新頁 APK 下載進度、歡迎頁步驟與首次同步、主機來源頁同步。
  - 官方 **`LoadingIndicator` / `ContainedLoadingIndicator`**（幾何形狀變形載入器）：全面取代全 App 舊版轉圈 `CircularProgressIndicator`。
  - 官方 **`ButtonDefaults.shapes()`**（按壓彈簧變形按鈕）：套用於首頁、更新頁與支持頁主要操作按鈕。
- **16 個 Compose 畫面完整重寫與特色**：
  - `HomeScreen`：36dp 圓角 Hero 狀態卡、開啟計時器、暫停 5 分鐘倒數與波浪條、左側 Modal Navigation Drawer、三格 Tonal 統計卡、主機來源卡、六格捷徑卡、私人 DNS 警告卡。
  - `WelcomeScreen`：3 步驟引導（模式選擇、電池最佳化引導、首次同步含 `ContainedLoadingIndicator` ↔ `SoftBurst` 徽章與波浪進度條）。
  - `HostsSourcesScreen`、`ListsScreen`（阻擋/允許/導向三分頁）、`LogScreen`（含 App 圖示、搜尋與匯出）、`StatsScreen`（Canvas 長條圖與排行）、`DomainCheckScreen`（固定英文鍵盤、支援全形與中文網域、顯示規則命中來源與一鍵增刪）。
  - `PrefsScreens`（主設定、VPN、排除 App、Root、更新、備份 6 頁，Android 16 風格圓角分組卡片、彩色圓形分類圖示、M3 對話框、支援模式即時切換與進度對話框、App 內語言切換）。
  - `UpdateScreen`（32dp 圓角狀態卡 + `Cookie12Sided` ↔ `SoftBurst` 變形徽章 + Markdown 更新說明 + 版本與已下載安裝檔管理）。
  - `HelpScreen`（全面重寫為 Android 13–17 的常見問題、疑難排解、Root 與 VPN 指南，可展開卡片）與 `SupportScreen`（`Cookie9Sided` ↔ `Heart` 變形愛心徽章、原作者捐款與本專案 GitHub 卡片）。
- **翻譯補齊**：補齊繁體中文（`values-zh-rTW`）、簡體中文（`values-zh`）與英文所有新介面與說明文字。

---

## 8. App 內更新、暫停機制、快速設定圖塊與隱私

- **App 內 GitHub Release 更新（`UpdateModel` / `ApkDownloads` / `UpdateReceiver`）**：
  - 改連本專案 GitHub Releases（支援「包含測試版」對應 pre-release，不外傳裝置資訊）。
  - 由 App 自行透過 OkHttp 下載至私有 `cache/updates` 並先校驗套件名稱與版本號再交由 `FileProvider` 安裝（徹底解決 VPN 模式下系統下載管理員失敗問題）。
  - 安裝完成觸發 `MY_PACKAGE_REPLACED` 時自動刪除所有已下載安裝檔；每次新下載前與下載失敗時亦自動清理，絕不碰手機「下載」資料夾。
- **暫停 5 分鐘（`AdBlockModel` / `PauseResumeWorker`）**：
  - 首頁與 VPN 通知皆可一鍵暫停 5 分鐘並即時倒數或立即恢復；行程存活時以 Coroutine `delay` 精準計時，行程被殺時由 `WorkManager` 作為備援恢復。
- **快速設定圖塊（`AdBlockingTileService`）**：修正觀察者累積與 null 閃退、支援 Android 14+ `PendingIntent` 開啟授權畫面、暫停狀態正確顯示。
- **診斷紀錄（`DiagnosticLog`）**：預設關閉，以單執行緒協程寫入最多約 1 MB 輪轉日誌，支援分享（分享前提醒含網域）與清除，停用即取消協程不洩漏執行緒。
- **通知系統修正（`NotificationHelper`）**：修正頻道描述字串錯置與通知 ID 衝突。

---

## 9. 版本演進速查

- **`6.1.4-a17.x`**：對齊 Android 17 / 16 KB 分頁、升級 tcpdump、新增 DoH/自訂 DNS、AdBlock 清單、內建 HaGeZi 清單、修復官方清單 304 Bug、暫停 5 分鐘、GitHub 更新、VPN 穩定性大幅強化。
- **`7.0.0`**：改名 MinatoADB（`com.minatoadb`）、最低 Android 12、移除 Root 網頁伺服器、新增 DNS 來源 App、統計頁、網域檢查、指定 Wi-Fi 暫停、診斷紀錄。
- **`7.1.0`**：VPN 封包處理改用 Rust（`dnscore/`），移除 `pcap4j`。
- **`7.2.0`**：Rust 核心擴充（串流解析 + Arena 比對 + DoH 建構/解析）、移除 `dnsjava`/`guava`/`slf4j`/`sentrystub`、全專案轉 100% 純 Kotlin + Jetpack Compose + Room KSP + StateFlow + Gradle Kotlin DSL。
- **`7.2.1`**：`HomeViewModel` 快取 + 對稱 M3 Shared-Axis X 消除返回跳動、`@Serializable` Type-Safe Navigation、Rust 原始 UTF-8 位元組串流、Root 64 KB 無分配寫檔與清除殘留 `Handler`/`ExecutorService`。
- **`7.2.2`**：升級官方 `material3 1.5.0` 完整 Material 3 Expressive（主題、彈簧物理、波浪進度條、變形載入器、按壓變形按鈕）+ 5 項資料庫原子交易、斷線回滾、快取隔離與 DoH 加固。
- **`7.2.3`**：回歸主畫面「已開啟計時」（Root + VPN 雙模式，僅可見時計時）+ 首頁開啟狀態 7 種 M3E 多邊形旋轉變形徽章（中央鴿子靜止）。
- **`7.2.4`**：修復主機來源頁開關點擊無反應問題（`HostsSourceDao.setEnabled` 消除原地修改物件導致 Compose 比對略過重繪），並補齊 `HostsSource.equals()` 全部顯示欄位比對。
- **`7.2.5`**：新增全 App Material 3 Expressive 語意觸覺回饋系統（`MinatoHaptics`：`ToggleOn`/`ToggleOff`、`ContextClick`、`SegmentTick`、`Confirm`/`Reject`），並於「設定 → 外觀」新增「觸覺回饋」總開關（英/繁中/簡中）。

---

## 10. 測試驗證與自行編譯

### 10.1 自動化測試清單
- **Rust（`dnscore/`）**：`cargo test` **18 項全過**（含 10 萬隨機封包模糊測試、DNS 壓縮/導向/SERVFAIL/Bootstrap、Hosts/AdBlock 解析、Arena 比對引擎），`cargo clippy --all-targets -- -D warnings` **0 警告**。
- **Kotlin 單元測試（11 支測試檔，`app/src/test/`）**：`DnsPacketProxyTest`（含 4 萬隨機封包）、`NativeRuleEngineTest`、`SourceLoaderTest`（含跨 256 KB 原始串流邊界測試）、`DnsQueryTest`、`UpstreamDnsTest`、`WifiPauseTrackerTest`、`DnsStatsTest`、`DomainNamesTest`、`LogEntrySortTest`、`ManifestTest`、`GitHostsSourceTest`。
- **Room 儀器測試（4 支測試檔，`app/src/androidTest/`）**：`DbTest`、`HostDbTest`、`SourceDbTest`、`UserListTest`（共 12 項於 Android 17 模擬器全過）。
- **實機與模擬器驗證**：Android 17 模擬器（Pixel 10 Pro XL，原生 16 KB 分頁）冷啟動同步 80,649 條規則、VPN 阻擋、全畫面 M3E 元件與計時器實測零崩潰；OnePlus `PJZ110`（Android 17，KernelSU + bindhosts）Root / VPN 雙模式與 46 萬條規則覆蓋升級實測正常。

### 10.2 第三方授權與自行編譯
- 第三方元件授權詳見 [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md)；內建清單皆於執行時下載，各自保留原授權。
- 編譯需求：Android SDK **37**、NDK **30.0.16248370**、Rust toolchain（含 `aarch64-linux-android`、`armv7-linux-androideabi`、`i686-linux-android`、`x86_64-linux-android`）。

```sh
# 編譯 Debug（全 4 種 ABI）
./gradlew assembleDebug

# 本機開發加速（僅編譯 arm64-v8a）
./gradlew assembleDebug -PrustAbis=arm64-v8a

# 執行 Rust 與 Android 單元測試
cargo test --manifest-path dnscore/Cargo.toml
./gradlew :app:testDebugUnitTest

# 編譯 Release（全 4 種 ABI + R8 壓縮）
./gradlew assembleRelease
```
