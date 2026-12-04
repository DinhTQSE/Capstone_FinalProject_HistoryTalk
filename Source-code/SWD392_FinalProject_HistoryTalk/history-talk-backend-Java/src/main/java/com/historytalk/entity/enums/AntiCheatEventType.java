package com.historytalk.entity.enums;

public enum AntiCheatEventType {
    TAB_SWITCH,   // Chuyển sang tab khác (document.visibilitychange -> hidden)
    WINDOW_BLUR,  // Rời tiêu điểm cửa sổ (split-screen / chuyển ứng dụng)
    PAGE_LEAVE    // Đóng hoặc rời khỏi trang khi đang làm bài
}
