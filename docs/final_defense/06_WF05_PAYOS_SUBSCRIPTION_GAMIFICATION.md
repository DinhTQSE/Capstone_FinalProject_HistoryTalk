# 06. WF-05: B2C PayOS Subscription Upgrade, Webhook Resilience & Gamification

> **Mục tiêu file này:** Giúp **Trần Quốc Dinh** nắm vững phần thanh toán PayOS trực tiếp demo ở **Màn 3 & Màn 4** (**B2B School Token Top-Up `100.000` token = `15.000đ`** tại `/school/tokens` → **Đối soát `/staff/admin/payment/history` theo giờ `UTC+7`**), cùng luồng nâng cấp gói hội viên B2C (`free` → `plus` → `pro`) qua **PayOS VietQR**, công thức **Pro-ration**, **Webhook HMAC-SHA256**, **Idempotency + Self-healing Reconciliation**, và **Gamification**.

---

## 1. Bức tranh Nghiệp vụ & Payment State Machine

### 1.1 Hai luồng Thanh toán dùng chung Hạ tầng PayOS
- **B2B School Token Top-Up (`PaymentOrderType.SCHOOL_TOKEN_TOPUP` — Demo Trực tiếp Màn 3 & Màn 4):** `SCHOOL_ADMIN` mua bổ sung token vào quỹ chung trường tại `/school/tokens` (demo nhập `100.000` token = `15.000đ` → chuyển cổng `pay.payos.vn`, sau đó kiểm tra đối soát ngay trên `/staff/admin/payment/history`, [SchoolAdminTokenPurchaseController.java#L30-L38](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/school/SchoolAdminTokenPurchaseController.java#L30-L38)).
- **B2C Subscription (`PaymentOrderType.TIER_SUBSCRIPTION`):** Khách hàng lẻ (`CUSTOMER`) mua/nâng cấp gói `plus` hoặc `pro` ([PaymentController.java#L36-L43](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/payment/PaymentController.java#L36-L43)).

### 1.2 State Machines của Đơn hàng & Fulfillment
```mermaid
stateDiagram-v2
    [*] --> PENDING : "createPayOSCheckout() (TTL 15 phut)"
    PENDING --> PAID : "PayOS Webhook code='00' (HMAC verified)"
    PENDING --> CANCELLED : "Webhook code='01' / closeOpenTierOrders()"
    PENDING --> EXPIRED : "Webhook code='02' / PaymentExpiryScheduler (60s)"
    PAID --> FULFILLED : "PaymentFulfillmentService (Cap Tier + Token)"
    PAID --> FAILED : "Loi tam thoi -> ReconciliationScheduler (60s)"
```

---

## 2. Luồng End-to-End Chi tiết (Trỏ thẳng vào Code)

```mermaid
sequenceDiagram
    actor User as "Customer / School Admin"
    participant FE as "Next.js FE (payment.service.ts)"
    participant Ctrl as "PaymentController / PayOSWebhookController"
    participant PaySvc as "PaymentService / TierUpgradeCalculator"
    participant HookSvc as "PaymentWebhookService / PaymentFulfillmentService"
    participant PayOS as "PayOS Gateway"
    participant DB as "PostgreSQL (payment_order, user_tier, users)"

    User->>FE: "1. Xem bang gia & Preview nang cap"
    FE->>Ctrl: "GET /api/v1/payments/upgrade-quote?tierId=..."
    Ctrl->>PaySvc: "TierUpgradeCalculator.quote() (tru credit thoi gian con lai)"

    User->>FE: "2. Bam Thanh toan"
    FE->>Ctrl: "POST /api/v1/payments/checkout"
    Ctrl->>PaySvc: "closeOpenTierOrders() -> saveAndFlush(PENDING) -> PayOS.create()"
    PaySvc-->>FE: "Tra checkoutUrl + qrCode (VietQR)"

    User->>PayOS: "3. Quet ma QR thanh toan"
    PayOS-->>FE: "Redirect ve returnUrl"
    FE->>Ctrl: "POST /api/v1/payments/payos/return (chi cap nhat UI, KHONG cap goi)"

    PayOS->>Ctrl: "4. Async POST /api/v1/payments/payos/webhook"
    Ctrl->>Ctrl: "payOS.webhooks().verify(webhook) (HMAC-SHA256)"
    Ctrl->>HookSvc: "lockOrder (FOR UPDATE) -> validatePayOSData -> PAID -> fulfillLockedPaidOrder()"
    HookSvc->>DB: "Deactivate paid tier cu -> Tao UserTier moi -> Cong token -> FULFILLED"
```

### Bước 1: Tính Giá Nâng cấp Giữa kỳ (`TierUpgradeCalculator`)
- **Code:** [TierUpgradeCalculator.java#L25-L96](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/payment/TierUpgradeCalculator.java#L25-L96).
- **Quy tắc Pro-ration:**
  - Xếp hạng gói: `free = 0`, `plus = 1`, `pro = 2`. Chỉ cho phép mua gói có rank cao hơn, hoặc cùng rank nhưng thời hạn `noMonth` dài hơn (`isUpgrade`, `L38-L48`). Chặn hoàn toàn downgrade (`400 Bad Request`).
  - Giá trị gói cũ quy đổi (`subscriptionValue`, `L51-L58`) = `amountPaid + upgradeCreditAmount` (tổng giá trị thực của gói khi mua, tránh mất credit nếu user nâng cấp lần 2 từ `plus` lên `pro`!).
  - Số tiền được khấu trừ (`credit`, `L61-L69`):
    $$\text{credit} = \left\lfloor \text{subscriptionValue} \times \frac{\text{remainingSeconds}}{\text{totalSeconds}} \right\rfloor$$
  - Số tiền phải trả thực tế: `target.amount - credit`.

### Bước 2: Tạo Phiên Thanh toán & Chống Double-Checkout (`PaymentService`)
- **Code:** [PaymentService.java#L65-L192](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/payment/PaymentService.java#L65-L192).
- **Chống race condition & tiêu xài trùng upgrade credit:**
  1. Trước khi tạo đơn mới, `closeOpenTierOrders(uid, now)` (`L148-L169`) khóa (`findByOrderCodeForUpdate`) và hủy các đơn `PENDING` cũ trên cả DB lẫn API PayOS (`cancelAtPayOS`). Nếu PayOS báo đơn cũ đang được xử lý/đã thanh toán → từ chối tạo đơn mới (`409 DataConflictException`).
  2. Gọi `paymentOrderRepository.saveAndFlush(order)` **trước khi gọi API PayOS** (`L104`): DB có partial unique index `ux_payment_order_one_pending_tier` (`V20261130100000`), đảm bảo 2 request checkout bấm cùng lúc không thể tạo 2 đơn `PENDING` tiêu cùng 1 khoản credit.
  3. Thời hạn thanh toán đặt cố định `15 phút` (`L79`).

### Bước 3: Bảo mật Webhook & Tách biệt Return URL
- **Điểm bảo mật sống còn:**
  - Endpoint `POST /api/v1/payments/payos/return` ([PaymentController.java#L111-L117](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/payment/PaymentController.java#L111-L117)) chỉ dùng để cập nhật trạng thái UI ngay khi user chuyển hướng về, **tuyệt đối không cấp quyền hay cộng token** vì query params trên trình duyệt có thể bị giả mạo!
  - Việc kích hoạt gói chỉ xảy ra tại `POST /api/v1/payments/payos/webhook` ([PayOSWebhookController.java#L36-L49](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/payment/PayOSWebhookController.java#L36-L49)). Tuy mở public trong `SecurityConfig` (do server PayOS không có JWT), controller xác thực chữ ký **HMAC-SHA256** qua `payOS.webhooks().verify(webhook)` sử dụng `PAYOS_CHECKSUM_KEY`. Nếu chữ ký sai → trả `400 Invalid webhook`.
- **Kiểm tra chéo & Lưu vết (`PaymentWebhookService`):**
  - [PaymentWebhookService.java#L46-L151](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/payment/PaymentWebhookService.java#L46-L151) dùng `findByOrderCodeForUpdate(orderCode)` khóa dòng đơn hàng, đối chiếu `data.getAmount()` và `data.getPaymentLinkId()` khớp tuyệt đối với DB (`validatePayOSData`), rồi lưu `PaymentTransaction` có kiểm tra trùng `reference` (chống PayOS gửi lặp webhook nhiều lần).

### Bước 4: Idempotent Fulfillment & Self-Healing Schedulers
- **Fulfillment ([PaymentFulfillmentService.java#L45-L146](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/payment/PaymentFulfillmentService.java#L45-L146)):**
  - Idempotent 2 lớp: check `isFulfilled(order)` và check `userTierRepository.findByPaymentOrder_OrderId(...)`.
  - Nếu là `SCHOOL_TOKEN_TOPUP` → cộng vào `school.totalSchoolTokenQuota` và `school.unallocatedTokenQuota`.
  - Nếu là `TIER_SUBSCRIPTION` → vô hiệu hóa các `UserTier` trả phí cũ (`deactivateActivePaidSubscriptions`, **giữ nguyên gói Free**), tạo `UserTier` mới, cộng `tier.limitedToken` vào `user.token`.
- **2 Scheduler tự phục hồi:**
  1. [PaymentFulfillmentReconciliationScheduler.java#L29-L55](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/payment/PaymentFulfillmentReconciliationScheduler.java#L29-L55): Chạy mỗi **60 giây**, tìm các đơn đã `PAID` nhưng fulfillment đang `PENDING`, `FAILED`, hoặc bị treo `PROCESSING` quá 10 phút (tối đa 10 lần thử) để cấp lại gói tự động.
  2. [PaymentExpiryScheduler.java#L43-L87](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/payment/PaymentExpiryScheduler.java#L43-L87):
     - Mỗi **60 giây**: quét các đơn `PENDING` quá `expiredAt` (vì PayOS không gửi webhook khi link tự hết hạn vì user bỏ ngang) → khóa row check lại rồi chuyển sang `EXPIRED`.
     - Mỗi **5 phút**: quét các `UserTier` trả phí hết `endTime` → set `isActive = false` để user tự rơi về gói `Free` mặc định.

### Bước 5: Gamification — Streak & Daily Quests (`GamificationServiceImpl`)
- **Controller:** [GamificationController.java#L34-L71](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/controller/gamification/GamificationController.java#L34-L71).
- **Service ([GamificationServiceImpl.java#L35-L190](file:///c:/Users/trand/OneDrive/Documents/Semester%207/SWD392/SWD392_FinalProject_Git/Source-code/SWD392_FinalProject_HistoryTalk/history-talk-backend-Java/src/main/java/com/historytalk/service/gamification/GamificationServiceImpl.java#L35-L190)):**
  - `@PostConstruct seedDefaultQuests()` tự seed 3 nhiệm vụ mặc định (`chat_once` +500 tokens, `quiz_once` +500 tokens, `read_context_once` +300 tokens).
  - Chuỗi ngày học (`streakCount`, `L87-L90`): chỉ còn hiệu lực nếu lần check-in gần nhất là hôm nay hoặc hôm qua theo UTC; đứt chuỗi tự về `0` khi hiển thị.
  - Tự động ghi nhận tiến độ khi chat (`MessageServiceImpl.afterTurn`) và khi nộp quiz (`QuizServiceImpl.submitQuiz`). Nhận thưởng qua `claimQuestReward` kiểm tra `claimed == false` rồi cộng atomic `userRepository.addTokens(userUid, rewardTokens)`.

---

## 3. Bộ Câu Hỏi Phản Biện Hội Đồng (WF-05)

1. **Hỏi: *"Endpoint Webhook PayOS không có JWT (`permitAll`), vậy nếu hacker giả mạo request JSON báo `code=00` gửi vào server thì hệ thống có cộng tiền/gói miễn phí cho họ không?"***
   - **Trả lời:** Không thể giả mạo vì 2 lớp bảo vệ: (1) `PayOSWebhookController` bắt buộc gọi `payOS.webhooks().verify(webhook)` kiểm tra chữ ký **HMAC-SHA256** tính từ `PAYOS_CHECKSUM_KEY` bí mật; (2) `PaymentWebhookService.validatePayOSData()` kiểm tra lại số tiền và `paymentLinkId` phải khớp đúng với đơn hàng đang lưu dưới DB.
2. **Hỏi: *"Nếu PayOS gửi cùng 1 Webhook 3 lần liên tiếp vì mạng chập chờn thì user có được cộng 3 lần token không?"***
   - **Trả lời:** Không, nhờ cơ chế **Idempotency** nhiều tầng: (1) Khóa bi quan `findByOrderCodeForUpdate`; (2) `saveTransactionIfNotExists` kiểm tra trùng `reference`; (3) `PaymentFulfillmentService` kiểm tra `fulfillmentStatus == FULFILLED` và `userTierRepository.findByPaymentOrder_OrderId` trước khi cấp gói và cộng token.
3. **Hỏi: *"Khi user nâng cấp từ gói Plus (còn 15 ngày) lên gói Pro, hệ thống xử lý tiền thừa và thời hạn gói mới như thế nào?"***
   - **Trả lời:** `TierUpgradeCalculator.quote()` tính phần giá trị chưa dùng của gói Plus theo tỷ lệ giây còn lại (`credit = floor(value * remainingSeconds / totalSeconds)`) và trừ thẳng vào số tiền phải thanh toán cho gói Pro. Khi thanh toán thành công, `PaymentFulfillmentService.deactivateActivePaidSubscriptions()` kết thúc gói Plus cũ ngay thời điểm hiện tại và kích hoạt gói Pro mới đủ chu kỳ tháng.
4. **Hỏi: *"Nếu user thanh toán thành công lúc DB bị nghẽn khiến webhook bị lỗi ở bước cấp gói, user mất tiền mà không có gói thì xử lý sao?"***
   - **Trả lời:** `PaymentWebhookService` tách trạng thái thanh toán (`PaymentOrderStatus.PAID`) và trạng thái cấp quyền (`PaymentFulfillmentStatus.PENDING/PROCESSING/FAILED/FULFILLED`). Nếu cấp quyền thất bại, `PaymentFulfillmentReconciliationScheduler` chạy mỗi 60 giây sẽ tự động quét và cấp bù gói cho user mà không cần can thiệp thủ công.
