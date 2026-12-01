# 03. WF-02: Global & Local Content Management, Hybrid OCR & Async RAG Indexing

> **Mục tiêu file này:** Giúp **Trần Quốc Dinh** nắm chắc luồng quản lý nội dung lịch sử (Global của Content Admin & Local Multi-Tenant của Trường), quy trình phân loại và trích xuất PDF Hybrid (Apache PDFBox + Tess4J OCR + Vision AI), Cascade Soft-Delete/Restore theo dấu thời gian, và cơ chế Semantic Chunking + Retry đồng bộ Vector DB cho RAG.

---

## 1. Bức tranh Nghiệp vụ, Multi-Tenant Isolation & State Machine

### 1.1 Hai tầng Nội dung: Global vs Local (Multi-Tenant)
- **Global Content (`school == null`):** Do `CONTENT_ADMIN` / `SYSTEM_ADMIN` tạo qua `/api/v1/historical-contexts/**`, `/api/v1/characters/**`, `/api/v1/historical-documents/**`. Mọi người dùng (B2C & B2B) đều xem được khi `isPublished = true && deletedAt == null`.
- **Local Content (`school != null`):** Do `TEACHER` tạo cho trường mình, cô lập tuyệt đối theo `schoolId` ([ContentAccessPolicy.java#L93-L104](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/security/ContentAccessPolicy.java#L93-L104)).
  - Giáo viên tạo với `contentScope`: `CLASS_ONLY` (chỉ GV tạo & lớp được gán thấy) hoặc `SCHOOL_WIDE` (các GV khác trong trường cũng xem được dạng read-only).
  - Trong phiên bản **v3** ([TeacherLocalContentController.java#L125-L148](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/localcontent/TeacherLocalContentController.java#L125-L148), [local-content.service.ts#L3-L18](file:///d:/CAPSTONE_FE_SOURCECODE/src/services/local-content.service.ts#L3-L18)), Giáo viên có thể tự xuất bản (`DRAFT -> ACTIVE`), đồng thời `SCHOOL_ADMIN` có quyền kiểm duyệt, chuyển về `DRAFT` hoặc ẩn `INACTIVE` qua [SchoolAdminLocalContentController.java#L69-L147](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/localcontent/SchoolAdminLocalContentController.java#L69-L147) kèm **Policy Disclaimer** (nhà trường chịu trách nhiệm pháp lý với nội dung địa phương).

```mermaid
stateDiagram-v2
    [*] --> DRAFT : "Teacher tao noi dung (hoac luu nhap)"
    DRAFT --> ACTIVE : "Teacher submit / create(publish=true) / Admin approve"
    DRAFT --> PENDING_REVIEW : "Trang thai cho duyet (legacy v2)"
    PENDING_REVIEW --> ACTIVE : "School Admin approve (ghi approved_by + review_note)"
    PENDING_REVIEW --> DRAFT : "School Admin tra lai chinh sua"
    ACTIVE --> INACTIVE : "Teacher / School Admin an tam thoi"
    INACTIVE --> ACTIVE : "Mo lai noi dung"
```

---

## 2. Luồng End-to-End Chi tiết (Trỏ thẳng vào Code)

### Luồng 2.1: Multi-Tenant Local Content & Kiểm soát Truy cập (`LocalContentServiceImpl` + `ContentAccessPolicy`)
1. **Giáo viên tạo & quản lý nội dung:**
   - Controller: [TeacherLocalContentController.java#L60-L455](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/localcontent/TeacherLocalContentController.java#L60-L455).
   - Service: [LocalContentServiceImpl.java#L118-L203](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/localcontent/LocalContentServiceImpl.java#L118-L203) kiểm tra `school.getLocalHistoryPolicyAccepted()` trước khi cho phép tạo.
   - Ràng buộc Story đồng bộ (`ensureStoryPublishable` & `draftStoriesHiding`, [LocalContentServiceImpl.java#L210-L299](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/localcontent/LocalContentServiceImpl.java#L210-L299)): Nếu nhân vật bị ẩn/xóa/thu hẹp phạm vi lớp, mọi Story đã xuất bản đang chứa nhân vật đó tự động chuyển về `draft` để học sinh không bị lỗi mất chân dung/lời thoại.
2. **School Admin duyệt/ẩn nội dung:**
   - [LocalContentServiceImpl.java#L668-L693](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/localcontent/LocalContentServiceImpl.java#L668-L693).
3. **Học sinh xem nội dung (`StudentLocalContentController`):**
   - [StudentLocalContentController.java#L37-L97](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/localcontent/StudentLocalContentController.java#L37-L97) → [LocalContentServiceImpl.java#L701-L760](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/localcontent/LocalContentServiceImpl.java#L701-L760): Học sinh chỉ thấy bài **cùng `schoolId`**, đã **`isPublished = true`**, không xóa, và thuộc lớp mình đang học (nếu là `CLASS_ONLY`).
4. **Chính sách dùng chung (`ContentAccessPolicy`):**
   - [ContentAccessPolicy.java#L50-L104](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/security/ContentAccessPolicy.java#L50-L104) bảo vệ các endpoint đọc chung (`/api/v1/historical-documents/**`) để học sinh Trường A không thể đoán `docId` của Trường B.

### Luồng 2.2: Hybrid PDF Classification, Extraction & OCR Pipeline (SSE Streaming)
```mermaid
flowchart TD
    Upload["Upload PDF (/api/v1/documents/pdf/upload-and-extract)"] --> Limiter["PdfExtractionRateLimiter (Lock + 3s Cooldown + Sliding Window)"]
    Limiter --> Classify["PdfTypeClassifier.classify() (Sample 5 trang dau)"]
    Classify -->|"Co font & mat do >= 150 chars/page, >= 20 tu"| Native["NATIVE_TEXT: SinglePassLayoutStripper (Apache PDFBox)"]
    Classify -->|"Khong font hoac mat do thap"| Scanned["SCANNED_IMAGE: OcrServiceImpl (Tess4J 150 DPI, 1-4 workers)"]
    Native -->|"+ extractImages / Vision"| Vision["Python AI /v1/ai/documents/describe-images"]
    Native --> MD["PdfLayoutProcessor.reconstructMarkdown()"]
    Scanned --> MD
    Vision --> MD
    MD -->|"SSE progress + done"| FE["FE Editor -> User review -> Save Document"]
```

1. **Chống spam & quá tải CPU/RAM (`PdfExtractionRateLimiter`):**
   - [PdfExtractionRateLimiter.java#L59-L173](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/document/PdfExtractionRateLimiter.java#L59-L173) áp dụng **3 tầng bảo vệ** atomic bằng `ConcurrentHashMap.compute()`:
     - Tầng 1: 1 user chỉ được chạy **1 tiến trình trích xuất cùng lúc** (gắn `lockToken` UUID).
     - Tầng 2: Cooldown **3 giây** giữa 2 lần gọi.
     - Tầng 3: Sliding window **5 phút** (tối đa **10 lần** thường, **3 lần** bật AI Vision), kèm `@Scheduled` dọn user nhàn rỗi mỗi 10 phút.
2. **SSE Progress & Heartbeat chống Timeout (`PdfExtractionController`):**
   - [PdfExtractionController.java#L91-L198](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/document/PdfExtractionController.java#L91-L198): Mở `SseEmitter` 15 phút, bắn comment `: ping` mỗi **15 giây** để Caddy/Cloudflare không cắt kết nối (chống lỗi `524`), đồng thời gắn `isAborted` vào `onCompletion`/`onTimeout`/`onError` để **hủy ngay tiến trình OCR phía dưới** nếu user đóng tab!
3. **Phân loại PDF thông minh (`PdfTypeClassifier`):**
   - [PdfTypeClassifier.java#L55-L186](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/document/PdfTypeClassifier.java#L55-L186): Lấy mẫu tối đa **5 trang đầu**, kiểm tra Font/Image XObjects, sau đó lọc nhiễu header/URL/số trang (`stripNoise`). Nếu không có font mà có ảnh, hoặc mật độ `< 150 ký tự/trang`, hoặc `< 20 từ` → phân loại `SCANNED_IMAGE` để đẩy sang OCR; ngược lại chạy `NATIVE_TEXT`.
4. **Nhánh NATIVE_TEXT (`PdfExtractionServiceImpl`):**
   - [PdfExtractionServiceImpl.java#L166-L450](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/document/PdfExtractionServiceImpl.java#L166-L450): Dùng `SinglePassLayoutStripper` thu thập tọa độ `(leftX, rightX, topY, bottomY, fontSize)` trong 1 lượt đọc mà không ghép chuỗi rác; hỗ trợ `PageImageLocationLocator` trích xuất ảnh lịch sử và gọi Vision AI (`/v1/ai/documents/describe-images`) mô tả bản đồ/hiện vật.
5. **Nhánh SCANNED_IMAGE (`OcrServiceImpl`):**
   - [OcrServiceImpl.java#L53-L343](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/document/OcrServiceImpl.java#L53-L343): Tự giải nén `vie.traineddata` từ JAR ra thư mục tạm khi chạy trong Docker; render từng trang thành ảnh xám (`ImageType.GRAY`) với DPI cấu hình (`TESSERACT_DPI=150` trên prod), chạy song song 1–4 workers dùng `ConcurrentLinkedQueue<Tesseract>` pool và `Semaphore(workers * 2)` kiểm soát số lượng ảnh nằm trên RAM để tránh OutOfMemory.

### Luồng 2.3: Lưu Document, Semantic Chunking & Async RAG Indexing
1. **Strategy + Factory Processing ở Java (`HistoricalContextDocumentServiceImpl` & `LocalContentServiceImpl`):**
   - [DocumentProcessorFactory.java#L12-L28](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/historicalContext/strategy/DocumentProcessorFactory.java#L12-L28) chọn `DocumentProcessorStrategy` theo `DocumentType` (`TEXT`, `MARKDOWN`, v.v.).
   - Commit ảnh staging trên Supabase Storage (`commitStagingImages`) để không bị `StagingCleanupScheduler` xóa nhầm ([StagingCleanupScheduler.java#L21-L40](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/document/StagingCleanupScheduler.java#L21-L40) chạy mỗi 15 phút dọn ảnh staging quá TTL).
   - Lưu `Document` vào PostgreSQL rồi gọi **`aiServiceClient.processDocumentAsync(docId, entityId, content)`** ([HistoricalContextDocumentServiceImpl.java#L173-L178](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/historicalContext/HistoricalContextDocumentServiceImpl.java#L173-L178)).
2. **Semantic Chunking & Vector Embedding ở Python AI (`service.py`):**
   - Endpoint `POST /v1/ai/documents/process` ([router.py#L349-L366](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/presentation/chat/router.py#L349-L366)) gọi `process_document` ([service.py#L1075-L1122](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/chat/service.py#L1075-L1122)):
     - Xóa toàn bộ `vector_chunk` cũ của `doc_id` (đảm bảo **Idempotent Upsert**).
     - Chạy **`_semantic_chunking`** ([service.py#L1010-L1073](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/chat/service.py#L1010-L1073)): tách câu → embed từng câu bằng **BGE-M3** (batch size 32, concurrency=4) → tính cosine distance giữa các câu liên tiếp → **cắt chunk động tại điểm đứt gãy ngữ nghĩa** (ngưỡng percentile thứ 80 hoặc `max(0.35, ...)` hoặc tối đa `1200` ký tự) thay vì cắt cứng mù quáng theo số ký tự!
     - Batch-embed các chunk và bulk insert 100 chunk/lần vào `historical_schema.vector_chunk` trên Supabase. Nếu thiếu dù chỉ 1 embedding, ném `RuntimeError` để **không lưu tài liệu index dở dang**.
3. **Fault Tolerance với `DocumentIndexRetryScheduler`:**
   - Vì `processDocumentAsync` là fire-and-forget, nếu lúc upload mà GPU/Ollama đang tắt, tài liệu sẽ chưa có vector chunk. [DocumentIndexRetryScheduler.java#L25-L58](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/document/DocumentIndexRetryScheduler.java#L25-L58) chạy mỗi 10 phút quét `findUnindexedDocuments` (đã lưu > 5 phút mà chưa có row trong `vector_chunk`), tự động gửi lại sang AI và có **circuit-breaker nhẹ** (dừng batch nếu fail liên tiếp 3 lần).

### Luồng 2.4: Cascade Soft-Delete & Timestamp-Matching Restore
- [ContextCascadeSoftDeleter.java#L30-L56](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/historicalContext/ContextCascadeSoftDeleter.java#L30-L56) và [ContextCascadeRestorer.java#L34-L59](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/historicalContext/ContextCascadeRestorer.java#L34-L59):
  - Khi xóa mềm một `HistoricalContext` với dấu thời gian `T`, chỉ các con **đang sống (`deletedAt == null`)** mới được đóng dấu đúng bằng `T`. Các Quiz/Session đã bị xóa riêng trước đó (mang dấu `T_old < T`) giữ nguyên.
  - Khi khôi phục Context từ Thùng rác, `ContextCascadeRestorer` chỉ khôi phục những bản ghi con có `deletedAt == T`, tránh làm "sống lại nhầm" dữ liệu đã xóa từ trước!

---

## 3. Design Patterns & Kỹ thuật nổi bật trong WF-02

| Kỹ thuật / Pattern | Vị trí trong code | Lợi ích SE |
|---|---|---|
| **Strategy + Factory** | `DocumentProcessorFactory` + `DocumentProcessorStrategy` (`MarkdownProcessorStrategy`, `TextProcessorStrategy`) | Tách logic tiền xử lý từng định dạng khỏi `DocumentService` |
| **Hybrid Routing (Rule + Fallback)** | `PdfTypeClassifier` → `SinglePassLayoutStripper` vs `OcrServiceImpl` | Tiết kiệm CPU/thời gian cho PDF điện tử, chỉ kích hoạt Tess4J OCR khi thực sự là PDF scan |
| **Bounded Concurrency & Backpressure** | `OcrServiceImpl` (`Semaphore(workers * 2)`, `image.flush()`) + `PdfExtractionRateLimiter` | Không làm tràn RAM container 1.5 GB dù upload PDF dày nhiều trang |
| **Semantic Chunking** | `service.py` `_semantic_chunking()` | Giữ trọn vẹn ngữ cảnh đoạn văn lịch sử, tăng độ chính xác retrieval hơn fixed-size chunking |
| **Idempotent Async Retry** | `DocumentIndexRetryScheduler` + `vector_chunk` delete-before-insert | Chống mất dữ liệu RAG khi AI/GPU downtime tạm thời |

---

## 4. Bộ Câu Hỏi Phản Biện Hội Đồng (WF-02)

1. **Hỏi: *"Làm sao hệ thống phân biệt PDF scan và PDF điện tử? Nếu 1 file PDF scan có chèn vài dòng watermark chữ ẩn thì sao?"***
   - **Trả lời:** `PdfTypeClassifier` không chỉ kiểm tra có font hay không mà còn chạy `stripNoise()` loại bỏ URL, ngày tháng, số trang và kiểm tra **2 ngưỡng định lượng** trên 5 trang mẫu: mật độ chữ sạch (`< 150 ký tự/trang`) hoặc tổng số từ (`< 20 từ`) thì vẫn phân loại là `SCANNED_IMAGE` để chạy OCR (`PdfTypeClassifier.java#L153-L170`).
2. **Hỏi: *"Chạy Tess4J OCR ngay trong container Java trên EC2 4GB RAM có bị OOM hoặc treo server không?"***
   - **Trả lời:** Nhóm kiểm soát chặt ở 3 lớp: (1) Container set `OMP_THREAD_LIMIT=1` và `TESSERACT_DPI=150` trong `docker-compose.prod.yml`; (2) `OcrServiceImpl` dùng `Semaphore(workers * 2)` giới hạn số ảnh `BufferedImage` đồng thời trên heap và gọi `image.flush()` ngay trong `finally`; (3) `PdfExtractionRateLimiter` khóa mỗi user chỉ chạy 1 job tại 1 thời điểm và hỗ trợ hủy ngang khi client ngắt SSE.
3. **Hỏi: *"Tại sao nhóm dùng Semantic Chunking bằng BGE-M3 thay vì cắt cố định 500 token?"***
   - **Trả lời:** Văn bản lịch sử thường có các đoạn diễn biến sự kiện liên kết chặt. Cắt cứng dễ làm đứt đôi tên chiến dịch với mốc thời gian/kết quả. `_semantic_chunking()` tính khoảng cách cosine giữa từng cặp câu liên tiếp và chỉ cắt ở điểm biến thiên ngữ nghĩa lớn (percentile 80%) hoặc chạm trần `1200` ký tự, giúp mỗi vector chunk mang ý nghĩa trọn vẹn.
4. **Hỏi: *"Nếu lúc Giáo viên bấm lưu tài liệu mà server AI/GPU đang tắt thì RAG có bị thiếu tài liệu mãi mãi không?"***
   - **Trả lời:** Không, vì `DocumentIndexRetryScheduler` chạy định kỳ mỗi 10 phút tìm các `Document` đã tạo quá 5 phút nhưng chưa có bản ghi trong `vector_chunk`, tự động đẩy lại sang `/v1/ai/documents/process` (idempotent: xóa chunk cũ trước khi insert mới).
5. **Hỏi: *"Làm sao chứng minh Giáo viên trường A không xem trộm được tài liệu PDF nội bộ của trường B?"***
   - **Trả lời:** Mọi API `/teacher/local-contents`, `/school-admin/local-contents`, `/student/local-contents` đều lấy `schoolId` từ `UserPrincipal` và gọi `requireLocalContext(..., schoolId)`. Ngoài ra, các endpoint chung như `/api/v1/historical-documents/{id}` đi qua `ContentAccessPolicy.canView(doc, role)` kiểm tra `school` của parent entity khớp với `user.getSchool().getId()`.
