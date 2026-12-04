# AI Authoring (Visual Novel & Battle Map) — Trừ Token cho Giáo viên — FE Contract (Sprint 11)

- **Base path:** `/api/v1/ai-authoring`
- **Auth:** `Bearer <JWT>` với role `CONTENT_ADMIN` hoặc `TEACHER`
- **FE service hiện có:** `src/services/ai-authoring.service.ts`
- **Tài liệu liên quan (Sprint 10):** [local_visual_novel_fe_contract.md](../../sprint_10/fe_contracts/local_visual_novel_fe_contract.md) (mục 4 — AI viết kịch bản)

---

## 1. Thay đổi

Trước đây Giáo viên dùng AI soạn kịch bản visual novel hay lập kế hoạch bản đồ trận đánh thì **không bị trừ token**. Từ Sprint 11:

1. **Giáo viên bị trừ token** từ hạn mức trong ngày của mình (và quỹ token chung của trường), giống luồng chat.
2. **Content Admin không bị trừ** (giữ nguyên).
3. **Sửa lỗi poll job của Giáo viên:** trước đây `GET /jobs/{jobId}` và `DELETE /jobs/{jobId}` luôn trả `403` cho Giáo viên, vì BE không ghi nhận được người tạo job. Giờ đã chạy bình thường, nên Giáo viên dùng được *Tạo toàn bộ kịch bản* và *Lập kế hoạch bản đồ*.

> **Tương thích ngược:** URL, request body và response thành công giữ nguyên. Chỉ thêm một trường hợp lỗi `403` (mục 3) và trường `tokenUsage` trong response của `locate-anchors` (mục 4).

---

## 2. Endpoint bị tính token

| Endpoint | FE gọi từ | Kiểm tra hạn mức trước khi gọi AI | Thời điểm trừ token |
|---|---|---|---|
| `POST /story/generate` (`mode: "full"`, `async: true`) | `startStory` | Có | Khi `GET /jobs/{jobId}` **lần đầu** trả `status: "succeeded"` |
| `POST /story/generate` (`mode: "continue" \| "rewrite" \| "quiz"`) | `generateStoryPart` | Có | Ngay khi response trả về |
| `POST /battle-map/plan` (`async: true`) | `startBattlePlan` | Có | Khi `GET /jobs/{jobId}` **lần đầu** trả `status: "succeeded"` |
| `POST /battle-map/locate-anchors` | `locateAnchors` | Có | Ngay khi response trả về |
| `GET /jobs/{jobId}`, `DELETE /jobs/{jobId}` | `getJob`, `cancelJob` | Không | — |

Ghi chú:
- Một job chỉ bị trừ **một lần**, dù FE poll bao nhiêu lần sau khi đã `succeeded`.
- Job bị hủy (`DELETE`) hoặc `failed` thì **không** bị trừ.
- Số token bị trừ do BE tính theo chính sách tính giá nội bộ. FE **không tự tính** và **không hiển thị `tokenUsage` như số token đã bị trừ**, vì đó là số liệu thô của AI service.

---

## 3. Lỗi mới: hết hạn mức token (`403`)

Khi Giáo viên đã dùng hết hạn mức trong ngày, hoặc quỹ token của trường đã hết, các endpoint ở mục 2 trả lỗi **trước khi** gọi AI:

```json
{
  "success": false,
  "errorCode": 403,
  "status": "FORBIDDEN",
  "message": "AI_QUOTA_EXCEEDED: Bạn đã sử dụng hết hạn mức Token trong ngày của Giáo viên (đã bao gồm phần cấp cho học sinh). Bạn có thể tạo Ticket gửi Quản trị viên Trường (School Admin) để được cấp thêm hạn mức.",
  "timestamp": "2026-12-04T09:00:00"
}
```

Các lỗi `403` khác có thể gặp, dùng chung với luồng chat:

| `message` bắt đầu bằng | Ý nghĩa |
|---|---|
| `AI_QUOTA_EXCEEDED:` | Hết hạn mức token trong ngày hoặc quỹ trường đã hết |
| `ACCOUNT_DEACTIVATED:` | Tài khoản bị vô hiệu hóa |
| (khác) | Gói dịch vụ của trường hết hạn / chưa kích hoạt, hoặc tài khoản không thuộc trường nào |

**FE cần làm:** trong `story-ai-dialog.tsx`, `BattlePlanAiDialog.tsx` và nút gợi ý vị trí điểm mốc, khi nhận `403` thì hiển thị `message` (bỏ tiền tố `AI_QUOTA_EXCEEDED: ` nếu có), **không retry tự động**. Có thể dùng lại cách luồng chat đang xử lý `AI_QUOTA_EXCEEDED`.

> `403` từ `GET /jobs/{jobId}` có message `"Bạn không có quyền truy cập hoặc hủy tiến trình AI này."` vẫn giữ nghĩa cũ: job không phải của người gọi.

---

## 4. Response `locate-anchors` có thêm `tokenUsage`

```json
{
  "success": true,
  "data": {
    "anchors": [
      { "id": "cua-song", "found": true, "x": 61.5, "y": 48.2, "confidence": 0.7 },
      { "id": "bien", "found": false }
    ],
    "tokenUsage": { "promptTokens": 150, "completionTokens": 80, "totalTokens": 230 }
  }
}
```

`locateAnchors()` đang chỉ đọc `res.data.data.anchors` nên **không cần sửa**. `story/generate` và `battle-map/plan` vốn đã có `tokenUsage` trong kết quả.

---

## 5. Cập nhật số token còn lại trên giao diện

Response của ai-authoring **không** trả số token còn lại. Sau khi một lần soạn thành công (response đồng bộ trả về, hoặc job chuyển sang `succeeded`), FE gọi lại `GET /users/me`, hoặc invalidate query user hiện tại, để cập nhật số token hiển thị.

---

## 6. Checklist FE

- [ ] Xử lý `403 AI_QUOTA_EXCEEDED` ở dialog AI kịch bản, dialog AI bản đồ và gợi ý vị trí điểm mốc (mục 3).
- [ ] Refetch user sau khi soạn thành công (mục 5).
- [ ] Kiểm tra Giáo viên tạo được *toàn bộ kịch bản* và *kế hoạch bản đồ* dạng job (trước đây bị `403` khi poll).
- [ ] Giữ việc poll `GET /jobs/{jobId}` tới khi `succeeded` / `failed` / `cancelled` như hiện tại (`waitForJob`).
