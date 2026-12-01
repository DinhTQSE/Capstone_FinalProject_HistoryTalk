# Kịch Bản Demo WF-01 Trước Hội Đồng — Trần Quốc Dinh (SE196495)

> **Chủ đề Workflow 1:** *B2B School Onboarding, Classroom Setup & Bulk Student Enrollment* (`F-01`, `F-02`, `F-03` | Demo Scenarios `DS-01a`, `DS-01b`, `ATC-018`)  
> **Thời lượng mục tiêu:** `9–10 phút` (trôi chảy, giới thiệu đủ từng màn hình, demo cả luồng chuẩn lẫn ngoại lệ & xung đột)  
> **Bộ CSV sạch dành riêng cho Hội đồng:** [`docs/wf1_defense/csv_demo/`](./csv_demo/) (đuôi `@baove26.edu.vn`, chưa từng xuất hiện trên production)  
> **Bộ CSV dự phòng độc lập (nếu cần chạy lại lần 2 / gặp sự cố):** [`docs/wf1_defense/csv_demo_backup/`](./csv_demo_backup/) (đuôi `@baove26b.edu.vn`)

> [!IMPORTANT]
> **Nguyên tắc vàng khi trình bày ("Luật 2–3 giây cho mọi màn hình mới"):**
> 1. **Không để bất kỳ màn hình mới nào xuất hiện mà không giới thiệu:** Ngay khi chuyển sang route mới, dành **2–3 giây** nói sơ màn hình đó có những khối/chức năng gì trước khi bấm thao tác.
> 2. **Tại các màn Dashboard (`/staff/admin`, `/school`):** Điểm nhanh 2–3 chỉ số ở vùng giữa màn hình (quỹ token, người dùng hoạt động, biểu đồ xu hướng, hạn mức), rồi nói câu chốt: *"Phần Report & Analytics chi tiết của các biểu đồ này em sẽ trình bày kỹ hơn ở cuối buổi nếu còn thời gian."*

---

## 0. Checklist Chuẩn Bị 15 Phút Trước Giờ G (Bắt buộc)

- [ ] **1. Xóa / kiểm tra sạch dữ liệu cũ (Chống lỗi 5:21 trùng 30 email):**
  - Vào `/staff/admin/schools` kiểm tra **không tồn tại** trường `THPT Chuyên Bảo Vệ 2026` (`CBV-HCM`) hay email đuôi `@baove26.edu.vn` từ lần chạy nháp trước (nếu còn data test cũ ở DB thì xóa/dọn sạch trước giờ G).
  - **Phương án thoát hiểm tức thì:** Nếu sát giờ demo phát hiện bộ `csv_demo/` đã lỡ bị import vào DB chưa kịp xóa, **chuyển ngay sang thư mục [`csv_demo_backup/`](./csv_demo_backup/)** (đuôi `@baove26b.edu.vn`, trường `THPT Thực Hành Bảo Vệ 26`) — tuyệt đối không import file đã trùng email trước Hội đồng.
- [ ] **2. Kiểm tra bản deploy BE & FE mới nhất:**
  - Chắc chắn BE mới trên EC2 đã chạy các fix (`granularity=year`, chặn lớp lệch khối `10A3`–Khối `12`, `ACCOUNT_DEACTIVATED`, `PaymentService`, UTF-8 BOM CSV, giờ `UTC+7`).
  - Nắm rõ các thao tác phòng tránh UI ở [Mục 6](#6-vùng-cần-tránh-khi-trình-chiếu-và-lưu-ý-thao-tác) (đóng modal kết quả CSV bằng dấu `X`, bấm `F5` reload nhẹ khi sĩ số sau import/chuyển lớp chưa cập nhật ngay).
- [ ] **3. Chuẩn bị trình duyệt sạch:**
  - Mở **1 cửa sổ Chrome ẩn danh mới** (`100% zoom`, độ phân giải `1440×900` hoặc `1920×1080`), ẩn thanh bookmark (`Ctrl + Shift + B`), bật **Do Not Disturb** của Windows.
- [ ] **4. Mở sẵn File CSV & Folder trước giờ G:**
  - Mở sẵn file [`DS01a_Demo_30_HocSinh_10A1.csv`](./csv_demo/DS01a_Demo_30_HocSinh_10A1.csv) trong **VS Code / Notepad / Excel** (phóng chữ to, dễ đọc) để tới bước import chỉ cần `Alt + Tab` trình chiếu cấu trúc file trong 5 giây.
  - Mở sẵn File Explorer trỏ tới [`docs/wf1_defense/csv_demo/`](./csv_demo/) gồm đủ **6 file**:
    1. [`DS01a_Demo_30_HocSinh_10A1.csv`](./csv_demo/DS01a_Demo_30_HocSinh_10A1.csv) — *30 HS hợp lệ (`BV001..BV030`)*
    2. [`DS01b_Demo_LoiDong_Va_TrungMa.csv`](./csv_demo/DS01b_Demo_LoiDong_Va_TrungMa.csv) — *7 dòng: 2 thiếu tên (`BVB02`, `BVB04`), 1 trùng mã (`BVB01`)*
    3. [`DS01b_Demo_ThieuCot_MSG27.csv`](./csv_demo/DS01b_Demo_ThieuCot_MSG27.csv) — *Thiếu cột bắt buộc (`MSG27`)*
    4. [`DS01_Demo_Khoi12_Rollover.csv`](./csv_demo/DS01_Demo_Khoi12_Rollover.csv) — *2 HS khối 12 (`BV1201`, `BV1202`) cho lớp `12A1` & Rollover*
    5. [`DS01c_Demo_XungDot_Lop10_Vao_Lop12.csv`](./csv_demo/DS01c_Demo_XungDot_Lop10_Vao_Lop12.csv) — *1 HS (`BV001` đang học `10A1`) để demo chặn xung đột khi import vào `12A1`*
    6. [`DS01d_Demo_1_HocSinh_CapTruong.csv`](./csv_demo/DS01d_Demo_1_HocSinh_CapTruong.csv) — *1 HS (`BVB04`, `Lê Minh Anh` từng lỗi ở `DS-01b`) để demo tạo cấp trường rồi thêm bằng tay vào `10A2`*
- [ ] **5. Mở sẵn Notepad chứa Bảng Copy-Paste bên dưới** để dán mật khẩu tạm cấp 1 lần (`Ht@...`) trong 1 giây.

### Bảng thông số nhập nhanh khi Demo (Copy sẵn)

| Đối tượng | Giá trị nhập khi Demo (Bộ chính `@baove26.edu.vn`) | Giá trị dự phòng (`@baove26b.edu.vn`) |
|---|---|---|
| **System Admin** | `systemadmin@historytalk.com` / `123456789` | *(như bên trái)* |
| **Tên trường tạo live** | `THPT Chuyên Bảo Vệ 2026` | `THPT Thực Hành Bảo Vệ 26` |
| **Email trường / Liên hệ** | `contact.bv26@baove26.edu.vn` / SĐT `0950000100` | `contact.bp26@baove26b.edu.vn` / `0960000100` |
| **Địa chỉ trường** | `280 An Dương Vương, TP. Hồ Chí Minh` | `280 An Dương Vương, TP. Hồ Chí Minh` |
| **Gói B2B chọn** | `Enterprise Medium` (`1.016.750.000` token · `5.000`/ngày) | `Enterprise Medium` |
| **School Admin tạo live** | `Quản Trị Hội Đồng` · `admin.bv26@baove26.edu.vn` · `0950000101` | `admin.bp26@baove26b.edu.vn` / `0960000101` |
| **Mật khẩu mới thống nhất** | `Demo@2026` *(dùng chung cho School Admin, Student)* | `Demo@2026` |
| **Giáo viên 1** | `GV Nguyễn Thị Lan` · `gv.lan.bv26@baove26.edu.vn` · `0950000201` | `gv.lan.bp26@baove26b.edu.vn` / `0960000201` |
| **3 Lớp học tạo live** | `10A1` (`Khối 10`, GVCN Lan) · `10A2` (`Khối 10`) · `12A1` (`Khối 12`, GVCN Lan) | *(tương tự)* |
| **Học sinh login cuối bài** | `bv001@baove26.edu.vn` / `HistoryTalk@2026` → `Demo@2026` | `bp001@baove26b.edu.vn` / `HistoryTalk@2026` |

---

## 1. Phần Mở Đầu & Trang Gói B2B `/for-schools` (0:00 – 0:50)

- **Thao tác màn hình:** Đứng tại `https://historytalk.online/for-schools`.
  - `[Giới thiệu màn hình — 2–3s]` Nói sơ màn `/for-schools` gồm **3 gói B2B cố định** (`Small`, `Medium`, `Large`) và **bộ máy tính báo giá linh hoạt theo quy mô trường**.
  - Kéo xuống gõ nhanh `800` học sinh / `20` giáo viên → dừng chuột 2 giây ở `581.000.000 token`, chiết khấu `10%`, `84.240.000đ/năm học`.
  - Bấm **Đăng nhập** sang `/login` → `[Giới thiệu màn hình — 2s]` nói nhanh màn đăng nhập dùng chung cho các vai trò, có phân luồng điều hướng theo role và liên kết `/terms`, `/privacy`.
- **Lời thoại gợi ý:**
  > *"Kính thưa Hội đồng, em là **Trần Quốc Dinh**, phụ trách **Workflow 1 — Khởi tạo trường học B2B, thiết lập lớp học và import hàng loạt học sinh**. Trên màn hình `/for-schools` là trang giới thiệu gói trường học gồm 3 gói chuẩn và công cụ tính báo giá tự động theo số học sinh, giáo viên. Mỗi trường là một tenant độc lập hoạt động theo năm học `01/09 – 31/05`, áp dụng kiến trúc **Pure Shared Pool Pay-As-You-Go**: không trừ trước token khi tạo tài khoản mà chỉ trừ theo tiêu thụ thực tế trong hạn mức ngày."*

---

## 2. Màn 1 — System Admin Khởi Tạo Trường & Cấp Quyền School Admin (0:50 – 2:30)

- **Thao tác màn hình (`F-02`, `DS-01a`):**
  1. Đăng nhập tại `/login` bằng `systemadmin@historytalk.com` / `123456789` → vào `/staff/admin`.
  2. `[Giới thiệu màn hình — 2–3s]` Tại **Tổng quan hệ thống (`/staff/admin`)**: chỉ nhanh bộ lọc **`Tất cả / B2C · Khách lẻ / B2B · Trường học`**, các thẻ trung tâm (`Doanh thu hệ thống`, `Tổng người dùng`, `Quỹ token B2B`, `Sức khỏe máy chủ`) và biểu đồ xu hướng (bấm thử tab `Năm` cho thấy tải mượt), rồi nói: *"Phần Report & Analytics chi tiết trên dashboard này em sẽ nói kỹ hơn nếu còn thời gian."*
  3. Vào **Trường học** (`/staff/admin/schools`) → `[Giới thiệu màn hình — 2s]` nói nhanh đây là danh sách các tenant trường đang vận hành, có tìm kiếm nhanh và trạng thái gói → bấm **Thêm trường** (`/staff/admin/schools/new`).
  4. `[Giới thiệu màn hình — 2s]` Nói nhanh quy trình tạo trường gồm 2 bước: thông tin trường & cam kết chính sách trước, sau đó cấp tài khoản Quản trị trường:
     - **Bước 1:** Điền `THPT Chuyên Bảo Vệ 2026`, gói `Enterprise Medium`, email `contact.bv26@baove26.edu.vn`, SĐT `0950000100`, địa chỉ `280 An Dương Vương, TP. Hồ Chí Minh`, **tick cam kết chính sách nội dung lịch sử địa phương** → Bấm Lưu.
     - Dừng chuột 2 giây chỉ **mã trường tự sinh** (`CBV-HCM` hoặc tương ứng) và quỹ **`1.016.750.000` token**.
     - **Bước 2:** Nhập `Quản Trị Hội Đồng` / `admin.bv26@baove26.edu.vn` / `0950000101` → Tạo.
     - Hộp thoại hiện **username** và **mật khẩu tạm cấp 1 lần** (`Ht@...`) → bấm **Sao chép** dán ngay vào Notepad.
  5. **Đăng xuất** khỏi System Admin.
- **Lời thoại gợi ý:**
  > *"Đây là màn hình Tổng quan hệ thống của System Admin, tách biệt dữ liệu B2C và B2B; các biểu đồ phân tích sâu hơn em xin phép quay lại ở phần Report & Analytics nếu còn thời gian. Ở mục Trường học, System Admin khởi tạo tenant mới trong hai bước: chuẩn hóa mã trường, cấp quỹ 1,016 tỷ token, ràng buộc xác nhận chính sách lịch sử địa phương và sinh mật khẩu ngẫu nhiên cấp một lần cho School Admin."*

---

## 3. Màn 2 — School Admin: Dashboard, Đổi MK Lần Đầu, Giáo Viên & Lớp Học (2:30 – 4:15)

- **Thao tác màn hình (`F-01`, `F-03`):**
  1. Đăng nhập bằng `admin.bv26@baove26.edu.vn` + mật khẩu tạm vừa copy.
  2. **Điểm nhấn bảo mật:** Modal **`Đổi mật khẩu lần đầu`** chặn toàn bộ giao diện (bấm thử `Esc` / click ra ngoài không đóng được). Nhập mật khẩu mới `Demo@2026` → Xác nhận → hệ thống tự vào `/school`.
  3. `[Giới thiệu màn hình — 3s]` Tại **Tổng quan trường (`/school`)**: lia chuột qua các khối thống kê ở giữa màn hình (`Tài khoản của trường`, `Đang hoạt động`, `Token dùng trong kỳ`, `Phiên chat đang mở`, `Quỹ token & nạp thêm 1.016.750.000`, `Hạn mức HS/GV 5.000 / 5.000`, 2 biểu đồ xu hướng người dùng và token/tin nhắn) và chốt: *"Phần Report & Analytics chuyên sâu của trường em sẽ trình bày kỹ hơn ở phần sau nếu còn thời gian."*
  4. Vào **Giáo viên** (`/school/teachers`) → `[Giới thiệu màn hình — 2s]` nói nhanh đây là trang quản lý danh sách giáo viên, cấp lại mật khẩu và khóa/mở khóa tài khoản → bấm **Thêm giáo viên**:
     - Tạo `GV Nguyễn Thị Lan` / `gv.lan.bv26@baove26.edu.vn` / `0950000201` → Tạo → đóng modal.
  5. Vào **Lớp học** (`/school/classes`) → `[Giới thiệu màn hình — 2s]` nói nhanh màn hình quản lý lớp theo năm học, phân công GVCN và chức năng Kết thúc năm học ở góc trên.
     - Bấm **Tạo lớp**:
       - *(Demo nhanh validation lệch khối — 5 giây)*: Nhập **`10A3`** nhưng chọn **`Khối 12`**, bấm Tạo lớp → dừng 2 giây ở thông báo chặn đỏ từ BE (`Tên lớp "10A3" thuộc khối 10, không khớp với khối 12 đã chọn`).
       - Đổi lại tạo **`10A1`** (`Khối 10`, năm học `2026–2027`, GVCN `GV Nguyễn Thị Lan`).
       - Tạo **`10A2`** (`Khối 10`).
       - Tạo **`12A1`** (`Khối 12`, GVCN `GV Nguyễn Thị Lan`) *(dùng ngay bước sau cho case xung đột lớp 10→12 & Rollover)*.
- **Lời thoại gợi ý:**
  > *"Khi School Admin đăng nhập lần đầu, hệ thống cưỡng chế đổi mật khẩu trước khi truy cập API nghiệp vụ. Vào trang Tổng quan trường, ở giữa hiển thị tổng số tài khoản, token đã tiêu thụ, quỹ chung 1,016 tỷ, hạn mức ngày 5.000 và biểu đồ xu hướng; phần phân tích sâu hơn em xin nói thêm nếu còn thời gian. Tiếp theo em vào mục Giáo viên tạo GV chủ nhiệm, rồi sang mục Lớp học tạo các lớp `10A1`, `10A2` và `12A1` — tại đây backend cũng chặn ngay trường hợp đặt tên lớp 10 nhưng chọn nhầm khối 12 để đảm bảo tính đúng đắn khi xét tốt nghiệp cuối năm."*

---

## 4. Màn 3 — Import CSV, Thêm Tay & Xử Lý Ngoại Lệ / Xung Đột (4:15 – 7:45)

### 4.1. `DS-01a` — Giải thích cấu trúc CSV, cấp tài khoản lần đầu & Import 30 HS vào `10A1`
1. Mở chi tiết lớp **`10A1`**.
2. `[Giới thiệu màn hình — 2–3s]` Giới thiệu màn chi tiết lớp: bên trên có 2 nút **`Nhập CSV`** (import hàng loạt) và **`Thêm học sinh`** (thêm từng học sinh có sẵn của trường bằng tay), bên dưới là bảng danh sách học sinh, trạng thái học và thao tác `Chuyển lớp` / `Xóa khỏi lớp`.
3. **Mở file CSV trước khi upload (5 giây):** Nhấn `Alt + Tab` sang cửa sổ đang mở sẵn [`DS01a_Demo_30_HocSinh_10A1.csv`](./csv_demo/DS01a_Demo_30_HocSinh_10A1.csv), chỉ nhanh **8 cột** (`student_code`, `full_name`, `email`, `dob`, `gender`, `phone_number`, `password`, `additional_token` — trong đó `full_name` và `dob` bắt buộc, `student_code` hệ thống có thể tự sinh nếu để trống, `additional_token` = `0` vì dùng quỹ chung). `Alt + Tab` quay lại trình duyệt.
4. Bấm **Nhập CSV** → chọn `DS01a_Demo_30_HocSinh_10A1.csv` → xem **Preview Grid (`Hợp lệ: 30 / Có lỗi: 0`)** → bấm **Nhập 30 học sinh vào lớp**.
5. **Chốt 2 điểm nghiệp vụ quan trọng ngay tại kết quả:**
   - **Cấp tài khoản tự động lần đầu:** Khi thêm học sinh mới vào lớp lần đầu, hệ thống **tự động tạo luôn tài khoản đăng nhập** (`{school_code}_hs_bv001` .. `bv030`) kèm nút **`Phiếu tài khoản mới`** để xuất cho giáo viên/học sinh.
   - Đóng modal bằng **dấu `X` góc trên phải**, bấm sang **Tổng quan trường (`/school`)** 2 giây chứng minh **Quỹ token chung vẫn giữ nguyên `1.016.750.000`** (`0` trừ trước).

- **Lời thoại gợi ý:**
  > *"Trong màn chi tiết lớp, hệ thống cho phép School Admin thêm từng học sinh bằng tay hoặc nhập hàng loạt từ CSV. Em xin mở nhanh cấu trúc file CSV mẫu gồm 8 cột, trong đó họ tên và ngày sinh là bắt buộc. Khi import 30 học sinh chưa có tài khoản vào lớp 10A1 lần đầu, hệ thống tự động cấp luôn tài khoản đăng nhập cho cả 30 em trong một bước mà vẫn giữ nguyên 100% quỹ token chung của trường."*

### 4.2. `DS-01b` — Phát hiện lỗi từng dòng, sửa tay inline & bỏ qua dòng lỗi ở `10A2`
1. Quay lại **Lớp học** → mở chi tiết lớp **`10A2`** → bấm **Nhập CSV** → chọn [`DS01b_Demo_LoiDong_Va_TrungMa.csv`](./csv_demo/DS01b_Demo_LoiDong_Va_TrungMa.csv).
2. Chỉ ngay trên **Preview Grid (`Hợp lệ: 4 / Có lỗi: 3`)**:
   - Dòng `3` (`BVB02`) & dòng `5` (`BVB04`) báo đỏ **thiếu họ và tên**.
   - Dòng `7` (`BVB01`) báo đỏ **trùng mã với dòng 2**.
3. **Demo Inline Edit:** Bấm icon bút chì sửa tên dòng `3` (`BVB02`) thành `Trần Minh Tuấn` → hợp lệ nhảy từ `4` lên **`5`**, lỗi còn **`2`**. *(Cố ý giữ dòng 5 `BVB04` bị lỗi để lát minh họa bước 4.3).*
4. Bấm **Nhập 5 học sinh vào lớp** → lớp `10A2` nhận đúng 5 HS hợp lệ, 2 dòng lỗi (`BVB04` và dòng trùng `BVB01`) bị bỏ qua → đóng modal bằng dấu **`X`**.

### 4.3. `/school/students` — `MSG27`, Cách tạo tài khoản KHÔNG qua lớp & Thêm tay `BVB04`
1. Vào menu **Học sinh (`/school/students`)** → `[Giới thiệu màn hình — 2–3s]` nói nhanh đây là danh bạ toàn bộ học sinh của trường (tìm kiếm, lọc trạng thái, khóa/mở khóa, đặt lại mật khẩu, vô hiệu hóa và **tạo tài khoản học sinh cấp trường không cần gắn lớp trước**).
2. **Demo chặn sai định dạng cột (`MSG27`):** Bấm **Nhập danh sách học sinh** → chọn [`DS01b_Demo_ThieuCot_MSG27.csv`](./csv_demo/DS01b_Demo_ThieuCot_MSG27.csv) → dừng 2 giây ở banner đỏ *"File không đúng định dạng danh sách học sinh — Thiếu cột bắt buộc: Họ và tên, Ngày sinh"* → bấm chọn file khác / đóng modal.
3. **Demo tạo tài khoản học sinh KHÔNG qua class + bù lại em `BVB04` bị lỗi lúc nãy:**
   - Bấm **Nhập danh sách học sinh** → chọn [`DS01d_Demo_1_HocSinh_CapTruong.csv`](./csv_demo/DS01d_Demo_1_HocSinh_CapTruong.csv) (`BVB04 — Lê Minh Anh`) → bấm Nhập.
   - Đóng modal, chỉ rõ trên bảng `/school/students`: em `BVB04` đã có tài khoản trong trường (cột Lớp đang trống `—`).
4. **Demo thêm 1 học sinh bằng tay vào lớp `10A2`:**
   - Quay lại **Lớp học** → mở **`10A2`** → bấm nút **`Thêm học sinh`** (thủ công) → gõ tìm `BVB04` → tick **`Lê Minh Anh`** → bấm **`Thêm 1 học sinh`** → đóng modal → bấm **`F5` reload nhẹ** nếu sĩ số chưa nhảy từ `5` lên **`6`**.

- **Lời thoại gợi ý:**
  > *"Sang lớp 10A2 với file DS-01b có lỗi, bảng xem trước bắt được cả thiếu họ tên lẫn trùng mã và cho sửa tay trực tiếp một dòng để import 5 em hợp lệ, còn em BVB04 bị thiếu tên được bỏ qua. Sau đó sang danh bạ Học sinh toàn trường: trước hết nếu chọn nhầm file thiếu cột sẽ bị chặn bằng thông báo MSG27. Tại đây cũng chính là cách thứ hai để tạo tài khoản học sinh ở cấp trường mà không cần gắn vào lớp ngay — em dùng chính luồng này để tạo bổ sung em BVB04 vừa lỗi lúc nãy, rồi quay về lớp 10A2 bấm Thêm học sinh để xếp lớp thủ công bằng tay."*

### 4.4. `12A1` — Import 2 HS Khối 12 (nhắc `F5` reload) & Demo Xung Đột HS Lớp 10 vào Lớp 12
1. Vào **Lớp học** → mở chi tiết lớp **`12A1`** → bấm **Nhập CSV** → chọn [`DS01_Demo_Khoi12_Rollover.csv`](./csv_demo/DS01_Demo_Khoi12_Rollover.csv) (`BV1201`, `BV1202`) → bấm **Nhập 2 học sinh vào lớp** → đóng modal bằng dấu **`X`**.
2. **Bấm `F5` (reload nhẹ)** ngay tại trang lớp `12A1` (hoặc `/school/classes`) → chỉ cho Hội đồng thấy sĩ số cập nhật rõ từ `0` lên **`2` học sinh** (`BV1201`, `BV1202`).
3. **Demo trường hợp xung đột import HS đang ở lớp 10 vào lớp 12:**
   - Ngay tại màn **`12A1`**, bấm **Nhập CSV** → chọn [`DS01c_Demo_XungDot_Lop10_Vao_Lop12.csv`](./csv_demo/DS01c_Demo_XungDot_Lop10_Vao_Lop12.csv) (chứa `BV001`, học sinh đang học ở `10A1`).
   - Bấm **Nhập 1 học sinh vào lớp** → dừng chuột 3 giây ở dòng báo lỗi trả về từ backend: **`"Học sinh đã thuộc lớp đang hoạt động 10A1 (mỗi học sinh chỉ được ở 1 lớp)"`** → nhấn mạnh `12A1` vẫn giữ nguyên `2` HS, không bị trùng lớp. Đóng modal bằng dấu **`X`**.

- **Lời thoại gợi ý:**
  > *"Ở lớp 12A1, sau khi import 2 học sinh khối 12 và tải lại trang để cập nhật sĩ số, em thử thêm một trường hợp kiểm tra toàn vẹn dữ liệu: import ngược học sinh BV001 đang học ở lớp 10A1 vào lớp 12A1. Hệ thống lập tức từ chối và báo rõ học sinh đang thuộc lớp hoạt động 10A1, bắt buộc phải thao tác chuyển lớp thay vì tồn tại song song ở hai lớp."*

---

## 5. Màn 4 — Chuyển Lớp, Kết Thúc Năm Học & Góc Nhìn Học Sinh + RBAC (7:45 – 9:45)

1. **Chuyển lớp (`10A1 → 10A2`):** Vào lại `10A1`, tick `BV030` → bấm **Chuyển lớp** sang `10A2` (`ACTIVE -> TRANSFERRED`). *(Bấm `F5` nhẹ nếu muốn show sĩ số mới).*
2. **Kết thúc năm học (`Academic Year Rollover` — nói rõ logic khối 10/11/12):**
   - Ra `/school/classes` → bấm **`Kết thúc năm học…`**.
   - `[Giới thiệu modal — 2–3s]` Chọn **`Năm học 2026–2027`**, giữ tick `"Khóa tài khoản học sinh khối 12 (đã tốt nghiệp)"` → bấm Xác nhận.
   - Chốt kết quả: toàn bộ **3 lớp** chuyển sang **`Đã lưu trữ` (`ARCHIVED`)**, **2 HS khối 12 (`BV1201`, `BV1202`) bị khóa tài khoản**, còn toàn bộ **HS khối 10 (`10A1`, `10A2`) vẫn giữ tài khoản `ACTIVE`** để đầu năm sau School Admin xếp lên lớp 11 mà không phải tạo lại tài khoản.
   - *(Nếu thời gian gấp sát 9:30, có thể chạy Rollover hoặc mở modal giới thiệu cơ chế rồi đóng tùy tiến độ — nếu đã chạy Rollover, HS `bv001` vẫn đăng nhập xem được lớp `10A1` ở trạng thái `Đã lưu trữ`).*
3. **Đăng xuất** khỏi School Admin.
4. **Đăng nhập Học sinh `bv001@baove26.edu.vn` / `HistoryTalk@2026`:**
   - Bị ép đổi mật khẩu lần đầu → đổi sang **`Demo@2026`**.
   - Vào **`/classes`** → `[Giới thiệu màn hình — 2–3s]` nói nhanh màn hình của học sinh hiển thị lớp học (`10A1`), giáo viên chủ nhiệm (`GV Nguyễn Thị Lan`), danh sách bạn cùng lớp, hạn mức token ngày (`0 / 5.000 token`) và nút gửi yêu cầu xin thêm token.
   - Gõ thử **`https://historytalk.online/school`** trên thanh địa chỉ → bị RBAC chặn và đẩy ngược về `/classes`.
   - Dừng 2 giây chốt bài: *"Em xin kết thúc phần demo Workflow 1 tại đây, rất mong nhận được câu hỏi và góp ý của quý thầy cô trong Hội đồng."*

---

## 6. Vùng Cần Tránh Khi Trình Chiếu và Lưu Ý Thao Tác

*(Đã cập nhật theo trạng thái thực tế sau khi BE mới và các bản vá FE đã lên production)*

| Lưu ý thao tác trên Production | Cách làm chuẩn để video/demo không bị khựng |
|---|---|
| Bấm nút **`Xong`** ở modal kết quả CSV trong chi tiết lớp | Đóng modal kết quả bằng dấu **`X`** ở góc trên phải để reset sạch modal. |
| Sĩ số trên card lớp / cột Lớp sau khi import hoặc chuyển lớp chưa nhảy số ngay (lỗi cache ~8:34) | Luôn chủ động **bấm `F5` (reload nhẹ)** ngay sau bước import/chuyển lớp để UI đọc số mới nhất từ DB. |
| Re-upload cùng 1 file CSV vào cùng 1 lớp đã import | Chỉ upload mỗi file CSV 1 lần vào mỗi lớp trong buổi demo. |
| Demo file thiếu cột `MSG27` (`DS01b_Demo_ThieuCot_MSG27.csv`) | Demo tại màn **`/school/students`** (`Nhập danh sách học sinh`) để hiện banner đỏ `MSG27` rõ ràng nhất. |
| Dữ liệu test cũ còn nằm trong DB trước buổi demo (lỗi ~5:21) | Kiểm tra/xóa trước giờ G hoặc chuyển sang bộ dự phòng [`csv_demo_backup/`](./csv_demo_backup/) (`@baove26b.edu.vn`). |

---

## 7. Bộ Câu Hỏi Phản Biện Hội Đồng Hay Hỏi Về WF-01 & Cách Trả Lời

1. **"Tại sao import 30–500 học sinh xong quỹ token của trường vẫn không bị trừ?"**
   - *Trả lời:* Hệ thống áp dụng kiến trúc **Pure Shared Pool Pay-As-You-Go**. Khi onboarding học sinh, trường không phải chia cứng token trước (tránh tình trạng học sinh ít chat làm kẹt/lãng phí token). Quỹ `unallocatedTokenQuota` của trường chỉ trừ khi học sinh thực sự gửi prompt chat AI (và bị chặn trần theo hạn mức ngày `dailyTokenQuota` của lớp hoặc trường).

2. **"Có những cách nào để tạo tài khoản học sinh mà không cần import trực tiếp vào lớp không? Có thêm từng học sinh lẻ bằng tay được không?"**
   - *Trả lời:* Hiện hệ thống tách rõ **2 phạm vi tạo & xếp lớp**:
     1. **Tạo tài khoản học sinh ở cấp trường (chưa cần gắn lớp):** Thực hiện qua màn **Học sinh (`/school/students`) → `Nhập danh sách học sinh`** (`POST /api/v1/school-admin/students/import-excel`), tạo sẵn tài khoản trong trường để sau đó mới phân lớp.
     2. **Tạo kèm xếp lớp trong 1 bước hoặc xếp lớp thủ công bằng tay:** Khi vào chi tiết lớp, dùng **`Nhập CSV`** (`POST /api/v1/school-admin/classrooms/{id}/students/import-csv`) để vừa tạo tài khoản mới vừa xếp lớp, hoặc dùng nút **`Thêm học sinh`** (`POST /api/v1/school-admin/classrooms/{id}/students/batch`) để chọn từng học sinh đã có trong trường đưa vào lớp bằng tay.
     - *(Hướng mở rộng nếu Hội đồng hỏi thêm form tạo lẻ 1 HS không cần CSV)*: Vì B2B onboarding của trường phổ thông chủ yếu nhập theo danh sách đầu năm từ hệ thống quản lý điểm nên team ưu tiên luồng CSV + sửa inline; việc bổ sung modal *"Thêm 1 học sinh mới"* tái sử dụng cùng validator/processor là rất gọn ở giai đoạn mở rộng.

3. **"Khi kết thúc năm học (Rollover) ở khối 10 và khối 11, hệ thống có tự gợi ý đẩy học sinh lên +1 lớp (10→11, 11→12) để năm sau chỉ cần import thêm học sinh lớp 10 mới không?"**
   - *Trả lời:*
     - **Cách hệ thống đang làm hiện tại:** Khi School Admin chạy **Kết thúc năm học (`Rollover`)**, hệ thống chỉ lưu trữ toàn bộ lớp niên khóa cũ (`ARCHIVED`), khóa tài khoản học sinh khối 12 đã tốt nghiệp (`DEACTIVATED`), reset bộ đếm token ngày và **giữ nguyên trạng thái `ACTIVE` cho toàn bộ tài khoản học sinh khối 10 và 11** (chưa gắn lớp mới). Nhờ vậy đầu năm sau trường nhập lớp 10 mới bình thường, còn học sinh khối 11–12 cũ khi xếp vào lớp mới chỉ cần matching theo mã HS/email hoặc dùng nút `Thêm học sinh` mà **không bị tạo trùng tài khoản**.
     - **Lý do chưa auto-promote cứng +1 lớp:** Trong thực tế trường THPT Việt Nam, khi lên lớp 10→11 hoặc 11→12 học sinh thường thay đổi lớp do phân ban/tổ hợp môn, có học sinh ở lại lớp (lưu ban) hoặc chuyển trường.
     - **Hướng nâng cấp đề xuất (Future Work rất giá trị):** Bổ sung bước **Gợi ý lên lớp (`Bulk Promotion Wizard`)** ngay sau khi bấm Kết thúc năm học: tự động đề xuất ghép lớp `10A1 → 11A1`, `11A1 → 12A1` kèm danh sách học sinh để School Admin bỏ tick các em chuyển trường/lưu ban rồi bấm tạo lớp hàng loạt, sau đó chỉ việc import thêm khối 10 mới.

4. **"Làm sao đảm bảo một học sinh không đứng tên ở nhiều lớp cùng lúc hoặc trùng dữ liệu giữa các trường?"**
   - *Trả lời:* Trong cùng một trường, `ClassroomImportProcessor` và `ClassroomStudentServiceImpl` kiểm tra `ClassStudent` trạng thái `ACTIVE`; nếu học sinh đang học lớp khác thì chặn cứng với thông báo cụ thể lớp đang học (như case `BV001` thử import vào `12A1`) và hướng dẫn dùng chức năng **Chuyển lớp** (`ACTIVE -> TRANSFERRED`). Username sinh theo chuẩn `{school_code}_hs_{student_code}` để tách biệt tenant giữa các trường, và mật khẩu khởi tạo gắn cờ `mustChangePassword = true` được chặn bởi `JwtAuthenticationFilter` trên toàn bộ API nghiệp vụ cho tới khi người dùng tự đổi mật khẩu.

5. **"File CSV tải từ Excel Việt Nam hay bị lỗi font UTF-8 BOM hoặc thiếu cột thì xử lý sao?"**
   - *Trả lời:* Phía FE đọc và chuẩn hóa bảng dữ liệu kèm xem trước cho phép sửa từng ô inline trước khi gửi, hỗ trợ template chuẩn UTF-8 có BOM; phía BE cũng đã xử lý strip UTF-8 BOM ở đầu stream khi đọc bằng Apache Commons CSV để đảm bảo cột đầu tiên `student_code` luôn được nhận diện đúng kể cả khi gọi trực tiếp API.
