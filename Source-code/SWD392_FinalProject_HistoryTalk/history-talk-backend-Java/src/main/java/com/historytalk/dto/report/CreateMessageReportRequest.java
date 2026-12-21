package com.historytalk.dto.report;

import com.historytalk.entity.enums.MessageReportReason;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateMessageReportRequest {

    /** The AI answer being reported; null for a general report about the chat. */
    private UUID messageId;

    @NotNull(message = "Vui lòng chọn loại lỗi")
    private MessageReportReason reason;

    @Size(max = 1000, message = "Mô tả tối đa 1000 ký tự")
    private String description;
}
