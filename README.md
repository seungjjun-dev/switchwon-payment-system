# 결제 시스템

가상의 외부 PG API와 고객 지갑을 연동하여 결제를 처리하고, 결제 상태와 실패 사유를 관리하는 백엔드 시스템입니다.

이 프로젝트는 외부 시스템과 내부 데이터베이스 사이의 트랜잭션 단절, 동시 결제에 따른 잔액 정합성, 중복 요청 방지를 주요 문제로 다룹니다.

## 1. 실행 방법

JDK 21이 필요합니다. 별도 프로파일 없이 명령 하나로 mock PG까지 함께 뜹니다.

```bash
./gradlew clean test   # 테스트 164건
./gradlew bootRun      # http://localhost:8080
```

DB는 H2 인메모리(`jdbc:h2:mem:payment`)이며 스키마는 JPA `ddl-auto`로 만듭니다. 종료하면 데이터가 사라집니다.

포트 `8080`이 이미 사용 중이라면 mock PG 주소도 함께 옮겨야 합니다. 같은 애플리케이션 안에 있기 때문입니다.

```bash
./gradlew bootRun --args='--server.port=8081 --payment.pg.base-url=http://localhost:8081'
```

### 초기 데이터

고객과 지갑은 `src/main/resources/data.sql`로 제공합니다. 고객 생성 API는 없으므로 아래 식별자를 사용해 주세요.

| 고객 ID | 지갑 잔액 |
|---|---|
| 1 | 50,000원 |
| 2 | 0원 |

```bash
curl http://localhost:8080/api/v1/customers/1/wallet
```

### 실패 상황 재현

mock PG는 승인 금액의 끝 세 자리로 시나리오를 고릅니다. 요청에 시나리오 필드를 두면 연동하는 쪽이 실제 PG 계약에 없는 값을 채워 보내야 하므로 금액으로 대신합니다.

| 금액 끝 세 자리 | 동작 | 결과 |
|---|---|---|
| `999` | PG 거절 | `201`, `FAILED / EXTERNAL_REJECTED` |
| `998` | 응답 지연 5초 (read timeout 3초) | `502`, 원장은 `FAILED / SYSTEM_ERROR` |
| `997` | 승인하지만 취소를 거절 | 취소 시 `502`, 상태는 `COMPLETED`로 복귀 |

잔액을 넘는 금액은 `FAILED / INSUFFICIENT_BALANCE`가 되고 잔액은 변하지 않습니다.

## 2. 구현 범위

- 외부 PG 승인 결과에 따른 결제 완료 및 실패 처리
- 고객 지갑 충전, 결제 차감 및 취소 환불
- 결제 원장과 지갑 잔액 변경 이력 관리
- 고객 및 운영자의 결제 이력 조회
- 동시 요청에 대한 지갑 잔액 정합성 보장
- 멱등키를 이용한 중복 결제 및 중복 환불 방지
- 비정상 중단으로 최종 상태가 저장되지 않은 결제의 식별

세부 기능과 정책은 [기능 요구사항](docs/requirements.md)을 참고해 주세요.

## 3. 기술 스택

- Java 21
- Spring Boot 3.5.16, Spring Web, Spring Data JPA, Bean Validation
- H2 Database (인메모리)
- Gradle, JUnit 5, AssertJ, Mockito

추가한 라이브러리는 Lombok 하나이며 `@Getter`와 `@NoArgsConstructor`만 사용합니다. 상태를 임의로 바꿀 수 있는 `@Setter`와 `@Data`는 쓰지 않습니다. 운영자 검색은 조건이 다섯 개뿐이라 QueryDSL 없이 JPQL 하나로 처리했습니다.

## 4. 구조

단일 Gradle 모듈에서 결제와 지갑을 도메인별 패키지로 분리합니다.

```text
payment                wallet                 common                mockpg
├── presentation       ├── presentation       ├── domain
├── application        ├── application        ├── exception
├── domain             └── domain             └── response
└── infrastructure
```

외부 PG는 `ExternalPaymentGateway`로 추상화하여 도메인과 애플리케이션이 HTTP 구현에 의존하지 않게 했습니다. 지갑은 외부 연동이 없어 `infrastructure`를 두지 않았고, DB 접근은 양쪽 모두 `domain`의 Spring Data repository로 처리합니다.

`mockpg`는 최상위에 둡니다. 외부 시스템이라는 경계를 패키지 위치로 드러내기 위해서이며, 실제로도 `RestClient`를 통해 HTTP로 호출합니다.

## 5. 설계 핵심

### 결제 상태

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> PROCESSING: PG 요청 시작
    PROCESSING --> COMPLETED: 승인 및 지갑 차감
    PROCESSING --> FAILED: 거절 또는 실패 확정
    COMPLETED --> CANCELING: PG 취소 요청
    CANCELING --> CANCELED: 취소 및 지갑 환불
    CANCELING --> COMPLETED: 취소 실패 확정
```

`PROCESSING`과 `CANCELING`은 PG 호출 직전에 저장하는 내부 중간 상태입니다. PG timeout이나 처리 가능한 내부 오류는 `FAILED / SYSTEM_ERROR`로 확정하므로, 서버 강제 종료나 DB 장애로 최종 상태를 저장하지 못한 경우에만 중간 상태가 남습니다. 이런 결제는 운영자 이력 조회에서 `status`로 검색해 식별합니다.

### 트랜잭션 경계

```text
TX 1  PENDING 저장
TX 2  PENDING → PROCESSING 조건부 변경과 PG 요청 정보 저장
외부  PG 승인 호출 (트랜잭션과 락 없음)
TX 3  지갑 잠금 → 잔액 확인 → 차감 → 내역 저장 → COMPLETED 확정
```

외부 호출 중에는 DB 트랜잭션과 잠금을 유지하지 않습니다. 잔액 확인부터 결제 상태 확정까지는 하나의 트랜잭션에서 처리하며, 지갑 조회에 비관적 쓰기 락을 겁니다. 잔액과 거래 금액에는 DB 제약조건을, 동일 결제의 차감·환불 중복에는 `wallet_transaction(payment_id, type)` unique를 함께 씁니다.

### 멱등성

결제 요청은 `Idempotency-Key`를 필수로 받습니다. 같은 키와 같은 내용이면 기존 결과를 반환하고, 다른 내용이면 충돌 오류를 반환합니다. 기존 결제가 `PENDING`이면 처리를 재개하며, `PENDING → PROCESSING` 조건부 변경에 성공한 요청만 PG를 호출합니다. PG에는 내부 결제 ID를 멱등 식별자로 전달합니다.

### 실패 처리

| 상황 | 처리 |
|---|---|
| PG 승인 | 지갑 차감 후 `COMPLETED` |
| PG 거절 | `FAILED / EXTERNAL_REJECTED` |
| 잔액 부족 | `FAILED / INSUFFICIENT_BALANCE`, 잔액 불변 |
| PG timeout·외부 API 오류·처리 가능한 내부 오류 | `FAILED / SYSTEM_ERROR`와 오류 정보 |
| PG 취소 거절 | `COMPLETED`로 복귀하고 `CANCEL_` 접두어 오류 정보 저장 |
| PG 취소 결과 미확정 | `CANCELING` 유지, 지갑 불변 |

데이터 모델과 판단 근거는 [설계 문서](docs/design.md)를 참고해 주세요.

## 6. API

Base URL은 `/api/v1`이며 모든 응답은 `code`, `message`, `returnObject` 형식을 따릅니다.

| Method | URI | 설명 |
|---|---|---|
| `GET` | `/customers/{customerId}/wallet` | 지갑 잔액 조회 |
| `POST` | `/customers/{customerId}/wallet/top-ups` | 지갑 충전 |
| `POST` | `/payments` | 결제 요청 |
| `GET` | `/payments/{paymentId}` | 결제 단건 조회 |
| `POST` | `/payments/{paymentId}/cancel` | 결제 취소 |
| `GET` | `/customers/{customerId}/payments` | 고객 결제 이력 조회 |
| `GET` | `/admin/payments` | 운영자 결제 이력 조회 |
| `GET` | `/admin/payments/{paymentId}` | 운영자 결제 상세 조회 |

### 결제 요청

`Idempotency-Key`는 필수이며 공백이 아닌 100자 이하 문자열입니다.

```bash
curl -X POST http://localhost:8080/api/v1/payments \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: payment-request-001' \
  -d '{"customerId": 1, "amount": 10000}'
```

```json
{
  "code": "OK",
  "message": "정상적으로 처리되었습니다.",
  "returnObject": {
    "paymentId": "2cbe0015-c918-491b-8683-98c96e9f1622",
    "customerId": 1,
    "amount": 10000,
    "status": "COMPLETED",
    "failureReason": null,
    "pgTransactionId": "pg-20260814-0001",
    "createdAt": "2026-08-14T19:01:43.806544+09:00",
    "updatedAt": "2026-08-14T19:01:43.865899+09:00"
  }
}
```

잔액 부족과 PG 거절도 `201`과 결제 정보를 반환합니다. 결제 시스템이 정상적으로 동작해 결론에 도달했고 원장이 조회 가능한 상태로 남기 때문입니다. 결과는 HTTP 상태가 아니라 `status`와 `failureReason`으로 전달합니다.

### 이력 조회의 노출 범위

같은 결제 한 건이라도 고객과 운영자에게 보이는 범위가 다릅니다. 고객에게는 결과만 보여주고, 고객 식별자와 PG 거래 정보, 내부 오류 정보는 운영자에게만 제공합니다.

```json
// GET /customers/1/payments
{"paymentId": "2ce29c1c…", "amount": 10998, "status": "FAILED",
 "failureReason": "SYSTEM_ERROR", "createdAt": "…", "updatedAt": "…"}

// GET /admin/payments
{"paymentId": "2ce29c1c…", "customerId": 1, "amount": 10998, "status": "FAILED",
 "failureReason": "SYSTEM_ERROR", "pgTransactionId": null,
 "errorCode": "PG_REQUEST_FAILED", "createdAt": "…", "updatedAt": "…"}
```

운영자 상세는 여기에 `idempotencyKey`, `pgRequestedAt`, `errorMessage`와 해당 결제의 지갑 거래 내역을 더합니다. 검색 조건(`customerId`, `status`, `failureReason`, `from`, `to`)은 모두 선택이며 `size`는 1 이상 100 이하, 정렬은 생성 시각 내림차순으로 고정합니다. 기간 조건의 `+09:00`은 `%2B09:00`으로 인코딩해야 합니다.

### 오류 응답

| HTTP 상태 | 코드 | 발생 조건 |
|---|---|---|
| `400` | `INVALID_REQUEST` | 필수값 누락, 형식 오류, 0 이하 금액, 범위를 벗어난 `page`·`size` |
| `404` | `CUSTOMER_NOT_FOUND` / `PAYMENT_NOT_FOUND` | 고객 또는 결제가 존재하지 않음 |
| `409` | `INVALID_PAYMENT_STATUS` | 현재 상태에서 처리할 수 없는 요청 |
| `409` | `IDEMPOTENCY_CONFLICT` | 동일 멱등키에 다른 요청 내용 |
| `502` | `EXTERNAL_PAYMENT_ERROR` | 외부 PG 호출 실패 확정 |
| `500` | `INTERNAL_SERVER_ERROR` | 예상하지 못한 내부 오류 |

전체 요청과 응답 예시는 [API 명세](docs/api-spec.md)에 있습니다.

## 7. 테스트

`./gradlew clean test` 기준 **164건이 통과**합니다. 검증 시나리오는 [테스트 전략](docs/test-strategy.md)에 정리했습니다.

동시성은 다음 조건으로 확인합니다.

```text
초기 잔액 10,000원에 1,000원 결제 20건을 동시 요청 (시작 시점을 맞춰 실제 경합 발생)
→ COMPLETED 10건, 나머지는 INSUFFICIENT_BALANCE, 최종 잔액 0원, 중복 차감 없음

같은 멱등키로 20건 동시 요청
→ 결제 1건, PG 호출 1회
```

트랜잭션 경계를 보는 테스트에는 `@Transactional`을 걸지 않고 `@Sql`로 초기 데이터를 다시 적재합니다. 외부 PG 호출 전후로 트랜잭션이 나뉘어 테스트 트랜잭션 안에서는 실제 동작을 확인할 수 없기 때문입니다.

`bootRun`으로 띄운 뒤 지갑 충전, 결제 완료, 멱등 재요청, 잔액 초과, PG 거절과 지연, 취소와 환불, 고객·운영자 이력까지 직접 호출해 위 예시 응답과 일치하는지 확인했습니다.

## 8. 설계 가정 및 제외 범위

- 고객은 초기 데이터로 제공하며 고객 관리 기능은 구현하지 않습니다.
- 통화는 KRW만 지원하며 금액은 원 단위의 양의 정수로 처리합니다.
- 결제 취소는 전액 취소만 지원합니다.
- 인증·권한, 실제 PG 인증, 부분 취소와 다중 통화는 제외합니다.
- 자동 대사 배치, 다중 PG 요청 및 비동기 webhook은 제외합니다.
- 중간 상태로 남은 결제를 PG 상태 조회로 확정하는 복구 API는 제외합니다. 서버 강제 종료나 DB 장애를 전제로 하는 기능이라 재현과 검증에 결제 흐름보다 큰 장치가 필요합니다. 대신 운영자가 `PROCESSING`과 `CANCELING` 결제를 상태로 검색해 찾을 수 있게 했습니다.

## 9. 문서

- [기능 요구사항](docs/requirements.md)
- [상세 설계](docs/design.md)
- [API 명세](docs/api-spec.md)
- [테스트 전략](docs/test-strategy.md)
