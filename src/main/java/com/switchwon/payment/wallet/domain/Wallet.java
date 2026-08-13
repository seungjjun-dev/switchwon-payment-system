package com.switchwon.payment.wallet.domain;

import com.switchwon.payment.common.domain.Money;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Check;

import java.time.OffsetDateTime;

@Entity
@Table(name = "wallet")
@Check(constraints = "balance >= 0")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Wallet {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", nullable = false, unique = true)
    private Long customerId;

    @Embedded
    @AttributeOverride(name = "amount", column = @Column(name = "balance", nullable = false))
    private Money balance;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public void increaseBalance(Money amount) {
        this.balance = balance.plus(amount);
        this.updatedAt = OffsetDateTime.now();
    }

    public boolean hasEnough(Money amount) {
        return !balance.isLessThan(amount);
    }

    public void decreaseBalance(Money amount) {
        if (!hasEnough(amount)) {
            throw new IllegalStateException("잔액보다 큰 금액을 차감할 수 없습니다.");
        }
        this.balance = balance.minus(amount);
        this.updatedAt = OffsetDateTime.now();
    }
}
