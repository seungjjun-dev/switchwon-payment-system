package com.switchwon.payment.payment.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findByCustomerIdAndIdempotencyKey(Long customerId, String idempotencyKey);

    @Modifying(clearAutomatically = true)
    @Query("""
            update Payment p
            set p.status = PROCESSING, p.pgRequestedAt = :requestedAt, p.updatedAt = :requestedAt
            where p.id = :paymentId and p.status = PENDING
            """)
    int startProcessing(@Param("paymentId") UUID paymentId, @Param("requestedAt") OffsetDateTime requestedAt);

    @Modifying(clearAutomatically = true)
    @Query("""
            update Payment p
            set p.status = CANCELING, p.updatedAt = :canceledAt
            where p.id = :paymentId and p.status = COMPLETED
            """)
    int startCanceling(@Param("paymentId") UUID paymentId, @Param("canceledAt") OffsetDateTime canceledAt);
}
