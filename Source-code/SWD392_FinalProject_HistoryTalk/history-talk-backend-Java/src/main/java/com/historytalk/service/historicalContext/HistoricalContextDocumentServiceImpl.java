package com.historytalk.service.historicalContext;

import com.historytalk.dto.historicalContext.CreateHistoricalContextDocumentRequest;
import com.historytalk.dto.historicalContext.HistoricalContextDocumentResponse;
import com.historytalk.dto.historicalContext.UpdateHistoricalContextDocumentRequest;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.document.Document;
import com.historytalk.entity.user.User;
import com.historytalk.entity.enums.DocumentType;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.exception.ForbiddenException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.security.ContentAccessPolicy;
import com.historytalk.service.historicalContext.strategy.DocumentProcessorFactory;
import com.historytalk.service.historicalContext.strategy.DocumentProcessorStrategy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Service layer for HistoricalContextDocument
 * Handles business logic for document management:
 * - Create (upload)
 * - Read (list, search, get by ID)
 * - Update (replace content)
 * - Delete
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class HistoricalContextDocumentServiceImpl implements HistoricalContextDocumentService {

    private static final long MAX_CONTENT_BYTES = 10 * 1024 * 1024; // 10MB

    private final DocumentRepository documentRepository;
    private final HistoricalContextRepository contextRepository;
    private final UserRepository userRepository;
    private final DocumentProcessorFactory documentProcessorFactory;
    private final com.historytalk.service.chat.AiServiceClient aiServiceClient;
    private final com.historytalk.service.document.SupabaseDocumentStorageService supabaseDocumentStorageService;
    private final ContentAccessPolicy contentAccessPolicy;
    /**
     * Get all documents
     */
    @Transactional(readOnly = true)
    public List<HistoricalContextDocumentResponse> getAllDocuments(String userRole) {
        log.info("Fetching all historical context documents");
        boolean includeDeleted = isStaffOrAdmin(userRole);
        return documentRepository.findAllActive(EntityType.CONTEXT, includeDeleted)
            .stream()
            .filter(contentAccessPolicy.documentFilter(userRole))
            .map(this::mapToResponse)
            .collect(Collectors.toList());
    }
    
    /**
     * Get all documents by context ID
     */
    @Transactional(readOnly = true)
    public List<HistoricalContextDocumentResponse> getDocumentsByContextId(String contextId, String userRole) {
        log.info("Fetching documents for context: {}", contextId);
        boolean isStaffOrAdmin = isStaffOrAdmin(userRole);
        
        // If caller is customer/public, verify parent context exists, is published, and not deleted
        if (!isStaffOrAdmin) {
            java.util.Optional<com.historytalk.entity.historicalContext.HistoricalContext> contextOpt = 
                    contextRepository.findById(UUID.fromString(contextId));
            if (contextOpt.isEmpty()) {
                return java.util.Collections.emptyList();
            }
            com.historytalk.entity.historicalContext.HistoricalContext context = contextOpt.get();
            if (!Boolean.TRUE.equals(context.getIsPublished()) || context.getDeletedAt() != null) {
                return java.util.Collections.emptyList();
            }
        }

        boolean includeDeleted = isStaffOrAdmin;
        return documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(
            UUID.fromString(contextId), EntityType.CONTEXT, includeDeleted)
            .stream()
            .filter(contentAccessPolicy.documentFilter(userRole))
            .map(this::mapToResponse)
            .collect(Collectors.toList());
    }
    
    /**
     * Get all documents by creator user ID (audit trail)
     */
    @Transactional(readOnly = true)
    public List<HistoricalContextDocumentResponse> getDocumentsByStaffId(String userId, String userRole) {
        log.info("Fetching documents uploaded by user: {}", userId);
        boolean includeDeleted = isStaffOrAdmin(userRole);
        return documentRepository.findByUploadedByUidAndEntityTypeOrderByUploadDateDesc(
            UUID.fromString(userId), EntityType.CONTEXT, includeDeleted)
            .stream()
            .filter(contentAccessPolicy.documentFilter(userRole))
            .map(this::mapToResponse)
            .collect(Collectors.toList());
    }
    
    /**
     * Search documents by title or content
     */
    @Transactional(readOnly = true)
    public List<HistoricalContextDocumentResponse> searchDocuments(String search, String userRole) {
        log.info("Searching documents with keyword: {}", search);
        boolean includeDeleted = isStaffOrAdmin(userRole);
        return documentRepository.search(normalize(search), EntityType.CONTEXT, includeDeleted)
            .stream()
            .filter(contentAccessPolicy.documentFilter(userRole))
            .map(this::mapToResponse)
            .collect(Collectors.toList());
    }
    
    /**
     * Get single document by ID
     */
    @Transactional(readOnly = true)
    public HistoricalContextDocumentResponse getDocumentById(String docId, String userRole) {
        log.info("Fetching document: {}", docId);
        Document doc = documentRepository.findById(UUID.fromString(docId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài liệu: " + docId));

        if (doc.getEntityType() != EntityType.CONTEXT) {
            throw new ResourceNotFoundException("Không tìm thấy tài liệu: " + docId);
        }

        // Deleted documents and documents of drafts / other schools' local content are hidden
        if (!contentAccessPolicy.canView(doc, userRole)) {
            throw new ResourceNotFoundException("Không tìm thấy tài liệu: " + docId);
        }

        return mapToResponse(doc);
    }
    
    /**
     * Create/upload new document
     */
    @Transactional
    public HistoricalContextDocumentResponse createDocument(CreateHistoricalContextDocumentRequest request, String userId) {
        log.info("Creating document: {} by user: {}", request.getTitle(), userId);

        HistoricalContext context = contextRepository.findById(UUID.fromString(request.getContextId()))
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài nguyên với ID: "+request.getContextId().toString()));

        User user = userRepository.findById(UUID.fromString(userId))
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng với ID: "+userId));

        if (!isStaffOrAdmin(user.getRole() != null ? user.getRole().name() : null)) {
            throw new ForbiddenException("Bạn không có quyền tạo tài liệu ở mục hệ thống");
        }
        if (context.getSchool() != null) {
            throw new ForbiddenException("Không thể thêm tài liệu vào bối cảnh nội bộ của trường qua endpoint hệ thống");
        }

        DocumentType type = request.getType() != null ? request.getType() : DocumentType.TEXT;
        DocumentProcessorStrategy processor = documentProcessorFactory.getStrategy(type);
        String committedContent = supabaseDocumentStorageService.commitStagingImages(request.getContent());
        String processedContent = processor.processContent(committedContent);

        Document doc = Document.builder()
            .entityId(context.getContextId())
            .entityType(EntityType.CONTEXT)
            .createdBy(user)
            .title(request.getTitle())
            .fileUrl(request.getFileUrl())
            .content(processedContent)
            .documentType(type)
            .build();

        Document saved = documentRepository.save(doc);
        log.info("Document created: {} with ID: {}", request.getTitle(), saved.getDocId());
        
        // Trigger async document processing in AI backend
        aiServiceClient.processDocumentAsync(saved.getDocId().toString(), saved.getEntityId().toString(), saved.getContent());
        
        return mapToResponse(saved);
    }
    
    /**
     * Update document (replace content and/or title)
     */
    @Transactional
    public HistoricalContextDocumentResponse updateDocument(String docId, UpdateHistoricalContextDocumentRequest request, String userId, String userRole) {
        log.info("Updating document: {} by user: {}", docId, userId);
        
        Document doc = documentRepository.findById(UUID.fromString(docId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài liệu: " + docId));

        if (doc.getEntityType() != EntityType.CONTEXT) {
            throw new ResourceNotFoundException("Không tìm thấy tài liệu: " + docId);
        }
        
        // Staff/Admin can update global documents only
        if (!isStaffOrAdmin(userRole)) {
            log.warn("Unauthorized update attempt on document {} by user {}", docId, userId);
            throw new ForbiddenException("Bạn không có quyền cập nhật tài liệu này");
        }
        assertGlobalParentContext(doc.getEntityId());
        
        if (request.getTitle() != null && !request.getTitle().isBlank()) {
            doc.setTitle(request.getTitle());
        }

        if (request.getFileUrl() != null) {
            doc.setFileUrl(request.getFileUrl());
        }
        
        if (request.getType() != null) {
            doc.setDocumentType(request.getType());
        }
        
        if (request.getContent() != null && !request.getContent().isBlank()) {
            DocumentProcessorStrategy processor = documentProcessorFactory.getStrategy(doc.getDocumentType());
            String committedContent = supabaseDocumentStorageService.commitStagingImages(request.getContent());
        String processedContent = processor.processContent(committedContent);
            doc.setContent(processedContent);
        }

        Document updated = documentRepository.save(doc);
        log.info("Document updated: {}", docId);

        // If content changed, we should probably re-process the document.
        // The Python backend process endpoint handles upserts by doc_id.
        if (request.getContent() != null && !request.getContent().isBlank()) {
            aiServiceClient.processDocumentAsync(updated.getDocId().toString(), updated.getEntityId().toString(), updated.getContent());
        }

        return mapToResponse(updated);
    }
    
    /**
     * Delete document
     */
    @Transactional
    public void deleteDocument(String docId, String userId, String userRole) {
        log.info("Deleting document: {} by user: {}", docId, userId);
        
        Document doc = documentRepository.findById(UUID.fromString(docId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài liệu: " + docId));

        if (doc.getEntityType() != EntityType.CONTEXT) {
            throw new ResourceNotFoundException("Không tìm thấy tài liệu: " + docId);
        }
        
        // Staff/Admin can delete global documents only
        if (!isStaffOrAdmin(userRole)) {
            log.warn("Unauthorized delete attempt on document {} by user {}", docId, userId);
            throw new ForbiddenException("Bạn không có quyền xóa tài liệu này");
        }
        assertGlobalParentContext(doc.getEntityId());

        supabaseDocumentStorageService.deleteDocumentStorageAssets(doc.getFileUrl(), doc.getContent());
        documentRepository.delete(doc);
        log.info("Document deleted: {}", docId);
        
        // Trigger async document deletion in AI backend
        aiServiceClient.deleteDocumentAsync(docId);
    }
    
    /**
     * Map entity to response DTO
     */
    private HistoricalContextDocumentResponse mapToResponse(Document doc) {
        return HistoricalContextDocumentResponse.builder()
                .docId(doc.getDocId().toString())
                .contextId(doc.getEntityId().toString())
                .uid(doc.getCreatedBy() != null ? doc.getCreatedBy().getUid().toString() : null)
                .userName(doc.getCreatedBy() != null ? doc.getCreatedBy().getUserName() : null)
                .title(doc.getTitle())
                .content(doc.getContent())
                .fileUrl(doc.getFileUrl())
                .type(doc.getDocumentType())
                .uploadDate(doc.getUploadDate())
                .updatedDate(doc.getUpdatedDate())
                .deletedAt(doc.getDeletedAt())
                .build();
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim();
    }

    private void assertGlobalParentContext(UUID contextId) {
        if (contextId != null) {
            contextRepository.findById(contextId)
                    .filter(c -> c.getSchool() != null)
                    .ifPresent(c -> {
                        throw new ForbiddenException("Không thể sửa hoặc xóa tài liệu thuộc bối cảnh nội bộ của trường qua endpoint hệ thống");
                    });
        }
    }

    private boolean isStaffOrAdmin(String role) {
        return ContentAccessPolicy.isStaff(role);
    }
}
