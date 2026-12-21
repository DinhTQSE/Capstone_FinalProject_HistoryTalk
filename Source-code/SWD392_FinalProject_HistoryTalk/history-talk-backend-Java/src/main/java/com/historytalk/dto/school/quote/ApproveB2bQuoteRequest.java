package com.historytalk.dto.school.quote;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApproveB2bQuoteRequest {

    @Email(message = "Email quản trị trường không hợp lệ")
    private String adminEmail;

    @Size(max = 150, message = "Họ tên quản trị trường không được vượt quá 150 ký tự")
    private String adminFullName;

    @Size(max = 20, message = "Số điện thoại quản trị trường không được vượt quá 20 ký tự")
    private String adminPhone;
}
