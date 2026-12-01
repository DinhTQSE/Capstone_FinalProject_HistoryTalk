# WF-06: Bản đồ Lịch sử, Map Focus, Role-Aware Map Pin, AI Battle-Map Authoring & Practice Mode

> **Mục tiêu của file này:** Giúp **Trần Quốc Dinh** nắm toàn bộ luồng **WF-06 (Interactive Historical Map, Timeline Focus, Role-Aware Pin, AI Battle-Map Planning & Practice Mode)** từ **Next.js (`BattleMapEditor`, `battle-map-scoring.ts`)** → **Java Spring Boot (`MapFocusController`, `MapPinController`, `MapImageUploadController`, `AiAuthoringController`)** → **Python FastAPI (`authoring/router.py`, `battle_map.py`, `jobs.py`)** → **Supabase Storage & PostgreSQL**, kèm **Design Patterns**, **Trade-offs / Edge Cases** và **Q&A hội đồng**.

---

## 1. Bản đồ Toàn cảnh WF-06

WF-06 giải quyết 4 bài toán tương tác không gian – thời gian trên bản đồ lịch sử:

1. **Map Focus (`MapFocus`):** Admin / Teacher cấu hình các góc nhìn trọng tâm (lat, lng, zoom, orderIndex, `isDefault`) cho mỗi `HistoricalContext` để FE bay camera (`flyTo`) đúng vùng chiến sự thay vì để người học tự zoom tìm trên bản đồ thế giới.
2. **Role-Aware Map Pin (`MapPin`):** Cùng một tập endpoint `/api/v1/historical-contexts/{contextId}/map-pins`, hệ thống tách dữ liệu theo owner (`ADMIN` vs `USER`) và cô lập `schoolId`: Guest/Admin chỉ thấy pin chính thức, Learner thấy **pin chính thức + pin ghi chú cá nhân của riêng mình**, đồng thời ẩn lỗi sở hữu thành `404` để chống IDOR probing.
3. **Battle-Map Media & JSON Overlay (`MapImageUploadController` + `BattleMapEditor`):** Tác giả upload ảnh nền bản đồ chiến dịch (PNG/JPG/WebP ≤ 2MB) lên Supabase bucket `documents/battle-maps/{uuid}.{ext}` nhận permanent public URL, rồi vẽ phe phái (`factions`), ký hiệu chiến thuật (`symbols`), diễn biến theo giai đoạn (`phases`) lưu dạng draft `localStorage` trước khi publish vào `HistoricalContext.battleMap`.
4. **AI Battle-Map Authoring & Learner Practice:**
   - **AI Authoring:** Java load snapshot ngữ cảnh + nhân vật qua short `TransactionTemplate` (OSIV tắt), gửi sang Python FastAPI chạy async job (`202 Accepted` + `jobId`, TTL 30 phút) để sinh kịch bản diễn biến trận đánh (`plan_battle_map`) có **ràng buộc lịch sử theo niên đại** (cấm xe tăng/không quân trước năm 1900, cấm pháo binh trước năm 1400) hoặc dùng **Vision LLM (`locate_anchors`)** định vị tọa độ `%` các địa danh trên ảnh bản đồ.
   - **Practice Mode (`scoreBattleMap`):** Người học tự vẽ lại thế trận trên ảnh nền và được chấm điểm client-side theo thuật toán khớp hình học **F1 + Resample Polyline (20 điểm)** với sai số cho phép `SCORE_TOLERANCE = 8%`.

```mermaid
flowchart LR
    FE["Next.js FE (BattleMapEditor / Map View)"] -->|"/map-focuses & /map-pins"| JAVA_MAP["Java MapFocus & MapPin"]
    FE -->|"POST /media/map-image (<=2MB)"| JAVA_UP["MapImageUploadServiceImpl"]
    JAVA_UP -->|"Public URL (battle-maps/)"| SUPA["Supabase Storage"]
    FE -->|"POST /api/v1/ai-authoring/*"| JAVA_AI["AiAuthoringServiceImpl (TransactionTemplate)"]
    JAVA_AI -->|"202 + jobId / Sync"| PY_AI["Python FastAPI authoring/router.py"]
    PY_AI -->|"RAG + Vision LLM + Era Rules"| GEM["LLM / Vision Model"]
    FE -->|"Practice Compare (Client)"| SCORE["battle-map-scoring.ts (F1 + 8% tolerance)"]
```

---

## 2. Luồng E2E 1: Map Focus (Camera Presets & Ordering)

- **Controller:** [MapFocusController.java#L41-L181](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/map/MapFocusController.java#L41-L181) (`@RequestMapping("/api/v1/historical-contexts/{contextId}/map-focuses")`).
- **Service:** [MapFocusServiceImpl.java#L38-L220](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/map/MapFocusServiceImpl.java#L38-L220).

| Endpoint | Quyền | Hành vi cốt lõi | Tham chiếu |
|---|---|---|---|
| `GET /map-focuses` | Public / Optional JWT | Guest chỉ thấy focus `isActive = true`; Admin / Education Manager thấy toàn bộ non-deleted | [MapFocusServiceImpl.java#L48-L68](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/map/MapFocusServiceImpl.java#L48-L68) |
| `POST /map-focuses` | `CONTENT_ADMIN`, `EDUCATION_MANAGER` | Tự tính `maxOrderIndex + 1`; nếu `isDefault = true` thì gọi `unsetExistingDefault` trước | [MapFocusServiceImpl.java#L76-L114](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/map/MapFocusServiceImpl.java#L76-L114) |
| `PUT /map-focuses/{focusId}` | `CONTENT_ADMIN`, `EDUCATION_MANAGER` | PATCH-like partial update (chỉ ghi đè field non-null); giữ invariant tối đa 1 default | [MapFocusServiceImpl.java#L122-L172](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/map/MapFocusServiceImpl.java#L122-L172) |
| `PATCH /map-focuses/reorder` | `CONTENT_ADMIN`, `EDUCATION_MANAGER` | Nhận danh sách thứ tự `orderedFocusIds` để cập nhật `orderIndex` hàng loạt | [MapFocusServiceImpl.java#L180-L216](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/map/MapFocusServiceImpl.java#L180-L216) |
| `DELETE /map-focuses/{focusId}` | `CONTENT_ADMIN`, `EDUCATION_MANAGER` | Xóa mềm focus thuộc context | [MapFocusController.java#L169-L180](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/map/MapFocusController.java#L169-L180) |

---

## 3. Luồng E2E 2: Role-Aware Map Pin CRUD & Multi-Tenant Isolation

- **Controller:** [MapPinController.java#L38-L165](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/map/MapPinController.java#L38-L165) (`/api/v1/historical-contexts/{contextId}/map-pins`).
- **FE Client:** [map-pin.service.ts#L1-L70](file:///d:/CAPSTONE_FE_SOURCECODE/src/services/map-pin.service.ts#L1-L70).

### 3.1. Phân tách dữ liệu theo Role trên cùng URL
Trong [MapPinServiceImpl.java#L42-L138](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/map/MapPinServiceImpl.java#L42-L138):
1. **School Isolation ([MapPinServiceImpl.java#L60-L73](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/map/MapPinServiceImpl.java#L60-L73)):** Nếu `HistoricalContext` thuộc một `schoolId` (Local Content), chỉ user thuộc đúng trường đó hoặc `SYSTEM_ADMIN` / `STAFF` / `CONTENT_ADMIN` mới xem được; sai trường trả lỗi truy cập.
2. **Visibility Branching khi `GET /map-pins?year=...` ([MapPinServiceImpl.java#L75-L85](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/map/MapPinServiceImpl.java#L75-L85)):**
   - **Guest / Admin / Education Manager:** Chỉ thấy pin `ownerType = "ADMIN"` (pin chính thức của bài học).
   - **Authenticated Regular User (Student / Teacher):** Gọi `findVisiblePinsForUser(contextId, userId, year)` → trả về **pin `ADMIN` + pin `USER` của chính `userId` đó** (không bao giờ lộ ghi chú riêng của học sinh khác).
3. **Creation Ownership ([MapPinServiceImpl.java#L93-L138](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/map/MapPinServiceImpl.java#L93-L138)):** Backend tự suy ra `PIN_OWNER_ADMIN` hoặc `PIN_OWNER_USER` từ JWT role, không cho client tự truyền `ownerType`.
4. **Anti-Enumeration Delete (`404` thay vì `403`):** Trong [MapPinServiceImpl.java#L146-L177](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/map/MapPinServiceImpl.java#L146-L177), nếu user cố xóa pin không phải của mình (hoặc khác loại owner), service trả về **Not Found (`404`)** để kẻ tấn công không dò được ID pin cá nhân của người khác.
5. **Partial Update & Clear Description ([MapPinServiceImpl.java#L185-L220](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/map/MapPinServiceImpl.java#L185-L220)):** `PUT /map-pins/{pinId}` giữ nguyên field `null`; riêng chuỗi rỗng `description = ""` được chuẩn hóa thành `null` để user xóa hẳn mô tả thay vì lưu empty string.

---

## 4. Luồng E2E 3: Upload Ảnh Nền Chiến Dịch & Battle-Map Editor

- **Endpoint Upload:** `POST /api/v1/media/map-image` tại [MapImageUploadController.java#L55-L82](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/map/MapImageUploadController.java#L55-L82), cho phép `CONTENT_ADMIN`, `TEACHER`, `SCHOOL_ADMIN`.
- **Upload Validation & Storage:** [MapImageUploadServiceImpl.java#L54-L103](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/media/MapImageUploadServiceImpl.java#L54-L103) giới hạn `MAX_SIZE_BYTES = 2 MB`, chỉ nhận PNG/JPG/JPEG/WebP, upload trực tiếp lên Supabase (`battle-maps/{uuid}.{ext}`) và trả về **permanent public URL** để nhúng vào `battleMap.imageUrl` (khác tài liệu PDF dùng signed URL ngắn hạn).
- *(So sánh Strategy trong package `service.media`: [DirectBinaryUploadStrategy.java#L21-L76](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/media/DirectBinaryUploadStrategy.java#L21-L76) xử lý media 2D ≤ 10MB, Video ≤ 50MB, 3D model ≤ 100MB).*
- **Frontend Editor ([BattleMapEditor.tsx#L21-L100](file:///d:/CAPSTONE_FE_SOURCECODE/src/components/historical-map/BattleMapEditor.tsx#L21-L100)):**
  - Hỗ trợ **3 mode trên cùng component**: `"author"` (soạn & publish lên server), `"practice"` (học sinh vẽ lại thế trận để chấm điểm so sánh), `"sketch"` (nháp chiến thuật tự do trong trình duyệt).
  - Auto-save bản nháp theo user + context key `historytalk:battle-map-draft:v2:${uid}:${draftId}` kèm **DJB2 fingerprint (`base`)** ở [BattleMapEditor.tsx#L47-L73](file:///d:/CAPSTONE_FE_SOURCECODE/src/components/historical-map/BattleMapEditor.tsx#L47-L73) để biết draft local được tạo từ phiên bản server nào.
  - Phím tắt 1 ký tự (`TOOL_KEYS`: `a` arrow, `f` flank, `m` march, `s` stakes...) và giữ `Shift + key` để vẽ liên tiếp nhiều ký hiệu.

---

## 5. Luồng E2E 4: AI Battle-Map Authoring (Java Short-Tx + Python Async Job + Era Rules)

### 5.1. Lớp Gateway phía Java (`AiAuthoringController` & `AiAuthoringServiceImpl`)
- **OSIV Disabled:** [ChatOpenInViewConfig.java#L27](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/ChatOpenInViewConfig.java#L27) tắt `OpenEntityManagerInViewFilter` cho `/api/v1/ai-authoring/**` giống hệt `/api/v1/chat/**` để tránh giữ JDBC connection trong suốt lúc chờ LLM sinh kịch bản.
- **Controller:** [AiAuthoringController.java#L38-L107](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/ai/AiAuthoringController.java#L38-L107) mở 5 endpoint cho `CONTENT_ADMIN`, `TEACHER`:
  - `POST /story/generate`
  - `POST /battle-map/plan`
  - `POST /battle-map/locate-anchors`
  - `GET /jobs/{jobId}`
  - `POST /jobs/{jobId}/cancel`
  - Hàm `errorBody` ([AiAuthoringController.java#L83-L106](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/ai/AiAuthoringController.java#L83-L106)) chuẩn hóa lỗi `detail` từ FastAPI về cùng format `ApiResponse` của Java.
- **Pre-fill Metadata bằng Short Transaction:** [AiAuthoringServiceImpl.java#L89-L109](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/ai/AiAuthoringServiceImpl.java#L89-L109) dùng `TransactionTemplate` đọc snapshot `HistoricalContext` + danh sách nhân vật, kiểm tra `checkSchoolAccess` ([AiAuthoringServiceImpl.java#L150-L159](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/ai/AiAuthoringServiceImpl.java#L150-L159) — Teacher chỉ được soạn trên context thuộc trường mình), rồi giải phóng DB connection trước khi gọi HTTP sang Python AI. Việc bơm thẳng `contextData` & `characterData` giúp AI vẫn hoạt động ngay cả với **draft context chưa publish** hoặc chưa kịp index hết metadata.

### 5.2. Lớp AI Python: Async Job Lifecycle, Era Constraints & Vision Anchor Locator
- **FastAPI Router ([authoring/router.py#L49-L136](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/presentation/authoring/router.py#L49-L136)):** Helper `_run` nhận cờ `run_async`. Nếu `run_async = true`, tạo background job trả về HTTP `202 Accepted` + `{ jobId }` để FE ([ai-authoring.service.ts#L1-L100](file:///d:/CAPSTONE_FE_SOURCECODE/src/services/ai-authoring.service.ts#L1-L100)) poll trạng thái qua `/jobs/{jobId}`.
- **In-Memory Job Store ([jobs.py#L1-L108](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/authoring/jobs.py#L1-L108)):** Lưu trạng thái tiến độ theo 5 stage `("retrieving", "generating", "validating", "repairing", "done")`, hỗ trợ `cancel_job` và tự dọn các job quá `JOB_TTL_SECONDS = 30 * 60` (30 phút).
- **Historical Era Guardrails & Structural Repair ([battle_map.py#L89-L223](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/authoring/battle_map.py#L89-L223)):**
  - `forbidden_types(year)` ([battle_map.py#L89-L98](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/authoring/battle_map.py#L89-L98)): Nếu bối cảnh trước năm `1900`, cấm ký hiệu `armor` / `airforce`; trước năm `1400`, cấm thêm `artillery` — ngăn AI "xuyên không" đặt xe tăng vào trận Bạch Đằng 938.
  - `validate_plan` ([battle_map.py#L133-L186](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/authoring/battle_map.py#L133-L186)): Ép schema chặt (2–4 factions, 3–10 anchors, 1–6 symbols/phase, tổng tối đa `MAX_SYMBOLS = 40`), tự loại bỏ anchor thừa và `sourceIds` không tồn tại trong tài liệu RAG (chống citation ảo), nếu còn lỗi schema thì trigger stage `"repairing"`.
- **Vision Anchor Locator ([battle_map.py#L284-L323](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/authoring/battle_map.py#L284-L323)):** Dùng Pillow resize ảnh nền xuống `_MAX_IMAGE_SIDE = 1280` JPEG trước khi gửi sang `LOCATE_MODEL`, rồi `to_percent` chuẩn hóa tọa độ từ hệ `0–1000` (hoặc pixel thực tế) về phần trăm `[0, 100]` để khớp canvas bản đồ.

---

## 6. Luồng E2E 5: Learner Practice Mode Scoring Algorithm (`scoreBattleMap`)

- **File:** [battle-map-scoring.ts#L1-L100](file:///d:/CAPSTONE_FE_SOURCECODE/src/components/historical-map/battle-map-scoring.ts#L1-L100).
- **Bài toán:** So sánh bản đồ học sinh vẽ lại với bản đồ chuẩn của tác giả, sao cho người học đặt ký hiệu hơi lệch vài pixel vẫn được ghi nhận nhưng vẽ sai hướng/sai phe/sai vị trí thì bị trừ điểm công bằng.
- **Thuật toán:**
  1. `SCORE_TOLERANCE = 8` (% chiều rộng ảnh) là ngưỡng khoảng cách tối đa để xem hai ký hiệu khớp vị trí.
  2. Với ký hiệu dạng đường/mũi tên (`isLineSymbol`), `resamplePath` lấy mẫu đều **20 điểm** dọc theo polyline để so khớp hình dạng thay vì chỉ đo điểm đầu-cuối.
  3. Với phòng tuyến / bãi cọc (`defenseLine`, `stakes`), thuật toán chấm **undirected** (vẽ từ trái sang phải hay phải sang trái đều hợp lệ).
  4. Nhân hệ số `1.0` nếu khớp cả loại ký hiệu và phe, hoặc `0.5` nếu khớp một phần; sau đó tính điểm tổng hợp theo kiểu **F1-score** (vừa phạt thiếu ký hiệu chuẩn, vừa phạt vẽ thừa quá nhiều ký hiệu rác).

---

## 7. Design Patterns & Kỹ thuật SE nổi bật trong WF-06

| Pattern / Kỹ thuật | Vị trí trong code | Giá trị kiến trúc |
|---|---|---|
| **Strategy Pattern (Upload)** | [DirectBinaryUploadStrategy.java#L21](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/media/DirectBinaryUploadStrategy.java#L21) | Tách logic stream file theo `MediaType` (2D / 3D / Video), dễ thêm presigned upload sau này |
| **Role-Aware Query Dispatch** | [MapPinServiceImpl.java#L75-L85](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/map/MapPinServiceImpl.java#L75-L85) | Dùng chung REST contract `/map-pins` cho mọi role nhưng rẽ nhánh visibility ở service layer |
| **Async Job + Progress Stages** | [jobs.py#L1-L108](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/authoring/jobs.py#L1-L108) | Tác vụ AI nhiều bước (`retrieving → generating → validating → repairing`) không bị HTTP gateway timeout |
| **Deterministic Guardrails over LLM** | [battle_map.py#L89-L186](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/authoring/battle_map.py#L89-L186) | Không tin hoàn toàn prompt: lọc hậu kiểm theo niên đại, giới hạn `MAX_SYMBOLS = 40`, xóa citation ID bịa |
| **Selective OSIV Disable + Short Tx** | [ChatOpenInViewConfig.java#L27](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/ChatOpenInViewConfig.java#L27), [AiAuthoringServiceImpl.java#L89-L109](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/ai/AiAuthoringServiceImpl.java#L89-L109) | Bảo vệ HikariCP 5 connections khỏi bị nghẽn khi AI Authoring chạy hàng chục giây |

---

## 8. Edge Cases & Architectural Trade-offs

1. **In-Memory `_jobs` trong Python AI (`jobs.py`) vs Redis/DB:**
   - *Trade-off:* Lưu job trong RAM Python giúp triển khai nhanh, chi phí 0đ trên EC2 single-instance (`docker-compose.prod.yml`) và có TTL dọn sau 30 phút.
   - *Giới hạn:* Nếu restart container `historytalk-ai` hoặc scale lên 2 replicas, các job đang chạy dở sẽ mất trạng thái (`404` khi FE poll). Cách nâng cấp: chuyển `_jobs` sang Redis hash khi scale ngang.
2. **Tại sao Practice Mode (`scoreBattleMap`) chạy 100% ở FE thay vì submit lên Java BE?**
   - *Trade-off:* Practice Mode là công cụ tự ôn tập tức thì (real-time feedback không tốn DB/network), nháp vẽ giữ trong `localStorage` để học sinh đóng mở lại không mất bài. Đổi lại, điểm Practice không ghi vào sổ điểm chính thức (sổ điểm chính thức thuộc WF-04 Assignment/Quiz do server chấm).
3. **Permanent Public URL (`battle-maps/`) vs Signed URL ngắn hạn (PDF Documents):**
   - Ảnh bản đồ được nhúng thẳng vào JSON `battleMap.imageUrl` của `HistoricalContext` (dùng lâu dài cho cả Guest xem landing/map); nếu dùng signed URL 1 giờ thì ảnh sẽ gãy hàng loạt. Vì vậy chỉ các file giáo án nhạy cảm/nội bộ mới dùng signed URL, còn background image dùng public URL dưới kiểm soát kích thước 2MB & MIME whitelist ở [MapImageUploadServiceImpl.java#L82-L103](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/media/MapImageUploadServiceImpl.java#L82-L103).

---

## 9. Q&A Hội đồng Trọng tâm WF-06

1. **Hỏi:** *Làm sao tránh việc học sinh B nhìn thấy hoặc xóa nhầm ghi chú (MapPin) cá nhân của học sinh A?*
   - **Trả lời:** [MapPinServiceImpl.java#L75-L85](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/map/MapPinServiceImpl.java#L75-L85) chỉ trả `ADMIN` pins + `USER` pins có `userId` khớp JWT hiện tại (kết hợp cô lập `schoolId`). Khi xóa/sửa mà không đúng owner, backend trả `404` ([MapPinServiceImpl.java#L146-L177](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/map/MapPinServiceImpl.java#L146-L177)) thay vì `403` để chống dò ID.
2. **Hỏi:** *Nếu LLM sinh sơ đồ trận đánh năm 938 mà tự bịa ra xe tăng hoặc bịa tài liệu trích dẫn thì hệ thống xử lý thế nào?*
   - **Trả lời:** Backend Python áp **Deterministic Guardrail** ngay sau bước LLM tại `battle_map.py`: `forbidden_types` ([battle_map.py#L89-L98](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/authoring/battle_map.py#L89-L98)) cấm `armor/airforce` trước 1900 và `artillery` trước 1400; `validate_plan` ([battle_map.py#L133-L186](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/authoring/battle_map.py#L133-L186)) xóa `sourceIds` không nằm trong tập chunk RAG thật và kích hoạt bước `repairing` nếu vi phạm schema.
3. **Hỏi:** *Tại sao endpoint `/api/v1/ai-authoring/**` lại cần tắt OSIV và dùng `TransactionTemplate`?*
   - **Trả lời:** Do pool DB chỉ có `maximum-pool-size=5` ([application.properties](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/resources/application.properties)). Nếu bật OSIV, một request AI Authoring hoặc SSE chat giữ 1 kết nối DB trong 20–40 giây → chỉ cần 5 user cùng gọi là toàn hệ thống cạn connection pool. [ChatOpenInViewConfig.java#L27](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/config/ChatOpenInViewConfig.java#L27) tắt OSIV và [AiAuthoringServiceImpl.java#L89-L109](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/ai/AiAuthoringServiceImpl.java#L89-L109) chỉ mở transaction vài mili-giây để lấy dữ liệu ngữ cảnh rồi nhả connection ngay.
4. **Hỏi:** *Vision AI định vị tọa độ địa danh trên ảnh bản đồ có bị lệch khi kích thước ảnh upload khác nhau không?*
   - **Trả lời:** Không, vì `locate_anchors` ([battle_map.py#L284-L323](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-AI/src/history_talk_ai/application/authoring/battle_map.py#L284-L323)) resize ảnh về cạnh tối đa `1280px` trước khi gọi Vision Model và chuẩn hóa output về **tọa độ phần trăm `[0, 100]`** qua hàm `to_percent`, nên độc lập hoàn toàn với độ phân giải màn hình của người xem ở FE.
