package com.historytalk.entity.enums;

public enum AssignmentStatus {
    ACTIVE,     // Bài tập đang mở cho học sinh làm
    CANCELLED,  // Giáo viên đã hủy bài (Soft delete)
    ARCHIVED    // Bài tập đã đóng / lưu trữ (ngừng nhận bài, vẫn giữ kết quả)
}
