package com.b2bfintech.common.document;

import com.b2bfintech.common.exception.ResourceNotFoundException;
import com.b2bfintech.common.security.AuthenticatedUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class DocumentService {

    private final DocumentRepository documentRepository;
    private final DocumentStorageService storageService;
    private final ClientCodeResolver clientCodeResolver;
    private final TransactionTemplate transactions;

    @Autowired
    public DocumentService(
            DocumentRepository documentRepository,
            DocumentStorageService storageService,
            ClientCodeResolver clientCodeResolver,
            PlatformTransactionManager transactionManager) {
        this.documentRepository = documentRepository;
        this.storageService = storageService;
        this.clientCodeResolver = clientCodeResolver;
        this.transactions = transactionManager == null ? null : new TransactionTemplate(transactionManager);
    }

    public DocumentService(
            DocumentRepository documentRepository,
            DocumentStorageService storageService,
            ClientCodeResolver clientCodeResolver) {
        this(documentRepository, storageService, clientCodeResolver, null);
    }

    public Document upload(String ownerType, String ownerId, MultipartFile file, AuthenticatedUser principal) {
        String clientCode = clientCodeResolver.resolve(principal);
        String storagePath = storageService.store(file, clientCode);
        return inTransaction(() -> {
            Document document = new Document();
            document.setOwnerType(ownerType);
            document.setOwnerId(ownerId);
            document.setFileName(file.getOriginalFilename());
            document.setContentType(file.getContentType());
            document.setStoragePath(storagePath);
            document.setUploadedBy(principal.phoneNumber());
            return documentRepository.save(document);
        });
    }

    @Transactional(readOnly = true)
    public List<Document> listByOwner(String ownerType, String ownerId) {
        return documentRepository.findByOwnerTypeAndOwnerId(ownerType, ownerId);
    }

    @Transactional(readOnly = true)
    public List<Document> listPendingReview() {
        return documentRepository.findByStatus(Document.DocumentStatus.PENDING_REVIEW);
    }

    @Transactional
    public Document review(UUID documentId, boolean approve, String reviewedBy, String notes) {
        Document.DocumentStatus nextStatus = approve ? Document.DocumentStatus.APPROVED : Document.DocumentStatus.REJECTED;
        int updated = documentRepository.review(documentId, nextStatus, reviewedBy, notes, Instant.now());
        if (updated == 0) {
            throw new ResourceNotFoundException("Document not found");
        }
        return get(documentId);
    }

    @Transactional(readOnly = true)
    public Document get(UUID documentId) {
        return documentRepository.findById(documentId)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found"));
    }

    public InputStream loadFile(Document document) {
        return storageService.load(document.getStoragePath());
    }

    private <T> T inTransaction(Supplier<T> work) {
        if (transactions == null) {
            return work.get();
        }
        return transactions.execute(status -> work.get());
    }
}
