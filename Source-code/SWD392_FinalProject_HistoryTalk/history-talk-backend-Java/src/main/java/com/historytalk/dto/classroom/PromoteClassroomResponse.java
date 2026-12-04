package com.historytalk.dto.classroom;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromoteClassroomResponse {

    private UUID sourceClassroomId;
    private String sourceClassName;
    private ClassroomResponse classroom;
    private BatchEnrollResultResponse enrollmentResult;
}
