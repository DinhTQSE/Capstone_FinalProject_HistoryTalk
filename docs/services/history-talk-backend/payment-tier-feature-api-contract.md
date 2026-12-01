# Gói hội viên, gói thời hạn và tính năng (Tier / Plan / Feature): API Contract cho Frontend

Tài liệu mô tả đúng những gì backend đang làm. Dành cho FE làm màn hình bảng giá, mua gói, khoá/mở tính năng của customer và các màn hình quản trị tier/plan/feature của system admin.

Base path: `/Historical-tell/api/v1` (mọi path bên dưới viết tắt từ `/api/v1`).

## 1. Khái niệm

### 1.1 Tier và Plan

- **Tier** (gói hội viên) là "hạng": `FREE`, `PLUS`, `PRO`. Có `code`, `level` (FREE = 0), `dailyToken` và danh sách `features`.
- **Plan** (`tier_plan`, gói thời hạn) là thứ khách thực sự mua: một tier + `durationMonths` + `price`. `durationMonths` chỉ nhận **1 hoặc 12**. Mỗi tier trả phí có tối đa một plan cho mỗi thời hạn.
- `FREE` không có plan, không mua được, không hết hạn.
- Khi mua, FE luôn gửi `planId` (không phải tierId).

Dữ liệu mặc định (migration), giá VND:

| Plan | planId | Giá |
|---|---|---|
| PLUS 1 tháng | `00000000-0000-0000-0000-000000000002` | 29 500 |
| PRO 1 tháng | `00000000-0000-0000-0000-000000000003` | 52 000 |
| PLUS 12 tháng | `00000000-0000-0000-0000-000000000004` | 300 900 |
| PRO 12 tháng | `00000000-0000-0000-0000-000000000005` | 530 400 |

Tier id: FREE `…0001`, PLUS `…0002`, PRO `…0003` (cùng prefix `00000000-0000-0000-0000-00000000000`). Không hard-code các id này ở FE, hãy lấy từ API.

### 1.2 Danh mục tính năng (feature catalog)

Thứ tự hiển thị cố định: `VIDEO`, `VISUAL_NOVEL`, `CHAT`, `EXAM`, `VOICE`, `VIDEO_CALL`, `QUIZ`, `MAP`.

| Tier | Mặc định |
|---|---|
| FREE | VIDEO, CHAT, QUIZ, MAP |
| PLUS | VIDEO, VISUAL_NOVEL, CHAT, VOICE, QUIZ, MAP |
| PRO | tất cả 8 tính năng |

System admin có thể đổi tính năng của từng tier (mục 3.2), nên FE phải đọc `features` từ API, không suy ra từ tên gói. Thay đổi có hiệu lực ngay ở request kế tiếp, không có cache.

### 1.3 Ai bị giới hạn

Chỉ role **CUSTOMER** bị giới hạn theo tier. Các role khác (SYSTEM_ADMIN, SCHOOL_ADMIN, TEACHER, SCHOOL_STUDENT, ...) luôn có đủ 8 tính năng. Khách chưa đăng nhập không bị giới hạn theo tier, nhưng **không xem được bản đồ** (API map yêu cầu đăng nhập, `battleMap` luôn null); video và visual novel vẫn mở (xem mục 6).

Customer không có gói trả phí còn hạn được tính là FREE.

### 1.4 Quy tắc mua gói: NEW và UPGRADE

- **NEW**: customer chưa có gói trả phí nào đang chạy hoặc đang xếp hàng. Trả đủ giá, gói bắt đầu ngay `startTime` = bây giờ.
- **UPGRADE**: đang có gói trả phí còn hạn và gói muốn mua có tập tính năng là **tập cha thực sự** (strict superset: chứa toàn bộ tính năng hiện tại và nhiều hơn ít nhất 1). Phần chưa dùng của gói cũ được quy thành tiền giảm trừ (`creditAmount`), gói mới bắt đầu ngay.
- **Không mua trước (no buying ahead)**: khi gói trả phí còn hạn, mọi gói không phải superset đều bị từ chối, kể cả cùng gói (gia hạn), cùng tier khác thời hạn, hay hạ hạng. Muốn mua phải chờ gói hiện tại hết hạn. Message lỗi có kèm thời điểm hết hạn dạng ISO có `Z`.
- Nếu `creditAmount >= price` của gói mới thì bị từ chối với yêu cầu "chọn gói dài hạn hơn". Ví dụ PLUS 12 tháng còn nhiều thời gian mà muốn lên PRO 1 tháng.
- Công thức: `credit = floor(value × remainingSeconds / totalSeconds)`, `value` là số tiền đã trả cộng credit đã dùng khi mua gói đó; `amountToPay = price − credit`.
- Dòng subscription mới luôn bắt đầu "bây giờ" (không nối đuôi sau gói cũ).
- Mỗi customer chỉ có một phiên checkout mở: tạo checkout mới sẽ đóng phiên PENDING cũ.

Với giá mặc định, quan hệ superset là: PLUS lên PRO được; FREE không phải gói trả phí nên mua PLUS/PRO luôn là NEW. PRO không thể mua gì khác khi còn hạn. Nếu admin chỉnh tính năng thì ma trận này đổi theo, FE nên dùng `kind`/lỗi từ `upgrade-quote` chứ không tự tính.

### 1.5 Thời gian

Mọi thời gian trong các API payment/subscription là ISO-8601 UTC có hậu tố `Z`, ví dụ `2026-12-01T08:30:00Z`. FE tự đổi sang giờ local khi hiển thị.

### 1.6 Envelope chung

Thành công:

```json
{ "success": true, "message": "…", "data": { }, "timestamp": "2026-12-01T08:30:00.123Z" }
```

Lỗi (HTTP status khác 2xx), các field null bị bỏ:

```json
{
  "success": false,
  "errorCode": 400,
  "message": "…",
  "errors": { },
  "status": "BAD_REQUEST",
  "timestamp": "2026-12-01T08:30:00.123Z"
}
```

`errorCode` là số, trùng HTTP status. Các lỗi thường gặp: 400 dữ liệu sai hoặc vi phạm luật mua gói, 401 chưa đăng nhập, 403 sai role hoặc khoá tính năng, 404 không tìm thấy, 409 trùng dữ liệu.

## 2. Danh sách endpoint

| Nhóm | Method + path | Role |
|---|---|---|
| Admin feature | GET `/system-admin/features` | SYSTEM_ADMIN |
| Tier | GET `/system-admin/tiers`, GET `/system-admin/tiers/{id}` (và alias `/tiers`) | đã đăng nhập |
| Tier | POST, PUT, PATCH, DELETE `/system-admin/tiers[/{id}]`, PUT `/system-admin/tiers/{id}/features` | SYSTEM_ADMIN |
| Plan | GET/POST/PUT/DELETE `/system-admin/tier-plans[/{id}]` | SYSTEM_ADMIN |
| Mua gói | GET `/payments/plans`, GET `/payments/tiers` | công khai |
| Mua gói | GET `/payments/upgrade-quote` | CUSTOMER, SCHOOL_ADMIN |
| Mua gói | POST `/payments/checkout`, GET `/payments/me`, GET `/payments/me/subscriptions` | CUSTOMER |
| Profile | GET/PATCH `/users/me` | đã đăng nhập |

## 3. Admin: feature, tier, plan

### 3.1 GET `/system-admin/features` (SYSTEM_ADMIN)

Danh mục tính năng theo `displayOrder`. Không có tham số.

| Field | Kiểu | Ghi chú |
|---|---|---|
| code | string | một trong 8 mã ở mục 1.2 |
| name | string | tên hiển thị (seed: "Xem video", "Visual novel", "Chat", "Vấn đáp", "Giọng nói", "Video call", "Quiz", "Bản đồ") |
| description | string | mô tả, có thể null (dữ liệu seed để null) |
| displayOrder | int | thứ tự |

```json
{ "success": true, "message": "Lấy danh sách tính năng thành công",
  "data": [ { "code": "VIDEO", "name": "Xem video", "description": null, "displayOrder": 1 } ] }
```

Lỗi: 401, 403.

### 3.2 Tier: `/system-admin/tiers`

Cùng controller cũng map ở `/tiers` (cùng logic). Lưu ý cấu hình security: GET ở `/tiers` vẫn yêu cầu đăng nhập; nếu FE cần bảng giá công khai hãy dùng `/payments/plans`.

**Response object `TierResponse`** (dùng cho mọi endpoint tier và cho `/payments/plans`):

| Field | Kiểu | Ghi chú |
|---|---|---|
| tierId | uuid | |
| code | string | `FREE`, `PLUS`, `PRO`, hoặc mã admin tạo (viết hoa) |
| title | string | |
| level | int | FREE = 0 |
| dailyToken | int | token cộng mỗi ngày |
| isActive | bool | |
| plans | `TierPlanResponse[]` | plan chưa bị xoá |
| features | string[] | mã tính năng theo thứ tự catalog |

**`TierPlanResponse`**:

| Field | Kiểu |
|---|---|
| planId | uuid |
| tierId | uuid |
| durationMonths | int (1 hoặc 12) |
| price | int (VND) |
| label | string, có thể null |
| displayOrder | int |
| isActive | bool |

Ví dụ một phần tử:

```json
{
  "tierId": "00000000-0000-0000-0000-000000000002",
  "code": "PLUS", "title": "plus", "level": 1, "dailyToken": 5000, "isActive": true,
  "plans": [
    { "planId": "00000000-0000-0000-0000-000000000002", "tierId": "00000000-0000-0000-0000-000000000002",
      "durationMonths": 1, "price": 29500, "label": null, "displayOrder": 1, "isActive": true },
    { "planId": "00000000-0000-0000-0000-000000000004", "tierId": "00000000-0000-0000-0000-000000000002",
      "durationMonths": 12, "price": 300900, "label": null, "displayOrder": 12, "isActive": true }
  ],
  "features": ["VIDEO", "VISUAL_NOVEL", "CHAT", "VOICE", "QUIZ", "MAP"]
}
```

**Endpoint**

| Method + path | Mô tả | Body | Lỗi |
|---|---|---|---|
| GET `/` | tất cả tier chưa xoá, kèm plans | không | 401 |
| GET `/{id}` | một tier | không | 404 |
| POST `/` | tạo tier, trả 201 | `CreateTierRequest` | 400, 409 |
| PUT `/{id}`, PATCH `/{id}` | sửa tier (hai method làm y hệt nhau) | `CreateTierRequest` | 400, 404, 409 |
| PUT `/{id}/features` | thay toàn bộ tính năng | `{ "featureCodes": [...] }` | 400, 404 |
| DELETE `/{id}` | xoá mềm tier và các plan của nó | không | 400 (xoá FREE), 404 |

**`CreateTierRequest`**:

| Field | Kiểu | Bắt buộc | Ghi chú |
|---|---|---|---|
| code | string | có | tối đa 50 ký tự, tự trim và viết hoa, không trùng |
| title | string | có | |
| level | int | có | >= 0, không trùng tier khác |
| dailyToken | int | có | >= 1 |
| isActive | bool | không | mặc định true |
| featureCodes | string[] | không | khi tạo: bỏ trống = không có tính năng nào. Khi sửa: bỏ trống (null) = giữ nguyên, `[]` = xoá hết |

Lưu ý: PATCH dùng chung DTO với PUT nên vẫn phải gửi đủ `code`, `title`, `level`, `dailyToken` (validation chạy trước), không phải PATCH từng phần.

Với tier `FREE`: không được đổi `code`, đổi `level` khác 0 hoặc tắt `isActive` (400, "Không thể thay đổi mã, cấp độ hoặc tắt gói miễn phí"); không được xoá (400).

**`PUT /{id}/features`**: body `{ "featureCodes": ["VIDEO","CHAT","QUIZ","MAP"] }`. Bắt buộc có field (`[]` hợp lệ), mã sai ngoài catalog bị 400. Trả `TierResponse` đã cập nhật. Có thể đặt cả FREE.

### 3.3 Plan: `/system-admin/tier-plans` (SYSTEM_ADMIN)

| Method + path | Mô tả | Lỗi |
|---|---|---|
| GET `/` | tất cả plan chưa xoá | 403 |
| GET `/{id}` | một plan | 404 |
| POST `/` | tạo, trả 201 | 400, 404, 409 |
| PUT `/{id}` | sửa (gửi đủ body) | 400, 404, 409 |
| DELETE `/{id}` | xoá mềm | 404 |

Response là `TierPlanResponse` (mục 3.2).

**`CreateTierPlanRequest`**:

| Field | Kiểu | Bắt buộc | Ghi chú |
|---|---|---|---|
| tierId | uuid | có | phải là tier trả phí, không phải FREE |
| durationMonths | int | có | chỉ 1 hoặc 12 |
| price | int | có | >= 1 (VND) |
| label | string | không | |
| displayOrder | int | không | mặc định 0 |
| isActive | bool | không | mặc định true |

```json
{ "tierId": "00000000-0000-0000-0000-000000000003", "durationMonths": 12, "price": 530400,
  "label": "Tiết kiệm", "displayOrder": 12, "isActive": true }
```

Lỗi 400: `durationMonths` khác 1/12 ("Gói thời hạn chỉ được là 1 tháng hoặc 12 tháng"), tier là FREE ("Gói miễn phí không có gói thời hạn"). 409: tier đã có plan cùng thời hạn. 404: tier hoặc plan không tồn tại.

## 4. Customer: mua gói

### 4.1 GET `/payments/plans` (công khai)

Catalog cho màn hình bảng giá: các tier **trả phí** đang active, mỗi tier kèm plan đang bán, sắp theo level rồi thời hạn. Không tham số. Response là `TierResponse` đã mô tả ở mục 3.2 (cùng shape `TierResponse`).

```json
{ "success": true, "message": "Lấy danh sách gói hội viên thành công",
  "data": [
    { "tierId": "00000000-0000-0000-0000-000000000002", "code": "PLUS", "title": "plus", "level": 1,
      "dailyToken": 5000, "isActive": true,
      "plans": [
        { "planId": "00000000-0000-0000-0000-000000000002", "tierId": "00000000-0000-0000-0000-000000000002", "durationMonths": 1, "price": 29500, "label": null, "displayOrder": 1, "isActive": true },
        { "planId": "00000000-0000-0000-0000-000000000004", "tierId": "00000000-0000-0000-0000-000000000002", "durationMonths": 12, "price": 300900, "label": null, "displayOrder": 12, "isActive": true } ],
      "features": ["VIDEO", "VISUAL_NOVEL", "CHAT", "VOICE", "QUIZ", "MAP"] },
    { "tierId": "00000000-0000-0000-0000-000000000003", "code": "PRO", "title": "pro", "level": 2,
      "dailyToken": 10000, "isActive": true,
      "plans": [
        { "planId": "00000000-0000-0000-0000-000000000003", "tierId": "00000000-0000-0000-0000-000000000003", "durationMonths": 1, "price": 52000, "label": null, "displayOrder": 1, "isActive": true },
        { "planId": "00000000-0000-0000-0000-000000000005", "tierId": "00000000-0000-0000-0000-000000000003", "durationMonths": 12, "price": 530400, "label": null, "displayOrder": 12, "isActive": true } ],
      "features": ["VIDEO", "VISUAL_NOVEL", "CHAT", "EXAM", "VOICE", "VIDEO_CALL", "QUIZ", "MAP"] }
  ] }
```

(`dailyToken` trong ví dụ là giá trị seed mặc định, có thể khác trên môi trường thật.)

### 4.2 GET `/payments/tiers` (công khai, giữ để tương thích)

Danh sách phẳng, mỗi phần tử là một plan đang bán. Có `tierId` nhưng giá trị chính là **planId**.

| Field | Kiểu | Ghi chú |
|---|---|---|
| tierId | string | thực chất là `planId` |
| title | string | tên tier |
| amount | int | giá plan |
| noMonth | int | 1 hoặc 12 |
| limitedToken | int | `dailyToken` của tier |
| isActive | bool | trạng thái plan |

```json
{ "data": [ { "tierId": "00000000-0000-0000-0000-000000000002", "title": "plus", "amount": 29500, "noMonth": 1, "limitedToken": 5000, "isActive": true } ] }
```

FREE không xuất hiện ở endpoint này. Màn hình mới nên dùng `/payments/plans`.

### 4.3 GET `/payments/upgrade-quote` (CUSTOMER, SCHOOL_ADMIN)

Xem giá trước khi trả, không lưu gì.

| Query | Kiểu | Ghi chú |
|---|---|---|
| planId | uuid | **dùng tham số này** |
| tierId | uuid | deprecated, nhận cùng giá trị planId cũ |

Phải truyền đúng một trong hai, nếu không 400 ("Cần truyền đúng một trong hai tham số planId hoặc tierId").

| Field | Kiểu | Ghi chú |
|---|---|---|
| kind | string | `NEW` hoặc `UPGRADE` |
| upgrade | bool | `kind == "UPGRADE"` (field cũ) |
| targetPlanId | string | plan đang xem |
| targetTierId | string | giá trị cũng là planId (field cũ) |
| targetTierCode | string | `PLUS`/`PRO` |
| targetTierTitle | string | |
| targetTierNoMonth | int | 1 hoặc 12 |
| originalAmount | int | giá niêm yết |
| creditAmount | int | tiền giảm trừ, 0 khi NEW |
| amountToPay | int | `originalAmount − creditAmount` |
| startTime | string | bắt đầu gói mới (luôn là bây giờ) |
| currentTierId | string | planId của gói trả phí đang chạy, null nếu không có |
| currentTierTitle | string | |
| currentTierNoMonth | int | |
| currentEndTime | string | |

Ví dụ NEW (PLUS 1 tháng):

```json
{ "data": { "kind": "NEW", "upgrade": false,
  "targetPlanId": "00000000-0000-0000-0000-000000000002", "targetTierId": "00000000-0000-0000-0000-000000000002",
  "targetTierCode": "PLUS", "targetTierTitle": "plus", "targetTierNoMonth": 1,
  "originalAmount": 29500, "creditAmount": 0, "amountToPay": 29500,
  "startTime": "2026-12-01T08:30:00Z",
  "currentTierId": null, "currentTierTitle": null, "currentTierNoMonth": null, "currentEndTime": null } }
```

Ví dụ UPGRADE (đang PLUS 1 tháng, còn nửa kỳ, lên PRO 1 tháng; số minh hoạ):

```json
{ "data": { "kind": "UPGRADE", "upgrade": true,
  "targetPlanId": "00000000-0000-0000-0000-000000000003", "targetTierCode": "PRO", "targetTierTitle": "pro", "targetTierNoMonth": 1,
  "originalAmount": 52000, "creditAmount": 14750, "amountToPay": 37250,
  "startTime": "2026-12-16T08:30:00Z",
  "currentTierId": "00000000-0000-0000-0000-000000000002", "currentTierTitle": "plus", "currentTierNoMonth": 1,
  "currentEndTime": "2026-12-31T08:30:00Z" } }
```

Lỗi:

| Status | Khi nào |
|---|---|
| 400 | thiếu/đủ cả hai tham số; plan hoặc tier ngừng bán/đã xoá; là FREE ("Gói miễn phí không cần thanh toán"); gói đang còn hạn và gói muốn mua không phải superset (message dạng "Gói hiện tại còn hạn đến 2026-12-31T08:30:00Z. Bạn chỉ có thể nâng cấp lên gói có nhiều tính năng hơn, hoặc mua gói mới sau khi gói hiện tại hết hạn."); credit >= giá ("... Vui lòng chọn gói dài hạn hơn.") |
| 404 | planId không tồn tại |
| 403 | role không phải CUSTOMER/SCHOOL_ADMIN |

Gợi ý UI: gọi quote cho từng plan khi hiển thị bảng giá của user đã đăng nhập; plan nào trả 400 thì vô hiệu hoá nút mua và hiện `message`.

### 4.4 POST `/payments/checkout` (CUSTOMER)

Tạo link thanh toán PayOS. Áp cùng luật của quote (tính lại phía server, không tin số FE).

| Field body | Kiểu | Ghi chú |
|---|---|---|
| planId | string | **dùng field này** |
| tierId | string | deprecated, id cũ vẫn chạy; bị bỏ qua nếu `planId` có giá trị |

```json
{ "planId": "00000000-0000-0000-0000-000000000004" }
```

| Field response | Kiểu | Ghi chú |
|---|---|---|
| orderId | string | |
| orderCode | long | mã đơn PayOS |
| paymentLinkId | string | |
| checkoutUrl | string | redirect user tới đây |
| qrCode | string | |
| amount | int | số tiền thực thu (`originalAmount − upgradeCreditAmount`) |
| originalAmount | int | giá niêm yết |
| upgradeCreditAmount | int | 0 khi NEW |
| status | string | `PENDING` |
| expiredAt | string | hết hạn link sau 15 phút |

```json
{ "data": { "orderId": "…", "orderCode": 123456789, "paymentLinkId": "…", "checkoutUrl": "https://pay.payos.vn/web/…",
  "qrCode": "…", "amount": 300900, "originalAmount": 300900, "upgradeCreditAmount": 0,
  "status": "PENDING", "expiredAt": "2026-12-01T08:45:00Z" } }
```

Lỗi: 400 giống quote (không phải superset, credit >= giá, plan ngừng bán, FREE); 404 plan hoặc user không tồn tại; 409 đang có phiên thanh toán khác không đóng được ("Bạn đang có một phiên thanh toán khác đang mở" hoặc "Phiên thanh toán trước của bạn đang được xử lý"); 403 sai role.

Sau khi PayOS redirect về, FE gọi `POST /payments/payos/return` với query PayOS trả (không đổi so với trước). Gói chỉ được kích hoạt qua webhook, nên sau thanh toán hãy poll `GET /users/me` hoặc `GET /payments/me/subscriptions`.

### 4.5 GET `/payments/me/subscriptions` (CUSTOMER)

Timeline gói của chính user, mới nhất trước. Không tham số.

| Field | Kiểu | Ghi chú |
|---|---|---|
| id | string | |
| tierCode | string | |
| tierTitle | string | |
| planId | string | null với gói FREE |
| durationMonths | int | null với FREE |
| startTime | string | |
| endTime | string | null với FREE (không hết hạn) |
| status | string | `SCHEDULED`, `ACTIVE`, `EXPIRED`, `REPLACED`, `CANCELLED` |
| endedAt | string | null nếu chưa kết thúc |
| endedReason | string | `REPLACED` hoặc `CANCELLED`, null nếu chưa kết thúc |
| replacedById | string | id dòng thay thế (khi nâng cấp) |
| orderCode | long | null với FREE |

```json
{ "data": [
  { "id": "…", "tierCode": "PRO", "tierTitle": "pro", "planId": "00000000-0000-0000-0000-000000000003", "durationMonths": 1,
    "startTime": "2026-12-16T08:30:00Z", "endTime": "2027-01-15T08:30:00Z", "status": "ACTIVE",
    "endedAt": null, "endedReason": null, "replacedById": null, "orderCode": 123456789 },
  { "id": "…", "tierCode": "PLUS", "tierTitle": "plus", "planId": "00000000-0000-0000-0000-000000000002", "durationMonths": 1,
    "startTime": "2026-12-01T08:30:00Z", "endTime": "2026-12-31T08:30:00Z", "status": "REPLACED",
    "endedAt": "2026-12-16T08:30:00Z", "endedReason": "REPLACED", "replacedById": "…", "orderCode": 987654321 } ] }
```

`endedReason` chỉ nhận `REPLACED` (bị gói nâng cấp thay thế) hoặc `CANCELLED`, null khi chưa kết thúc.

## 5. Profile: field `features`

`GET /users/me` và `PATCH /users/me` trả thêm:

| Field | Kiểu | Ghi chú |
|---|---|---|
| features | string[] | tính năng của gói hiện tại, thứ tự catalog |

- CUSTOMER: theo gói trả phí còn hạn, nếu không thì FREE.
- Role khác: đủ 8 tính năng.
- Các endpoint admin về user (danh sách, chi tiết, sửa, đổi role, khôi phục) trả `features: null`.

```json
{ "data": { "uid": "…", "tierId": "…", "tierTitle": "plus", "subscriptionEndTime": "2026-12-31T08:30:00Z",
  "features": ["VIDEO", "VISUAL_NOVEL", "CHAT", "VOICE", "QUIZ", "MAP"] } }
```

Lưu ý: sau `PATCH /users/me`, `features` đúng nhưng `tierId`, `tierTitle`, `subscriptionEndTime` có thể là null (response này không tính lại gói). Đọc các field đó từ `GET /users/me`.

**Cách dùng ở FE:** đọc `features` sau đăng nhập, sau mỗi lần mua gói và khi nhận 403 `FEATURE_LOCKED`. Ẩn/khoá nút theo `features.includes('X')`, và vẫn xử lý 403 vì backend là nơi quyết định.

## 6. Bảng tính năng bị khoá

Chỉ áp cho CUSTOMER. Tính năng bị khoá trả **403**, trừ các response bối cảnh lịch sử (VIDEO, VISUAL_NOVEL, MAP) bị cắt field thay vì lỗi, xem mục dưới.

| Tính năng | Endpoint / hành vi |
|---|---|
| CHAT | `POST /chat/sessions` với `mode = CHAT`; gửi tin nhắn vào phiên có mode CHAT |
| EXAM | tạo phiên với `mode = EXAM`; gửi tin nhắn vào phiên EXAM (cùng endpoint chat, backend chọn feature theo mode) |
| VOICE | `POST /chat/tts`, `POST /chat/tts/stream` |
| QUIZ | `POST /quizzes/{quizId}/start`, `POST /quizzes/submit` |
| MAP | `GET/POST /historical-contexts/{contextId}/map-focuses`, `PUT .../map-focuses/{focusId}`, `PATCH .../map-focuses/reorder`, `DELETE .../map-focuses/{focusId}`; `GET/POST /historical-contexts/{contextId}/map-pins`, `PUT/DELETE .../map-pins/{pinId}`; `battleMap` = null trong response bối cảnh lịch sử |
| VIDEO | `videoUrl` = null trong response bối cảnh lịch sử; `GET /historical-contexts/{contextId}/media/view-url` với media VIDEO trả 403 |
| VISUAL_NOVEL | `storyScript` = null trong response bối cảnh lịch sử (không trả 403) |
| VIDEO_CALL | **chỉ ở FE**, backend không chặn endpoint nào |

Với VIDEO / VISUAL_NOVEL / MAP: hai endpoint `GET /historical-contexts` (danh sách phân trang) và `GET /historical-contexts/{contextId}`, khi **đã đăng nhập** là CUSTOMER thiếu tính năng thì `videoUrl` (thiếu VIDEO), `storyScript` (thiếu VISUAL_NOVEL) và/hoặc `battleMap` (thiếu MAP) là `null`. Thêm nữa, `GET /historical-contexts/{contextId}/media/view-url` (và alias `GET /contexts/{contextId}/media/view-url`) trả **403 `FEATURE_LOCKED`** với CUSTOMER thiếu VIDEO khi media được chọn là `VIDEO` (không trả signed URL); ảnh `IMAGE_2D` không bị chặn. FE hiển thị trạng thái "cần nâng cấp" khi field null và `features` không chứa mã tương ứng.

**Bản đồ không công khai.** Mọi endpoint `map-pins` / `map-focuses` (kể cả GET) yêu cầu đăng nhập: khách chưa đăng nhập nhận **401** (body dạng Spring Security, xem "Body lỗi từ Spring Security" bên dưới); CUSTOMER đã đăng nhập mà tier không có MAP nhận **403 `FEATURE_LOCKED`**. Trong response bối cảnh lịch sử, người chưa đăng nhập luôn nhận `battleMap = null`. FE nên ẩn bản đồ và mời đăng nhập khi chưa đăng nhập, hoặc mời nâng cấp khi `features` không chứa `MAP`.

Riêng VIDEO và VISUAL_NOVEL vẫn mở cho người chưa đăng nhập: họ nhận nguyên `videoUrl` / `storyScript`.

VIDEO_CALL: FE chỉ hiển thị chế độ gọi 2D lip-sync khi `features` chứa `VIDEO_CALL`, ngược lại ẩn.

### Body 403 `FEATURE_LOCKED`

```json
{
  "success": false,
  "errorCode": 403,
  "message": "FEATURE_LOCKED:VOICE: Gói hiện tại của bạn chưa có tính năng này. Vui lòng nâng cấp gói.",
  "errors": { "feature": "VOICE" },
  "status": "FORBIDDEN",
  "timestamp": "2026-12-01T08:30:00.123Z"
}
```

Lưu ý: `errorCode` là số 403, không phải chuỗi. Để nhận diện khoá tính năng hãy đọc `errors.feature` (mã tính năng) hoặc kiểm tra `message` bắt đầu bằng `FEATURE_LOCKED:`. Các 403 khác (sai role) không có `errors.feature`. Với endpoint chat, 403 này có thể đến cả với stream/tts, hãy xử lý trước khi parse audio.

### Body lỗi từ Spring Security (401 và một số 403)

401 (chưa đăng nhập hoặc token sai) và các 403 sai role bị chặn ở tầng Spring Security (`RestAuthenticationEntryPoint`, `CustomAccessDeniedHandler`) **không** dùng envelope `success/errorCode/...` ở trên. Body của chúng có dạng khác:

```json
{ "status": 401, "error": "Unauthorized", "message": "Bạn cần đăng nhập để truy cập tài nguyên này", "path": "/payments/me" }
```

```json
{ "status": 403, "error": "Forbidden", "message": "…", "path": "/system-admin/features" }
```

Các field: `status` (số, trùng HTTP status), `error` (`Unauthorized` hoặc `Forbidden`), `message`, `path` (servlet path của request, không kèm context path `/Historical-tell`); không có `success`, `errorCode`, `errors`, `timestamp`. FE nên đọc HTTP status trước, rồi mới parse body theo một trong hai dạng. Riêng `FEATURE_LOCKED` luôn dùng envelope đầy đủ ở trên.

## 7. Ghi chú migration cho FE

1. **`tierId` thành `planId`**: `POST /payments/checkout` body và `GET /payments/upgrade-quote` query dùng `planId`. `tierId` cũ vẫn được chấp nhận (cùng giá trị id cũ chính là planId của plan tương ứng) nhưng đã deprecated. Ở `/payments/tiers` và trong quote, các field tên `tierId`/`targetTierId`/`currentTierId` thực chất chứa planId.
2. **FREE không có trong `/payments/tiers` và `/payments/plans`**. Hiển thị cột FREE ở bảng giá bằng cách lấy từ `GET /tiers` (cần đăng nhập) hoặc hard-code nội dung marketing; không thể mua FREE.
3. **`kind` của quote chỉ có `NEW` hoặc `UPGRADE`.** Các trường hợp trước đây có thể là gia hạn/hạ hạng nay trả 400 (không mua trước). Không còn giá trị khác.
4. **Tier admin payload mới**: `TierResponse` có `code`, `level`, `plans[]` (mỗi plan có `planId`, `durationMonths`, `price`, `label`, `displayOrder`, `isActive`) và `features[]`. Giá không còn nằm trực tiếp trên tier; sửa giá và thời hạn qua `/system-admin/tier-plans`, sửa tính năng qua `PUT /system-admin/tiers/{id}/features` hoặc `featureCodes` trong body tier.
5. **Khoá UI bằng `features` của profile**, không dựa vào tên hay level của gói.
6. Plan chỉ có thời hạn 1 hoặc 12 tháng. Form tạo plan nên là dropdown 2 giá trị.
7. **Bản đồ không còn công khai**: `GET .../map-pins` và `GET .../map-focuses` trước đây đọc được khi chưa đăng nhập, nay trả 401. `battleMap` trong bối cảnh lịch sử là `null` với người chưa đăng nhập và với CUSTOMER thiếu `MAP`. Màn hình bản đồ cần kiểm tra đăng nhập và `features` trước khi gọi API.
