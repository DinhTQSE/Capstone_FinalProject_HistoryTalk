# System Admin Dashboard — Bộ lọc theo từng Trường học (B2B School Filter) — FE API Contract (Sprint 11)

- **Base path:** `/api/v1/system-admin/dashboard`
- **Auth:** `Bearer <JWT>` với role `SYSTEM_ADMIN` (`@PreAuthorize("hasRole('SYSTEM_ADMIN')")`)
- **Tài liệu nền tảng (Sprint 10):** [system_dashboard_api_contract.md](../../sprint_10/fe_contracts/system_dashboard_api_contract.md) · [school_admin_dashboard_api_contract.md](../../sprint_10/fe_contracts/school_admin_dashboard_api_contract.md)

---

## 1. Mục tiêu & Phạm vi thay đổi

Trong Sprint 10, System Admin Dashboard đã hỗ trợ tách phân khúc `ALL | B2C | B2B` thông qua query param `scope`, nhưng khi chọn `B2B` chỉ xem được số liệu cộng gộp của **tất cả** trường học.

Từ Sprint 11, Backend bổ sung query param tùy chọn **`schoolId`** (`UUID`) cho **8 endpoint** theo phân khúc của `/api/v1/system-admin/dashboard/*` để System Admin có thể:
1. Chọn **Tất cả trường học** (mặc định, giữ nguyên 100% hành vi Sprint 10).
2. Chọn **một trường học cụ thể** để toàn bộ KPI, biểu đồ xu hướng, trạng thái đơn hàng/doanh thu nạp token, kho nội dung, hoạt động chat, nhân vật hot, quiz và thống kê token đều lọc riêng theo trường đó.

> **Tương thích ngược:** Nếu không truyền `schoolId`, mọi endpoint giữ nguyên hành vi và payload như Sprint 10.

---

## 2. Quy ước Query Parameters & Quy tắc Validation

### 2.1. Bảng Query Parameters chung

| Tham số | Kiểu | Bắt buộc | Mặc định | Mô tả |
|---|---|---|---|---|
| `from` | `YYYY-MM-DD` (ISO Date) | Không | `to - 29 ngày` | Ngày bắt đầu khoảng thống kê |
| `to` | `YYYY-MM-DD` (ISO Date) | Không | Hôm nay (UTC) | Ngày kết thúc khoảng thống kê (tối đa `180` ngày) |
| `granularity` | `day` \| `week` \| `month` \| `year` | Không | `day` | Độ phân giải chuỗi thời gian |
| `scope` | `ALL` \| `B2C` \| `B2B` \| `GLOBAL` \| `LOCAL` | Không | `ALL` | Phân khúc thống kê (`GLOBAL` -> `B2C`, `LOCAL` -> `B2B`) |
| `schoolId` | `UUID` | Không | `null` | ID của trường học cần lọc chi tiết trong B2B |

### 2.2. Quy tắc Validation & HTTP Status

| Trường hợp gọi API | Kết quả / HTTP Status | Chi tiết |
|---|---|---|
| Không truyền `schoolId` | `200 OK` | Tổng hợp toàn bộ theo `scope` như Sprint 10 |
| `scope=B2B` (hoặc `LOCAL`, `ALL`, bỏ trống) + `schoolId` hợp lệ | `200 OK` | Lọc toàn bộ dữ liệu theo đúng `schoolId` |
| `scope=B2C` (hoặc `GLOBAL`) + `schoolId` | `400 Bad Request` | `InvalidRequestException`: `"Không thể lọc theo trường học khi phân khúc là B2C"` |
| `schoolId` không tồn tại trong DB | `404 Not Found` | `ResourceNotFoundException`: `"Không tìm thấy trường học với ID: <schoolId>"` |
| `schoolId` sai định dạng UUID (hoặc chuỗi rỗng `?schoolId=`) | `400 Bad Request` | Spring không bind được kiểu `UUID` |

> **Lưu ý bắt buộc cho FE:** Khi người dùng chọn **"Tất cả trường học"** (hoặc chuyển `scope` sang `ALL` / `B2C`), FE phải **bỏ hẳn** query param `schoolId` (truyền `undefined` trong axios params, **tuyệt đối không gửi `schoolId=""`**).

---

## 3. API lấy danh sách Trường học cho Dropdown Filter

Sử dụng endpoint quản trị trường hiện có trong `AdminSchoolController`:

- **Endpoint:** `GET /api/v1/admin/schools`
- **Auth:** `Bearer <JWT>` (`SYSTEM_ADMIN`)
- **Query params:**

| Tham số | Kiểu | Mặc định | Mô tả |
|---|---|---|---|
| `search` | `string` | `""` | Tìm theo tên trường (`name`), mã trường (`schoolCode`) hoặc email liên hệ (`contactEmail`) |
| `page` | `int` | `1` | Trang **1-indexed** (`1` = trang đầu tiên) |
| `size` | `int` | `10` | Số phần tử mỗi trang (gợi ý truyền `size=100` khi load dropdown) |
| `sortBy` | `string` | `createdAt` | Trường sắp xếp hợp lệ: `createdAt` \| `name` \| `schoolCode` \| `totalSchoolTokenQuota` |
| `sortDirection` | `string` | `desc` | `asc` \| `desc` (gợi ý `sortBy=name&sortDirection=asc` cho dropdown) |

- **Response (`PaginatedApiResponse<SchoolResponse>`):**

```json
{
  "success": true,
  "message": "Lấy danh sách trường học thành công",
  "data": [
    {
      "id": "uuid",
      "name": "THPT Lê Hồng Phong",
      "schoolCode": "LHP-HCM",
      "address": "235 Nguyễn Văn Cừ, TP. Hồ Chí Minh",
      "contactEmail": "admin@lhp.edu.vn",
      "contactPhone": "02838398506",
      "packageType": "ENTERPRISE_SMALL",
      "recommendedStudents": 600,
      "totalSchoolTokenQuota": 435750000,
      "unallocatedTokenQuota": 435738671,
      "defaultDailyStudentQuota": 5000,
      "defaultDailyTeacherQuota": 5000,
      "subscriptionStartDate": "2026-09-01",
      "subscriptionEndDate": "2027-05-31",
      "renewedForNextYear": false,
      "nextPackageType": null,
      "nextCustomTokenQuota": null,
      "baseCustomTokenQuota": null,
      "maxStudents": 600,
      "maxTeachers": null,
      "localHistoryPolicyAccepted": true,
      "status": "ACTIVE",
      "createdAt": "2026-11-01T08:00:00"
    }
  ],
  "pagination": {
    "page": 1,
    "size": 100,
    "totalElements": 21,
    "totalPages": 1,
    "hasNext": false,
    "hasPrevious": false
  },
  "timestamp": "2026-12-01T06:50:00"
}
```

> **Lưu ý phân trang:** `GET /api/v1/admin/schools` dùng **1-based page** (`page=1` là trang đầu). Nếu dùng wrapper FE có `withServerPage` (chuyển 0-based sang 1-based), hãy truyền `page: 0`; nếu gọi axios trực tiếp, truyền `page: 1` và đọc tiếp các trang nếu `pagination.hasNext === true`.

---

## 4. Bảng tổng hợp Endpoints & Chi tiết Response khi có `schoolId`

### 4.1. Danh sách toàn bộ Dashboard Endpoints của System Admin

| Endpoint | Hỗ trợ `schoolId` | Hành vi khi truyền `schoolId` |
|---|---|---|
| `GET /api/v1/system-admin/dashboard/overview` | **Có** | Trả số liệu tổng quan của riêng trường + `schoolTokenOverview` đầy đủ và `systemHealth` thực tế của server |
| `GET /api/v1/system-admin/dashboard/users` | **Có** | Lọc `summary`, `byRole` (`SCHOOL_ADMIN`, `TEACHER`, `SCHOOL_STUDENT`), `trend` theo trường |
| `GET /api/v1/system-admin/dashboard/content` | **Có** | Lọc bối cảnh lịch sử, nhân vật và tài liệu Local của trường |
| `GET /api/v1/system-admin/dashboard/chat-activity` | **Có** | Lọc tổng phiên chat, `activeSessions` (2 phút), tin nhắn và xu hướng theo trường |
| `GET /api/v1/system-admin/dashboard/revenue` | **Có** | Lọc doanh thu đơn nạp token `SCHOOL_TOKEN_TOPUP` của riêng trường (`revenueByTier` = `[]`) |
| `GET /api/v1/system-admin/dashboard/payments` | **Có** | Lọc trạng thái đơn `SCHOOL_TOKEN_TOPUP` và xu hướng giao dịch theo trường |
| `GET /api/v1/system-admin/dashboard/quiz` | **Có** | Lọc quiz Local, tỷ lệ hoàn thành, `topQuizzes`, `topWrongQuestions` (có `questionContent`) theo trường |
| `GET /api/v1/system-admin/dashboard/tokens` | **Có** | Lọc tiêu thụ token theo khoảng ngày, kèm `schoolTokenManagement`, `tokenUsageByRole`, `topClassroomsByTokenUsage` |
| `GET /api/v1/system-admin/dashboard/system-health` | Không | Tình trạng máy chủ toàn hệ thống (không phụ thuộc trường) |
| `GET /api/v1/system-admin/dashboard/tiers` | Không | Chỉ áp dụng cho gói hội viên B2C (`CUSTOMER`) |
| `GET /api/v1/admin/dashboard` | Không | Tổng quan toàn nền tảng & JVM metrics (`jvmHealth`, `tokenSummary`, `platformOverview`) |

---

### 4.2. `GET /api/v1/system-admin/dashboard/overview?scope=B2B&schoolId={uuid}`

Trả về `DashboardOverviewResponse`. Khi có `schoolId`, Backend tái sử dụng dữ liệu chi tiết theo trường (giống `/school-admin/dashboard/overview`) nhưng giữ nguyên `systemHealth` thực tế của server:
- `users`: tổng, đang hoạt động, vô hiệu hóa, đã xóa mềm, mới hôm nay, mới tháng này của riêng trường.
- `roles`: `customers = 0`, `contentAdmins = 0`, `systemAdmins = 0`, còn `schoolAdmins`, `teachers`, `schoolStudents` là số lượng của riêng trường.
- `content`: chỉ đếm nội dung Local của trường (bao gồm cả `documents` gắn với bối cảnh/nhân vật của trường).
- `chat`: chỉ đếm phiên chat và tin nhắn của user thuộc trường.
- `topGlobalCharacters`: `[]`; `topCharacters` và `topLocalCharacters`: top nhân vật Local của riêng trường.
- `schoolTokenOverview`: **được điền đầy đủ** (null khi không lọc `schoolId`).

```json
{
  "users": {
    "total": 45,
    "active": 44,
    "inactive": 1,
    "deleted": 0,
    "newToday": 2,
    "newThisMonth": 15
  },
  "roles": {
    "customers": 0,
    "contentAdmins": 0,
    "systemAdmins": 0,
    "schoolAdmins": 1,
    "teachers": 4,
    "schoolStudents": 40
  },
  "content": {
    "historicalContexts": 2,
    "publishedHistoricalContexts": 2,
    "characters": 3,
    "publishedCharacters": 2,
    "documents": 5
  },
  "chat": {
    "sessions": 18,
    "messages": 74,
    "messagesToday": 8
  },
  "topCharacters": [
    {
      "characterId": "uuid",
      "name": "Trần Hưng Đạo (Địa phương)",
      "title": "Hưng Đạo Đại Vương",
      "imageUrl": "https://...",
      "totalMessages": 24,
      "userMessages": 12,
      "aiMessages": 12
    }
  ],
  "topGlobalCharacters": [],
  "topLocalCharacters": [
    {
      "characterId": "uuid",
      "name": "Trần Hưng Đạo (Địa phương)",
      "title": "Hưng Đạo Đại Vương",
      "imageUrl": "https://...",
      "totalMessages": 24,
      "userMessages": 12,
      "aiMessages": 12
    }
  ],
  "systemHealth": {
    "status": "UP",
    "lastCheckedAt": "2026-12-01T06:50:00"
  },
  "schoolTokenOverview": {
    "schoolId": "uuid",
    "schoolName": "THPT Lê Hồng Phong",
    "schoolCode": "LHP-HCM",
    "packageType": "ENTERPRISE_SMALL",
    "status": "ACTIVE",
    "subscriptionStartDate": "2026-09-01",
    "subscriptionEndDate": "2027-05-31",
    "renewedForNextYear": false,
    "nextPackageType": null,
    "totalClassrooms": 3,
    "totalTeachers": 4,
    "totalStudents": 40,
    "totalSchoolTokenQuota": 435750000,
    "unallocatedTokenQuota": 435738671,
    "allocatedTokens": 11329,
    "quotaUsagePercentage": 0.0,
    "tokensUsedByStudents": 9500,
    "tokensUsedByTeachers": 1829,
    "tokensUsedTotal": 11329,
    "studentTokenUsagePercentage": 83.9,
    "teacherTokenUsagePercentage": 16.1,
    "defaultDailyStudentQuota": 5000,
    "defaultDailyTeacherQuota": 5000,
    "pendingTokenBoostRequests": 1,
    "topupPaidOrders": 1,
    "topupTokensPurchased": 500000,
    "topupAmountPaid": 75000,
    "assignmentStats": {
      "totalSubmissions": 30,
      "completedRate": 80.0,
      "lateSubmittedRate": 10.0,
      "notStartedRate": 10.0
    }
  }
}
```

---

### 4.3. `GET /api/v1/system-admin/dashboard/users?scope=B2B&schoolId={uuid}&from=...&to=...&granularity=...`

- **Response (`DashboardUserAnalyticsResponse`):**
  - `summary`: `{ total, active, inactive, deleted, recentlyActive }` (chỉ tính user thuộc `schoolId`).
  - `byRole`: `[ { "role": "SCHOOL_ADMIN", "count": ... }, { "role": "TEACHER", "count": ... }, { "role": "SCHOOL_STUDENT", "count": ... } ]`.
  - `trend`: `[ { "date": "YYYY-MM-DD", "newUsers": ..., "activeUsers": ... } ]` theo `granularity` (`day` | `week` | `month` | `year`).

---

### 4.4. `GET /api/v1/system-admin/dashboard/content?scope=B2B&schoolId={uuid}`

- **Response (`DashboardContentSummaryResponse`):**
  - `historicalContexts`: `{ total, published, active }` của trường.
  - `characters`: `{ total, published, active }` của trường.
  - `documents`: `{ total, active }` gắn với bối cảnh/nhân vật của trường.
  - `localHistoricalContexts` và `localCharacters`: giống `historicalContexts` và `characters` của trường.

---

### 4.5. `GET /api/v1/system-admin/dashboard/chat-activity?scope=B2B&schoolId={uuid}&from=...&to=...&granularity=...`

- **Response (`DashboardChatActivityResponse`):**
  - `summary`: `{ sessions, activeSessions, messages, userMessages, aiMessages, sessionsToday, messagesToday }` (chỉ tính user thuộc trường; `activeSessions` tính theo cửa sổ 2 phút gần nhất).
  - `trend`: `[ { "date": "YYYY-MM-DD", "sessions": ..., "messages": ... } ]`.

---

### 4.6. `GET /api/v1/system-admin/dashboard/revenue?scope=B2B&schoolId={uuid}&from=...&to=...&granularity=...`

- Chỉ tính các `payment_order` có `order_type = 'SCHOOL_TOKEN_TOPUP'` và `school_id = :schoolId`.
- `revenueByTier` luôn trả `[]`.

```json
{
  "summary": {
    "totalRevenue": 600000,
    "revenueToday": 0,
    "revenueThisMonth": 300000,
    "revenueThisYear": 600000,
    "paidOrders": 2,
    "averageOrderValue": 300000
  },
  "ordersByStatus": [
    { "status": "PENDING", "count": 1 },
    { "status": "PAID", "count": 2 },
    { "status": "CANCELLED", "count": 0 },
    { "status": "EXPIRED", "count": 0 },
    { "status": "FAILED", "count": 0 }
  ],
  "revenueByTier": [],
  "trend": [
    { "date": "2026-12-01", "revenue": 0, "paidOrders": 0 }
  ]
}
```

---

### 4.7. `GET /api/v1/system-admin/dashboard/payments?scope=B2B&schoolId={uuid}&from=...&to=...&granularity=...`

- Chỉ tính đơn hàng `SCHOOL_TOKEN_TOPUP` và các `payment_transaction` thuộc các đơn đó của `schoolId`.

```json
{
  "summary": {
    "totalOrders": 3,
    "pendingOrders": 1,
    "paidOrders": 2,
    "cancelledOrders": 0,
    "expiredOrders": 0,
    "failedOrders": 0,
    "successfulTransactions": 2,
    "failedTransactions": 0
  },
  "transactionTrend": [
    { "date": "2026-12-01", "success": 0, "failed": 0 }
  ]
}
```

---

### 4.8. `GET /api/v1/system-admin/dashboard/quiz?scope=B2B&schoolId={uuid}&from=...&to=...&granularity=...`

- **Response (`DashboardQuizAnalyticsResponse`):**
  - `summary`: `{ totalQuizzes, publishedQuizzes, draftQuizzes, deletedQuizzes, startedSessions, completedSessions, completionRate, averageScorePercentage }` của riêng trường.
  - `sessionsTrend`: `[ { "date": "YYYY-MM-DD", "started": ..., "completed": ... } ]`.
  - `topQuizzes`: `[ { "quizId": "uuid", "title": "...", "level": null, "startedSessions": ..., "completedSessions": ..., "averageScorePercentage": ... } ]`.
  - `topWrongQuestions`: `[ { "questionId": "uuid", "questionContent": "...", "quizId": "uuid", "quizTitle": "...", "wrongAnswers": ..., "totalAnswers": ..., "wrongRate": ... } ]`.

---

### 4.9. `GET /api/v1/system-admin/dashboard/tokens?scope=B2B&schoolId={uuid}&from=...&to=...&granularity=...`

- Trả về `DashboardTokenUsageResponse` đầy đủ số liệu token của riêng trường:
  - `summary`: `promptTokens`, `completionTokens`, `totalTokens` lọc theo khoảng `from..to` của trường; `remainingTokens` bằng `unallocatedTokenQuota` (quỹ chung còn lại của trường); `estimatedCost` tính theo đơn giá hiện hành của BE (`Math.round(totalTokens * 0.15)`).
  - `tokenBalanceByTier`: luôn trả `[]`.
  - `topUsersByTokenUsage`: top học sinh/giáo viên tiêu thụ nhiều token nhất trong khoảng `from..to` thuộc trường.
  - **Các trường mở rộng được điền khi có `schoolId`** (`null` khi không có `schoolId`):
    - `schoolTokenManagement`: thông tin gói, quỹ tổng/còn lại/đã dùng, tách tỷ trọng học sinh vs giáo viên, định mức ngày mặc định, số request boost đang chờ, số đơn topup.
    - `tokenUsageByRole`: breakdown giữa `SCHOOL_STUDENT` và `TEACHER`.
    - `topClassroomsByTokenUsage`: top 5 lớp tiêu thụ nhiều token nhất trong trường.

```json
{
  "summary": {
    "promptTokens": 3200,
    "completionTokens": 4981,
    "totalTokens": 8181,
    "remainingTokens": 435738671,
    "averageRemainingTokens": 4800.0,
    "usersOutOfTokens": 0,
    "estimatedCost": 1227
  },
  "trend": [
    {
      "date": "2026-12-01",
      "promptTokens": 400,
      "completionTokens": 600,
      "totalTokens": 1000
    }
  ],
  "tokenBalanceByTier": [],
  "topUsersByTokenUsage": [
    {
      "uid": "uuid",
      "userName": "lhp_hs_01",
      "email": "hs01@lhp.edu.vn",
      "tierId": null,
      "tierTitle": "SCHOOL_STUDENT",
      "promptTokens": 500,
      "completionTokens": 800,
      "totalTokens": 1300,
      "remainingTokens": 3700
    }
  ],
  "schoolTokenManagement": {
    "schoolId": "uuid",
    "schoolName": "THPT Lê Hồng Phong",
    "schoolCode": "LHP-HCM",
    "packageType": "ENTERPRISE_SMALL",
    "status": "ACTIVE",
    "subscriptionStartDate": "2026-09-01",
    "subscriptionEndDate": "2027-05-31",
    "renewedForNextYear": false,
    "nextPackageType": null,
    "totalSchoolTokenQuota": 435750000,
    "unallocatedTokenQuota": 435738671,
    "allocatedTokens": 11329,
    "quotaUsagePercentage": 0.0,
    "tokensUsedByStudents": 9500,
    "tokensUsedByTeachers": 1829,
    "tokensUsedTotal": 11329,
    "studentTokenUsagePercentage": 83.9,
    "teacherTokenUsagePercentage": 16.1,
    "defaultDailyStudentQuota": 5000,
    "defaultDailyTeacherQuota": 5000,
    "pendingTokenBoostRequests": 1,
    "topupPaidOrders": 1,
    "topupTokensPurchased": 500000,
    "topupAmountPaid": 75000
  },
  "tokenUsageByRole": [
    {
      "role": "SCHOOL_STUDENT",
      "users": 40,
      "promptTokens": 2700,
      "completionTokens": 4100,
      "totalTokens": 6800,
      "usagePercentage": 83.1,
      "defaultDailyQuota": 5000
    },
    {
      "role": "TEACHER",
      "users": 4,
      "promptTokens": 500,
      "completionTokens": 881,
      "totalTokens": 1381,
      "usagePercentage": 16.9,
      "defaultDailyQuota": 5000
    }
  ],
  "topClassroomsByTokenUsage": [
    {
      "classroomId": "uuid",
      "className": "10A1",
      "classCode": "LHP-HCM-10A1-2026",
      "gradeLevel": 10,
      "academicYear": 2026,
      "status": "ACTIVE",
      "teacherName": "Nguyễn Văn A",
      "teacherUid": "uuid",
      "studentCount": 35,
      "tokensUsedTotal": 5000,
      "tokensUsedToday": 400,
      "percentageOfSchoolUsage": 44.1
    }
  ]
}
```

---

## 5. Hướng dẫn bàn giao & Checklist triển khai cho FE

### 5.1. Luồng UI/State đề xuất trên `/staff/admin`

1. **Hiển thị Dropdown Trường học theo ngữ cảnh:**
   - Chỉ hiển thị dropdown **"Trường học"** (hỗ trợ tìm kiếm theo `name` và `schoolCode`) ngay trên thanh **Phân khúc** khi `scope === "B2B"`.
   - Mặc định là **"Tất cả trường học"** (giá trị nội bộ không gửi `schoolId` lên API).
   - Khi chuyển `scope` từ `B2B` sang `ALL` hoặc `B2C`, tự động reset `selectedSchoolId` về rỗng để tránh gửi `schoolId` kèm `scope=B2C` gây lỗi `400`.
2. **Truyền params vào toàn bộ hooks dashboard:**
   - `useAdminOverview`, `useAdminContentSummary`: truyền `{ scope, ...(activeSchoolId ? { schoolId: activeSchoolId } : {}) }`.
   - `useAdminUserAnalytics`, `useAdminChatActivity`, `useAdminPaymentAnalytics`, `useAdminRevenueAnalytics`, `useAdminQuizAnalytics`, `useAdminTokenAnalytics`: truyền `{ from, to, granularity, scope, ...(activeSchoolId ? { schoolId: activeSchoolId } : {}) }`.
3. **Liên kết nhanh:** Khi đang lọc 1 trường, có thể hiển thị nút **"Bỏ lọc"** và link **"Chi tiết trường"** dẫn sang `/staff/admin/schools/{schoolId}`.

### 5.2. Mapping các KPI Card (Row 1 & Row 1b) khi đang lọc 1 trường (`isSchoolFiltered`)

Lưu ý `GET /api/v1/admin/dashboard` là số liệu toàn nền tảng (không lọc theo `schoolId`), nên khi đang chọn 1 trường cụ thể:
- **Card Doanh thu:** giữ nguồn từ `/revenue` (hiển thị tiêu đề *"Doanh thu trường"*).
- **Card Quỹ token:** lấy từ `overview.schoolTokenOverview` (`totalSchoolTokenQuota`, `tokensUsedTotal`, `unallocatedTokenQuota`, `packageType`, `status`, `totalClassrooms`) thay cho `comprehensive.tokenSummary.totalTokensB2bAllocated`.
- **Card Token đã dùng (thay thế ô Token B2C khi lọc trường):** lấy từ `overview.schoolTokenOverview` (`tokensUsedTotal`, kèm breakdown `tokensUsedByStudents` / `tokensUsedByTeachers` và `%`).
- **Card Token trong khoảng:** lấy từ `/tokens?scope=B2B&schoolId=...` (`tokenAnalytics.summary.totalTokens`, `promptTokens`, `completionTokens`) và tổng quiz của trường từ `quiz.summary.totalQuizzes`.
- **Card CPU JVM & Bộ nhớ JVM:** tiếp tục lấy từ `GET /api/v1/admin/dashboard` (`jvmHealth`).

### 5.3. Checklist TypeScript Types bên FE

- `admin.dashboard.service.ts`:
  - Bổ sung `schoolId?: string` vào `DashboardScopeParams` (các type `UserAnalyticsParams`, `ChatActivityParams`, `PaymentAnalyticsParams` kế thừa interface này sẽ tự có `schoolId`).
  - Bổ sung `schoolTokenOverview?: DashboardSchoolTokenOverview | null` vào `DashboardOverviewData`.
- `admin.user.service.ts`:
  - Bổ sung `schoolId?: string` vào `TokenAnalyticsParams`.

### 5.4. Checklist test tích hợp FE–BE

1. Chọn phân khúc `B2B · Trường học`, mặc định **"Tất cả trường học"**: kiểm tra network request **không có** query param `schoolId`; toàn bộ số liệu giữ nguyên như Sprint 10.
2. Chọn 1 trường cụ thể trong dropdown: kiểm tra cả 8 API `/system-admin/dashboard/{overview,users,content,chat-activity,revenue,payments,quiz,tokens}` đều gửi `?scope=B2B&schoolId=<uuid>` và trả `200 OK`, không còn card nào hiển thị số liệu gộp toàn hệ thống ngoài `CPU JVM` / `Bộ nhớ JVM` / `Sức khỏe máy chủ`.
3. Đổi `from`/`to` và `granularity` (`Ngày` / `Tuần` / `Tháng` / `Năm`) khi đang lọc 1 trường: trend chart người dùng, doanh thu, thanh toán, quiz, token cập nhật đúng và không lỗi `4xx`/`5xx`.
4. Chuyển từ `B2B` (đang chọn trường) sang `B2C` hoặc `ALL`: `schoolId` được xóa sạch trước khi gọi API (không bị lỗi `400`).
5. Bấm **"Bỏ lọc"** hoặc chọn lại **"Tất cả trường học"**: dashboard quay lại số liệu tổng B2B.
