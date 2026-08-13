# 설계

## 1. 구조

단일 Gradle 모듈에서 결제와 지갑을 도메인별 패키지로 분리한다.

```text
payment
├── presentation
├── application
├── domain
└── infrastructure

wallet
├── presentation
├── application
├── domain
└── infrastructure

common
├── exception
├── response
└── config
```

- Presentation은 요청 검증과 응답 변환을 담당한다.
- Application은 처리 흐름과 트랜잭션을 조율한다.
- Domain은 결제 상태 전이와 지갑 잔액 규칙을 담당한다.
- Infrastructure는 DB 접근과 외부 결제 API 연동을 담당한다.

## 2. 도메인 모델

```mermaid
erDiagram
    CUSTOMER ||--|| WALLET : owns
    CUSTOMER ||--o{ PAYMENT : requests
    WALLET ||--o{ WALLET_TRANSACTION : records
    PAYMENT o|--o{ WALLET_TRANSACTION : causes
```

- `Payment`: 결제 한 건의 원장으로 금액, 현재 상태, 실패 사유, 멱등키, PG 거래 정보와 오류 정보를 저장한다. 고객과 운영자는 이 원장 목록을 결제 이력으로 조회한다.
- `Wallet`: 현재 잔액을 관리한다.
- `WalletTransaction`: 충전, 결제, 환불에 따른 잔액 변경을 기록한다.
- `Money`: 원 단위의 양수 금액을 표현한다.
- `ExternalPaymentGateway`: 외부 PG 승인, 상태 조회 및 취소 기능을 추상화한다.

### 최소 DB 스키마

금액은 원 단위 `BIGINT`, 상태와 유형은 문자열 enum으로 저장한다.

| 테이블 | 핵심 컬럼 |
|---|---|
| `customer` | `id BIGINT PK`, `created_at TIMESTAMP WITH TIME ZONE NOT NULL` |
| `wallet` | `id BIGINT PK`, `customer_id BIGINT FK NOT NULL UNIQUE`, `balance BIGINT NOT NULL CHECK (balance >= 0)`, `updated_at TIMESTAMP WITH TIME ZONE NOT NULL` |
| `payment` | `id UUID PK`, `customer_id BIGINT FK NOT NULL`, `amount BIGINT NOT NULL CHECK (amount > 0)`, `status VARCHAR(20) NOT NULL`, `failure_reason VARCHAR(50) NULL`, `idempotency_key VARCHAR(100) NOT NULL`, `pg_transaction_id VARCHAR(100) NULL`, `pg_requested_at TIMESTAMP WITH TIME ZONE NULL`, `pg_last_checked_at TIMESTAMP WITH TIME ZONE NULL`, `error_code VARCHAR(100) NULL`, `error_message VARCHAR(500) NULL`, `created_at TIMESTAMP WITH TIME ZONE NOT NULL`, `updated_at TIMESTAMP WITH TIME ZONE NOT NULL` |
| `wallet_transaction` | `id BIGINT PK`, `wallet_id BIGINT FK NOT NULL`, `payment_id UUID FK NULL`, `type VARCHAR(20) NOT NULL`, `amount BIGINT NOT NULL CHECK (amount > 0)`, `balance_before BIGINT NOT NULL CHECK (balance_before >= 0)`, `balance_after BIGINT NOT NULL CHECK (balance_after >= 0)`, `created_at TIMESTAMP WITH TIME ZONE NOT NULL` |

다음 제약조건과 인덱스만 추가한다.

- `payment(customer_id, idempotency_key)` unique: 고객별 중복 결제를 방지한다.
- `wallet_transaction(payment_id, type)` unique: 동일 결제의 차감과 환불 내역이 각각 한 번만 생성되도록 한다. 충전 내역의 `payment_id`는 `null`이다.
- `payment(customer_id, created_at)` index: 고객 결제 이력 조회에 사용한다.
- `payment(status, created_at)` index: 운영자의 상태별 조회와 장시간 중간 상태 확인에 사용한다.

## 3. 결제 상태

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> PROCESSING: PG 요청 시작
    PROCESSING --> COMPLETED: PG 승인 및 지갑 차감
    PROCESSING --> FAILED: 거절, 잔액 부족, 실패 확정
    COMPLETED --> CANCELING: PG 취소 요청 시작
    CANCELING --> CANCELED: PG 취소 및 지갑 환불
    CANCELING --> COMPLETED: PG 취소 실패 확정
```

| 상태 | 의미 |
|---|---|
| `PENDING` | 결제 원장을 생성했으며 PG 요청 전인 상태 |
| `PROCESSING` | PG 호출을 시작했으며 최종 내부 처리 결과를 아직 저장하지 않은 상태 |
| `COMPLETED` | PG 승인과 지갑 차감이 완료된 상태 |
| `FAILED` | 결제 실패가 확정된 상태 |
| `CANCELING` | PG 취소 요청 후 결과가 확정되지 않은 상태 |
| `CANCELED` | PG 취소와 지갑 환불이 완료된 상태 |

`PROCESSING`은 PG 호출 직전에 저장하는 내부 중간 상태다. 정상적인 API 처리 결과로 유지하지 않으며, PG timeout이나 처리 가능한 내부 오류는 `FAILED / SYSTEM_ERROR`로 확정한다. 서버 강제 종료 또는 DB 장애로 최종 상태를 저장하지 못한 경우에만 `PROCESSING`이 남을 수 있다.

`CANCELING → COMPLETED`는 취소 실패가 확정된 경우다. 취소에 실패해도 결제 자체는 유효하므로 상태를 `COMPLETED`로 되돌리고, 취소 시도가 있었다는 사실과 그 원인은 `CANCEL_` 접두어를 가진 `error_code`와 `error_message`로 저장한다. 취소는 `COMPLETED` 결제에만 발생하여 결제 처리 중 오류 정보와 충돌하지 않으므로 별도 컬럼을 두지 않는다. 운영자는 완료 상태이면서 오류 정보가 있는 결제로 취소 실패 건을 식별한다.

## 4. 결제 처리와 정합성

```text
TX 1: Payment를 PENDING으로 저장
TX 2: PENDING을 PROCESSING으로 변경하고 PG 요청 정보 저장
외부: PG 승인 API 호출
TX 3: 지갑 잠금 → 잔액 확인 → 차감 내역 저장 → 결제 상태 확정
```

- 외부 API 호출 중에는 DB 트랜잭션이나 잠금을 유지하지 않는다.
- 지갑 잔액 확인, 차감, 변경 내역 저장과 결제 상태 변경은 하나의 트랜잭션으로 처리한다.
- 지갑 변경에는 비관적 쓰기 락을 사용한다.
- 거절은 `EXTERNAL_REJECTED`, 잔액 부족은 `INSUFFICIENT_BALANCE`로 저장한다.
- PG timeout을 포함한 외부 API 오류와 애플리케이션이 처리할 수 있는 내부 오류는 별도 트랜잭션에서 `FAILED / SYSTEM_ERROR`와 오류 정보로 저장한다.
- 서버 강제 종료나 DB 장애로 실패 상태조차 저장하지 못해 장시간 `PROCESSING`으로 남은 결제는 PG 상태 조회를 통해 `COMPLETED` 또는 `FAILED`로 복구한다.

## 5. 충전과 취소

지갑 충전은 지갑을 잠근 후 잔액 증가와 충전 내역 저장을 하나의 트랜잭션으로 처리한다.

결제 취소는 완료된 결제를 `CANCELING`으로 변경한 후 PG에 요청한다. PG 취소 성공 후 지갑 환불, 환불 내역 저장과 `CANCELED` 변경을 하나의 트랜잭션으로 처리한다. 결과가 불확실하면 `CANCELING`을 유지하며, PG 취소 요청과 지갑 환불은 결제 ID를 기준으로 중복 실행을 방지한다.

## 6. 멱등성

- 결제 요청은 `Idempotency-Key`를 필수로 받는다.
- 동일한 키와 요청 내용이면 기존 결제 결과를 반환한다.
- 동일한 키에 다른 요청 내용이면 충돌 오류를 반환한다.
- 기존 결제가 `PENDING`이면 동일 멱등키 재요청에서 해당 결제의 처리를 재개한다.
- `PENDING → PROCESSING`은 현재 상태가 `PENDING`인 경우에만 성공하는 조건부 변경으로 처리하여 하나의 요청만 PG를 호출하게 한다.
- 조건부 변경에 실패한 요청은 PG를 호출하지 않고 현재 결제 정보와 함께 진행 중 응답을 반환한다.
- PG 요청에는 내부 결제 ID를 멱등 식별자로 전달한다.
- 애플리케이션 검증과 DB unique constraint를 함께 사용한다.

## 7. 범위

고객은 초기 데이터로 제공하며 고객 관리 기능은 구현하지 않는다. 자동 대사 배치, 다중 PG 요청, 부분 취소 및 비동기 webhook은 구현 범위에서 제외한다.
