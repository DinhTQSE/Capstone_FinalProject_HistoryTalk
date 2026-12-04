# 04. WF-03: Grounded AI Roleplay Chat, Hybrid RAG, Voice TTS & Token Boost Ticket

> **Mục tiêu file này:** Giúp **Trần Quốc Dinh** làm chủ toàn bộ luồng AI Roleplay Chat từ FE → Caddy → Spring Boot → FastAPI → Supabase pgvector/LLM/Reranker, cách giải quyết bài toán **SSE Streaming + Hikari Connection Pool**, các kỹ thuật **chống AI Hallucination**, **TTS Voice Streaming**, và đặc biệt là **Bước 5 — Luồng Điều phối Token Boost 3 cấp** (*được Dinh demo trực tiếp xuyên suốt Màn 1 → Màn 4 của kịch bản 7 phút*).

---

## 1. Bức tranh Nghiệp vụ & Token Ticket State Machine

### 1.1 Hai chế độ Chat (`ChatSessionMode`)
- **`CHAT` (Phỏng vấn — WF-03):** Người học nhập vai trò chuyện tự do với nhân vật lịch sử (bằng text hoặc giọng nói `TEXT`/`VOICE`).
- **`EXAM` (Vấn đáp — liên thông WF-04):** Nhân vật lịch sử đóng vai giám khảo đặt câu hỏi từ tư liệu nguồn và chấm điểm (`CORRECT`, `PARTIAL`, `INCORRECT`).

### 1.2 State Machine của Token Boost Ticket (`TokenBoostRequestStatus`)
```mermaid
stateDiagram-v2
    [*] --> PENDING : "Hoc sinh xin them token (1 lan/ngay)"
    PENDING --> APPROVED : "Teacher duyet (tru tu han muc ngay cua Teacher)"
    PENDING --> REJECTED : "Teacher / School Admin tu choi (HS duoc gui lai)"
    PENDING --> PENDING_ADMIN : "Teacher ESCALATE vi het han muc"
    [*] --> PENDING_ADMIN : "Teacher tao ticket xin School Admin"
    PENDING_ADMIN --> APPROVED : "School Admin duyet tu Shared Pool truong"
    PENDING_ADMIN --> REJECTED : "School Admin tu choi"
```

---

## 2. Luồng End-to-End Streaming AI Roleplay Chat (Trỏ thẳng vào Code)

```mermaid
sequenceDiagram
    actor User as "Student / Customer"
    participant FE as "Next.js FE (chat.service.ts)"
    participant Caddy as "Caddy (flush_interval -1)"
    participant Java as "ChatController / MessageServiceImpl (OSIV OFF)"
    participant Py as "FastAPI (router.py / service.py)"
    participant DB as "PostgreSQL + Supabase pgvector"
    participant AI as "Ollama / External LLM + Reranker"

    User->>FE: "1. Gui tin nhan"
    FE->>Caddy: "POST /api/v1/chat/messages/stream"
    Caddy->>Java: "Proxy SSE"
    Java->>DB: "Short Tx 1 (TransactionTemplate.prepareTurn): Policy + Quota + Save UserMsg + Lay 4 msg gan nhat"
    Java->>Py: "POST /v1/ai/chat/stream (pre-fill characterData & contextData)"
    Py->>AI: "BGE-M3 embed cau hoi"
    Py->>DB: "RPC match_history_chunks(match_limit=10, filter_entity_ids)"
    Py->>AI: "/api/rerank -> top 3 (hoac 5 neu broad; fallback top 2 neu loi)"
    Py->>Py: "Nen anh thanh {{IMG_1}} + Build System/User Grounding Prompt"
    Py-->>Java: "SSE text chunks (giu lai ![... hoac {{ chua dong) -> metadata (tokens, quotes, verified suggestions)"
    Java-->>Caddy: "Forward SSE chunks ngay lap tuc"
    Caddy-->>FE: "Hien thi tung chu + Luot chat hoan tat"
    Java->>DB: "Short Tx 2 (finishTurn): Save AssistantMsg, quotes, suggestions, ChatTokenCharger.charge()"
    Java->>Py: "Async: generateTitle neu la tin nhan dau tien"
```

### Bước 1: Tạo Phiên Chat & Chống Lỗi Khởi tạo (`ChatSessionServiceImpl`)
- Endpoint: `POST /api/v1/chat/sessions` ([ChatController.java#L85-L94](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/chat/ChatController.java#L85-L94)).
- Trong [ChatSessionServiceImpl.java#L121-L220](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/chat/ChatSessionServiceImpl.java#L121-L220):
  - Kiểm tra token (`CUSTOMER` > 0), kiểm tra quyền xem nhân vật/bối cảnh & **School Isolation** (nếu nhân vật thuộc trường khác → báo `404` để không rò rỉ thông tin tenant, `L216-L219`).
  - Dùng `TransactionTemplate` tách riêng transaction lưu Session và transaction lưu Greeting: gọi `aiServiceClient.chat(...)` sinh lời chào; **nếu AI gặp lỗi, tự fallback về lời chào mặc định** (`L159-L170`) để không làm hỏng trải nghiệm tạo phiên chat.

### Bước 2: Chặn Ngôn từ, Kiểm tra Quota & Giao dịch Ngắn (`MessageServiceImpl` + `ChatOpenInViewConfig`)
- **Pre-check miễn phí (`POST /api/v1/chat/messages/check`):** Gọi [ChatContentPolicy.java#L41-L89](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/chat/ChatContentPolicy.java#L41-L89) — chuẩn hóa Unicode NFC, biến `!` thành `i`, ghép chữ cái bị tách khoảng trắng (như `"đ ị t"`, `"d.m"`), nhưng **giữ nguyên dấu tiếng Việt** và không chặn từ khóa lịch sử (`"giết"`, `"thảm sát"`).
- **Quản lý Connection Pool khi Stream ([ChatOpenInViewConfig.java#L27](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/ChatOpenInViewConfig.java#L27) + [MessageServiceImpl.java#L107-L304](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/chat/MessageServiceImpl.java#L107-L304)):**
  - Đường dẫn `/api/v1/chat/**` **tắt Open-In-View** để không giữ JDBC connection suốt thời gian stream.
  - `prepareTurn()` (`L308-L367`) chạy trong `TransactionTemplate`: check policy → khóa nếu session đã nộp làm Assignment → gọi `verifyUserTokenAndSubscriptionBeforeChat()` (`DailyTokenAllowanceServiceImpl.verifyAndPrepareDailyAllowance` với B2B) → lưu `userMessage` → chỉ lấy **`MAX_HISTORY_MESSAGES = 4`** tin nhắn gần nhất → **pre-fill `CharacterPayload` & `ContextPayload`** gửi thẳng sang Python để Python không cần callback ngược về Java.
  - Sau khi `TransactionTemplate` kết thúc, DB connection được trả ngay về HikariCP (`maximum-pool-size=5`).
  - Trong `CompletableFuture.runAsync`, Java forward từng SSE chunk từ Python sang FE. **Nếu stream lỗi hoặc rỗng**, Java gọi `discardUserMessage()` (`L263-L272`, `L417-L423`) xóa tin nhắn rác của user khỏi lịch sử.
  - Khi stream xong, `finishTurn()` (`L369-L394`) mở transaction ngắn thứ 2 để lưu `assistantMessage`, `suggestedQuestions`, `quotes`, và trừ token qua [ChatTokenCharger.java#L18-L31](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/chat/ChatTokenCharger.java#L18-L31) (`CUSTOMER` trừ thẳng `user.token`; `SCHOOL_STUDENT`/`TEACHER` trừ đồng thời vào `school.unallocatedTokenQuota` và `user.dailyTokensUsed`).
  - Cuối cùng `afterTurn()` (`L396-L415`) ghi nhận tiến độ Quest gamification (try-catch độc lập để không làm hỏng turn chat) và gọi bất đồng bộ `aiServiceClient.generateTitleAsync(...)` nếu là tin nhắn đầu tiên.

### Bước 3: RAG Retrieval, Reranker Fallback & Grounding Prompts ở Python AI (`service.py` + `prompt_builder.py`)
1. **RAG Retrieval & Reranker (`retrieve_history_context`, [service.py#L568-L612](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/chat/service.py#L568-L612)):**
   - Gom `entity_ids` gồm `characterId`, `contextId`, và các context/event liên quan (`L799-L811`).
   - Embed câu hỏi bằng `bge-m3` (`get_embedding_from_ollama` có 3 lần retry + exponential backoff). Nếu không kết nối được embedding server, ném `RagUnavailableError` (`HTTP 503`) thay vì để AI bịa câu trả lời thiếu tư liệu!
   - Gọi Supabase RPC `match_history_chunks` lấy `match_limit = 10` đoạn gần nhất.
   - Đẩy 10 đoạn sang `/api/rerank`. Nếu là câu hỏi tổng hợp (`_is_broad_question` nhận diện từ khóa `"tom tat"`, `"tong quan"`, `"dien bien"`, `"so sanh"`...) lấy `RAG_TOP_K_BROAD = 5` đoạn; câu hỏi cụ thể lấy `RAG_TOP_K = 3`.
   - **Graceful Fallback (`L604-L606`):** Nếu `/api/rerank` bị lỗi/timeout, tự động fallback lấy `texts[:2]` từ kết quả pgvector để chat không bị sập.
2. **Bảo vệ URL Ảnh & Chống Hallucination trong Stream ([service.py#L633-L681, L893-L944](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/chat/service.py#L633-L681)):**
   - `_compress_rag_images()` đổi URL dài từ Supabase thành placeholder `{{IMG_1}}`, `{{IMG_2}}`.
   - Khi LLM stream từng token, `pending_buffer` giữ lại phần đuôi nếu đang dở cú pháp `![...` hoặc `{{...`, rồi mới thay ngược lại bằng đường dẫn chuẩn `/historical-images/...` và **xóa mọi URL ảnh lạ do LLM tự bịa** (`Stripped hallucinated or unverified image URL`, `L676`).
3. **Prompt Engineering ([prompt_builder.py#L9-L25](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/prompting/prompt_builder.py#L9-L25) & `_build_final_user_content` [service.py#L684-L713](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/chat/service.py#L684-L713)):**
   - Ép xưng hô đúng `selfPronoun` / `addressPronoun` (vd: *"ta"* – *"ngươi"*), giới hạn tri thức theo `lifespan` của nhân vật, và đặt `[DỮ LIỆU THAM KHẢO]` ngay trong tin nhắn user cuối cùng ở temperature thấp `_REPLY_TEMPERATURE = 0.3` để mô hình bám sát tư liệu.
   - `_call_llm` ([service.py#L322-L339](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/chat/service.py#L322-L339)) tự phát hiện và retry 1 lần nếu LLM lỡ rò rỉ ký tự chữ Hán (`_contains_cjk`) vào hội thoại tiếng Việt.
4. **Xác thực Câu hỏi Gợi ý (`_generate_suggested_questions`, [service.py#L722-L779](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/chat/service.py#L722-L779)):**
   - Sinh 5 câu gợi ý rồi **chạy song song `_has_supporting_document` kiểm tra từng câu với pgvector + Reranker** để loại bỏ câu hỏi mà tài liệu không trả lời được.
5. **Dual LLM Provider & Token Scaling ([service.py#L160-L319](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/chat/service.py#L160-L319)):**
   - Hỗ trợ chuyển đổi giữa `ollama` và `external`/`google` (OpenAI-compatible) qua `settings.LLM_PROVIDER`, có `_adapt_external_request` tự hạ các tham số không được model hỗ trợ (`max_completion_tokens` → `max_tokens`), và tính `prompt_tokens // 10` (`_scale_prompt_tokens`) để người học không bị trừ oan toàn bộ system prompt & RAG chunks.

### Bước 4: Voice TTS Streaming (`CharacterSpeechServiceImpl` & `service.py`)
- Java endpoints: `POST /api/v1/chat/tts` và `POST /api/v1/chat/tts/stream` ([ChatController.java#L135-L168](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/chat/ChatController.java#L135-L168)).
- [CharacterSpeechServiceImpl.java#L36-L99](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/speech/CharacterSpeechServiceImpl.java#L36-L99) **không đặt `@Transactional`** (chỉ lookup voice của nhân vật trong tích tắc rồi stream), lọc bỏ Markdown ảnh/URL trước khi đọc (`sanitizeForSpeech`), và cache sẵn câu mẫu preview theo từng voice trong `ConcurrentHashMap`.
- Python AI ([service.py#L350-L449](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/chat/service.py#L350-L449)) gọi `VieNeu-TTS`, downsample PCM từ `48 kHz` xuống `24 kHz` bằng `_PcmDownsampler` (numpy) để giảm một nửa băng thông mạng mà vẫn giữ độ nét giọng nói; FE phát qua Web Audio `AudioContext` + `AnalyserNode` đồng bộ **lip-sync avatar 3D** ([useVoiceChatStream.ts#L33-L80](file:///d:/CAPSTONE_FE_SOURCECODE/src/features/chat/useVoiceChatStream.ts#L33-L80)).

### Bước 5: Luồng Điều phối Token Boost 3 Cấp (`TokenBoostRequestServiceImpl` — Demo Trực tiếp Màn 1 → Màn 4)
- **Controller:** [SchoolLifecycleAndTokenController.java#L115-L265](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/school/SchoolLifecycleAndTokenController.java#L115-L265).
- **3 điểm chạm thực tế trong kịch bản demo 7 phút + Pessimistic Lock (`findByIdForUpdate`):**
  1. **Màn 1 — Học sinh xin token (`createBoostRequest`, [TokenBoostRequestServiceImpl.java#L56-L105](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/school/token/TokenBoostRequestServiceImpl.java#L56-L105)):**
     - Học sinh xin ngay tại `/profile?tab=billing` hoặc trong phòng chat AI `/chat/[id]` (demo `500` token).
     - Hệ thống khóa dòng `User` bằng `findByIdForUpdate` (`L61`) để ép quy tắc `MSG38` (`L76`): **mỗi ngày UTC chỉ được 1 yêu cầu active** (chỉ khi bị `REJECTED` mới được gửi lại trong ngày), chặn spam double-click.
  2. **Màn 2 — Giáo viên xử lý & Tự xin thêm (`reviewBoostRequest` & `createTeacherAdminTicket`, `#L106-L164`, `#L310-L433`):**
     - Tại `/teaching/token-requests`, Giáo viên vừa thấy ticket của học sinh (`PENDING`) vừa thấy thẻ **`Hạn mức token của bạn hôm nay`**:
     - **Nhánh A (Cấp thẳng hoặc Chuyển lên):** Giáo viên có thể `APPROVE` trích thẳng từ hạn mức ngày của chính GV sang HS (`transferFromTeacherAllowanceToStudent`), hoặc bấm **`Chuyển lên`** (`ESCALATE`, `L393-L407`) đổi trạng thái sang `PENDING_ADMIN`.
     - **Nhánh B (Giáo viên tự xin School Admin):** Bấm **`Xin quản trị trường cấp thêm`** gọi `createTeacherAdminTicket` (`L106-L164`), demo `2.000` token → tạo ticket `requesterRole = TEACHER`, trạng thái `PENDING_ADMIN`.
  3. **Màn 3 & Màn 4 — School Admin duyệt & Học sinh nhận tức thì (`reviewBoostRequest`, [TokenBoostRequestServiceImpl.java#L310-L433](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/school/token/TokenBoostRequestServiceImpl.java#L310-L433)):**
     - Tại đầu trang `/school/tokens` (`Yêu cầu chờ duyệt`), School Admin lock row ticket qua `tokenBoostRequestRepository.findByIdForUpdate(requestId)` (`L318`) rồi duyệt cả ticket `500` của HS lẫn ticket `2.000` của GV (`APPROVED`).
     - Hệ thống **chặn duyệt vượt số token đã xin** (*thử gõ `600` cho yêu cầu `500` → báo lỗi*), cộng `dailyBonusTokens` cho HS/GV và kiểm tra trần quỹ chung `school.unallocatedTokenQuota`.
     - Cuối buổi demo, quay lại `/grades` của HS bấm `F5` thấy thẻ **`Token còn dùng hôm nay`** tăng ngay lên **`5.500`** (*`Hạn mức 5.500/ngày · gồm +500 thầy cô duyệt thêm`*).

---

## 3. Bộ Câu Hỏi Phản Biện Hội Đồng (WF-03)

1. **Hỏi: *"Tại sao Python AI đã có endpoint `/v1/ai/chat/stream` mà Frontend không gọi thẳng vào Python cho nhanh, lại phải đi vòng qua Java?"***
   - **Trả lời:** Vì 3 lý do kiến trúc và bảo mật: (1) Java nắm giữ JWT Auth, RBAC, `SchoolSubscriptionGuardInterceptor` và Token Quota — trong `Caddyfile`, cổng `8001` của Python hoàn toàn bị khóa khỏi Internet; (2) Java kiểm soát 2 giao dịch DB ngắn trước và sau stream (lưu lịch sử tin nhắn, tính phí token, cập nhật gamification); (3) Java pre-fill sẵn `CharacterPayload` và `ContextPayload` vào request sang Python để loại bỏ network callback ngược.
2. **Hỏi: *"Nhóm chống AI bịa chuyện lịch sử (Hallucination) bằng những kỹ thuật nào trong code?"***
   - **Trả lời:** Có 4 lớp trong `service.py` & `prompt_builder.py`: (1) Bắt buộc phải lấy được tư liệu RAG qua `bge-m3` + `match_history_chunks` + `/api/rerank` (nếu RAG server chết, trả `503 RagUnavailableError` thay vì chém gió); (2) Đặt `temperature = 0.3` và ép luật ngay trong tin nhắn user cuối cùng phải đáp *"Sử sách không ghi chép rõ"* nếu thiếu chi tiết; (3) Cơ chế `{{IMG_n}}` whitelist lọc bỏ mọi URL ảnh giả mạo do LLM tự sinh giữa lúc stream; (4) Mỗi câu hỏi gợi ý đều được xác thực ngược lại với pgvector + reranker.
3. **Hỏi: *"Nếu Giáo viên và School Admin cùng bấm duyệt 1 Token Boost Ticket hoặc học sinh double-click gửi 2 ticket cùng lúc thì có bị nhân đôi token không?"***
   - **Trả lời:** Không, vì `TokenBoostRequestServiceImpl` sử dụng **Pessimistic Locking (`SELECT ... FOR UPDATE`)** thông qua `userRepository.findByIdForUpdate()` khi tạo request và `tokenBoostRequestRepository.findByIdForUpdate()` khi duyệt ticket, kết hợp kiểm tra trạng thái hợp lệ (`PENDING` / `PENDING_ADMIN`) trước khi cấp `dailyBonusTokens`.
4. **Hỏi: *"Tại sao mỗi tin nhắn lại tính `prompt_tokens // 10` khi trừ người dùng?"***
   - **Trả lời:** Trong `_scale_prompt_tokens` (`service.py#L160-L162`), phần prompt gửi LLM chứa system prompt nhập vai dài và 3–5 đoạn tư liệu RAG (~1.500–3.000 tokens). Nếu trừ 100% prompt tokens, người học chỉ hỏi 1 câu ngắn 10 chữ đã mất hàng nghìn token. Chia 10 giúp chi phí phản ánh công bằng độ dài hội thoại mà vẫn chống được spam.
5. **Hỏi: *"Tại sao luồng Token Boost cho phép Giáo viên vừa đẩy yêu cầu học sinh lên School Admin, vừa tự xin thêm hạn mức cho chính mình?"***
   - **Trả lời:** Vì trong mô hình **Pure Shared Pool**, Giáo viên cũng bị giới hạn trần ngày (`defaultDailyTeacherQuota`, mặc định `5.000` token) và hạn mức này vừa dùng để soạn bài/chấm AI vừa dùng để trích cấp trực tiếp cho học sinh. Khi lớp đang ôn thi cao điểm, Giáo viên có quyền chủ động **đẩy ticket của HS lên School Admin (`ESCALATE`)** để giữ nguyên quota cá nhân, đồng thời gửi ticket riêng (`createTeacherAdminTicket` -> `PENDING_ADMIN`) xin tăng hạn mức ngày cho mình — đảm bảo cả thầy và trò đều được School Admin kiểm soát từ quỹ chung trường.
