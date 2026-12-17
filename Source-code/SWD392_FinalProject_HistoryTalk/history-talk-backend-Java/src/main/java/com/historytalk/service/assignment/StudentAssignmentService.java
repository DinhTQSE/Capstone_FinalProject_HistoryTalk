package com.historytalk.service.assignment;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.assignment.AntiCheatSummaryResponse;
import com.historytalk.dto.assignment.BattleMapCompareRequest;
import com.historytalk.dto.assignment.BattleMapCompareResponse;
import com.historytalk.dto.assignment.LogAntiCheatEventRequest;
import com.historytalk.dto.assignment.ReadingHeartbeatRequest;
import com.historytalk.dto.assignment.ReadingHeartbeatResponse;
import com.historytalk.dto.assignment.StudentAssignmentResponse;
import com.historytalk.dto.assignment.StudentSubmissionResponse;
import com.historytalk.dto.assignment.SubmitAssignmentRequest;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.security.UserPrincipal;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface StudentAssignmentService {

    PaginatedResponse<StudentAssignmentResponse> getMyAssignments(
            UUID classroomId, SubmissionStatus status, Pageable pageable, UserPrincipal principal);

    StudentAssignmentResponse getAssignmentDetail(UUID assignmentId, UserPrincipal principal);

    StudentSubmissionResponse startAssignment(UUID assignmentId, UserPrincipal principal);

    /**
     * The one quiz session of a QUIZ_TEST assignment: created on first open, the same one afterwards, so its time
     * limit runs from the first start however often the student leaves and comes back.
     */
    com.historytalk.dto.assignment.AssignmentQuizSessionResponse openQuizSession(UUID assignmentId, UserPrincipal principal);

    StudentSubmissionResponse submitAssignment(UUID assignmentId, SubmitAssignmentRequest request, UserPrincipal principal);

    AntiCheatSummaryResponse logAntiCheatEvent(UUID assignmentId, LogAntiCheatEventRequest request, UserPrincipal principal);

    ReadingHeartbeatResponse recordReadingHeartbeat(UUID assignmentId, ReadingHeartbeatRequest request, UserPrincipal principal);

    BattleMapCompareResponse compareBattleMap(UUID assignmentId, BattleMapCompareRequest request, UserPrincipal principal);
}
