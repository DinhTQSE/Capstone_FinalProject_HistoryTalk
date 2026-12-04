# Sprint 11 Documentation

Tài liệu tổng hợp các cập nhật Backend trong Sprint 11 để bàn giao tích hợp cho Frontend.

## Danh sách tài liệu

1. **FE Contracts & Hướng dẫn tích hợp cho FE (`fe_contracts/`)**:
   - [system_dashboard_b2b_school_filter_api_contract.md](./fe_contracts/system_dashboard_b2b_school_filter_api_contract.md) — API Contract & hướng dẫn bàn giao FE cho tính năng **lọc System Admin Dashboard theo từng trường học (`schoolId`)** trên phân khúc B2B (mở rộng bộ `/api/v1/system-admin/dashboard/*` từ [Sprint 10](../sprint_10/fe_contracts/system_dashboard_api_contract.md)).
   - [ai_authoring_token_charge_fe_contract.md](./fe_contracts/ai_authoring_token_charge_fe_contract.md) — FE contract cho việc **trừ token khi Giáo viên dùng AI soạn visual novel / bản đồ trận đánh** (`/api/v1/ai-authoring/*`): lỗi `403 AI_QUOTA_EXCEEDED`, thời điểm trừ token của job, sửa lỗi poll job của Giáo viên.
