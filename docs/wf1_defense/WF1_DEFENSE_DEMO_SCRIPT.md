# Kịch Bản Demo Hội Đồng (7 Phút) — Trần Quốc Dinh (SE196495)

> **Vai trò trong kịch bản mới của nhóm (Chặng 5 — Chốt hạ):** **Đánh giá học tập (3 vai trò), Điều phối Token học tập 3 cấp & Thanh toán PayOS**  
> **Bám sát góp ý GV Nguyễn Thế Hoàng:** *Coi như Account & Gói đã setup sẵn — vào thẳng Giao bài, Học và **Đánh giá học tập**.*  
> **Thời lượng mục tiêu:** **`7 phút`** (gọn, đậm tính năng học tập & số liệu thật nối tiếp ngay sau phần của Khải, Trí, Bảo)  
> **Bộ dữ liệu giữ nguyên:** [`WF1_DATA_DEMO_HOI_DONG_THONG_NHAT.csv`](./WF1_DATA_DEMO_HOI_DONG_THONG_NHAT.csv) · Trường **`THPT Chuyên Bảo Vệ 2026`** (`@baove26.edu.vn`) · Dự phòng [`csv_demo_backup/`](./csv_demo_backup/) (`@baove26b.edu.vn`)

> [!IMPORTANT]
> **Nguyên tắc trình bày ("Luật 2–3 giây cho mọi màn hình mới"):**
> 1. **Mỗi khi chuyển sang một màn hình mới**, dành **2–3 giây** nói rõ màn hình đó đang phục vụ ai và gồm những khối thông tin gì trước khi bấm thao tác.
> 2. **Tại màn Dashboard (`/school`, `/staff/admin`):** Điểm nhanh các chỉ số học tập chính ở vùng giữa (`Quiz`, `Câu hỏi hay sai`, `Token học tập`, `Quỹ trường`) — đi đúng trọng tâm đánh giá kết quả học tập chứ không sa đà kể CRUD.

---

## 0. Checklist Chuẩn Bị 15 Phút Trước Giờ G (Đã Setup Sẵn Data)

- [ ] **1. Trạng thái dữ liệu thật đã kiểm chứng trên Production (`THPT Chuyên Bảo Vệ 2026` · mã `BV2-HCM`):**
  - Đã tạo sẵn trường `THPT Chuyên Bảo Vệ 2026` (`BV2-HCM`, gói `Enterprise Medium`, quỹ `1.016.750.000`, còn `1.016.747.684` token, hạn mức `5.000`/ngày), lớp active `10A1` (`30` HS, `BV001..BV030`), nội dung local `Trận Bạch Đằng (938)`, `Ngô Quyền` (`15` tin nhắn) và quiz `Demo123`.
  - **Tài khoản & mật khẩu thật đã verify trên Production:**
    - Học sinh `BV001`: `bv001@baove26.edu.vn` / **`123456789`** *(đã có sẵn 3 bài nộp: `Kiểm tra: Demo123` `4`, `Trò chuyện với Võ Nguyên Giáp` `3,33`, `Đọc: Trận Bạch Đằng` `3,17` → TB `3,5/10`; Quiz TB `40.0%`)*.
    - Giáo viên (`GVCN 10A1`): `gv.lan.tap1@tapdemo01.edu.vn` / **`123456789`**.
    - School Admin: `admin.bv26@baove26.edu.vn` / **`12345678`**.
    - System Admin: `systemadmin@historytalk.com` / **`123456789`**.
  - **Quan trọng:** Trong ngày hôm đó (tính theo ngày UTC), `bv001@baove26.edu.vn` **CHƯA được bấm gửi yêu cầu xin token** trước lúc demo (nếu lỡ test trước đó trong ngày thì nút `Xin thêm token hôm nay` sẽ bị khóa `MSG38` — khi đó dùng `bv002@baove26.edu.vn` đã đổi MK hoặc dùng bộ dự phòng `@baove26b.edu.vn`).
- [ ] **2. Mở sẵn 2–3 Chrome Profile / Cửa sổ (Chuyển vai 1 giây, không tốn thời gian gõ lại login):**
  - **Profile 1 (Học sinh):** Đăng nhập sẵn `bv001@baove26.edu.vn` / `123456789` tại `/grades` *(giúp cuối bài chỉ cần bấm quay lại Profile này + `F5` để khoe `+500` token cộng ngay lập tức)*.
  - **Profile 2 (Giáo viên):** Đăng nhập sẵn `gv.lan.tap1@tapdemo01.edu.vn` / `123456789` tại `/teaching/assignments`.
  - **Profile 3 (School Admin → System Admin):** Hoặc dùng cửa sổ ẩn danh đăng nhập `admin.bv26@baove26.edu.vn` / `12345678` rồi chuyển sang `systemadmin@historytalk.com` / `123456789`.
- [ ] **3. Chuẩn bị dự phòng QR PayOS / Notepad:** Mở sẵn [`WF1_THONG_SO_DEMO_HOI_DONG.txt`](./WF1_THONG_SO_DEMO_HOI_DONG.txt) và 1 tab File Explorer trỏ sẵn tới [`csv_demo/`](./csv_demo/) phòng khi Hội đồng hỏi thêm về Onboarding/Import CSV (`Phụ lục A`).

### Bảng thông số nhập nhanh khi Demo (Khớp dữ liệu thật `BV2-HCM`)

| Vai trò / Thao tác | Giá trị thật đang chạy trên Production (`BV2-HCM`) | Dự phòng (`@baove26b.edu.vn`) |
|---|---|---|
| **Học sinh (`BV001`)** | `bv001@baove26.edu.vn` / `123456789` | `bp001@baove26b.edu.vn` / `Demo@2026` |
| **Giáo viên 1 (`GVCN 10A1`)** | `gv.lan.tap1@tapdemo01.edu.vn` / `123456789` | `gv.lan.bp26@baove26b.edu.vn` / `Demo@2026` |
| **School Admin** | `admin.bv26@baove26.edu.vn` / `12345678` | `admin.bp26@baove26b.edu.vn` / `Demo@2026` |
| **System Admin** | `systemadmin@historytalk.com` / `123456789` | *(như bên trái)* |
| **Số token HS xin thêm** | `500` *(thử duyệt vượt `600` nếu muốn show validate)* | `500` |
| **Lý do HS xin thêm token** | `Cần thêm token để ôn tập lịch sử` | `Cần thêm token để ôn tập lịch sử` |
| **Số token GV tự xin thêm** | `2000` *(GV xin thêm hạn mức ngày của mình)* | `2000` |
| **Lý do GV xin thêm token** | `Cần thêm token hỗ trợ lớp 10A1 ôn tập AI` | `Cần thêm token hỗ trợ lớp 10A1 ôn tập AI` |
| **Số token trường mua PayOS** | `100000` *(hiển thị `15.000đ`)* | `100000` |

---

## 1. Màn 1 — Đánh Giá Học Tập (Góc Nhìn Học Sinh) & Gửi Request Token (0:00 – 1:45)

- **Màn hình (Profile 1 — `bv001@baove26.edu.vn` / `123456789`):**
  1. Đứng tại **`/grades`** (**Bảng điểm & tiến độ học tập**).
     - `[Giới thiệu màn hình — 2–3s]` Nói rõ đây là góc nhìn cá nhân của học sinh **Nguyễn Văn An (`BV001`, lớp `10A1`)** để tự theo dõi kết quả học tập, nối tiếp ngay bài tập & quiz vừa làm ở phần trước.
     - Lia chuột qua khối **`Điểm bài tập`**: chỉ 3 thẻ KPI (`Điểm trung bình: 3,5`, `Đã nộp: 3/3`, `Nộp đúng hạn: 2/3`) và bảng điểm thang `10` do hệ thống tự chấm ngay khi nộp bài (`Kiểm tra: Demo123` `4`, `Trò chuyện với Võ Nguyên Giáp` `3,33`, `Đọc: Trận Bạch Đằng` `3,17`).
     - Kéo nhẹ xuống khối **`Tổng quan học tập`**: chỉ **`Điểm TB quiz` (`4 / 10` · `40.0%`)**, **`Quiz đã làm` (`1`)**, **`Token còn dùng hôm nay` (`5.000`)**, **`Quiz gần đây` (`Demo123`)** và **`Bài tập sắp đến hạn`**.
  2. Chuyển sang **`/profile?tab=billing`** (tab **`Hạn mức token`** — *hoặc bấm trực tiếp trong màn chat AI `/chat/[id]`*).
     - `[Giới thiệu màn hình — 2s]` Nói nhanh bối cảnh: khi học sinh ôn tập với AI (chat/vấn đáp như phần của Trí) và gần chạm trần hạn mức `5.000` token/ngày, hệ thống không để học sinh gián đoạn việc học mà cho phép xin cấp bổ sung ngay ở tab Hạn mức token hoặc trong phòng chat.
     - Bấm **`Xin thêm token hôm nay`** → nhập **`500`**, lý do **`Cần thêm token để ôn tập lịch sử`** → bấm gửi.
     - Chỉ nút chuyển trạng thái chờ duyệt và khóa gửi trùng trong ngày (`MSG38` — chống spam).
- **Lời thoại gợi ý:**
  > *"Kính thưa Hội đồng, tiếp nối phần học tập và làm bài vừa rồi, em là **Trần Quốc Dinh**, phụ trách phần **Đánh giá học tập, điều phối tài nguyên AI và vận hành thương mại**. Đầu tiên ở góc nhìn học sinh tại trang Bảng điểm `/grades`, em Nguyễn Văn An xem ngay được điểm trung bình bài tập thang 10 tự chấm, kết quả các bài quiz vừa làm và tiến độ hoàn thành bài tập. Tiếp theo, khi học sinh ôn tập sâu với AI và cần thêm hạn mức trong ngày, các em có thể mở tab Hạn mức token (hoặc bấm trực tiếp trong khung chat AI) gửi yêu cầu xin thêm `500` token để giáo viên và nhà trường hỗ trợ kịp thời."*

---

## 2. Màn 2 — Đánh Giá Học Tập (Góc Nhìn Giáo Viên), Chuyển Tiếp Ticket HS & GV Xin Thêm Token (1:45 – 3:25)

- **Màn hình (Profile 2 — `gv.lan.tap1@tapdemo01.edu.vn` / `123456789`):**
  1. Đứng tại **`/teaching/assignments`** → mở chi tiết bài tập đã giao cho lớp **`10A1`** (ví dụ **`Kiểm tra: Demo123`** tại **`/teaching/assignments/[id]`**), hoặc lướt nhanh **`/teaching`** (`Câu hỏi lớp hay sai nhất`).
     - `[Giới thiệu màn hình — 2–3s]` Giới thiệu đây là **Sổ điểm bài tập của Giáo viên**, giúp giáo viên theo dõi tiến độ nộp bài và kết quả tự chấm của cả `30` học sinh lớp `10A1`.
     - Chỉ 4 thẻ KPI trên đầu: **`Được giao` (`30`)**, **`Đã nộp` (`1/30`)**, **`Chưa nộp` (`29`)**, **`Điểm TB (tự chấm)` (`4.00`)**.
     - Lướt nhanh bảng **`Bài nộp của học sinh`**: chỉ rõ dòng bài nộp + điểm số của `Nguyễn Văn An`, đồng thời chỉ 3 nút điều hành phía trên (**`Sửa / gia hạn`**, **`Đóng bài`**, **`Hủy bài`**).
  2. Chuyển sang **`/teaching/token-requests`** (**Yêu cầu token**).
     - `[Giới thiệu màn hình — 2s]` Giải thích cơ chế phân cấp: giáo viên có hạn mức riêng mỗi ngày (`5.000` token) dùng chung cho AI và cấp cho học sinh; tại đây vừa xử lý yêu cầu học sinh, vừa xin thêm hạn mức cho chính mình khi hết hạn mức.
     - **Thao tác 1 — Đẩy request của Học sinh lên School Admin:** Tìm yêu cầu `500` token của `Nguyễn Văn An` → bấm **`Chuyển lên`** (`PENDING_ADMIN`).
     - **Thao tác 2 — Giáo viên tự xin thêm token:** Ngay ở khối **`Hạn mức token của bạn hôm nay`** phía trên, bấm **`Xin quản trị trường cấp thêm`** → trong hộp thoại **`Xin thêm hạn mức`**, nhập **`2000`**, lý do **`Cần thêm token hỗ trợ lớp 10A1 ôn tập AI`** → bấm **`Gửi yêu cầu`** (`PENDING_ADMIN`).
- **Lời thoại gợi ý:**
  > *"Chuyển sang cổng Giáo viên, cô Nguyễn Thị Lan mở Sổ điểm bài tập để đánh giá tức thì tỷ lệ hoàn thành và điểm trung bình tự chấm của cả lớp 10A1, có thể đóng bài hoặc gia hạn cho các em nộp muộn. Ngay sau đó ở mục Yêu cầu token, cô tiếp nhận yêu cầu 500 token của học sinh An và đẩy lên Quản trị trường xét duyệt từ quỹ chung; đồng thời giáo viên cũng gửi luôn một yêu cầu xin cấp thêm 2.000 token hạn mức ngày của mình để phục vụ hướng dẫn lớp ôn tập với AI."*

---

## 3. Màn 3 — Đánh Giá Cấp Trường, Duyệt 2 Ticket Token & Thanh Toán PayOS (3:25 – 5:25)

- **Màn hình (Profile 3 — `admin.bv26@baove26.edu.vn` / `12345678`):**
  1. Đứng tại **`/school`** (**Tổng quan trường**).
     - `[Giới thiệu màn hình — 3s]` Điểm nhanh quỹ trường ở đầu trang (`1.016.747.684 / 1.016.750.000`, hạn mức `5.000`), sau đó đi đúng trọng tâm quản trị toàn trường:
       - **`Tình hình nộp bài`** toàn trường & **`Thi đua học tập & sử dụng AI giữa các lớp`** *(so sánh tỷ lệ hoàn thành bài tập, điểm trung bình, token AI giữa các lớp đang hoạt động — có thể đổi tiêu chí xếp hạng và click từng lớp xem chi tiết)*.
       - **`Học sinh chăm chỉ nhất (Khen thưởng)`** & **`Học sinh cần nhắc nhở (Hỗ trợ / Phê bình)`** *(tổng hợp học sinh tích cực nhất và các em đang quá hạn / điểm dưới 5,0 toàn trường)*.
       - **`Mức độ sử dụng toàn trường`**: 4 thẻ KPI (`Tỷ lệ hoạt động (7 ngày)`, `Token dùng trong kỳ`, `Tin nhắn AI trong kỳ`, `Phiên hội thoại trong kỳ`), biểu đồ xu hướng, **`Nhân vật được trò chuyện nhiều nhất`**, và **`Token theo vai trò`**.
  2. Chuyển sang **`/school/tokens`** (**Hạn mức token**).
     - `[Giới thiệu màn hình — 2s]` Nói nhanh màn hình này đặt **`Yêu cầu chờ duyệt`** ngay đầu trang để School Admin xử lý nhanh cả ticket của học sinh lẫn giáo viên, phía dưới là **`Mua thêm token`** qua PayOS và khối **`Hạn mức token mỗi ngày`** (cho phép chỉnh hạn mức mặc định theo ngày cho cả **`Mỗi học sinh`** lẫn **`Mỗi giáo viên`**).
     - **Duyệt cả 2 ticket trong `Yêu cầu chờ duyệt (2)`:**
       - **Ticket 1 — Học sinh `Nguyễn Văn An` (`500` token):** Bấm **`Duyệt`** → *(tùy chọn 3s: thử gõ `600` cho thấy hệ thống chặn `"Không được vượt quá số token đã xin (500)"`)* → duyệt đúng **`500`** (`APPROVED`).
       - **Ticket 2 — Giáo viên `GV Nguyễn Thị Lan` (`2.000` token):** Bấm **`Duyệt`** → duyệt **`2000`** (`APPROVED`).
     - **Kéo tới khối `Mua thêm token`:** Nhập **`100000`** (`15.000đ`) → bấm **`Thanh toán qua PayOS`**.
     - Khi chuyển sang cổng **`pay.payos.vn`** (`15,000 VND`):
       - *Nếu muốn chốt giao dịch thật (10s):* Quét QR thanh toán 15k → tự redirect về `/school/tokens` với trạng thái `Đã thanh toán` và quỹ trường cộng `+100.000` token.
       - *Nếu không quét QR thật:* Dừng 2 giây chỉ mã QR & số tiền `15,000 VND` trên PayOS rồi bấm quay lại `/school/tokens` → chỉ đơn vừa tạo nằm ngay ở **`Lịch sử mua token`** (`Chờ thanh toán`, hiển thị đúng giờ Việt Nam `UTC+7`).
- **Lời thoại gợi ý:**
  > *"Ở góc nhìn Nhà trường `/school`, Ban giám hiệu nắm toàn cảnh tình hình nộp bài, bảng thi đua học tập & sử dụng AI giữa các lớp, danh sách học sinh chăm chỉ nhất để khen thưởng cùng nhóm học sinh cần nhắc nhở, hỗ trợ, bên cạnh quỹ token 1,016 tỷ và xu hướng sử dụng toàn trường. Tại trang Hạn mức token, School Admin xử lý ngay 2 yêu cầu ở đầu trang: duyệt 500 token cho học sinh An (hệ thống cũng ràng buộc không cho duyệt vượt số đã xin) và duyệt 2.000 token bổ sung hạn mức ngày cho giáo viên Lan. Bên dưới nhà trường còn cấu hình được hạn mức ngày cho cả học sinh lẫn giáo viên, và nạp thêm quỹ trực tuyến qua cổng PayOS."*

---

## 4. Màn 4 — Đánh Giá Toàn Hệ Thống, Đối Soát Thanh Toán & Chốt Vòng Khép Kín (5:25 – 7:00)

- **Màn hình (System Admin + Quay lại Profile 1 Học sinh):**
  1. Đăng nhập **`systemadmin@historytalk.com` / `123456789`** → vào **`/staff/admin`** (**Tổng quan hệ thống**).
     - `[Giới thiệu màn hình — 2–3s]` Bật nhanh chuyển đổi bộ lọc **`Tất cả / B2C · Khách lẻ / B2B · Trường học`** (thử chuyển `Tháng` / `Ngày`), chỉ rõ 3 điểm đắt giá phục vụ đánh giá:
       - **`Quiz Đang Hot` & `Câu hỏi hay sai nhất`** *(phân tích câu hỏi học viên hay sai nhất toàn hệ thống)*.
       - **`Nhân vật Hot nhất`** (tách biệt **Global** vs **Local** của trường).
       - **`Doanh thu hệ thống` & `Quỹ token B2B`**.
  2. Chuyển sang **`/staff/admin/payment/history`** (**Lịch sử thanh toán**).
     - `[Giới thiệu màn hình — 2s]` Chỉ ngay dòng **`Nạp quỹ token trường — THPT Chuyên Bảo Vệ 2026`** (`15.000 ₫`) vừa tạo ở bước trước, chứng minh luồng đối soát tài chính B2B & B2C hoạt động thông suốt.
  3. **Chốt vòng khép kín (20s cuối — Quay lại Profile 1 Học sinh `bv001@baove26.edu.vn` ở `/grades`):**
     - Bấm **`F5`** tải lại `/grades` → lia chuột vào thẻ **`Token còn dùng hôm nay`**: tăng lên **`5.500`** kèm phụ đề rõ ràng **`Hạn mức 5.500/ngày · gồm +500 thầy cô duyệt thêm`**.
     - Chốt bài: *"Như vậy toàn bộ chu trình khép kín từ Đánh giá kết quả học tập, hỗ trợ tài nguyên AI theo nhu cầu thực tế đến đối soát thanh toán trên nền tảng đã hoàn tất. Em xin cảm ơn quý thầy cô!"*

---

## 5. Lưu Ý Thao Tác Trên Production Để Tránh Vấp

| Điểm dễ vấp khi demo | Cách xử lý chuẩn |
|---|---|
| Học sinh `BV001` đã lỡ bấm xin token trước đó trong ngày (bị `MSG38`) | Trước buổi bảo vệ kiểm tra cả `BV001` (nút tại `/profile?tab=billing`) và GV `gv.lan.tap1` (không còn ticket trùng chờ duyệt trong ngày UTC); nếu `BV001` lỡ bấm thì đổi dùng `bv002@baove26.edu.vn` (`HistoryTalk@2026` nếu chưa đổi lần đầu, hoặc `123456789` nếu đã đổi). |
| Thấy `/school` hiện `Lớp năm học 2026–2027: 3` nhưng khi đổi bộ lọc sang `Tất cả trạng thái` ở `Thi đua giữa các lớp` thấy 4 lớp | Dữ liệu thực tế của `BV2-HCM` trên production đang có `10A1` (`30` HS, `ACTIVE`), `10A2` (`6` HS, `ARCHIVED`), `12A1` (`0` HS, `ARCHIVED`) thuộc năm `2026` và `11A1` (`0` HS) thuộc năm `2027` (mặc định bảng thi đua lọc `Lớp đang hoạt động`). Nếu hội đồng hỏi thì giải thích lớp `2027` là lớp chuẩn bị cho năm kế tiếp. |
| Chuyển qua lại 4 tài khoản mất 30–40 giây gõ mật khẩu | Dùng sẵn **3 Chrome Profile** (HS ở Profile 1, GV ở Profile 2, Admin ở Profile 3) — chỉ `Alt + Tab` hoặc click icon cửa sổ là qua ngay màn tiếp theo. |
| Muốn PayOS nhảy `Đã thanh toán` ngay lúc demo | Chuẩn bị sẵn app ngân hàng mở QR quét nhanh `15.000đ` (chỉ tốn 5–10s), còn nếu không muốn chuyển khoản thật thì dừng ở trang `pay.payos.vn` rồi back về show đơn `Chờ thanh toán` (hệ thống vẫn ghi nhận đúng đơn trên `/staff/admin/payment/history`). |
| Hội đồng hỏi *"Sao không thấy bước tạo trường, tạo lớp và import hàng loạt học sinh?"* | Nhắc *"Thưa thầy, theo cấu trúc trình bày bọn em ưu tiên tập trung phần học tập và đánh giá; toàn bộ quy trình B2B Onboarding và Bulk CSV Import 30 học sinh bọn em đã xây dựng hoàn chỉnh và sẵn sàng mở demo ngay ở phần Q&A ạ"* → chuyển sang **Phụ lục A** bên dưới. |

---

## 6. Bộ Câu Hỏi Phản Biện Hội Đồng (Q&A)

1. **"Hệ thống chấm điểm bài tập như thế nào? Có những tiêu chí gì để đánh giá học tập?"**
   - *Trả lời:* Bài tập trắc nghiệm (`Quiz`) được hệ thống tự động chấm theo thang điểm `10` dựa trên đáp án đúng/sai ngay khi nộp; bài đọc tài liệu/visual story hoặc hội thoại nhập vai AI (`AI_CHAT_ROLEPLAY`) đánh giá hoàn thành dựa trên ngưỡng thời gian đọc tối thiểu hoặc số lượt tin nhắn tối thiểu giáo viên cấu hình. Toàn bộ kết quả được phân tầng rõ theo 4 vai trò: **Học sinh** (`/grades` xem điểm và tiến độ cá nhân), **Giáo viên** (`/teaching` & `/teaching/assignments/[id]` xem sổ điểm lớp và `Câu hỏi lớp hay sai nhất`), **School Admin** (`/school` xem tình hình nộp bài toàn trường, bảng thi đua giữa các lớp và danh sách khen thưởng/nhắc nhở học sinh), và **System Admin** (`/staff/admin` giám sát xu hướng học tập toàn nền tảng).
2. **"Tại sao phải thiết kế cơ chế xin token 3 cấp (HS → GV → School Admin) thay vì cho học sinh dùng không giới hạn hoặc nạp trực tiếp?"**
   - *Trả lời:* Hệ thống áp dụng kiến trúc **Pure Shared Pool Pay-As-You-Go**: toàn trường dùng chung một quỹ token lớn (`unallocatedTokenQuota`), mỗi học sinh bị giới hạn bởi trần ngày (`defaultDailyStudentQuota`, vd `5.000` token/ngày) để tránh một vài học sinh spam prompt làm cạn quỹ cả trường. Khi học sinh có nhu cầu ôn tập thật vượt trần ngày, luồng xin thêm token giúp giáo viên kiểm tra đúng đối tượng trước khi duyệt (từ hạn mức của GV hoặc chuyển lên School Admin trích từ quỹ chung), đồng thời BE chặn duyệt vượt quá số lượng học sinh đã xin và chặn spam trùng trong ngày (`MSG38`).
3. **"Thanh toán PayOS xong làm sao đảm bảo tiền và token cộng đúng, không bị cộng trùng?"**
   - *Trả lời:* Backend xác thực chữ ký PayOS webhook (`PaymentService`), kiểm tra trạng thái đơn idempotent trước khi cộng `unallocatedTokenQuota` vào quỹ trường (hoặc nâng gói B2C), lưu đầy đủ mã giao dịch trên `/school/tokens` và `/staff/admin/payment/history` theo chuẩn giờ `UTC+7`.
4. **"Làm sao trường đưa hàng trăm học sinh vào hệ thống nhanh chóng ở đầu năm học?" *(Nối sang Phụ lục A)***
   - *Trả lời:* School Admin có thể tạo trường/nhập hàng loạt danh sách học sinh bằng CSV (`DS-01a`) kèm bộ xem trước kiểm tra từng ô & sửa inline tại chỗ (`DS-01b`), tự động sinh username cô lập theo mã trường `{school_code}_hs_{student_code}`, bắt buộc đổi mật khẩu lần đầu (`mustChangePassword`) và chỉ cho phép mỗi học sinh thuộc một lớp `ACTIVE` tại một thời điểm.

---

## Phụ Lục A — Kịch Bản Dự Phòng Khi Hội Đồng Hỏi Về B2B Onboarding, Bulk CSV & Rollover

*(Chỉ mở ra trình bày khi Hội đồng hỏi sâu về cách tạo trường, import danh sách 30–500 học sinh, xử lý lỗi CSV hoặc kết thúc năm học. File CSV sạch chưa dùng nằm tại [`docs/wf1_defense/csv_demo/`](./csv_demo/) và bản dự phòng tại [`docs/wf1_defense/csv_demo_backup/`](./csv_demo_backup/) — chi tiết xem [`WF1_DATA_DEMO_HOI_DONG_THONG_NHAT.csv`](./WF1_DATA_DEMO_HOI_DONG_THONG_NHAT.csv)).*

1. **Báo giá & Khởi tạo trường (`/for-schools`, `/staff/admin/schools/new`):**
   - `/for-schools`: `800` HS / `20` GV → `581.000.000` token, giảm `10%`, `84.240.000đ/năm học`.
   - System Admin tạo trường 2 bước: nhập thông tin trường + tick cam kết lịch sử địa phương → tự sinh mã trường + quỹ `1.016.750.000` token → cấp mật khẩu tạm một lần cho School Admin (`mustChangePassword = true`).
2. **Tạo lớp & Chặn lệch khối (`/school/classes`):**
   - Nhập `10A3` chọn `Khối 12` → BE chặn HTTP `400` (*"Tên lớp 10A3 thuộc khối 10, không khớp với khối 12 đã chọn"*).
3. **Import CSV & Thêm tay học sinh:**
   - **Lớp `10A1` (`DS-01a`):** Upload [`DS01a_Demo_30_HocSinh_10A1.csv`](./csv_demo/DS01a_Demo_30_HocSinh_10A1.csv) → cấp 30 tài khoản ngay trong 1 bước (`Phiếu tài khoản mới`), quỹ token chung vẫn giữ nguyên `0` trừ trước (`Pure Shared Pool`). Đóng modal kết quả bằng dấu **`X`**.
   - **Lớp `10A2` (`DS-01b`):** Upload [`DS01b_Demo_LoiDong_Va_TrungMa.csv`](./csv_demo/DS01b_Demo_LoiDong_Va_TrungMa.csv) → phát hiện `BVB02`, `BVB04` thiếu tên và dòng 7 trùng mã `BVB01` → **sửa inline** `BVB02` thành `Trần Minh Tuấn` → nhập 5 HS.
   - **Tạo cấp trường & Thêm tay (`/school/students`):** Thử [`DS01b_Demo_ThieuCot_MSG27.csv`](./csv_demo/DS01b_Demo_ThieuCot_MSG27.csv) show banner đỏ `MSG27` → nhập [`DS01d_Demo_1_HocSinh_CapTruong.csv`](./csv_demo/DS01d_Demo_1_HocSinh_CapTruong.csv) tạo tài khoản cho `BVB04` (`Lê Minh Anh`) rồi về `10A2` bấm **`Thêm học sinh`** gán tay vào lớp.
   - **Xung đột lớp 10 → 12 (`12A1`):** Upload [`DS01_Demo_Khoi12_Rollover.csv`](./csv_demo/DS01_Demo_Khoi12_Rollover.csv) (bấm `F5` để hiện sĩ số `2`), sau đó thử upload [`DS01c_Demo_XungDot_Lop10_Vao_Lop12.csv`](./csv_demo/DS01c_Demo_XungDot_Lop10_Vao_Lop12.csv) (`BV001` đang ở `10A1`) → BE chặn `"Học sinh đã thuộc lớp đang hoạt động 10A1"`.
4. **Chuyển lớp & Kết thúc năm học (`Rollover 2026–2027`):**
   - Chuyển `BV030` (`10A1 → 10A2`). Chạy Rollover tại `/school/classes`: lưu trữ toàn bộ lớp cũ (`ARCHIVED`), khóa học sinh khối 12 (`BV1201`, `BV1202` -> `DEACTIVATED`), giữ nguyên tài khoản khối 10 (`BV001..BV029`, `BVB01..BVB06`) để sang năm học mới xếp lớp tiếp không bị trùng tài khoản.
