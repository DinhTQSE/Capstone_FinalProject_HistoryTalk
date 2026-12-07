# 02. WF-01 Deep-Dive: B2B School Onboarding, Classroom Setup & Bulk Student Enrollment

> **Trọng tâm bảo vệ của Trần Quốc Dinh:** Đây là **Module B2B SaaS cốt lõi do Dinh sở hữu toàn phần** (`F-01`, `F-02`, `F-03`, `DS-01a/b`). Trong **kịch bản demo 7 phút trên sân khấu** ([`WF1_DEFENSE_DEMO_SCRIPT.md`](../wf1_defense/WF1_DEFENSE_DEMO_SCRIPT.md)), các mảnh nổi bật được bấm trực tiếp là **Pure Shared Pool, Hạn mức Token ngày cho cả Học sinh & Giáo viên, Luồng Token Boost 3 cấp & Nạp quỹ PayOS** (cùng hệ thống **Analytics cấp trường** tại [01_ARCHITECTURE](./01_ARCHITECTURE_SECURITY_DB_DEVOPS.md)); còn **B2B Onboarding, Tạo lớp, Bulk CSV Import (`DS-01a/b`) & Academic Rollover** luôn sẵn sàng ở **Phụ lục A (Q&A Backup)**. Tài liệu này đi sâu tới từng class, method, Design Pattern, edge case, và bộ câu hỏi phản biện chuyên sâu cho WF-01.

---

## 1. Bức tranh Nghiệp vụ, Actors & State Machines

### 1.1 Các Actors & Vai trò tham gia
| Role (`UserRole`) | Trách nhiệm trong WF-01 | Khu vực FE |
|---|---|---|
| **Anonymous / School Representative** | Xem gói B2B, dùng máy tính báo giá `/for-schools`, gửi form đăng ký báo giá | `app/(marketing)/for-schools` |
| **`SYSTEM_ADMIN`** | Duyệt báo giá B2B (tự động cấp trường + School Admin), hoặc tạo thủ công trường & tài khoản `SCHOOL_ADMIN` | `app/staff/admin/schools/*` |
| **`SCHOOL_ADMIN`** | Đổi mật khẩu lần đầu, quản lý Teacher/Student, cấu hình chính sách Token ngày, tạo/sửa/xóa Classroom, import CSV toàn trường/theo lớp, nạp thêm token PayOS, chuyển năm học (Rollover) | `app/school/*` |
| **`TEACHER`** | Tạo lớp tự nhận phụ trách, import CSV hoặc thêm/chuyển học sinh trong phạm vi lớp được giao | `app/(app)/classes`, `teaching` |
| **`SCHOOL_STUDENT`** | Đăng nhập lần đầu (bắt buộc đổi mật khẩu mặc định), xem lớp đã tham gia và hạn mức token ngày | `app/(app)/classes`, `home` |

### 1.2 State Machines cốt lõi của WF-01
```mermaid
stateDiagram-v2
    [*] --> PENDING : "submitQuoteRequest()"
    PENDING --> CONTACTED : "updateQuoteStatus()"
    PENDING --> REJECTED : "updateQuoteStatus()"
    CONTACTED --> APPROVED : "approveQuoteAndProvisionSchool()"
    PENDING --> APPROVED : "approveQuoteAndProvisionSchool()"
```

```mermaid
stateDiagram-v2
    [*] --> ACTIVE : "createSchool() / approveQuote (01/09 - 31/05)"
    ACTIVE --> EXPIRED : "today > subscriptionEndDate (Guard Interceptor)"
    ACTIVE --> SUSPENDED : "Admin khoa thu cong"
    EXPIRED --> ACTIVE : "renewSchoolSubscription() -> activateRenewedSubscription() (+20% rollover)"
```

---

## 2. Luồng End-to-End Chi tiết (Trỏ thẳng vào Code)

```mermaid
sequenceDiagram
    actor Admin as "System Admin / School Admin"
    participant FE as "Next.js FE (student-import.ts / school.service.ts)"
    participant Ctrl as "AdminSchool / Classroom / Student Controller"
    participant Svc as "B2bQuote / SchoolMgmt / Classroom / Import Service"
    participant DB as "PostgreSQL (schools, users, classrooms, class_students)"

    Admin->>FE: "1. Duyet B2B Quote hoac Tao Truong + School Admin"
    FE->>Ctrl: "POST /api/v1/admin/b2b-quotes/{id}/approve"
    Ctrl->>Svc: "B2bQuoteServiceImpl.approveQuoteAndProvisionSchool()"
    Svc->>DB: "Save School (pool, 01/09-31/05) + User(SCHOOL_ADMIN, mustChangePassword=true)"

    Admin->>FE: "2. School Admin login -> Doi mat khau -> Tao Giao vien & Lop"
    FE->>Ctrl: "POST /api/v1/classrooms"
    Ctrl->>Svc: "ClassroomServiceImpl.createClassroom() + SmartClassCodeGenerator"
    Svc->>DB: "Save Classroom (code: {SCHOOL}-{CLASS}-{YEAR})"

    Admin->>FE: "3. Upload CSV hoc sinh (Wizard kiem tra client-side)"
    FE->>Ctrl: "POST /api/v1/classrooms/{classId}/students/import-csv"
    Ctrl->>Svc: "ClassroomStudentServiceImpl -> StudentImportServiceImpl -> ClassroomImportProcessor"
    Svc->>DB: "Validate tung dong -> Tao User(mustChangePassword=true) + ClassStudent(ACTIVE)"
```

### Luồng 2.1: B2B Quote Calculator & Tự động Khởi tạo Trường (`B2bQuoteServiceImpl`)
- **Controller:** [B2bQuoteController.java#L42-L108](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/school/B2bQuoteController.java#L42-L108) (3 endpoint `/api/v1/b2b/**` mở public trong `SecurityConfig`; 4 endpoint `/api/v1/admin/b2b-quotes/**` khóa `SYSTEM_ADMIN`).
- **Công thức định giá trong code** ([B2bQuoteServiceImpl.java#L43-L238](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/school/B2bQuoteServiceImpl.java#L43-L238)):
  - Học sinh: `5,000 tokens/ngày * 4 ngày/tuần * 35 tuần = 700,000 tokens/năm` (`* 0.15 VND = 105,000đ` + `7,000đ` phí DB/Quiz = `112,000đ/năm`).
  - Giáo viên: `5,000 tokens/ngày * 6 ngày/tuần * 35 tuần = 1,050,000 tokens/năm` (`* 0.15 VND = 157,500đ` + `42,500đ` phí LMS/Storage = `200,000đ/năm`).
  - Chiết khấu theo quy mô (`resolveVolumeDiscountPercent`, [B2bQuoteServiceImpl.java#L517-L528](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/school/B2bQuoteServiceImpl.java#L517-L528)): `<600 HS (0%)`, `600–1199 (10%)`, `1200–1799 (20%)`, `>=1800 (30%)`; hỗ trợ promo code `EDU2026` / `HISTORYTALK5` (+5%, trần 50%).
- **Tự động provision khi duyệt (`approveQuoteAndProvisionSchool`, [B2bQuoteServiceImpl.java#L434-L515](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/school/B2bQuoteServiceImpl.java#L434-L515)):**
  - Gọi `schoolManagementService.createSchool(...)` → ghi đè `totalSchoolTokenQuota`, `unallocatedTokenQuota`, `maxStudents`, `maxTeachers`, `subscriptionStartDate`/`EndDate` theo đúng báo giá → tự động gọi `createSchoolAdmin(...)` tạo tài khoản `SCHOOL_ADMIN` gắn `mustChangePassword = true` và trả mật khẩu tạm 1 lần (`initialPassword`).

### Luồng 2.2: Tạo Trường Thủ công & Sinh Mã Trường / Tài khoản (`SchoolManagementServiceImpl`)
- **Controller:** [AdminSchoolController.java#L37-L146](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/school/AdminSchoolController.java#L37-L146).
- **Service ([SchoolManagementServiceImpl.java#L124-L248](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/school/SchoolManagementServiceImpl.java#L124-L248)):**
  - Ràng buộc bắt buộc `localHistoryPolicyAccepted == true` (`L128-L130`) trước khi tạo trường.
  - Chuẩn hóa/tự sinh `schoolCode` kết hợp từ viết tắt tên trường + mã tỉnh/thành (`PROVINCE_ALIASES`, 50+ tỉnh thành, bỏ stop words `TRUONG`, `THPT`, `THCS`...).
  - Gán quỹ năm học mặc định từ `application.properties#L148-L150`: Small `435,750,000`, Medium `1,016,750,000`, Large `1,452,500,000` tokens.
  - Chu kỳ mặc định `01/09` năm học hiện tại đến `31/05` năm sau (`L134-L147`).
  - Khi tạo `SCHOOL_ADMIN`: `username = {schoolCode}_admin`, sinh mật khẩu 10 ký tự bằng `SecureRandom`, bật `mustChangePassword = true`.

### Luồng 2.3: Quản lý Classroom, Mã lớp thông minh & Ràng buộc Khối (`ClassroomServiceImpl`)
- **Controller:** [ClassroomController.java#L36-L118](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/classroom/ClassroomController.java#L36-L118).
- **Smart Class Code ([SmartClassCodeGenerator.java#L24-L65](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/classroom/SmartClassCodeGenerator.java#L24-L65)):**
  - Công thức: `{SCHOOL_CODE}-{CLEAN_CLASS_NAME}-{ACADEMIC_YEAR}[-{3-CHAR_SUFFIX}]` (ví dụ `CBV-10A1-2026`). Chuẩn hóa Unicode NFD bỏ dấu tiếng Việt, bỏ tiền tố `LOP`/`CLASS`, nếu trùng sinh thêm hậu tố ngẫu nhiên 3 ký tự từ `CHAR_POOL`.
- **Chống lệch Khối (`validateClassNameAndGradeLevel`, [ClassroomServiceImpl.java#L409-L439](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/classroom/ClassroomServiceImpl.java#L409-L439)):**
  - Kiểm tra `gradeLevel` trong `1..12` và dùng regex `LEADING_GRADE_PATTERN` tách khối từ đầu tên lớp. Nếu đặt tên `"10A3"` mà chọn `gradeLevel = 12` → ném `InvalidRequestException` ngay!
- **Multi-Tenant & Role Scoping ([ClassroomServiceImpl.java#L82-L212](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/classroom/ClassroomServiceImpl.java#L82-L212)):**
  - Luôn lấy `schoolId` từ `UserPrincipal`, gọi `findClassroomInTenant(id, schoolId)`.
  - `TEACHER` chỉ được sửa/xem lớp mình làm GVCN và **không được phép chuyển nhượng GVCN** sang người khác (`L132-L134`); chỉ `SCHOOL_ADMIN` mới được đổi GVCN hoặc xóa lớp (`L326-L328`).
  - `mapClassroomsBatch` (`L299-L313`) gom query đếm sĩ số 1 lần bằng `countByClassroomIdsAndStatus(...)` để tránh N+1 query khi phân trang danh sách lớp.

### Luồng 2.4: Bulk CSV Student Import (Strategy + Template Method Pattern)
Hệ thống hỗ trợ 2 phạm vi import qua 2 endpoint:
1. **Cấp trường:** `POST /api/v1/school-admin/students/import-excel` ([SchoolAdminStudentController.java#L52-L67](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/school/SchoolAdminStudentController.java#L52-L67)).
2. **Cấp lớp học:** `POST /api/v1/classrooms/{classId}/students/import-csv` ([ClassroomStudentController.java#L52-L65](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/classroom/ClassroomStudentController.java#L52-L65)).

**Kiến trúc 2 tầng Pattern:**
- **Strategy Selection ([StudentImportServiceImpl.java#L40-L59](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/school/student/StudentImportServiceImpl.java#L40-L59)):** Spring tự inject `List<StudentImportProcessor>` vào `Map<ImportScope, StudentImportProcessor>` (`SCHOOL_WIDE` và `CLASSROOM`).
- **Template Method ([AbstractStudentImportProcessor.java#L52-L321](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/school/student/AbstractStudentImportProcessor.java#L52-L321)):**
  - Định nghĩa khung chuẩn: `parseRecords()` (strip UTF-8 BOM + Apache Commons CSV) → `validateRows()` → `verifyAndDeductQuota()` (abstract hook) → `persistAccounts()`.
  - Nếu CSV bỏ trống `student_code` → tự sinh `{SCHOOL}_HS{yy}{NNNNN}`; bỏ trống `email` → tạo shadow email `{username}@saas.historytalk.vn`; bỏ trống `password` → `{studentCode}@2026`; luôn đặt `mustChangePassword = true`.
- **2 Concrete Implementations:**
  - `SchoolWideImportProcessor` ([SchoolWideImportProcessor.java#L44-L88](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/school/student/SchoolWideImportProcessor.java#L44-L88)): tạo tài khoản toàn trường, nếu CSV có cột `class_code` hợp lệ thuộc trường thì tự động enroll vào lớp tương ứng.
  - `ClassroomImportProcessor` ([ClassroomImportProcessor.java#L57-L277](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/classroom/ClassroomImportProcessor.java#L57-L277)): xử lý thông minh 2 nhánh cho từng dòng CSV:
    - **Case 1 (Học sinh đã có trong trường):** Kiểm tra nếu đang `ACTIVE` ở lớp khác → **chặn dòng đó ngay** (`"mỗi học sinh chỉ được ở 1 lớp"`, `L118-L128`); nếu chưa thuộc lớp nào → enroll vào lớp hiện tại.
    - **Case 2 (Học sinh mới tinh):** Validate `full_name`, `dob`, `student_code`, `email` → tạo `User` mới + `ClassStudent(ACTIVE)`.
- **Frontend Pre-validation Wizard ([student-import.ts#L107-L321](file:///d:/CAPSTONE_FE_SOURCECODE/src/features/saas/student-import.ts#L107-L321)):** Tự nhận diện encoding UTF-8 / Windows-1258 (Excel tiếng Việt), map linh hoạt tên cột tiếng Việt/Anh (`FIELD_ALIASES`), validate ngày sinh, trùng mã/email client-side, thậm chí tra cứu học sinh đã tồn tại (`existingLookup`) trước khi xuất file CSV chuẩn hóa UTF-8 gửi lên BE.

### Luồng 2.5: Pure Shared Pool Token, Chính sách Hạn mức Ngày (HS & GV) & Academic Year Lifecycle
- **Pure Shared Pool Pay-As-You-Go ([DailyTokenAllowanceServiceImpl.java#L66-L190](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/school/token/DailyTokenAllowanceServiceImpl.java#L66-L190)):**
  - Khi import HS hay School Admin gọi `allocateTokens` ([StudentTokenAllocationServiceImpl.java#L84-L116](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/school/token/StudentTokenAllocationServiceImpl.java#L84-L116)), **0 token bị trừ trước khỏi quỹ chung `school.unallocatedTokenQuota`**.
  - Hạn mức khả dụng thực tế mỗi ngày của học sinh/giáo viên = `min((baseDailyLimit + dailyBonusTokens) - dailyTokensUsed, school.unallocatedTokenQuota)`.
  - Thứ tự ưu tiên `baseDailyLimit`: với Giáo viên lấy `school.defaultDailyTeacherQuota` (mặc định `5.000`, `@Min(500)`); với Học sinh ưu tiên `classroom.dailyTokenQuota` (nếu set riêng cho lớp, `@Min(100)`) → `school.defaultDailyStudentQuota` (`@Min(100)`) → `5.000`.
  - Chỉ khi HS/GV thực sự chat AI, `recordStudentTokenUsage()` (`L102-L134`) mới trừ đồng thời vào `school.unallocatedTokenQuota` và tăng `user.dailyTokensUsed`.
  - Trên Dashboard ([UserRepository.java#L318](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/repository/UserRepository.java#L318) & [#L446](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/repository/UserRepository.java#L446)), tổng token khả dụng của trường chỉ tính trên `TEACHER` và `SCHOOL_STUDENT` đang hoạt động (loại `SCHOOL_ADMIN` và `DEACTIVATED`), cộng đúng `daily_bonus_tokens` trong ngày UTC và chặn trần theo `unallocated_token_quota`.
- **Chỉnh Hạn mức Ngày cho cả Học sinh & Giáo viên (`PUT /api/v1/school-admin/token-policy`):**
  - Controller [SchoolLifecycleAndTokenController.java#L99-L106](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/school/SchoolLifecycleAndTokenController.java#L99-L106) → Service `updateSchoolTokenPolicy` ([AcademicLifecycleServiceImpl.java#L272](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/school/AcademicLifecycleServiceImpl.java#L272)): cho phép School Admin chỉnh đồng thời `defaultDailyStudentQuota`, **`defaultDailyTeacherQuota`** và `classroomDailyQuota` theo lớp.
  - Trên FE trang `/school/tokens` ([app/school/tokens/page.tsx](file:///d:/CAPSTONE_FE_SOURCECODE/src/app/school/tokens/page.tsx), [token-policy.tsx](file:///d:/CAPSTONE_FE_SOURCECODE/src/app/school/_components/token-policy.tsx), [quota.tsx](file:///d:/CAPSTONE_FE_SOURCECODE/src/app/school/_components/quota.tsx)): bố cục ưu tiên đưa **`Yêu cầu chờ duyệt`** lên đầu trang để xử lý 2 ticket của HS & GV ngay trong lúc demo, tiếp theo là **`Mua thêm token` (PayOS)** rồi mới đến khối **`Hạn mức token mỗi ngày`** (`Mỗi học sinh` & `Mỗi giáo viên`); đồng thời `TokenHero` ẩn nút gia hạn tháng 5 khi chưa tới kỳ (`≤ 31 ngày` cuối kỳ).
- **Gia hạn & Chuyển năm học ([AcademicLifecycleServiceImpl.java#L61-L376](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/school/AcademicLifecycleServiceImpl.java#L61-L376)):**
  - **Gia hạn tháng 5 (`renewSchoolSubscription`):** Chỉ cho phép trong tháng 5 hoặc ±30 ngày quanh `subscriptionEndDate`.
  - **Kích hoạt 01/09 (`activateRenewedSubscription`):** Cộng dồn tối đa **20% (`MAX_ROLLOVER_RATE = 0.20`)** số token chưa dùng từ `unallocatedTokenQuota` năm cũ sang năm mới.
  - **Rollover năm học (`rolloverAcademicYear`, `L308-L376`):** Chuyển toàn bộ lớp năm cũ sang `"ARCHIVED"`, reset daily counter của toàn bộ HS, và nếu tick `deactivateGraduatedGrade12`, tự động khóa toàn bộ HS khối 12 (`AccountStatus.DEACTIVATED`, `deletedAt = now`, chuyển `ClassStudent` sang `"INACTIVE"`).

---

## 3. Design Patterns & Kỹ thuật Phần mềm nổi bật

| Pattern / Kỹ thuật | Vị trí trong code | Giá trị kỹ thuật |
|---|---|---|
| **Strategy + Template Method** | `StudentImportServiceImpl` + `AbstractStudentImportProcessor` (`SchoolWideImportProcessor`, `ClassroomImportProcessor`) | Tái sử dụng 100% logic parse CSV/BOM/validation, dễ mở rộng thêm scope mới mà không sửa luồng chung |
| **Partial Failure Handling (Row-level Isolation)** | `AbstractStudentImportProcessor.validateRows` + `ClassroomImportProcessor.processImport` | 1 dòng CSV lỗi không làm hỏng các dòng hợp lệ khác; trả về danh sách `errors` kèm số dòng, cột lỗi và `successfulAccounts` |
| **Two-Level Tenant Interceptor** | `SchoolSubscriptionGuardInterceptor` + `SchoolLifecycleWebMvcConfig` | Tập trung kiểm tra `ACCOUNT_DEACTIVATED` và `SCHOOL_SUBSCRIPTION_EXPIRED` tại một điểm duy nhất trước khi vào Controller |
| **Batch Aggregation (Chống N+1)** | `ClassroomServiceImpl.mapClassroomsBatch` (`L299-L313`) | Gom toàn bộ `classroomIds` query `countByClassroomIdsAndStatus` 1 lần thay vì query sĩ số từng lớp trong vòng lặp |
| **Pure Shared Pool + Lazy Daily Reset** | `DailyTokenAllowanceServiceImpl.refreshDailyAllowance` + `TokenDay.isNewDay()` | Không cần chạy cron job reset hàng nghìn user lúc 00:00 mỗi đêm; reset lười (lazy reset) ngay khi user tương tác hoặc xem dashboard |

---

## 4. Edge Cases, Rủi ro & Trade-offs đã xử lý

1. **Học sinh đã ở lớp A mà CSV lớp B lại import vào:** `ClassroomImportProcessor` check `findActiveClassroomsByStudentUid` → từ chối dòng đó với thông báo rõ tên lớp đang hoạt động (`L122-L127`). Muốn chuyển phải dùng endpoint `/transfer` (`ClassroomStudentController`).
2. **Học sinh không có email cá nhân (HS cấp 2/3):** Tự động sinh shadow email `@saas.historytalk.vn` và bắt buộc `mustChangePassword = true` ngay lần đăng nhập đầu tiên.
3. **Upload CSV từ Excel Việt Nam (UTF-8 BOM / dấu `;` / Windows-1258):** FE [student-import.ts#L18-L21, L107-L116](file:///d:/CAPSTONE_FE_SOURCECODE/src/features/saas/student-import.ts#L18-L21) tự decode và chuẩn hóa thành CSV UTF-8 không BOM ngăn dấu `,` chuẩn RFC 4180; đồng thời BE `AbstractStudentImportProcessor.stripUtf8Bom` (`L164-L170`) cũng tự loại bỏ BOM phòng trường hợp gọi trực tiếp qua Swagger/Postman.
4. **Trade-off của `ClassroomImportProcessor`:** Override toàn bộ `processImport()` thay vì dùng chung `validateRows()` của lớp cha vì nghiệp vụ import lớp cho phép dòng thiếu `full_name`/`dob` nếu `student_code`/`email` đã tồn tại trong trường. Trong tương lai có thể tách hook `resolveExistingOrValidateNew()` để giảm lặp code sinh mật khẩu/username ở lớp con.

---

## 5. Bộ Câu Hỏi Phản Biện Hội Đồng (WF-01)

1. **Hỏi: *"Tại sao nhóm chọn mô hình Pure Shared Pool thay vì chia cứng token cho từng học sinh khi import?"***
   - **Trả lời:** Nếu chia cứng (ví dụ 1.000 HS × 700.000 token = 700 triệu token), học sinh không dùng hết sẽ gây lãng phí "token chết" trong ví cá nhân, còn học sinh tích cực lại thiếu, buộc trường phải thu hồi thủ công. Với **Pure Shared Pool**, 100% token nằm tại `school.unallocatedTokenQuota` và chỉ trừ khi có request AI thực tế (`DailyTokenAllowanceServiceImpl.recordStudentTokenUsage`), kèm **trần hạn mức ngày (`dailyLimit + bonus`)** để chống 1 học sinh đốt sạch quỹ cả trường trong 1 ngày.
2. **Hỏi: *"Nếu không dùng Cron Job lúc 00:00, hệ thống reset hạn mức token hằng ngày cho hàng nghìn học sinh bằng cách nào?"***
   - **Trả lời:** Nhóm dùng **Lazy Reset** dựa trên trường `lastTokenResetAt` và tiện ích `TokenDay.isNewDay(...)` trong `DailyTokenAllowanceServiceImpl.refreshDailyAllowance` (`L74-L81`). Bất cứ khi nào học sinh gọi AI chat hoặc xem dashboard sang ngày mới, hệ thống tự reset `dailyTokensUsed = 0`, `dailyBonusTokens = 0` và cập nhật `lastTokenResetAt`. Cách này tránh tạo đỉnh tải DB (thundering herd) lúc nửa đêm.
3. **Hỏi: *"Khi file CSV 500 học sinh có 2 dòng lỗi và 498 dòng đúng, hệ thống xử lý transaction như thế nào?"***
   - **Trả lời:** Nhóm thiết kế **Partial Success có kiểm soát**: bước `validateRows` / lập `plans` lọc riêng các dòng lỗi vào `resultDto.errors` (kèm số dòng, tên cột, lý do) và các dòng hợp lệ vào `validRows`/`plans`, sau đó mới persist các dòng hợp lệ trong cùng `@Transactional`. Nhờ vậy 498 học sinh đúng vẫn được tạo ngay và Admin chỉ cần sửa lại 2 dòng lỗi để import lại mà không bị lỗi trùng lặp 498 dòng kia.
4. **Hỏi: *"Làm sao đảm bảo School Admin của Trường A không thể xem hoặc sửa lớp học, học sinh của Trường B bằng cách đổi UUID trên URL?"***
   - **Trả lời:** Không bao giờ tin `schoolId` từ client gửi lên. Mọi Controller đều giải mã `schoolId` từ `UserPrincipal` (được `JwtAuthenticationFilter` load từ User thật trong DB), và các Service luôn truy vấn bằng cặp khóa `(entityId, schoolId)` như `classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(id, schoolId)` (`ClassroomServiceImpl#L350`) hoặc so sánh `student.getSchool().getId().equals(schoolId)`.
5. **Hỏi: *"Khi trường hết hạn gói năm học (`31/05`), hệ thống khóa trường ra sao? School Admin có tự gia hạn được không?"***
   - **Trả lời:** `SchoolSubscriptionGuardInterceptor` kiểm tra `subscriptionEndDate` và `SchoolStatus` trước mọi API `/api/v1/**`: nếu quá hạn, interceptor tự chuyển trạng thái trường sang `EXPIRED` và ném `403 SCHOOL_SUBSCRIPTION_EXPIRED`, chặn toàn bộ GV/HS. Tuy nhiên có danh sách **miễn trừ (`SCHOOL_ADMIN_LIFECYCLE_SUFFIXES`)** cho phép `SCHOOL_ADMIN` vẫn truy cập `/api/v1/school-admin/subscription/renew` và `/my-school` để tự gia hạn cho năm học mới.
6. **Hỏi: *"School Admin có chỉnh được hạn mức token hàng ngày của Giáo viên không? Hạn mức ngày của Giáo viên khác gì Học sinh?"***
   - **Trả lời:** Có. Qua endpoint `PUT /api/v1/school-admin/token-policy` (`SchoolLifecycleAndTokenController#L99`, `AcademicLifecycleServiceImpl#L272`) và khối **`Hạn mức token mỗi ngày`** tại `/school/tokens`, School Admin chỉnh được cả `defaultDailyStudentQuota` (`>= 100`) và **`defaultDailyTeacherQuota` (`>= 500`)** cũng như từng lớp cụ thể. Hạn mức ngày của Giáo viên dùng chung cho 2 việc: chat AI phục vụ soạn bài và **cấp bổ sung trực tiếp cho học sinh** trong lớp khi học sinh xin thêm token (`TokenBoostRequestServiceImpl`).
