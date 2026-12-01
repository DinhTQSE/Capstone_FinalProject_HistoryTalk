# 01. Kiến trúc Hệ thống, Security Multi-Tenant, Database & DevOps (Trọng tâm của Trần Quốc Dinh)

> **Mục tiêu file này:** Giúp **Trần Quốc Dinh** nắm chắc toàn bộ bức tranh kiến trúc phần mềm (Software Architecture), cơ chế bảo mật & phân quyền đa trường học (Multi-Tenant Security), thiết kế & tối ưu Database (Flyway, HikariCP, OSIV tuning, Soft Delete), hệ thống Dashboard & Observability, và toàn bộ hạ tầng **DevOps CI/CD** mà bạn trực tiếp chịu trách nhiệm.

---

## 1. Bức tranh Kiến trúc Tổng thể (System Architecture)

**HistoryTalk** được thiết kế theo mô hình **Modular Monolith + AI Microservice tách rời** (2 backend độc lập + 1 Next.js Frontend + Managed Supabase + Reverse Proxy/Monitoring Stack):

```mermaid
flowchart LR
    Browser["Next.js 16 / React 19 Client"] -->|HTTPS 443| Caddy["Caddy 2 Reverse Proxy (historytalk.app)"]
    Caddy -->|"/Historical-tell/* (flush_interval -1)"| Java["Spring Boot 3.2.5 / Java 21 (:8080)"]
    Caddy -->|"/grafana/*"| Grafana["Grafana (:3000)"]
    Java -->|"Internal Docker Net (historytalk-net:8001)"| AI["FastAPI / Python 3.12 (:8001)"]
    Java -->|JDBC + HikariCP (max=5)| PG[("Supabase PostgreSQL + pgvector")]
    Java -->|REST + Service Key| Storage[("Supabase Storage (PDF/Media)")]
    AI -->|pgvector RPC / REST| PG
    AI -->|HTTPS| LLM["External LLM + Reranker"]
    Java <-->|"Checkout + HMAC Webhook"| PayOS["PayOS Payment Gateway"]
    Browser <-->|"OAuth2 / Email"| Google["Google OAuth2 / SMTP"]
    Prom["Prometheus (15s scrape)"] -->|"/Historical-tell/actuator/prometheus"| Java
    Prom -->|"/metrics"| AI
    Grafana -->|Query| Prom
```

### Tại sao tách 2 Backend (Spring Boot Java 21 + FastAPI Python 3.12)?
1. **Separation of Concerns & Best-tool-for-the-job:**
   - **Java Spring Boot** ([pom.xml#L9-L13](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/pom.xml#L9-L13)): xử lý nghiệp vụ cốt lõi đòi hỏi tính toàn vẹn giao dịch ACID, RBAC chặt chẽ, Multi-tenancy, PayOS billing, PDF/OCR (PDFBox + Tess4J), Flyway migration và scheduling.
   - **Python FastAPI** ([requirements.txt#L1-L18](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/requirements.txt#L1-L18)): xử lý luồng AI/LLM bất đồng bộ (`httpx`), Hybrid RAG + Reranker, Prompt Engineering, SSE Streaming, và Image/Story Authoring (`Pillow`).
2. **Ranh giới mạng nội bộ (Internal-Only AI Service Boundary):**
   - Trong [Caddyfile#L13-L14](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Caddyfile#L13-L14), dịch vụ AI **không được publish ra Internet**. Chỉ Java backend gọi sang `http://historytalk-ai:8001` qua mạng nội bộ Docker (`historytalk-net`).
   - *Lý do bảo mật & kinh tế:* Nếu expose Python AI ra ngoài, người dùng ẩn danh có thể gọi thẳng vào endpoint LLM/TTS để đốt quota API mà bỏ qua lớp JWT Authentication, Token Deduction và Content Policy ở Java.

### Kiến trúc phân lớp (Strict 3-Layer + Cross-Cutting)
- **Java Backend (`com.historytalk`):**
  - `controller/<domain>/`: Tiếp nhận HTTP request, validate DTO (`@Valid`), check `@PreAuthorize`, **không chứa business logic**.
  - `service/<domain>/`: Chứa business rules, transaction boundaries (`@Transactional`), Design Patterns (Strategy, Template Method, Factory).
  - `repository/` & `entity/`: JPA Entities, Spring Data Repositories, native/JPQL Projections cho dashboard analytics.
  - `config/`, `security/`, `exception/`, `utils/`: Cross-cutting concerns.
- **Python AI Backend (`history_talk_ai`):**
  - `presentation/` (FastAPI routers & Pydantic schemas) → `application/` (chat, exam, authoring, prompting) → `dataaccess/java_backend/` (gọi ngược Java khi thiếu context/character) → `common/` (`settings.py`, `metrics.py`).
- **Next.js Frontend (`d:\CAPSTONE_FE_SOURCECODE\src`):**
  - App Router (`app/(app)`, `app/school`, `app/staff`, `app/(auth)`, `app/(marketing)`), `middlewares/auth.middleware.ts` (edge route protection), `services/` (Axios client), `features/` (React Query hooks & domain logic), `store/` (Zustand).

---

## 2. Hệ thống Bảo mật & Multi-Tenant RBAC (Security Deep-Dive)

### 2.1 Dual `SecurityFilterChain` trong `SecurityConfig.java`
Spring Security được chia làm **2 chuỗi filter có thứ tự ưu tiên (`@Order`)** trong [SecurityConfig.java#L83-L167](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/SecurityConfig.java#L83-L167):

1. **`@Order(1) actuatorFilterChain` ([SecurityConfig.java#L83-L98](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/SecurityConfig.java#L83-L98)):**
   - Áp dụng cho `/actuator/**` và `/Historical-tell/actuator/**`.
   - `/actuator/health`, `/actuator/info` → `permitAll()` (phục vụ Docker healthcheck).
   - `/actuator/prometheus` → kiểm tra IP whitelist bằng `IpAddressMatcher` (`isMonitoringIpAllowed`, [SecurityConfig.java#L169-L192](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/SecurityConfig.java#L169-L192)), chỉ cho phép loopback và dải Docker/private subnets (`MONITORING_ALLOWED_IPS` trong [docker-compose.prod.yml#L46](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/docker-compose.prod.yml#L46)). Các actuator endpoint khác bị `.anyRequest().denyAll()`.
2. **`@Order(2) filterChain` ([SecurityConfig.java#L100-L167](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/SecurityConfig.java#L100-L167)):**
   - Dùng `SessionCreationPolicy.IF_REQUIRED` ([SecurityConfig.java#L106](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/SecurityConfig.java#L106)).
   - *Câu hỏi hay bị vặn:* **"Tại sao dùng JWT mà lại để `IF_REQUIRED` thay vì `STATELESS`?"** → Vì hệ thống tích hợp **Google OAuth2 Authorization Code Flow** (`oauth2Login`), Spring Security cần session tạm thời để lưu `OAuth2AuthorizationRequest` (`state`, `nonce`) giữa bước redirect sang Google và callback về `/Historical-tell/login/oauth2/code/*`. Các API REST thông thường không tạo cookie session mà xác thực hoàn toàn qua `JwtAuthenticationFilter` đứng trước `UsernamePasswordAuthenticationFilter` ([SecurityConfig.java#L165](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/SecurityConfig.java#L165)).
   - Bật `@EnableMethodSecurity(prePostEnabled = true, securedEnabled = true)` ([SecurityConfig.java#L52](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/SecurityConfig.java#L52)) để phân quyền chi tiết tới từng method bằng `@PreAuthorize`.
   - Cấu hình `RestAuthenticationEntryPoint` để trả JSON `401` cho API chưa login thay vì redirect `302` sang trang OAuth2 login HTML ([SecurityConfig.java#L151-L156](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/SecurityConfig.java#L151-L156)).

### 2.2 JWT, Refresh Token Rotation (RTR) & Password-Change Timestamp Revocation
- **Ký và xác thực Access Token** ([JwtTokenProvider.java#L38-L95](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/security/JwtTokenProvider.java#L38-L95)):
  - Thuật toán `HS512` (HMAC-SHA512), issuer `"historytalk-api"`, claim `"typ": "access"`, `"uid"`, `"role"`. Thời hạn mặc định **15 phút** (`900000 ms`, [application.properties#L43](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/resources/application.properties#L43)).
- **Live User Validation trong Filter** ([JwtAuthenticationFilter.java#L59-L113](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/security/JwtAuthenticationFilter.java#L59-L113)):
  1. Kiểm tra user có tồn tại, `deletedAt == null` và `accountStatus != DEACTIVATED`.
  2. **Kiểm tra `passwordChangedAt` ([JwtAuthenticationFilter.java#L135-L148](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/security/JwtAuthenticationFilter.java#L135-L148)):** Nếu `iat` của JWT nhỏ hơn `user.passwordChangedAt` (làm tròn về giây UTC), token bị từ chối ngay lập tức. Khi user đổi mật khẩu, `resetPassword` ([AuthServiceImpl.java#L264-L269](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/authentication/AuthServiceImpl.java#L264-L269)), `logoutAll` ([AuthServiceImpl.java#L399-L406](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/authentication/AuthServiceImpl.java#L399-L406)), hoặc bị khóa tài khoản ([AuthServiceImpl.java#L509-L514](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/authentication/AuthServiceImpl.java#L509-L514)), hệ thống cập nhật `passwordChangedAt` nên **mọi Access Token cũ vô hiệu tức thì mà không cần lưu blacklist in-memory dễ mất khi restart**.
  3. **Forced Password Change Gate (`mustChangePassword`):** Tài khoản do trường tạo/nhập CSV có `mustChangePassword = true`. Ở Filter ([JwtAuthenticationFilter.java#L101-L110](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/security/JwtAuthenticationFilter.java#L101-L110)), nếu user gọi bất kỳ API nào ngoài 4 path whitelist (`/api/v1/users/me`, `/api/v1/users/me/password`, `/api/v1/auth/logout`, `/api/v1/auth/logout-all`), BE chặn trả `403 PASSWORD_CHANGE_REQUIRED`. Trên FE, [ForcedPasswordChangeGuard.tsx#L12-L38](file:///d:/CAPSTONE_FE_SOURCECODE/src/components/auth/ForcedPasswordChangeGuard.tsx#L12-L38) khóa toàn bộ workspace và bật dialog bắt buộc đổi mật khẩu.
- **Refresh Token Rotation (RTR) & Reuse Detection ([RefreshTokenServiceImpl.java#L63-L136](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/authentication/RefreshTokenServiceImpl.java#L63-L136)):**
  - Refresh token sinh 64 bytes ngẫu nhiên qua `SecureRandom`, chỉ lưu **SHA-256 hash** trong DB cùng `familyId` (mỗi lần đăng nhập tạo 1 family mới, hạn 7 ngày).
  - Khi refresh, hàm `rotateRefreshToken` thực hiện **cập nhật nguyên tử (`markRevokedIfActive`)** dưới DB ([RefreshTokenServiceImpl.java#L102-L108](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/authentication/RefreshTokenServiceImpl.java#L102-L108)).
  - **Phát hiện đánh cắp token (Reuse Detection):** Nếu kẻ tấn công (hoặc race condition) dùng lại 1 refresh token đã bị `isRevoked = true`, hệ thống gọi `refreshTokenRepository.revokeFamily(familyId)` để **khai tử toàn bộ chuỗi phiên đăng nhập** đó (`noRollbackFor = UnauthorizedException.class` để đảm bảo lệnh revoke không bị rollback khi throw exception!).
- **Google OAuth2 & Email Verification:**
  - Google OAuth2 callback chạy qua [OAuth2AuthenticationSuccessHandler.java#L26-L47](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/security/oauth2/OAuth2AuthenticationSuccessHandler.java#L26-L47) tạo cặp JWT + RefreshToken và redirect về FE.
  - Đăng ký B2C thông thường yêu cầu xác thực email (token hash SHA-256) và chỉ gửi mail **sau khi DB transaction commit thành công** thông qua `TransactionSynchronizationManager.registerSynchronization(... afterCommit())` ([AuthServiceImpl.java#L340-L352](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/authentication/AuthServiceImpl.java#L340-L352)), tránh trường hợp DB rollback nhưng user vẫn nhận được email xác thực.

### 2.3 Two-Level B2B Multi-Tenant Guard (`SchoolSubscriptionGuardInterceptor`)
- Đăng ký tại [SchoolLifecycleWebMvcConfig.java#L16-L23](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/SchoolLifecycleWebMvcConfig.java#L16-L23) cho toàn bộ `/api/v1/**` (trừ `/api/v1/auth/**`, `/api/v1/admin/**`).
- Logic trong [SchoolSubscriptionGuardInterceptor.java#L58-L115](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/security/SchoolSubscriptionGuardInterceptor.java#L58-L115):
  1. **Mức 1 — Tài khoản cá nhân bị vô hiệu hóa:** `deletedAt != null || accountStatus == DEACTIVATED` → chặn mọi API với `403 ACCOUNT_DEACTIVATED`.
  2. **Mức 2 — Khóa toàn trường theo chu kỳ năm học (`01/09 – 31/05`):** Nếu user có role `SCHOOL_ADMIN`, `TEACHER`, `SCHOOL_STUDENT`:
     - Nếu `today.isAfter(subscriptionEndDate)` → tự động chuyển `school.status = EXPIRED` và ném `403 SCHOOL_SUBSCRIPTION_EXPIRED`.
     - Nếu `status` là `EXPIRED`, `SUSPENDED`, `INACTIVE` → ném `403 SCHOOL_SUBSCRIPTION_EXPIRED`.
     - Nếu `today.isBefore(subscriptionStartDate)` → ném `403 SCHOOL_SUBSCRIPTION_NOT_STARTED`.
     - **Ngoại lệ (Self-service exempt):** `SCHOOL_ADMIN` vẫn được gọi các endpoint xem thông tin trường, đổi mật khẩu và gia hạn gói (`/api/v1/school-admin/subscription/renew`, [SchoolSubscriptionGuardInterceptor.java#L36-L55](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/security/SchoolSubscriptionGuardInterceptor.java#L36-L55)).
  3. **Mức 3 — Hết token (0 tokens):** Không khóa toàn nền tảng! Học sinh/giáo viên vẫn làm Quiz, đọc Context, xem Assignment bình thường; chỉ AI Chat bị chặn ở `DailyTokenAllowanceService`.
- Trên FE: [auth.middleware.ts#L32-L105](file:///d:/CAPSTONE_FE_SOURCECODE/src/middlewares/auth.middleware.ts#L32-L105) điều hướng theo role cookie (`SYSTEM_ADMIN` → `/staff/admin`, `CONTENT_ADMIN` → `/staff`, `SCHOOL_ADMIN` → `/school`, `TEACHER`/`SCHOOL_STUDENT`/`CUSTOMER` → learning app), còn [school-lock-dialog.tsx#L28-L56](file:///d:/CAPSTONE_FE_SOURCECODE/src/components/school-lock-dialog.tsx#L28-L56) hiển thị modal khóa trường khi API trả mã lỗi trên.

---

## 3. Thiết kế Database & Tối ưu Hiệu năng (PostgreSQL + Flyway + JPA)

### 3.1 Schema Management & 64 Flyway Migrations
- Cấu hình tại [application.properties#L26-L37](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/resources/application.properties#L26-L37):
  - `spring.jpa.hibernate.ddl-auto=none` + `spring.flyway.enabled=true` + `spring.flyway.out-of-order=true`.
  - **Tổng 64 file migration** (`V1__seed_roles.sql` → `V37__...` và timestamped `V20261016140000__...` → `V20261130100100__drop_map_pin_pin_type.sql`) bao phủ toàn bộ 58 Entity Java (~32 bảng nghiệp vụ chính + bảng liên kết/vector):
    - Core Content & Chat: `V1`–`V9`, `V13`–`V15`, `V20`, `V22`–`V25`, `V20261105110000__vector_chunk_search.sql`, `V20261106100000__add_character_voice.sql`.
    - Payment & Gamification: `V10`–`V11`, `V18`, `V21`, `V26`, `V20261029120000`, `V20261115100000`, `V20261130100000__one_pending_tier_order_per_user.sql` (partial unique index chống 2 đơn PENDING trùng nhau).
    - Quiz & Map: `V4`, `V12`, `V27`–`V29`, `V34`–`V35`, `V20261031100000`, `V20261112100000`.
    - B2B SaaS & Lifecycle: `V30`–`V33`, `V36`–`V37`, `V20261016140000`, `V20261018150000`, `V20261020100000`, `V20261106150000`, `V20261112150000`.
    - Auth Security: `V17`, `V19`, `V20261027161500__add_refresh_tokens_and_security_enhancement.sql`, `V20261112150500`.

### 3.2 Selective OSIV Disable & HikariCP Pool Tuning (Điểm sáng kỹ thuật cực đắt!)
- Trong [application.properties#L59-L62](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/resources/application.properties#L59-L62):
  - `spring.datasource.hikari.maximum-pool-size=5` (giới hạn connection pool nhỏ để an toàn với Supabase PgBouncer/EC2 RAM).
  - `spring.jpa.open-in-view=false` mặc định, **nhưng** [ChatOpenInViewConfig.java#L18-L29](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/ChatOpenInViewConfig.java#L18-L29) bật lại `OpenEntityManagerInViewInterceptor` cho các API CRUD thường và **loại trừ (`/api/v1/chat/**`, `/api/v1/ai-authoring/**`)**.
  - *Tại sao làm vậy?* Một request AI Chat SSE hoặc AI Authoring có thể kéo dài từ vài giây tới hàng chục giây để chờ LLM stream. Nếu bật OSIV cho các endpoint này, Spring sẽ giữ 1 JDBC connection từ HikariCP suốt cả thời gian chờ LLM → chỉ cần 5 user chat cùng lúc là **cạn sạch Connection Pool (Connection Starvation)** khiến toàn hệ thống treo! Bằng cách loại trừ OSIV ở 2 nhóm path này, service chat tự mở transaction ngắn trước và sau khi gọi AI, giải phóng DB connection ngay lập tức trong lúc stream.
- **Batching & UTC Standardization:**
  - Hibernate batching (`default_batch_fetch_size=50`, `jdbc.batch_size=50`, `order_inserts=true`, `order_updates=true`, [application.properties#L22-L25](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/resources/application.properties#L22-L25)).
  - Toàn bộ timestamp chuẩn hóa UTC ở tầng Jackson và Hibernate (`spring.jackson.time-zone=UTC`, `hibernate.jdbc.time_zone=UTC`, [application.properties#L6-L8](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/resources/application.properties#L6-L8)).
- **Soft Delete (`deletedAt`):** Hầu hết entity dùng cờ `deletedAt` và lọc tường minh trong repository thay vì `@Where` toàn cục, giúp tách biệt rõ luồng Customer (`deletedAt IS NULL && isDraft = false`) và luồng System Trash / Restore.

---

## 4. Hệ thống Dashboards & Analytics (Phần Backend trực tiếp của Trần Quốc Dinh)

Toàn bộ các API thống kê và giám sát chia thành **2 Controller** (kèm tối ưu Projection để tránh N+1 query và tải cả Entity lớn):

### 4.1 System Admin Dashboard (`SystemDashboardController` & `SystemDashboardServiceImpl`)
- Endpoint gốc: `/api/v1/system-admin/dashboard/*`, khóa cứng bằng `@PreAuthorize("hasRole('SYSTEM_ADMIN')")` ([SystemDashboardController.java#L31-L37](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/dashboard/SystemDashboardController.java#L31-L37)), hỗ trợ phân tách `scope` (`ALL`, `B2C`/`GLOBAL`, `B2B`/`LOCAL`) và `granularity` (`day`, `week`, `month`, `year`, tối đa 180 ngày):
  - `GET /overview`: Thống kê user, role distribution, content, chat, top nhân vật global/local, status hệ thống ([SystemDashboardController.java#L41-L50](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/dashboard/SystemDashboardController.java#L41-L50)).
  - `GET /system-health`: Đọc trực tiếp từ Micrometer `MeterRegistry` (`jvm.memory.used`, `jvm.memory.max`, `http.server.requests` + đếm HTTP 5xx error) và Spring Actuator `HealthEndpoint` + `ManagementFactory.getRuntimeMXBean()` ([SystemDashboardServiceImpl.java#L380-L390](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/dashboard/SystemDashboardServiceImpl.java#L380-L390)).
  - `GET /tokens`: Tổng hợp `promptTokens`, `completionTokens`, `totalTokens`, remaining tokens theo tier, top token users ([SystemDashboardServiceImpl.java#L645-L729](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/dashboard/SystemDashboardServiceImpl.java#L645-L729)).
  - `GET /quiz`: Quiz inventory, sessions trend, completion rate, và **Top Wrong Questions** ([SystemDashboardServiceImpl.java#L556-L642](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/dashboard/SystemDashboardServiceImpl.java#L556-L642)).
  - `GET /users`, `/content`, `/chat-activity`, `/revenue`, `/payments`, `/tiers`.
  - FE tiêu thụ qua [admin.dashboard.service.ts#L269-L316](file:///d:/CAPSTONE_FE_SOURCECODE/src/services/admin.dashboard.service.ts#L269-L316).

### 4.2 Role-Based Dashboards & Drill-Down (`AnalyticsDashboardController` & `AnalyticsDashboardServiceImpl`)
Cung cấp 5 dashboard chuyên biệt theo vai trò ([AnalyticsDashboardController.java#L41-L211](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/dashboard/AnalyticsDashboardController.java#L41-L211)):
1. **School Admin (`/school-admin/dashboard` & sub-endpoints `/overview`, `/users`, `/content`, `/chat-activity`, `/quiz`, `/tokens`):** Theo dõi quy mô trường, tỷ lệ phân bổ Token Pool (`allocated` vs `unallocated`), mức tiêu thụ HS vs GV, top lớp dùng nhiều token nhất, assignment stats ([AnalyticsDashboardServiceImpl.java#L94-L208](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/dashboard/AnalyticsDashboardServiceImpl.java#L94-L208)).
2. **School Admin & Teacher Token Drill-Down:**
   - `/school-admin/analytics/classrooms` (phân trang danh sách lớp + filter năm học/khối/status, [AnalyticsDashboardServiceImpl.java#L1123-L1177](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/dashboard/AnalyticsDashboardServiceImpl.java#L1123-L1177)).
   - `/school-admin/analytics/classrooms/{classroomId}/students` (drill-down từng học sinh; kiểm tra quyền giáo viên chỉ được xem lớp mình phụ trách, [AnalyticsDashboardServiceImpl.java#L1181-L1195](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/dashboard/AnalyticsDashboardServiceImpl.java#L1181-L1195)).
3. **Teacher (`/teacher/dashboard/classrooms/{classId}` & `/classes-overview`):** Bảng điểm, chỉ số AI engagement (tổng tin nhắn AI, trung bình/HS), tỷ lệ nộp bài đúng hạn/trễ/chưa nộp ([AnalyticsDashboardServiceImpl.java#L780-L805](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/dashboard/AnalyticsDashboardServiceImpl.java#L780-L805)).
4. **Student (`/student/dashboard`):** Hạn mức token ngày (`baseDailyLimit + bonusToday - usedToday`, chặn trần bởi `schoolPool`), lịch sử quiz gần nhất ([AnalyticsDashboardServiceImpl.java#L809-L887](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/dashboard/AnalyticsDashboardServiceImpl.java#L809-L887)).
5. **Customer B2C (`/customer/dashboard`):** Gói tier hiện tại, token còn lại, phân bố thời đại lịch sử đã làm quiz (`eraDistribution`), top nhân vật hay chat, lịch sử thanh toán PayOS ([AnalyticsDashboardServiceImpl.java#L891-L967](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/dashboard/AnalyticsDashboardServiceImpl.java#L891-L967)).
6. **System Admin Comprehensive (`/admin/dashboard`):** Đọc JVM `Runtime` + `OperatingSystemMXBean.getCpuLoad()`, so sánh token pool B2B vs B2C, top 10 câu hỏi sai nhiều nhất trong 1 năm, tổng quan trường Active vs Expired ([AnalyticsDashboardServiceImpl.java#L971-L1062](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/dashboard/AnalyticsDashboardServiceImpl.java#L971-L1062)).

---

## 5. DevOps, CI/CD & Production Monitoring (Phần Hạ tầng của Trần Quốc Dinh)

### 5.1 CI/CD Pipeline với GitHub Actions (`deploy.yml`)
Luồng tự động trong [deploy.yml#L1-L78](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/.github/workflows/deploy.yml#L1-L78) chạy khi `push` vào `main`:
1. **Job `build` (`ubuntu-latest`):**
   - Dùng `docker/setup-buildx-action@v3` và đăng nhập **GitHub Container Registry (`ghcr.io`)** bằng `GHCR_USERNAME` & `MY_PAT`.
   - Build song song/tuần tự 2 Docker Image (`ghcr.io/dinhtqse/historytalk-java:latest` và `ghcr.io/dinhtqse/historytalk-ai:latest`) có **`cache-from/cache-to: type=gha,mode=max`** để tái sử dụng layer cache Maven/Python giữa các lần build.
2. **Job `deploy` (`needs: build`):**
   - SSH vào AWS EC2 qua `appleboy/ssh-action` (`SERVER_IP`, `SERVER_USER`, `SERVER_SSH_KEY`).
   - Đồng bộ sạch file cấu hình (`git fetch origin main && git reset --hard origin/main` — giữ nguyên `.env.*` untracked trên server), `docker compose -f docker-compose.prod.yml pull`, `up -d --force-recreate --remove-orphans`, reload Caddy không downtime (`docker exec historytalk-caddy caddy reload ...`), và dọn image cũ (`docker image prune -f`).

### 5.2 Docker Image & Production Hardening (`Dockerfile`, `docker-compose.prod.yml`, `Caddyfile`)
- **Java Multi-stage Dockerfile ([Dockerfile#L6-L61](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/Dockerfile#L6-L61)):**
  - **Stage 1 (`builder`):** `maven:3.9.8-eclipse-temurin-21-alpine`, copy `pom.xml` chạy `mvn dependency:go-offline` trước để cache dependencies rồi mới copy `src` build JAR.
  - **Stage 2 (`runtime`):** `eclipse-temurin:21.0.3_9-jre-alpine`, cài `tesseract-ocr` + `tesseract-ocr-data-vie` để chạy OCR tiếng Việt trong container, tạo user non-root `spring` (`USER spring`, bảo mật container), cấu hình JVM flags `-Xms256m -Xmx768m -XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0`.
- **Production Compose ([docker-compose.prod.yml#L33-L168](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/docker-compose.prod.yml#L33-L168)):**
  - **Resource Limits (trên EC2 `4 GB RAM`):** Java `1500M` / `2.0 CPU`, AI `1500M` / `1.0 CPU`, Prometheus `256M`, Grafana `256M` (kèm 4 GB Swap trên host OS để chống OOM).
  - **OCR Tuning trong Container:** `OMP_THREAD_LIMIT=1` và `TESSERACT_DPI=150` ([docker-compose.prod.yml#L47-L48](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/docker-compose.prod.yml#L47-L48)) để ngăn thư viện C++ `libtesseract` spawn nhiều thread OpenMP tranh CPU với worker pool của Java.
  - **Log Rotation & Healthchecks:** Mọi service dùng `json-file` (`max-size: "10m"`, `max-file: "3"`) tránh đầy ổ cứng 30 GB; Java check `/Historical-tell/actuator/health`, AI check `/health`.
- **Caddy Reverse Proxy ([Caddyfile#L1-L36](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Caddyfile#L1-L36)):**
  - Tự động cấp/gia hạn chứng chỉ HTTPS Let's Encrypt cho `historytalk.app`.
  - **`flush_interval -1`** và `response_header_timeout 600s` ([Caddyfile#L4-L10](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Caddyfile#L4-L10)): bắt buộc phải có để Caddy không buffer phản hồi SSE streaming Chat & Voice TTS, đẩy token về trình duyệt theo thời gian thực.
  - Truyền header `X-Forwarded-Proto https` kết hợp `server.forward-headers-strategy=native` ([application.properties#L85](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/resources/application.properties#L85)) để Google OAuth2 sinh đúng `https://historytalk.app/...` redirect URI thay vì `http://`.

### 5.3 Observability (Prometheus + Grafana)
- **Prometheus ([prometheus.prod.yml#L1-L20](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/monitoring/prometheus/prometheus.prod.yml#L1-L20)):** Scrape mỗi 15s từ `historytalk-java:8080/Historical-tell/actuator/prometheus` và `historytalk-ai:8001/metrics`, lưu TSDB retention 7 ngày.
- **Grafana:** Expose qua subpath `https://historytalk.app/grafana/` (`GF_SERVER_SERVE_FROM_SUB_PATH=true`, tắt anonymous access).

---

## 6. Trade-offs & Câu hỏi Phản biện Hội đồng

1. **Hỏi: *"Tại sao CORS đang để `allowedOriginPatterns("*")` trong `SecurityConfig.java`? Có rủi ro bảo mật không?"***
   - **Trả lời:** Trong [SecurityConfig.java#L195-L206](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/SecurityConfig.java#L195-L206), nhóm dùng `*` ở giai đoạn dev/preview Vercel nhiều domain để tránh gãy tích hợp; về mặt bảo mật chuẩn production, đây là một **technical debt cần siết lại** bằng danh sách origin tường minh (`https://historytalk.app`, domain Vercel cố định) qua biến môi trường. Tuy nhiên, API vẫn an toàn nhờ Bearer JWT trong header (không dùng cookie tự động gửi cho API cross-site nên miễn nhiễm với CSRF truyền thống).
2. **Hỏi: *"Vì sao dùng JWT mà user bị khóa hoặc đổi mật khẩu vẫn bị đá ra ngay lập tức?"***
   - **Trả lời:** Nhóm kết hợp 2 cơ chế: (1) `JwtAuthenticationFilter` đối chiếu `iat` của JWT với `user.passwordChangedAt` và trạng thái `deletedAt`/`accountStatus` trong DB; (2) `RefreshTokenServiceImpl` lưu SHA-256 hash theo `familyId` để hỗ trợ Rotate & Reuse Detection. Khi `logoutAll` hay `softDeleteUser`, chỉ cần cập nhật `passwordChangedAt` và `revokeAllUserTokens` là toàn bộ thiết bị bị vô hiệu hóa ngay, bền vững hơn in-memory blacklist.
3. **Hỏi: *"Nếu có 20 học sinh cùng chat AI SSE một lúc mà HikariCP chỉ có `maximum-pool-size=5` thì hệ thống có chết không?"***
   - **Trả lời:** Không chết nhờ [ChatOpenInViewConfig.java#L27](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/ChatOpenInViewConfig.java#L27) đã **loại trừ Open-In-View khỏi `/api/v1/chat/**` và `/api/v1/ai-authoring/**`**. JDBC connection chỉ bị mượn vài mili-giây để đọc context/trừ token trước khi gọi AI và lưu tin nhắn sau khi stream xong; suốt thời gian chờ LLM 10-30s, connection được trả về pool cho các request khác dùng.
4. **Hỏi: *"Tại sao trong `deploy.yml` có `-Dmaven.test.skip=true` ở Dockerfile? Làm sao đảm bảo chất lượng code trước khi deploy?"***
   - **Trả lời:** Docker build trong CD ưu tiên tốc độ đóng gói image trên runner miễn phí và giữ image sạch không cần chạy DB test trong container; test suite (`104` file test Java và `6` file pytest Python) được chạy ở bước PR/local verification trước khi merge vào `main`. Hướng cải tiến tiếp theo là tách thêm job `test` chạy `mvn test` + `pytest` làm gate bắt buộc trước job `build` trong `deploy.yml`.
