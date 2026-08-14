package com.switchwon.payment.payment.domain;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Check;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(
        name = "payment",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_payment_customer_idempotency_key",
                columnNames = {"customer_id", "idempotency_key"}
        ),
        indexes = {
                @Index(name = "idx_payment_customer_created_at", columnList = "customer_id, created_at"),
                @Index(name = "idx_payment_status_created_at", columnList = "status, created_at")
        }
)
@Check(constraints = "amount > 0")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Embedded
    @AttributeOverride(name = "amount", column = @Column(name = "amount", nullable = false))
    private Money amount;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 20)
    private PaymentStatus status;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "failure_reason", length = 50)
    private FailureReason failureReason;

    @Column(name = "idempotency_key", nullable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "pg_transaction_id", length = 100)
    private String pgTransactionId;

    @Column(name = "pg_requested_at")
    private OffsetDateTime pgRequestedAt;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "error_code", length = 100)
    private PaymentErrorCode errorCode;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    private Payment(Long customerId, Money amount, String idempotencyKey) {
        this.customerId = customerId;
        this.amount = amount;
        this.idempotencyKey = idempotencyKey;
        this.status = PaymentStatus.PENDING;
        this.createdAt = OffsetDateTime.now();
        this.updatedAt = this.createdAt;
    }

    public static Payment pending(Long customerId, Money amount, String idempotencyKey) {
        return new Payment(customerId, amount, idempotencyKey);
    }

    public void complete(String pgTransactionId) {
        requireProcessing();
        this.status = PaymentStatus.COMPLETED;
        this.pgTransactionId = pgTransactionId;
        this.updatedAt = OffsetDateTime.now();
    }

    public void fail(FailureReason failureReason, String pgTransactionId) {
        requireProcessing();
        this.status = PaymentStatus.FAILED;
        this.failureReason = failureReason;
        this.pgTransactionId = pgTransactionId;
        this.updatedAt = OffsetDateTime.now();
    }

    public void failBySystemError(PaymentErrorCode errorCode, String errorMessage) {
        requireProcessing();
        this.status = PaymentStatus.FAILED;
        this.failureReason = FailureReason.SYSTEM_ERROR;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.updatedAt = OffsetDateTime.now();
    }

    public void completeCancellation() {
        requireCanceling();
        this.status = PaymentStatus.CANCELED;
        this.updatedAt = OffsetDateTime.now();
    }

    public void failCancellation(PaymentErrorCode errorCode, String errorMessage) {
        requireCanceling();
        this.status = PaymentStatus.COMPLETED;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.updatedAt = OffsetDateTime.now();
    }

    private void requireProcessing() {
        if (status != PaymentStatus.PROCESSING) {
            throw new BusinessException(ErrorCode.INVALID_PAYMENT_STATUS);
        }
    }

    private void requireCanceling() {
        if (status != PaymentStatus.CANCELING) {
            throw new BusinessException(ErrorCode.INVALID_PAYMENT_STATUS);
        }
    }
}
