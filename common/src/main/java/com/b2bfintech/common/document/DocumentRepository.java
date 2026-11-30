package com.b2bfintech.common.document;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface DocumentRepository extends JpaRepository<Document, UUID> {
    List<Document> findByOwnerTypeAndOwnerId(String ownerType, String ownerId);
    List<Document> findByStatus(Document.DocumentStatus status);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Document d where d.ownerId = :ownerId")
    int deleteByOwnerId(@Param("ownerId") String ownerId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Document d
               set d.status = :status,
                   d.reviewedBy = :reviewedBy,
                   d.reviewNotes = :notes,
                   d.updatedAt = :updatedAt
             where d.id = :id
            """)
    int review(
            @Param("id") UUID id,
            @Param("status") Document.DocumentStatus status,
            @Param("reviewedBy") String reviewedBy,
            @Param("notes") String notes,
            @Param("updatedAt") Instant updatedAt);
}
