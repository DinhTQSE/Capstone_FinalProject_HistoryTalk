package com.historytalk.service.quiz;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.quiz.*;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

public interface QuizService {

    // ==================== Customer ====================

    List<QuizCustomerResponse> getAllQuizzesForCustomer(String search, String contextId, UUID userId);

    QuizCustomerResponse getQuizByIdForCustomer(String quizId, UUID userId);

    QuizStartResponse startQuiz(String quizId, UUID userId, Integer limitedTime);

    /** The questions of a session the user already started (same shape as {@link #startQuiz}). */
    QuizStartResponse resumeQuiz(UUID sessionId, UUID userId);

    QuizSubmitResponse submitQuiz(QuizSubmitRequest request, UUID userId);

    PaginatedResponse<QuizHistoryResponse> getQuizHistory(UUID userId, Pageable pageable);

    /** Same as {@link #getQuizHistory(UUID, Pageable)} limited to one quiz; quizId = null means every quiz. */
    PaginatedResponse<QuizHistoryResponse> getQuizHistory(UUID userId, UUID quizId, Pageable pageable);

    // userId = null means admin mode (SYSTEM_ADMIN) — skip ownership check
    QuizSessionDetailResponse getSessionDetail(String sessionId, UUID userId);

    // ==================== Staff ====================

    PaginatedResponse<QuizStaffResponse> getAllQuizzesForStaff(String search, String era, Pageable pageable, String role);

    PaginatedResponse<QuizHistoryResponse> getAllUsersQuizHistory(Pageable pageable);

    PaginatedResponse<QuizHistoryResponse> getQuizHistoryByUserId(String userId, Pageable pageable);

    QuizStaffResponse getQuizByIdForStaff(String quizId);

    QuizStaffResponse createQuiz(CreateQuizRequest request, UUID userId);

    QuizStaffResponse updateQuiz(String quizId, UpdateQuizRequest request);

    void deleteQuiz(String quizId);

    void softDeleteQuiz(String quizId);

    QuestionResponse addQuestion(String quizId, QuestionRequest request);

    void updateQuestion(String quizId, String questionId, QuestionRequest request);

    void deleteQuestion(String quizId, String questionId);


    // ==================== Import ====================

    /**
     * Create one draft quiz from a CSV of question rows; title and context come from the form.
     * All-or-nothing: any invalid row fails the whole import with every bad row listed.
     */
    QuizStaffResponse importQuizFromCsv(MultipartFile file, String contextId, String title, UUID userId);

    // ==================== Question Bank ====================

    PaginatedResponse<QuestionBankResponse> getQuestionBank(String questionType, String difficulty, String search, Pageable pageable);

    QuestionBankResponse createBankQuestion(QuestionRequest request);

    QuestionBankResponse updateBankQuestion(String questionId, QuestionRequest request);

    void softDeleteBankQuestion(String questionId);

    void attachQuestionToQuiz(String quizId, String questionId);

    void unlinkQuestionFromQuiz(String quizId, String questionId);
}
