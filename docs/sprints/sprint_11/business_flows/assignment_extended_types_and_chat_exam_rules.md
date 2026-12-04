# 🔄 SPRINT 11 — BUSINESS FLOWS & BUSINESS RULES: MỞ RỘNG DẠNG BÀI TẬP & QUY TRÌNH 2 BƯỚC CHAT – VẤN ĐÁP
> **Chủ đề:** Tích hợp 2 dạng bài tập mới (`BATTLE_MAP_MEMORY`, `VISUAL_NOVEL_READING`) và gộp chế độ Vấn đáp (`EXAM`) vào bài tập Chat với AI (`AI_CHAT_ROLEPLAY`) theo quy trình 2 bước bắt buộc  
> **Áp dụng cho:** Sprint 11 (B2B School Classroom Assignments)  
> **Phụ trách:** 🟢 Võ Đồng Đức Khải (`KhaiVDD`)  
> **FE Contract liên kết:** [assignment_extended_types_fe_contract.md](../fe_contracts/assignment_extended_types_fe_contract.md)

---

## 1. TỔNG QUAN 5 LOẠI BÀI TẬP (`AssignmentType`)

| Loại bài tập (`AssignmentType`) | Mục tiêu (`targetId`) | Nguồn dữ liệu nền tảng | Cơ chế chấm điểm Server-side (thang 10) |
| :--- | :--- | :--- | :--- |
| `CONTEXT_READING` | `HistoricalContext.contextId` | Bài đọc bối cảnh + Coursera heartbeat | `min(10, readingDurationSeconds / minRequirement * 10)` |
| `QUIZ_TEST` | `Quiz.quizId` | `QuizSession` đã kết thúc | `(correctAnswers / totalQuestions) * 10` |
| `AI_CHAT_ROLEPLAY` *(nâng cấp 2 bước)* | `Character.characterId` | **Bước 1:** `ChatSession(mode=CHAT)` → **Bước 2:** `ChatSession(mode=EXAM, sourceSessionId=Bước 1)` | Bước 1 bắt buộc đạt `>= minRequirement` lượt; **30% điểm Bước 1 Chat + 70% điểm Bước 2 Vấn đáp** |
| `BATTLE_MAP_MEMORY` *(mới)* | `HistoricalContext.contextId` | `historical_context.battle_map` (`mode="custom"`) | `BattleMapScorer` (F1 hình học Server-side): `min(10, percent / minRequirement * 10)` |
| `VISUAL_NOVEL_READING` *(mới)* | `HistoricalContext.contextId` | `historical_context.story_script` (`status="published"`) + heartbeat | Xác thực đồ thị tới node `end` (`StoryScriptGrader`): không có quiz = `100%` điểm thời gian đọc; có quiz = `50%` thời gian đọc + `50%` điểm quiz checkpoint |

---

## 2. QUY TRÌNH 2 BƯỚC: CHAT TRƯỚC → VẤN ĐÁP SAU (`AI_CHAT_ROLEPLAY`)

### 2.1. Sơ đồ Luồng Tương tác Tuần tự (Sequence Diagram)

```mermaid
sequenceDiagram
    autonumber
    actor T as Giáo viên (Teacher)
    actor S as Học sinh (Student)
    participant FE as Frontend Portal
    participant BE as Backend Server (Java)
    participant AI as AI Service
    participant DB as PostgreSQL DB

    Note over T, DB: 1. Giáo viên giao bài AI_CHAT_ROLEPLAY (2 bước)
    T->>BE: POST /api/v1/teacher/assignments<br/>{ assignmentType: AI_CHAT_ROLEPLAY, targetId: charId, minRequirement: 5, examQuestionCount: 5 }
    BE->>DB: Lưu Assignment & khởi tạo Submission (NOT_STARTED) cho cả lớp
    BE-->>T: 201 Created

    Note over S, DB: 2. Học sinh bắt đầu làm bài
    S->>FE: Bấm "Bắt đầu làm bài"
    FE->>BE: POST /api/v1/student/assignments/{id}/start
    BE->>DB: status = IN_PROGRESS, started_at = NOW()
    BE-->>FE: 200 OK

    Note over S, AI: 3. BƯỚC 1 — Trò chuyện nhập vai với Nhân vật (mode = CHAT)
    S->>FE: Tạo phiên chat với nhân vật (targetId)
    FE->>BE: POST /api/v1/chat/sessions { characterId, contextId?, mode: "CHAT" }
    BE->>DB: Lưu ChatSession C1 (mode = CHAT)
    loop Tối thiểu minRequirement lượt (VD: 5 lượt)
        S->>FE: Đặt câu hỏi lịch sử
        FE->>BE: POST /api/v1/chat/messages/stream { sessionId: C1, content }
        BE->>AI: Gọi RAG + LLM trả lời kèm quotes
        BE->>DB: Lưu userMessage + assistantMessage (kèm quotes tư liệu)
        BE-->>FE: Stream phản hồi nhân vật
    end

    Note over S, AI: 4. BƯỚC 2 — Vấn đáp dựa trên cuộc trò chuyện Bước 1 (mode = EXAM)
    S->>FE: Bấm "Chuyển sang Bước 2: Vấn đáp"
    FE->>BE: POST /api/v1/chat/sessions { characterId, mode: "EXAM", sourceSessionId: C1, examQuestionCount: 5 }
    BE->>DB: Verify C1 thuộc HS, cùng nhân vật, mode=CHAT → Lưu ChatSession E1 (mode=EXAM, source_session_id=C1)
    BE->>AI: Sinh câu hỏi số 1 từ quotes của C1 (fallback tài liệu nhân vật)
    loop Đủ examQuestionCount câu (VD: 5 câu)
        S->>FE: Trả lời câu hỏi vấn đáp
        FE->>BE: POST /api/v1/chat/messages/stream { sessionId: E1, content }
        BE->>AI: Chấm verdict (CORRECT/PARTIAL/INCORRECT) + sinh câu tiếp
        BE->>DB: Lưu verdict & tính tiến độ (finished = true ở câu cuối)
        BE-->>FE: Stream nhận xét + exam progress
    end

    Note over S, DB: 5. Nộp bài & Chấm điểm Server-side
    S->>FE: Bấm "Nộp bài tập"
    FE->>BE: POST /api/v1/student/assignments/{id}/submit { chatSessionId: C1, examSessionId: E1 } (hoặc {})
    BE->>DB: Kiểm tra BR-ASN-01..BR-ASN-07 (cặp C1->E1, số lượt chat trước khi mở E1, số câu E1, chống tái sử dụng)
    BE->>DB: Lưu score = 0.3*chatScore + 0.7*examScore, messageCount, examCorrect/Partial/Incorrect, status = SUBMITTED/LATE_SUBMITTED
    BE-->>FE: 200 OK { score, examScore, messageCount, examSessionId, chatSessionId }
```

### 2.2. Sơ đồ Rẽ nhánh Kiểm duyệt & Chống Gian lận (Flowchart)

```mermaid
flowchart TD
    Start["Học sinh gọi POST /student/assignments/{id}/submit<br/>(AI_CHAT_ROLEPLAY)"] --> CheckSub{"Submission hợp lệ?<br/>(ACTIVE, chưa nộp,<br/>chưa INVALIDATED)"}
    CheckSub -- "Không" --> ErrSub["400: Từ chối nộp bài"]
    CheckSub -- "Có" --> ResolveExam["Xác định phiên Bước 2 (E1)<br/>từ examSessionId hoặc Auto-resolve"]
    ResolveExam --> HasExam{"Tìm thấy E1 hợp lệ<br/>(mode=EXAM, đúng nhân vật,<br/>chưa dùng cho bài khác)?"}
    HasExam -- "Không" --> ErrNoExam["400: Yêu cầu hoàn thành Bước 1 & Bước 2"]
    HasExam -- "Có" --> HasSource{"E1.sourceSessionId != null<br/>và khớp chatSessionId (nếu gửi)?"}
    HasSource -- "Không" --> ErrNoLink["400: Chặn đi tắt! Phải khởi tạo Vấn đáp từ phiên Chat Bước 1"]
    HasSource -- "Có" --> CheckChat["Tải phiên Bước 1 (C1 = E1.sourceSessionId)<br/>Kiểm tra mode=CHAT, đúng HS, đúng nhân vật,<br/>chưa dùng cho bài khác"]
    CheckChat -- "Vi phạm" --> ErrChat["400: Phiên Chat Bước 1 không hợp lệ / đã sử dụng"]
    CheckChat -- "Hợp lệ" --> CountTurns{"Số lượt AI trả lời trong C1<br/>tại thời điểm <= E1.createdAt<br/>có >= assignment.minRequirement?"}
    CountTurns -- "Chưa đủ" --> ErrTurns["400: Bước 1 chưa đủ lượt hỏi–đáp trước khi chuyển Bước 2"]
    CountTurns -- "Đủ" --> CheckExamDone{"E1.examQuestionCount >= assignment.examQuestionCount<br/>VÀ answeredQuestions == totalQuestions?"}
    CheckExamDone -- "Chưa đủ / Chưa xong" --> ErrExam["400: Vấn đáp chưa đủ câu hoặc chưa kết thúc"]
    CheckExamDone -- "Hoàn thành" --> Grade["Tính điểm thang 10:<br/>chatScore = min(10, turns/minReq*10)<br/>examScore = (correct + 0.5*partial)/total*10<br/>score = 0.3*chatScore + 0.7*examScore<br/>Lưu C1, E1, thống kê chi tiết & status"]
    Grade --> End["200 OK: Trả về StudentSubmissionResponse"]
```

---

## 3. LUỒNG NGHIỆP VỤ 2 DẠNG BÀI TẬP MỚI

### 3.1. Thử thách trí nhớ lược đồ trận đánh (`BATTLE_MAP_MEMORY`)

```mermaid
flowchart TD
    TCreate["Giáo viên giao bài BATTLE_MAP_MEMORY<br/>(targetId = contextId, minRequirement = 1..100, mặc định 100%)"] --> ValMap{"Bối cảnh có battle_map<br/>mode='custom', có imageUrl,<br/>và >= 1 symbol khác label/step?"}
    ValMap -- "Không" --> ErrCreate["400: Bối cảnh chưa có lược đồ chấm được"]
    ValMap -- "Có" --> Active["Bài tập ACTIVE — Học sinh bấm /start"]
    Active --> Practice["HS xem bản đồ mẫu rồi vẽ lại từ trí nhớ<br/>(chống gian lận rời tab qua /anti-cheat/events)"]
    Practice --> Submit["HS bấm Nộp bài: gửi battleMapAttempt + battleMapAspect"]
    Submit --> Score["Server chạy BattleMapScorer.score(DB.battle_map, attempt, aspect)<br/>F1 greedy matching, tolerance=8%, resample 20 điểm"]
    Score --> Calc["score = min(10.00, (percent / minRequirement) * 10.0)<br/>Lưu mapAccuracyPercent, mapAttemptJson, mapResultJson"]
    Calc --> Done["200 OK: Trả điểm & mapResult (matches, missedIds, extraIds)"]
```

### 3.2. Đọc & Tương tác Visual Novel (`VISUAL_NOVEL_READING`)

```mermaid
flowchart TD
    TCreate["Giáo viên giao bài VISUAL_NOVEL_READING<br/>(targetId = contextId, minRequirement = số giây đọc, mặc định 30s)"] --> ValStory{"Bối cảnh có story_script<br/>status='published' và nodes.size() > 1?"}
    ValStory -- "Không" --> ErrCreate["400: Chưa có kịch bản Visual Novel đã xuất bản"]
    ValStory -- "Có" --> Active["Bài tập ACTIVE — Học sinh bấm /start"]
    Active --> Play["HS đọc truyện, chọn nhánh, trả lời checkpoint quiz<br/>FE định kỳ gửi POST .../reading/heartbeat"]
    Play --> Submit["HS đọc tới node 'end' và bấm Nộp bài:<br/>gửi visitedNodeIds, storyQuizAnswers, finalActiveDeltaSeconds"]
    Submit --> Verify["Server chạy StoryScriptGrader.verifyAndGrade:<br/>1. Mọi nodeId tồn tại trong DB.story_script<br/>2. Bắt đầu từ điểm đầu, mọi bước chuyển có cạnh trong edges[]<br/>3. Điểm cuối là node 'end' (chống nhảy cóc)<br/>4. Chấm lại quiz node trên nhánh đã đi từ DB correctId"]
    Verify -- "Hành trình giả / chưa tới end" --> ErrPath["400: Từ chối nộp bài"]
    Verify -- "Hợp lệ" --> HasQuiz{"Nhánh đã đi có<br/>node quiz (> 0)?"}
    HasQuiz -- "Không" --> ScoreRead["score = completionScore<br/>= min(10, readingDurationSeconds / minRequirement * 10)"]
    HasQuiz -- "Có" --> ScoreMix["quizScore = (quizCorrect / quizTotal) * 10<br/>score = 0.5 * completionScore + 0.5 * quizScore"]
    ScoreRead --> Save["Lưu vnCompletedNodesCount, vnQuizCorrect/Total, vnEndNodeId"]
    ScoreMix --> Save
    Save --> Done["200 OK: Trả về StudentSubmissionResponse"]
```

---

## 4. BẢNG BUSINESS RULES CHI TIẾT (BR-ASN-01 → BR-ASN-15)

### Nhóm A — Quy trình 2 bước Chat → Vấn đáp (`AI_CHAT_ROLEPLAY`)

| Mã Rule | Tên Quy tắc | Chi tiết Nghiệp vụ & Ràng buộc Server-side |
| :--- | :--- | :--- |
| **BR-ASN-01** | **Thứ tự bắt buộc 2 bước** | Mọi bài tập `AI_CHAT_ROLEPLAY` bắt buộc học sinh thực hiện **Bước 1 (Chat nhập vai, `mode = CHAT`) trước**, sau đó mới chuyển sang **Bước 2 (Vấn đáp, `mode = EXAM`)** khởi tạo từ chính phiên chat Bước 1 (`examSession.sourceSessionId == chatSession.sessionId`). Không chấp nhận phiên `EXAM` đứng độc lập (`sourceSessionId == null`). |
| **BR-ASN-02** | **Cổng mở khóa Bước 1 (Gatekeeper theo mốc thời gian)** | Phiên Chat Bước 1 phải có số lượt phản hồi AI (không tính lời chào mở đầu) đạt `>= assignment.minRequirement` (mặc định `5`) **trước hoặc tại thời điểm khởi tạo phiên Vấn đáp Bước 2** (`message.createdAt <= examSession.createdAt`). Chặn hoàn toàn hành vi mở Chat gửi 1 câu, bấm sang Vấn đáp rồi mới quay lại spam thêm tin nhắn Chat sau. |
| **BR-ASN-03** | **Điều kiện hoàn thành Bước 2 (Vấn đáp)** | Phiên Vấn đáp Bước 2 phải: (1) thuộc đúng học sinh và đúng nhân vật `assignment.targetId`; (2) có số câu hỏi `examSession.examQuestionCount >= assignment.examQuestionCount` (GV cấu hình trong khoảng `3..10`, mặc định `5`); (3) đã trả lời xong toàn bộ câu hỏi (`answeredQuestions == totalQuestions`, tức `finished = true`). |
| **BR-ASN-04** | **Công thức chấm điểm tổng hợp (30% Chat + 70% Vấn đáp)** | Bước 1 (Chat đủ `minRequirement` lượt) là điều kiện bắt buộc để mở khóa Bước 2 (`chatScore = min(10.0, chatTurnsBeforeExam / minRequirement * 10.0)`). Điểm Bước 2 Vấn đáp: `examScore = round2(min(10.0, (correct + 0.5 * partial) / totalQuestions * 10.0))`. **Điểm tổng bài tập thang 10**: `score = round2(min(10.0, 0.3 * chatScore + 0.7 * examScore))` (VD: hoàn thành 5/5 lượt chat và đạt 8.0/10 vấn đáp → `3.0 + 5.6 = 8.60` điểm). Gradebook hiển thị đầy đủ cả `messageCount` (Bước 1) và `examScore`, `examCorrectCount`, `examPartialCount`, `examIncorrectCount`, `examTotalQuestions` (Bước 2). |
| **BR-ASN-05** | **Chống tái sử dụng phiên giữa các bài tập** | Cả `chatSessionId` (Bước 1) lẫn `examSessionId` (Bước 2) chỉ được sử dụng cho **duy nhất 1 bài nộp** (bị khóa nếu đã tồn tại ở bất kỳ submission nào có trạng thái `SUBMITTED`, `LATE_SUBMITTED`, hoặc `INVALIDATED`). |
| **BR-ASN-06** | **Tự động tra cứu cặp phiên (Auto-Resolution)** | Khi gọi `/submit`: nếu FE gửi cả `chatSessionId` và `examSessionId`, Server xác thực khớp `examSession.sourceSessionId == chatSessionId`; nếu chỉ gửi `examSessionId`, Server tự lấy Bước 1 từ `sourceSessionId`; nếu gửi `{}` (rỗng), Server tự chọn phiên `EXAM` hợp lệ gần nhất của học sinh với nhân vật đó đã hoàn thành và chưa được sử dụng. |
| **BR-ASN-07** | **Tương thích dữ liệu cũ** | Bài nộp `AI_CHAT_ROLEPLAY` đã `SUBMITTED`/`LATE_SUBMITTED` trước thời điểm nâng cấp giữ nguyên điểm và lịch sử (`examSessionId = null`). Bài tập `AI_CHAT_ROLEPLAY` cũ chưa có `exam_question_count` mặc định áp dụng `5` câu vấn đáp khi học sinh mới nộp. |

### Nhóm B — Thử thách trí nhớ Bản đồ (`BATTLE_MAP_MEMORY`)

| Mã Rule | Tên Quy tắc | Chi tiết Nghiệp vụ & Ràng buộc Server-side |
| :--- | :--- | :--- |
| **BR-ASN-08** | **Điều kiện chọn Bối cảnh giao bài** | Chỉ cho phép tạo bài tập `BATTLE_MAP_MEMORY` khi `HistoricalContext` hợp lệ (Global hoặc Local của trường đã xuất bản) và có `battle_map` chấm điểm được (`mode == "custom"`, `imageUrl` không rỗng, có ít nhất 1 ký hiệu khác `label` và `step`). |
| **BR-ASN-09** | **Chấm điểm 100% Server-side (Zero Client-Side Trust)** | FE gửi toàn bộ JSON bản vẽ `battleMapAttempt` + `battleMapAspect` (giới hạn tối đa 200 ký hiệu, không nhận điểm từ client). Server dùng `BattleMapScorer` (port 1-1 thuật toán F1 hình học của hệ thống) đối chiếu trực tiếp với `historical_context.battle_map` trong DB để tính `mapAccuracyPercent` (`0.00–100.00%`). |
| **BR-ASN-10** | **Quy đổi điểm & lưu bằng chứng đối chiếu** | `minRequirement` là ngưỡng phần trăm mục tiêu (`1..100`, mặc định `100`). `score = round2(min(10.0, (mapAccuracyPercent / minRequirement) * 10.0))`. Server lưu cả `mapAttemptJson` và `mapResultJson` (`matches`, `missedIds`, `extraIds`) để học sinh và giáo viên xem đối chiếu trực quan. Học sinh bắt buộc đã gọi `/start` trước khi nộp. |

### Nhóm C — Đọc Visual Novel (`VISUAL_NOVEL_READING`)

| Mã Rule | Tên Quy tắc | Chi tiết Nghiệp vụ & Ràng buộc Server-side |
| :--- | :--- | :--- |
| **BR-ASN-11** | **Điều kiện chọn Kịch bản giao bài** | Chỉ cho phép tạo bài tập `VISUAL_NOVEL_READING` khi `HistoricalContext` hợp lệ và có `story_script` ở trạng thái `published` với nhiều hơn 1 node (`nodes.size() > 1`). |
| **BR-ASN-12** | **Xác thực hành trình đọc trên đồ thị (Anti-Skip)** | Khi nộp bài, FE gửi `visitedNodeIds`. Server dùng `StoryScriptGrader` kiểm chứng đối chiếu với `nodes[]` và `edges[]` trong DB: mọi node phải tồn tại, bắt đầu từ điểm khởi đầu, mọi bước chuyển liên tiếp phải có cạnh nối hợp lệ trong `edges[]`, và phải kết thúc tại một node `end` (nếu kịch bản có node `end`). |
| **BR-ASN-13** | **Tự chấm Checkpoint Quiz & Heartbeat thời gian đọc** | Endpoint `POST .../reading/heartbeat` được mở rộng cho `VISUAL_NOVEL_READING` (cùng cơ chế chống treo tab / chống giả mạo cửa sổ thời gian với `CONTEXT_READING`). Các node `kind = "quiz"` trên nhánh học sinh đi qua được Server tự chấm lại từ `node.data.correctId` trong DB. |
| **BR-ASN-14** | **Công thức điểm tổng hợp Visual Novel** | `completionScore = min(10.0, readingDurationSeconds / minRequirement * 10.0)` (`minRequirement` mặc định `30` giây). Nếu nhánh đã đi không có `quiz` node: `score = completionScore`. Nếu nhánh đã đi có `quiz` node (`vnQuizTotal > 0`): `score = 0.5 * completionScore + 0.5 * (vnQuizCorrect / vnQuizTotal * 10.0)`. |

### Nhóm D — Bảo vệ Toàn vẹn Nội dung Địa phương (Local Content Integrity)

| Mã Rule | Tên Quy tắc | Chi tiết Nghiệp vụ & Ràng buộc Server-side |
| :--- | :--- | :--- |
| **BR-ASN-15** | **Chặn xóa / làm hỏng nội dung đang giao bài** | Khi một Local Context đang được giao làm bài tập chưa bị `CANCELLED`: (1) chặn xóa bối cảnh nếu gắn với `CONTEXT_READING`, `BATTLE_MAP_MEMORY`, hoặc `VISUAL_NOVEL_READING`; (2) chặn sửa `battleMap` sang dạng không chấm được nếu đang có bài `BATTLE_MAP_MEMORY`; (3) chặn xóa hoặc gỡ xuất bản `storyScript` nếu đang có bài `VISUAL_NOVEL_READING`. |
