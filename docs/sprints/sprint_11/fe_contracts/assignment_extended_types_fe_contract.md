# 📑 FE API CONTRACT: MỞ RỘNG BÀI TẬP (BẢN ĐỒ TRÍ NHỚ, VISUAL NOVEL & CHAT–VẤN ĐÁP 2 BƯỚC)
> **Sprint:** Sprint 11  
> **Phụ trách Backend:** 🟢 Võ Đồng Đức Khải (`KhaiVDD`)  
> **Base URL:** `/Historical-tell/api/v1`  
> **Business Rules & Sơ đồ luồng:** [assignment_extended_types_and_chat_exam_rules.md](../business_flows/assignment_extended_types_and_chat_exam_rules.md)  
> **Contract nền tảng:** [Sprint 6 Assignment Contract](../../sprint_6/fe_contracts/assignment_management_and_submission_api_contract.md) & [Sprint 9 Chat Exam Mode Contract](../../sprint_9/fe_contracts/chat_exam_mode_api_contract.md)

---

## 1. Tóm tắt Thay đổi cho Frontend

Không tạo endpoint mới — mở rộng trực tiếp bộ API `/api/v1/teacher/assignments/*` và `/api/v1/student/assignments/*` đang có, tái sử dụng toàn bộ API Chat/Exam, Battle Map và Visual Novel đã có sẵn:

1. **Enum `AssignmentType`** thêm 2 giá trị mới:
   ```typescript
   export type AssignmentType =
     | "CONTEXT_READING"       // Đọc bối cảnh lịch sử
     | "AI_CHAT_ROLEPLAY"      // 2 bước: Bước 1 Chat nhập vai -> Bước 2 Vấn đáp (mode="EXAM")
     | "QUIZ_TEST"             // Trắc nghiệm
     | "BATTLE_MAP_MEMORY"     // Mới: Thử thách trí nhớ lược đồ trận đánh
     | "VISUAL_NOVEL_READING"; // Mới: Đọc & tương tác Visual Novel
   ```
2. **Giáo viên tạo/sửa bài (`POST`/`PUT /teacher/assignments`)**: thêm trường optional `examQuestionCount` (`3..10`, mặc định `5` cho `AI_CHAT_ROLEPLAY`).
3. **Học sinh đọc Visual Novel**: dùng chung `POST /student/assignments/{id}/reading/heartbeat` giống `CONTEXT_READING`.
4. **Học sinh nộp bài (`POST /student/assignments/{id}/submit`)**: mở rộng payload theo từng loại bài tập (Server tự chấm 100%, FE tuyệt đối không gửi điểm số).

---

## 2. Tạo & Cập nhật Bài tập (Teacher Portal)

### `POST /api/v1/teacher/assignments`

| `assignmentType` | `targetId` | `minRequirement` (mặc định) | `examQuestionCount` | Điều kiện Target hợp lệ |
| :--- | :--- | :--- | :--- | :--- |
| `AI_CHAT_ROLEPLAY` | `characterId` | Số lượt chat Bước 1 (`5`) | `3..10` (mặc định `5`) | Nhân vật Global hoặc Local đã duyệt của trường |
| `BATTLE_MAP_MEMORY` | `contextId` | Ngưỡng % đạt 10đ (`100`, tối đa `100`) | `null` | Bối cảnh có `battleMap.mode === "custom"`, `imageUrl` khác rỗng, có >= 1 symbol khác `label`/`step` |
| `VISUAL_NOVEL_READING` | `contextId` | Số giây đọc tối thiểu (`30`) | `null` | Bối cảnh có `storyScript.status === "published"` và `nodes.length > 1` |
| `CONTEXT_READING` | `contextId` | Số giây đọc (`180`) | `null` | Bối cảnh hợp lệ |
| `QUIZ_TEST` | `quizId` | `1` | `null` | Quiz đã xuất bản hợp lệ |

#### Ví dụ Request: Tạo bài Chat + Vấn đáp 2 bước
```json
{
  "classId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "title": "Phỏng vấn & Vấn đáp với Ngô Quyền",
  "description": "Bước 1: Trò chuyện tối thiểu 5 lượt. Bước 2: Hoàn thành 5 câu vấn đáp.",
  "assignmentType": "AI_CHAT_ROLEPLAY",
  "targetId": "7c12f4b0-3d89-4a92-b432-11a5b8e90c23",
  "deadline": "2026-12-20T23:59:59",
  "minRequirement": 5,
  "examQuestionCount": 5
}
```

#### Ví dụ Request: Tạo bài Thử thách trí nhớ Bản đồ
```json
{
  "classId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "title": "Vẽ lại lược đồ Chiến thắng Bạch Đằng 938",
  "assignmentType": "BATTLE_MAP_MEMORY",
  "targetId": "c83b23e1-7e89-4912-a1b2-998877665544",
  "deadline": "2026-12-20T23:59:59",
  "minRequirement": 100
}
```

#### Ví dụ Request: Tạo bài Đọc Visual Novel
```json
{
  "classId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "title": "Trải nghiệm Visual Novel: Khởi nghĩa Hai Bà Trưng",
  "assignmentType": "VISUAL_NOVEL_READING",
  "targetId": "c83b23e1-7e89-4912-a1b2-998877665544",
  "deadline": "2026-12-20T23:59:59",
  "minRequirement": 30
}
```

---

## 3. Nộp bài & Tự động Chấm điểm (Student Portal)

### `POST /api/v1/student/assignments/{assignmentId}/submit`

#### Trường hợp A: `AI_CHAT_ROLEPLAY` (2 bước: Chat → Vấn đáp)
- **Bước 1:** Học sinh trò chuyện với nhân vật (`POST /chat/sessions` với `mode: "CHAT"`), đạt tối thiểu `minRequirement` lượt AI phản hồi (**30% tổng điểm**).
- **Bước 2:** Từ chính phiên chat Bước 1 đó, học sinh bấm bắt đầu Vấn đáp (`POST /chat/sessions` với `mode: "EXAM"`, `sourceSessionId: <chatSessionId Bước 1>`, `examQuestionCount: <assignment.examQuestionCount>`), và trả lời hết các câu hỏi đến khi `exam.finished === true` (**70% tổng điểm**).
- **Công thức điểm tổng (thang 10):** `score = round2(min(10.0, 0.3 * chatScore + 0.7 * examScore))`.
- **Nộp bài:** Gửi `examSessionId` (kèm optional `chatSessionId`) hoặc gửi `{}` để BE tự động tra cứu cặp phiên gần nhất chưa sử dụng:
```json
{
  "chatSessionId": "d94c34e2-8f90-4823-b2c3-112233445566",
  "examSessionId": "e15d45f3-9a01-4934-c3d4-223344556677"
}
```

#### Trường hợp B: `BATTLE_MAP_MEMORY` (Thử thách trí nhớ lược đồ)
- Học sinh bấm `/start`, vẽ lại lược đồ trong `BattleMapEditor` (`mode="practice"`), rồi bấm Nộp bài gửi đối tượng `BattleMap` vừa vẽ và tỷ lệ `width / height` ảnh nền:
```json
{
  "battleMapAttempt": {
    "version": 1,
    "mode": "custom",
    "imageUrl": "https://cdn.historytalk.vn/maps/bach-dang.png",
    "imageSource": "",
    "factions": [{ "id": "a", "name": "Quân Ngô Quyền", "color": "#c0392b" }],
    "symbols": [
      { "id": "u1", "type": "stakes", "factionId": "a", "label": "", "x": 50, "y": 50, "size": 14, "rotation": 0, "points": [{ "x": 40, "y": 50 }, { "x": 60, "y": 50 }] }
    ]
  },
  "battleMapAspect": 1.5
}
```

#### Trường hợp C: `VISUAL_NOVEL_READING` (Đọc Visual Novel)
- Học sinh bấm `/start`, đọc truyện trong Visual Novel player (FE gọi `POST /student/assignments/{id}/reading/heartbeat` định kỳ giống `CONTEXT_READING`, đồng thời lưu lại mảng `visitedNodeIds` và map `storyQuizAnswers` từ `useStoryEngine`).
- Khi tới node `end`, học sinh bấm Nộp bài:
```json
{
  "visitedNodeIds": ["n-1", "n-2", "n-q1", "n-end"],
  "storyQuizAnswers": {
    "n-q1": "ans-correct-id"
  },
  "finalActiveDeltaSeconds": 4
}
```

---

## 4. Các trường mới trong Response DTOs

### `TeacherAssignmentResponse` & `AssignmentGradebookResponse`
- Thêm: `examQuestionCount?: number | null`

### `StudentAssignmentResponse`, `StudentSubmissionResponse`, `SubmissionItemResponse`
Các trường bổ sung (các trường không thuộc loại bài tập hiện tại có giá trị `null`):
```typescript
{
  // AI_CHAT_ROLEPLAY (2 bước)
  examQuestionCount?: number | null;     // Chỉ trên StudentAssignmentResponse / TeacherAssignmentResponse / Gradebook
  chatSessionId?: string | null;         // Phiên chat Bước 1
  examSessionId?: string | null;         // Phiên vấn đáp Bước 2
  examScore?: number | null;             // Điểm vấn đáp Bước 2 (thang 10)
  examCorrectCount?: number | null;
  examPartialCount?: number | null;
  examIncorrectCount?: number | null;
  examTotalQuestions?: number | null;

  // BATTLE_MAP_MEMORY
  mapAccuracyPercent?: number | null;    // Độ chính xác (%) 0.00 - 100.00
  mapResult?: {                          // Có trên StudentSubmissionResponse & SubmissionItemResponse
    percent: number;
    matches: { answerId: string; attemptId: string; score: number }[];
    missedIds: string[];
    extraIds: string[];
    answerCount: number;
    attemptCount: number;
  } | null;

  // VISUAL_NOVEL_READING
  vnCompletedNodesCount?: number | null; // Số node đã đi qua (không tính node start)
  vnQuizCorrectCount?: number | null;    // Số câu checkpoint quiz đúng
  vnQuizTotalCount?: number | null;      // Tổng số câu checkpoint quiz trên nhánh đã đi
  vnEndNodeId?: string | null;           // ID node kết thúc đã đi tới
}
```

---

## 5. Bảng Mã Lỗi Mới (`400 Bad Request`)

| Tình huống | Message từ Backend |
| :--- | :--- |
| Giao `BATTLE_MAP_MEMORY` cho bối cảnh chưa có lược đồ chấm được | `Bối cảnh này chưa có lược đồ trận đánh có thể chấm điểm (cần mode='custom', ảnh nền và ít nhất 1 ký hiệu chiến thuật)` |
| Giao `BATTLE_MAP_MEMORY` với `minRequirement > 100` | `Ngưỡng độ chính xác bản đồ (minRequirement) tối đa là 100%` |
| Giao `VISUAL_NOVEL_READING` cho bối cảnh chưa có kịch bản published | `Bối cảnh này chưa có kịch bản Visual Novel đã xuất bản để giao bài tập` |
| Giao `AI_CHAT_ROLEPLAY` với `examQuestionCount` ngoài `[3, 10]` | `Số câu vấn đáp tối thiểu là 3` / `Số câu vấn đáp tối đa là 10` |
| Nộp `AI_CHAT_ROLEPLAY` bằng phiên `EXAM` không có `sourceSessionId` | `Bạn phải hoàn thành Bước 1 (Chat với nhân vật) rồi khởi tạo Bước 2 (Vấn đáp) từ chính cuộc trò chuyện đó` |
| Nộp `AI_CHAT_ROLEPLAY` khi Bước 1 chưa đủ lượt chat trước lúc mở Bước 2 | `Bước 1 chưa đạt yêu cầu: bạn cần hoàn thành tối thiểu X lượt hỏi–đáp với nhân vật trước khi chuyển sang Bước 2 (hiện có Y lượt)` |
| Nộp `AI_CHAT_ROLEPLAY` khi Bước 2 thiếu số câu hoặc chưa trả lời xong | `Buổi vấn đáp Bước 2 phải có tối thiểu X câu hỏi...` / `Bạn chưa hoàn thành tất cả câu hỏi trong buổi vấn đáp Bước 2 (A/B câu)` |
| Nộp `AI_CHAT_ROLEPLAY` dùng lại phiên Chat hoặc Vấn đáp của bài tập khác | `Phiên trò chuyện Bước 1 này đã được sử dụng...` / `Phiên vấn đáp này đã được sử dụng...` |
| Nộp `BATTLE_MAP_MEMORY` khi chưa gọi `/start` hoặc thiếu `battleMapAttempt` | `Vui lòng bắt đầu làm bài tập thử thách trí nhớ bản đồ trước khi nộp bài` / `Vui lòng gửi bản vẽ lược đồ trận đánh trước khi nộp bài` |
| Nộp `VISUAL_NOVEL_READING` chưa tới node `end` hoặc nhảy cóc node | `Bạn cần đọc đến hết kịch bản Visual Novel trước khi nộp bài` / `Hành trình đọc kịch bản không hợp lệ (bước chuyển không có trong kịch bản)` |
