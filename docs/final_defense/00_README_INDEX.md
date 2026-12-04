# Sổ tay Bảo vệ Đồ án Tốt nghiệp — HistoryTalk (SWD392)

> **Thí sinh:** **Trần Quốc Dinh** (`Dinh`)  
> **Demo trực tiếp trước Hội đồng (Chặng 5 — Chốt hạ, 7 phút):** **Đánh giá học tập 4 tầng** (Học sinh `/grades` → Giáo viên `/teaching` & `/teaching/assignments/[id]` → Nhà trường `/school` → Toàn hệ thống `/staff/admin`), **Điều phối Token 3 cấp** (HS xin `500` → GV đẩy lên + GV tự xin `2.000` → School Admin duyệt cả 2 & chỉnh hạn mức ngày HS/GV), và **Thanh toán PayOS & Đối soát** (`/school/tokens` nạp `100.000` token / `15.000đ` → `/staff/admin/payment/history` → HS `F5` nhận `+500`).  
> **Phạm vi kỹ thuật sở hữu trực tiếp:** **4-Tier Learning Analytics & System Dashboards**, **WF-01 (B2B School Onboarding, Classroom, Strategy+Template CSV Import, Pure Shared Pool, Daily Token Policy HS/GV, 3-Tier Token Boost, Academic Lifecycle — sẵn sàng mở ở Phụ lục Q&A)**, và **DevOps / Production Infrastructure** (GitHub Actions CI/CD, Docker Compose, Caddy, Prometheus/Grafana) — đồng thời nắm vững toàn bộ kiến trúc **WF-02 → WF-06** để trả lời chéo trước hội đồng.  
> **Nguyên tắc biên soạn:** Mọi luồng xử lý, Pattern, hằng số và số dòng đều đối chiếu trực tiếp từ mã nguồn thực tế tại workspace (`history-talk-backend-Java`, `history-talk-backend-AI`, và `CAPSTONE_FE_SOURCECODE`) và đồng bộ 100% với [`WF1_DEFENSE_DEMO_SCRIPT.md`](../wf1_defense/WF1_DEFENSE_DEMO_SCRIPT.md).

---

## 1. Mục lục Bộ Sổ tay (9 Tài liệu)

| STT | Tài liệu | Nội dung chính | Mức độ ưu tiên |
|---|---|---|---|
| **00** | [00_README_INDEX.md](./00_README_INDEX.md) | Tổng quan, Bản đồ Demo 7 phút (4 màn), Pitch 30 giây, ma trận 6 Workflow | Đọc đầu tiên |
| **01** | [01_ARCHITECTURE_SECURITY_DB_DEVOPS.md](./01_ARCHITECTURE_SECURITY_DB_DEVOPS.md) | Dual-Backend, Dual SecurityFilterChain, JWT + RTR (`familyId`), Guard Interceptor, OSIV/HikariCP=5, **68 Flyway**, **4-Tier Learning Analytics & System Dashboards**, CI/CD & Caddy | **Cực cao (Analytics + Nền tảng + DevOps)** |
| **02** | [02_WF01_SCHOOL_ONBOARDING_CLASSROOM_DEEPDIVE.md](./02_WF01_SCHOOL_ONBOARDING_CLASSROOM_DEEPDIVE.md) | **WF-01 (Sở hữu chính — Live Token Policy/Pool + Backup B2B Setup):** Pure Shared Pool + Lazy Reset, Daily Policy HS/GV (`PUT /token-policy`), B2B Quote, School Provisioning, Classroom + `SmartClassCodeGenerator`, Strategy+Template CSV Import, Academic Rollover | **Cực cao (Module chính)** |
| **03** | [03_WF02_CONTENT_OCR_RAG_INDEXING.md](./03_WF02_CONTENT_OCR_RAG_INDEXING.md) | **WF-02:** Global vs Local v3 self-publish & moderation, Cascade Soft-Delete & Restore, Hybrid PDF (`PdfTypeClassifier` + Tess4J `Semaphore` vs Vision AI) + SSE Heartbeat, RAG Chunking `bge-m3` | Cao (Cross-answer) |
| **04** | [04_WF03_AI_ROLEPLAY_CHAT_AND_TOKEN_BOOST.md](./04_WF03_AI_ROLEPLAY_CHAT_AND_TOKEN_BOOST.md) | **WF-03:** Roleplay Chat SSE, Dual Short `TransactionTemplate`, pgvector + Rerank, `{{IMG_n}}` Buffer, Voice PCM 48k→24kHz, **Token Boost 3 cấp (HS xin + GV đẩy lên + GV tự xin + School Admin duyệt + `FOR UPDATE`)** | **Cực cao (Demo Màn 1–4)** |
| **05** | [05_WF04_ASSIGNMENT_QUIZ_GRADEBOOK.md](./05_WF04_ASSIGNMENT_QUIZ_GRADEBOOK.md) | **WF-04:** Assignment lifecycle + Deadline revert, Anti-cheat Quiz (60s grace), AI Exam Guardrails, **Student `/grades` & Teacher `/teaching` (`Câu hỏi lớp hay sai nhất`)** | **Cực cao (Demo Màn 1–2)** |
| **06** | [06_WF05_PAYOS_SUBSCRIPTION_GAMIFICATION.md](./06_WF05_PAYOS_SUBSCRIPTION_GAMIFICATION.md) | **WF-05:** PayOS Checkout (**B2B Top-Up `100.000` token / `15.000đ`** + B2C Tier), Partial Unique Index, Webhook HMAC-SHA256 + `FOR UPDATE`, Idempotent Fulfillment + Reconciliation Scheduler, Pro-rata Upgrade, Gamification | **Cực cao (Demo Màn 3–4)** |
| **07** | [07_WF06_HISTORICAL_BATTLE_MAP.md](./07_WF06_HISTORICAL_BATTLE_MAP.md) | **WF-06:** MapFocus ordering, Role-aware MapPin (`404` anti-IDOR), Supabase Map Image Upload, AI Authoring (`202 + jobId`, Era `<1900/<1400` rules, Vision Locate Anchors), Practice F1 Scoring (`8%` tolerance) | Trung bình–Cao |
| **08** | [08_DEFENSE_QA_BANK_AND_CODE_WALKTHROUGH.md](./08_DEFENSE_QA_BANK_AND_CODE_WALKTHROUGH.md) | **54 câu Hỏi–Đáp Hội đồng** theo 6 Track + **Bảng "Mở Code Trong 5 Giây"** để demo/chứng minh trực tiếp trên IDE | **Đọc sát giờ thi** |

---

## 2. Script Tự giới thiệu 30 Giây cho Trần Quốc Dinh

> *"Kính thưa Hội đồng, em là **Trần Quốc Dinh**. Tiếp nối phần giảng dạy, làm bài và tương tác AI của các thành viên trước, trong dự án **HistoryTalk**, em trực tiếp phụ trách toàn bộ phân hệ **B2B School SaaS (WF-01)**, hệ thống **Đánh giá học tập & Analytics 4 tầng**, cơ chế **Điều phối Token 3 cấp & Thanh toán PayOS**, cùng toàn bộ hạ tầng **DevOps CI/CD** (GitHub Actions, Docker Compose tối ưu RAM trên EC2, Caddy SSE reverse proxy và Prometheus/Grafana).*
>
> *Trong 7 phút demo hôm nay, theo góp ý tập trung thẳng vào giá trị học tập và quản trị, em xin trình bày chu trình khép kín qua 4 góc nhìn: từ **Học sinh** xem bảng điểm và xin thêm token, **Giáo viên** theo dõi sổ điểm lớp cùng câu hỏi hay sai nhất và đẩy yêu cầu/xin thêm token, **Nhà trường** đánh giá thi đua liên lớp, khen thưởng–nhắc nhở học sinh, duyệt token & nạp quỹ PayOS, cho tới **System Admin** đối soát toàn sàn và xác nhận token cộng tức thì cho học sinh. Phần **B2B Onboarding, Bulk CSV Import & Academic Rollover** em đã xây dựng hoàn chỉnh và sẵn sàng trình bày ngay nếu Hội đồng đặt câu hỏi."*

---

## 2.5. Bản đồ Kịch bản Demo 7 Phút (Chặng 5 — 4 Màn Khép Kín)

> Kịch bản chi tiết từng cú click và bộ dữ liệu chuẩn (`THPT Chuyên Bảo Vệ 2026`, mã `BV2-HCM`, dự phòng `@baove26b.edu.vn`) xem tại [`WF1_DEFENSE_DEMO_SCRIPT.md`](../wf1_defense/WF1_DEFENSE_DEMO_SCRIPT.md).

| Màn | Thời lượng | Vai trò & Tài khoản Production (`BV2-HCM`) | Màn hình & Thao tác trọng tâm |
|---|---|---|---|
| **Màn 1** | `0:00 – 1:45` | **Học sinh `BV001`** (`bv001@baove26.edu.vn` / `123456789`) | `/grades` (3 KPI `3,5`, `3/3`, `2/3`; Quiz TB `40.0%`; `Token còn dùng hôm nay` `5.000`) → `/profile?tab=billing` gửi yêu cầu xin **`500`** token (`MSG38` chống spam 1 lần/ngày UTC). |
| **Màn 2** | `1:45 – 3:25` | **Giáo viên `GVCN 10A1`** (`gv.lan.tap1@tapdemo01.edu.vn` / `123456789`) | `/teaching/assignments/[id]` & `/teaching` (KPI lớp `10A1`, `Câu hỏi lớp hay sai nhất`, nút `Sửa / gia hạn`, `Đóng bài`, `Hủy bài`) → `/teaching/token-requests`: bấm **`Chuyển lên`** ticket `500` của `BV001` (`PENDING_ADMIN`) + tự bấm **`Xin quản trị trường cấp thêm`** **`2.000`** token (`PENDING_ADMIN`). |
| **Màn 3** | `3:25 – 5:25` | **School Admin** (`admin.bv26@baove26.edu.vn` / `12345678`) | `/school` (Quỹ `1.016.747.684 / 1.016.750.000`, `Thi đua học tập & sử dụng AI giữa các lớp`, `Học sinh chăm chỉ nhất` & `Cần nhắc nhở`, `Mức độ sử dụng toàn trường`) → `/school/tokens`: duyệt cả **2 ticket** (`500` HS + `2.000` GV, minh họa chặn duyệt vượt `600`), chỉ khối chỉnh **Hạn mức ngày HS & GV**, tạo đơn PayOS **`100.000` token (`15.000đ`)**. |
| **Màn 4** | `5:25 – 7:00` | **System Admin** (`systemadmin@historytalk.com` / `123456789`) → **Profile HS `F5`** | `/staff/admin` (Filter `ALL / B2C / B2B`, thanh `Sức khỏe máy chủ`, `Quiz Đang Hot` & `Câu hỏi hay sai nhất`, `Nhân vật Hot nhất`, `Doanh thu & Quỹ token B2B`) → `/staff/admin/payment/history` (chỉ dòng nạp quỹ `15.000 ₫` `UTC+7`) → quay lại Profile HS `/grades` bấm **`F5`** thấy **`5.500`** (*`gồm +500 thầy cô duyệt thêm`*). |
| **Phụ lục Q&A** | Khi hỏi | **System Admin + School Admin** | B2B Quote `/for-schools` (`800` HS / `20` GV), Tạo trường tự sinh mã + `mustChangePassword`, Guard lệch khối (`10A3` vào Khối 12), Import CSV `30` HS (`DS-01a`) & sửa lỗi inline (`DS-01b`), Rollover 20% cuối năm học. |

---

## 3. Ma trận Tổng hợp 6 Workflow & Kỹ thuật Cốt lõi

```mermaid
flowchart TB
    WF1["WF-01: B2B School & SaaS Pool / Policy"] -->|"School + Classroom + Daily Quota"| WF2["WF-02: Local Content & Hybrid RAG"]
    WF2 -->|"Published Context + Indexed Chunks"| WF3["WF-03: AI Roleplay Chat & Voice"]
    WF2 -->|"Context + Quiz Bank"| WF4["WF-04: Assignment, Exam & Gradebook"]
    WF2 -->|"Context + Map Pins/Focus"| WF6["WF-06: Battle Map & AI Authoring"]
    WF1 -->|"3-Tier Token Boost / Top-up Check"| WF5["WF-05: PayOS Billing & Reconciliation"]
    WF3 -->|"HS Request + GV Escalate/Self-Request"| WF1
    WF5 -->|"School Token Topup / B2C Tier"| WF3
    WF4 -->|"Grades, Top Wrong Qs, Inter-Class Competition"| AN["4-Tier Learning Analytics"]
```

| WF | Luồng nghiệp vụ | Java Entrypoints | Python AI / FE Điểm nhấn | Patterns / Kỹ thuật ăn điểm |
|---|---|---|---|---|
| **WF-01 + Analytics** | Analytics 4 tầng, Daily Quota HS/GV, Quote → School → Classroom → CSV Import → Rollover | `AnalyticsDashboardController`, `SystemDashboardController`, `SchoolLifecycleAndTokenController`, `B2bQuoteController`, `ClassroomController` | FE: `app/school/_components/token-usage.tsx`, `student-recognition.tsx`, `token-policy.tsx`, `student-import.ts` | **4-Tier Analytics Separation**, **Pure Shared Pool + Lazy Reset**, **Strategy + Template Method** (CSV), `SmartClassCodeGenerator`, Guard Interceptor |
| **WF-02** | Global/Local Content → Review → Hybrid PDF OCR → RAG Vector Indexing | `TeacherLocalContentController`, `SchoolAdminLocalContentController`, `PdfExtractionController` | Python `_semantic_chunking` (`bge-m3`), FE `local-content.service.ts` | **Factory (`DocumentProcessorFactory`)**, **Hybrid PDF Classifier**, Bounded Tess4J `Semaphore`, **SSE + 15s Heartbeat**, Cascade Soft-Delete/Restore |
| **WF-03** | Roleplay Chat SSE → RAG/Rerank → Voice 3D → **3-Tier Token Boost** | `ChatController`, `MessageServiceImpl`, `CharacterSpeechServiceImpl`, `TokenBoostRequestServiceImpl` | Python `chat/service.py`, `prompt_builder.py`, FE `useVoiceChatStream.ts` | **OSIV Disable + Dual Short `TransactionTemplate`**, `{{IMG_n}}` Tag Buffer, CJK Retry, Voice 48k→24kHz PCM, **`FOR UPDATE` Boost Grant & Escalation** |
| **WF-04** | Teacher Assignment → Anti-cheat Quiz → AI Exam → Gradebook & `Top Wrong Qs` | `TeacherAssignmentController`, `StudentAssignmentController`, `QuizController` | Python `exam_service.py`, `QuestionCsvParserStrategy`, FE `teacher-classroom-analytics.tsx`, `grades/page.tsx` | Eager `NOT_STARTED` + Deadline Revert, `sanitizeQuestionDataForLearner`, 60s Grace Period, Prompt-Injection Guard (`temp=0.1`), Scoped Wrong-Q Projection |
| **WF-05** | Tier/Topup Checkout → PayOS Webhook → Reconciliation → Gamification | `PaymentController`, `SchoolAdminTokenPurchaseController`, `PayOSWebhookController`, `GamificationController` | `TierUpgradeCalculator`, `PaymentFulfillmentReconciliationScheduler` | **Partial Unique Index** DB, Webhook HMAC-SHA256 + Pessimistic Lock, **2-Layer Idempotency**, **Pro-rata Calculator** |
| **WF-06** | MapFocus → Role-Aware MapPin → Map Image → AI Plan/Vision → Practice | `MapFocusController`, `MapPinController`, `MapImageUploadController`, `AiAuthoringController` | Python `authoring/router.py`, `battle_map.py`, `jobs.py`, FE `battle-map-scoring.ts` | Role-Aware Dispatch + `404` Anti-IDOR, Async Job `202 + jobId`, **Era Rules (`<1900/<1400`)**, **F1 Polyline Resample (`8%`)** |

---

## 4. Lộ trình Ôn tập Theo Thời gian Còn lại

### Lộ trình 1: Cấp tốc (90–120 phút trước giờ bảo vệ)
1. **30 phút:** Thuộc làu 4 màn demo 7 phút tại [`WF1_DEFENSE_DEMO_SCRIPT.md`](../wf1_defense/WF1_DEFENSE_DEMO_SCRIPT.md) + đối chiếu phần **4-Tier Learning Analytics** trong [01_ARCHITECTURE_SECURITY_DB_DEVOPS.md](./01_ARCHITECTURE_SECURITY_DB_DEVOPS.md) (biết rõ tầng nào hiển thị gì và tại sao bỏ Quiz TB ở `/school`).
2. **30 phút:** Đọc kỹ phần **Token Boost 3 cấp** trong [04_WF03_AI_ROLEPLAY_CHAT_AND_TOKEN_BOOST.md](./04_WF03_AI_ROLEPLAY_CHAT_AND_TOKEN_BOOST.md), **B2B PayOS Top-Up** trong [06_WF05_PAYOS_SUBSCRIPTION_GAMIFICATION.md](./06_WF05_PAYOS_SUBSCRIPTION_GAMIFICATION.md) và **Daily Token Policy HS/GV + Phụ lục B2B Onboarding/CSV** trong [02_WF01_SCHOOL_ONBOARDING_CLASSROOM_DEEPDIVE.md](./02_WF01_SCHOOL_ONBOARDING_CLASSROOM_DEEPDIVE.md).
3. **40 phút:** Đọc toàn bộ [08_DEFENSE_QA_BANK_AND_CODE_WALKTHROUGH.md](./08_DEFENSE_QA_BANK_AND_CODE_WALKTHROUGH.md) — luyện phản xạ **54 câu hỏi** (đặc biệt Track 2 & Track 6 Q49–Q54) và nhớ vị trí các file trong bảng **"Mở Code Trong 5 Giây"**.

### Lộ trình 2: Chuyên sâu Toàn diện (1 ngày)
- Học lần lượt từ `01` → `07`, mỗi file mở song song 2–3 file code trọng tâm theo các link `file:///` để thuộc vị trí class và cách dữ liệu chạy giữa **FE → Java → Python → PostgreSQL/Supabase**.
- Chạy nháp trọn vẹn vòng demo 4 màn trên `https://historytalk.online` với 3 Chrome Profile (`BV2-HCM`) và chuẩn bị sẵn [`WF1_BANG_COPY_1_CHAM.html`](../wf1_defense/WF1_BANG_COPY_1_CHAM.html) để chuyển sang Phụ lục A ngay khi Hội đồng hỏi.
