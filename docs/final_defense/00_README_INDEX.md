# Sổ tay Bảo vệ Đồ án Tốt nghiệp — HistoryTalk (SWD392)

> **Thí sinh:** **Trần Quốc Dinh** (`Dinh`)  
> **Phạm vi trọng tâm sở hữu trực tiếp:** **WF-01** (School Onboarding, Classroom, CSV Import, Pure Shared Token Pool, Academic Lifecycle), **System & Analytics Dashboards**, và **DevOps / Production Infrastructure** (GitHub Actions CI/CD, Docker Compose, Caddy, Prometheus/Grafana) — đồng thời nắm vững toàn bộ kiến trúc **WF-02 → WF-06** để trả lời chéo trước hội đồng.  
> **Nguyên tắc biên soạn:** Mọi luồng xử lý, Pattern, hằng số và số dòng đều đối chiếu trực tiếp từ mã nguồn thực tế tại workspace (`history-talk-backend-Java`, `history-talk-backend-AI`, và `CAPSTONE_FE_SOURCECODE`).

---

## 1. Mục lục Bộ Sổ tay (9 Tài liệu)

| STT | Tài liệu | Nội dung chính | Mức độ ưu tiên |
|---|---|---|---|
| **00** | [00_README_INDEX.md](./00_README_INDEX.md) | Tổng quan, lộ trình ôn tập, Pitch 30 giây, ma trận 6 Workflow | Đọc đầu tiên |
| **01** | [01_ARCHITECTURE_SECURITY_DB_DEVOPS.md](./01_ARCHITECTURE_SECURITY_DB_DEVOPS.md) | Dual-Backend, Dual SecurityFilterChain, JWT + RTR (`familyId`), Guard Interceptor, OSIV/HikariCP=5, 64 Flyway, Dashboards, CI/CD & Caddy | Cực cao (Nền tảng + DevOps) |
| **02** | [02_WF01_SCHOOL_ONBOARDING_CLASSROOM_DEEPDIVE.md](./02_WF01_SCHOOL_ONBOARDING_CLASSROOM_DEEPDIVE.md) | **WF-01 (Sở hữu chính):** B2B Quote Calculator, School Provisioning, Classroom + `SmartClassCodeGenerator`, Strategy + Template CSV Import, Shared Pool + Lazy Reset, Academic Lifecycle | **Cực cao (Module chính)** |
| **03** | [03_WF02_CONTENT_OCR_RAG_INDEXING.md](./03_WF02_CONTENT_OCR_RAG_INDEXING.md) | **WF-02:** Global vs Local v3 self-publish & moderation, Cascade Soft-Delete & Restore, Hybrid PDF (`PdfTypeClassifier` + Tess4J `Semaphore` vs Vision AI) + SSE Heartbeat, RAG Chunking `bge-m3` | Cao (Cross-answer) |
| **04** | [04_WF03_AI_ROLEPLAY_CHAT_AND_TOKEN_BOOST.md](./04_WF03_AI_ROLEPLAY_CHAT_AND_TOKEN_BOOST.md) | **WF-03:** Roleplay Chat SSE, Dual Short `TransactionTemplate` + Rollback, pgvector + Rerank, `{{IMG_n}}` Anti-Hallucination Buffer, Voice PCM 48k→24kHz, Token Boost Pessimistic Lock | Cao (Cross-answer) |
| **05** | [05_WF04_ASSIGNMENT_QUIZ_GRADEBOOK.md](./05_WF04_ASSIGNMENT_QUIZ_GRADEBOOK.md) | **WF-04:** Assignment lifecycle + Deadline auto-revert, Anti-cheat Quiz (`sanitizeQuestionDataForLearner`, 60s grace), CSV Parser Strategy, AI Exam Guardrails, Gradebook Analytics | Trung bình–Cao |
| **06** | [06_WF05_PAYOS_SUBSCRIPTION_GAMIFICATION.md](./06_WF05_PAYOS_SUBSCRIPTION_GAMIFICATION.md) | **WF-05:** PayOS Checkout, Partial Unique Index, Webhook HMAC-SHA256 + `FOR UPDATE`, Idempotent Fulfillment + Reconciliation Scheduler, Pro-rata Upgrade Calculator, Gamification Streaks/Quests | Cao (Giao dịch tiền tệ) |
| **07** | [07_WF06_HISTORICAL_BATTLE_MAP.md](./07_WF06_HISTORICAL_BATTLE_MAP.md) | **WF-06:** MapFocus ordering, Role-aware MapPin (`404` anti-IDOR), Supabase Map Image Upload, AI Authoring (`202 + jobId`, Era `<1900/<1400` rules, Vision Locate Anchors), Practice F1 Scoring (`8%` tolerance) | Trung bình–Cao |
| **08** | [08_DEFENSE_QA_BANK_AND_CODE_WALKTHROUGH.md](./08_DEFENSE_QA_BANK_AND_CODE_WALKTHROUGH.md) | **48 câu Hỏi–Đáp Hội đồng** theo 5 Track + **Bảng "Mở Code Trong 5 Giây"** để demo trực tiếp trên IDE | **Đọc sát giờ thi** |

---

## 2. Script Tự giới thiệu 30 Giây cho Trần Quốc Dinh

> *"Kính thưa Hội đồng, em là **Trần Quốc Dinh**. Trong dự án **HistoryTalk** — nền tảng học lịch sử tương tác kết hợp AI đa tác nhân theo mô hình SaaS B2B2C — hệ thống được xây dựng trên kiến trúc **Dual-Backend**: Java Spring Boot 3.2 phụ trách nghiệp vụ cốt lõi, phân quyền đa trường, giao dịch PayOS và điều phối hệ thống; tách biệt với Python FastAPI chuyên trách RAG (`bge-m3` + `pgvector`), Hybrid OCR/PDF và sinh kịch bản AI.*
>
> *Trong nhóm, em trực tiếp thiết kế và triển khai **WF-01 (B2B School Onboarding, Classroom, Strategy CSV Import, Pure Shared Token Pool và Vòng đời Năm học)**, hệ thống **System & Analytics Dashboards**, cùng toàn bộ hạ tầng **DevOps CI/CD** (GitHub Actions build đẩy lên GHCR, Docker Compose tối ưu RAM/CPU cho EC2 `c6a.large`, Caddy reverse proxy hỗ trợ SSE, và Prometheus/Grafana). Hôm nay em sẵn sàng trình bày chi tiết các module mình phụ trách cũng như kiến trúc liên kết toàn bộ 6 workflow của hệ thống."*

---

## 3. Ma trận Tổng hợp 6 Workflow & Kỹ thuật Cốt lõi

```mermaid
flowchart TB
    WF1["WF-01: B2B School & SaaS Pool"] -->|"School + Classroom + Quota"| WF2["WF-02: Local Content & Hybrid RAG"]
    WF2 -->|"Published Context + Indexed Chunks"| WF3["WF-03: AI Roleplay Chat & Voice"]
    WF2 -->|"Context + Quiz Bank"| WF4["WF-04: Assignment, Exam & Gradebook"]
    WF2 -->|"Context + Map Pins/Focus"| WF6["WF-06: Battle Map & AI Authoring"]
    WF1 -->|"Pool exhausted / Quota check"| WF5["WF-05: PayOS Billing & Gamification"]
    WF3 -->|"Token Boost / Daily Allowance"| WF1
    WF5 -->|"School Token Topup / B2C Tier"| WF3
```

| WF | Luồng nghiệp vụ | Java Entrypoints | Python AI / FE Điểm nhấn | Patterns / Kỹ thuật ăn điểm |
|---|---|---|---|---|
| **WF-01** | Quote → School → Classroom → CSV Import → Token Pool → Academic Lifecycle | `B2bQuoteController`, `AdminSchoolController`, `SchoolAdmin*Controller`, `ClassroomController` | FE: `student-import.ts`, `school-pool.ts`, `SchoolSubscriptionGuardInterceptor` | **Strategy + Template Method** (CSV), **Pure Shared Pool + Lazy Daily Reset**, Pessimistic Lock, `SmartClassCodeGenerator` |
| **WF-02** | Global/Local Content → Review → Hybrid PDF OCR → RAG Vector Indexing | `TeacherLocalContentController`, `SchoolAdminLocalContentController`, `PdfExtractionController` | Python `_semantic_chunking` (`bge-m3`), FE `local-content.service.ts` | **Factory (`DocumentProcessorFactory`)**, **Hybrid PDF Classifier**, Bounded Tess4J `Semaphore`, **SSE + 15s Heartbeat**, Cascade Soft-Delete/Restore |
| **WF-03** | Roleplay Chat SSE → RAG/Rerank → Voice 3D → Token Boost | `ChatController`, `MessageServiceImpl`, `CharacterSpeechServiceImpl`, `TokenBoostRequestServiceImpl` | Python `chat/service.py`, `prompt_builder.py`, FE `useVoiceChatStream.ts` | **OSIV Disable + Dual Short `TransactionTemplate`**, `{{IMG_n}}` Stream Tag Buffer, CJK Retry, Voice 48k→24kHz PCM, `FOR UPDATE` Boost Grant |
| **WF-04** | Teacher Assignment → Anti-cheat Quiz → AI Exam → Gradebook | `TeacherAssignmentController`, `StudentAssignmentController`, `QuizController` | Python `exam_service.py`, `QuestionCsvParserStrategy`, `QuestionDataValidator` | Eager `NOT_STARTED` + Deadline Revert, `sanitizeQuestionDataForLearner`, 60s Grace Period, Prompt-Injection Guard (`temp=0.1`) |
| **WF-05** | Tier/Topup Checkout → PayOS Webhook → Reconciliation → Gamification | `PaymentController`, `PayOSWebhookController`, `GamificationController` | `TierUpgradeCalculator`, `PaymentFulfillmentReconciliationScheduler` | **Partial Unique Index** DB, Webhook HMAC-SHA256 + Pessimistic Lock, **2-Layer Idempotency**, **Pro-rata Calculator** |
| **WF-06** | MapFocus → Role-Aware MapPin → Map Image → AI Plan/Vision → Practice | `MapFocusController`, `MapPinController`, `MapImageUploadController`, `AiAuthoringController` | Python `authoring/router.py`, `battle_map.py`, `jobs.py`, FE `battle-map-scoring.ts` | Role-Aware Dispatch + `404` Anti-IDOR, Async Job `202 + jobId`, **Era Rules (`<1900/<1400`)**, **F1 Polyline Resample (`8%`)** |

---

## 4. Lộ trình Ôn tập Theo Thời gian Còn lại

### Lộ trình 1: Cấp tốc (90–120 phút trước giờ bảo vệ)
1. **30 phút:** Đọc kỹ [02_WF01_SCHOOL_ONBOARDING_CLASSROOM_DEEPDIVE.md](./02_WF01_SCHOOL_ONBOARDING_CLASSROOM_DEEPDIVE.md) — nắm lòng B2B Quote, Strategy CSV Import, Pure Shared Pool + Lazy Reset, Lifecycle 20% rollover.
2. **30 phút:** Đọc [01_ARCHITECTURE_SECURITY_DB_DEVOPS.md](./01_ARCHITECTURE_SECURITY_DB_DEVOPS.md) — nắm Dual SecurityFilterChain, RTR Reuse Detection (`familyId`), `ChatOpenInViewConfig` (OSIV off + HikariCP=5), Dashboards & CI/CD `deploy.yml` / `docker-compose.prod.yml`.
3. **40 phút:** Đọc toàn bộ [08_DEFENSE_QA_BANK_AND_CODE_WALKTHROUGH.md](./08_DEFENSE_QA_BANK_AND_CODE_WALKTHROUGH.md) — luyện phản xạ 48 câu hỏi và nhớ vị trí các file trong bảng **"Mở Code Trong 5 Giây"**.

### Lộ trình 2: Chuyên sâu Toàn diện (1 ngày)
- Học lần lượt từ `01` → `07`, mỗi file mở song song 2–3 file code trọng tâm theo các link `file:///` để thuộc vị trí class và cách dữ liệu chạy giữa **FE → Java → Python → PostgreSQL/Supabase**.
- Sau khi đọc xong, quay lại chat và nói **"Bắt đầu Mock Defense"** để mô phỏng buổi hỏi–đáp trực tiếp với hội đồng.
