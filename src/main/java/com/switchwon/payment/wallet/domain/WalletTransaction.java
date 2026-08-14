package com.switchwon.payment.wallet.domain;

import com.switchwon.payment.common.domain.Money;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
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
        name = "wallet_transaction",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_wallet_transaction_payment_type",
                columnNames = {"payment_id", "type"}
        )
)
@Check(constraints = "amount > 0 and balance_before >= 0 and balance_after >= 0")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WalletTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "wallet_id", nullable = false)
    private Long walletId;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "type", nullable = false, length = 20)
    private TransactionType type;

    @Embedded
    @AttributeOverride(name = "amount", column = @Column(name = "amount", nullable = false))
    private Money amount;

    @Embedded
    @AttributeOverride(name = "amount", column = @Column(name = "balance_before", nullable = false))
    private Money balanceBefore;

    @Embedded
    @AttributeOverride(name = "amount", column = @Column(name = "balance_after", nullable = false))
    private Money balanceAfter;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    private WalletTransaction(
            Long walletId,
            UUID paymentId,
            TransactionType type,
            Money amount,
            Money balanceBefore,
            Money balanceAfter
    ) {
        this.walletId = walletId;
        this.paymentId = paymentId;
        this.type = type;
        this.amount = amount;
        this.balanceBefore = balanceBefore;
        this.balanceAfter = balanceAfter;
        this.createdAt = OffsetDateTime.now();
    }

    public static WalletTransaction topUp(Long walletId, Money amount, Money balanceBefore, Money balanceAfter) {
        return new WalletTransaction(walletId, null, TransactionType.TOP_UP, amount, balanceBefore, balanceAfter);
    }

    public static WalletTransaction payment(
            Long walletId,
            UUID paymentId,
            Money amount,
            Money balanceBefore,
            Money balanceAfter
    ) {
        return new WalletTransaction(walletId, paymentId, TransactionType.PAYMENT, amount, balanceBefore, balanceAfter);
    }

    public static WalletTransaction refund(
            Long walletId,
            UUID paymentId,
            Money amount,
            Money balanceBefore,
            Money balanceAfter
    ) {
        return new WalletTransaction(walletId, paymentId, TransactionType.REFUND, amount, balanceBefore, balanceAfter);
    }
}
