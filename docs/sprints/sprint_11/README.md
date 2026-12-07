# Sprint 11 Documentation

Tài liệu tổng hợp các cập nhật Backend trong Sprint 11 để bàn giao tích hợp cho Frontend.

## Danh sách tài liệu

1. **Business Flows & Business Rules (`business_flows/`)**:
   - [assignment_extended_types_and_chat_exam_rules.md](./business_flows/assignment_extended_types_and_chat_exam_rules.md) — Business Rules (`BR-ASN-01` → `BR-ASN-15`) & Sơ đồ luồng cho **2 dạng bài tập mới (`BATTLE_MAP_MEMORY`, `VISUAL_NOVEL_READING`)** và **quy trình 2 bước Chat → Vấn đáp (`AI_CHAT_ROLEPLAY`)**.

2. **FE Contracts & Hướng dẫn tích hợp cho FE (`fe_contracts/`)**:
   - [system_dashboard_b2b_school_filter_api_contract.md](./fe_contracts/system_dashboard_b2b_school_filter_api_contract.md) — API Contract & hướng dẫn bàn giao FE cho tính năng **lọc System Admin Dashboard theo từng trường học (`schoolId`)** trên phân khúc B2B (mở rộng bộ `/api/v1/system-admin/dashboard/*` từ [Sprint 10](../sprint_10/fe_contracts/system_dashboard_api_contract.md)).
   - [ai_authoring_token_charge_fe_contract.md](./fe_contracts/ai_authoring_token_charge_fe_contract.md) — FE contract cho việc **trừ token khi Giáo viên dùng AI soạn visual novel / bản đồ trận đánh** (`/api/v1/ai-authoring/*`): lỗi `403 AI_QUOTA_EXCEEDED`, thời điểm trừ token của job, sửa lỗi poll job của Giáo viên.
   - [assignment_extended_types_fe_contract.md](./fe_contracts/assignment_extended_types_fe_contract.md) — FE API Contract tích hợp **Thử thách trí nhớ Bản đồ (`BATTLE_MAP_MEMORY`)**, **Đọc Visual Novel (`VISUAL_NOVEL_READING`)**, và **Chat + Vấn đáp 2 bước (`AI_CHAT_ROLEPLAY`)** vào hệ thống Assignment.
