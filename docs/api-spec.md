# API 명세

## 1. 공통 규칙

- Base URL: `/api/v1`
- 요청과 응답은 JSON을 사용한다.
- 금액은 KRW 원 단위의 양의 정수다.
- 날짜와 시각은 ISO 8601 형식을 사용한다.
- 결제 ID는 UUID, 고객 ID는 숫자 식별자를 사용한다.

### 성공 응답

```json
{
  "code": "OK",
  "message": "정상적으로 처리되었습니다.",
  "returnObject": {}
}
```

### 오류 응답

```json
{
  "code": "PAYMENT_NOT_FOUND",
  "message": "결제를 찾을 수 없습니다.",
  "returnObject": null
}
```

오류 응답은 요청을 처리하지 못한 경우에만 사용한다. 요청을 처리해 업무 결론에 도달했다면 그 결론이 실패라도 성공 응답으로 결과를 전달한다. 4절에서 결제에 적용한다.

## 2. API 목록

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

인증과 권한은 과제 범위에서 제외하지만 고객용 API와 운영자용 API의 경로는 분리한다.

## 3. 지갑

### 지갑 조회

```http
GET /api/v1/customers/1/wallet
```

```json
{
  "code": "OK",
  "message": "정상적으로 처리되었습니다.",
  "returnObject": {
    "customerId": 1,
    "balance": 50000,
    "updatedAt": "2026-08-13T10:00:00+09:00"
  }
}
```

### 지갑 충전

```http
POST /api/v1/customers/1/wallet/top-ups
Content-Type: application/json
```

```json
{
  "amount": 50000
}
```

성공 시 `200 OK`와 충전 후 잔액을 반환한다.

```json
{
  "code": "OK",
  "message": "정상적으로 처리되었습니다.",
  "returnObject": {
    "customerId": 1,
    "amount": 50000,
    "balance": 100000,
    "createdAt": "2026-08-13T10:05:00+09:00"
  }
}
```

## 4. 결제

### 결제 요청

```http
POST /api/v1/payments
Idempotency-Key: payment-request-001
Content-Type: application/json
```

```json
{
  "customerId": 1,
  "amount": 10000
}
```

정상 완료 시 `201 Created`를 반환한다.

```json
{
  "code": "OK",
  "message": "정상적으로 처리되었습니다.",
  "returnObject": {
    "paymentId": "a2f30221-31b4-45f3-a591-cab14d40b42e",
    "customerId": 1,
    "amount": 10000,
    "status": "COMPLETED",
    "failureReason": null,
    "pgTransactionId": "pg-20260813-0001",
    "createdAt": "2026-08-13T10:10:00+09:00",
    "updatedAt": "2026-08-13T10:10:01+09:00"
  }
}
```

잔액 부족과 PG 거절도 `201 Created`와 결제 정보를 반환한다. 결제 시스템이 정상적으로 동작해 결론에 도달했고 결제 원장이 조회 가능한 상태로 남기 때문이다. 결제 결과는 HTTP 상태가 아니라 `status`와 `failureReason`으로 전달하며, 클라이언트는 요청 응답과 단건 조회에서 같은 방식으로 결과를 읽는다.

```json
{
  "code": "OK",
  "message": "정상적으로 처리되었습니다.",
  "returnObject": {
    "paymentId": "a2f30221-31b4-45f3-a591-cab14d40b42e",
    "customerId": 1,
    "amount": 200000,
    "status": "FAILED",
    "failureReason": "INSUFFICIENT_BALANCE",
    "pgTransactionId": "pg-20260813-0002",
    "createdAt": "2026-08-13T10:12:00+09:00",
    "updatedAt": "2026-08-13T10:12:01+09:00"
  }
}
```

결론에 도달하지 못한 경우만 오류 응답으로 알린다. PG timeout이나 외부 API 호출 오류는 결제 원장을 `FAILED / SYSTEM_ERROR`로 저장하고 `502 Bad Gateway / EXTERNAL_PAYMENT_ERROR`를, 처리 가능한 내부 오류는 같은 원장과 함께 `500 Internal Server Error / INTERNAL_SERVER_ERROR`를 반환한다. 이렇게 나누면 4xx와 5xx 비율이 정상적인 결제 거절이 아니라 실제 장애만 가리킨다.

동일 멱등키의 결제를 다른 요청이 이미 처리 중이면 PG를 호출하지 않고 `202 Accepted / PAYMENT_IN_PROGRESS`와 현재 결제 정보를 반환한다. 클라이언트는 결제 단건 조회로 최종 결과를 확인한다.

```json
{
  "code": "PAYMENT_IN_PROGRESS",
  "message": "결제를 처리하고 있습니다.",
  "returnObject": {
    "paymentId": "a2f30221-31b4-45f3-a591-cab14d40b42e",
    "customerId": 1,
    "amount": 10000,
    "status": "PROCESSING",
    "failureReason": null,
    "pgTransactionId": null,
    "createdAt": "2026-08-13T10:14:00+09:00",
    "updatedAt": "2026-08-13T10:14:00+09:00"
  }
}
```

### 결제 단건 조회

```http
GET /api/v1/payments/{paymentId}
```

`200 OK`와 결제 요청 응답과 동일한 결제 정보를 반환한다.

### 결제 취소

```http
POST /api/v1/payments/{paymentId}/cancel
```

- 취소 완료: `200 OK`, 상태 `CANCELED`
- PG 취소 결과 미확정: `202 Accepted / CANCEL_IN_PROGRESS`, 상태 `CANCELING`
- 취소 실패 확정: `502 Bad Gateway / EXTERNAL_PAYMENT_ERROR`, 상태 `COMPLETED`로 복귀하고 취소 오류 정보를 저장
- 취소할 수 없는 상태: `409 Conflict`
- 이미 취소된 결제: 기존 취소 결과와 `200 OK`

## 5. 결제 이력 조회

### 페이징 공통 규칙

- `page`는 0부터 시작하며 기본값은 `0`, `size`의 기본값은 `20`이다.
- `size`는 1 이상 100 이하이고 `page`는 0 이상이다. 벗어나면 `400 INVALID_REQUEST`로 거절한다.
- 정렬은 생성 시각 내림차순으로 고정하며 클라이언트가 바꿀 수 없다.
- 응답은 `items`와 함께 `page`, `size`, `totalElements`, `totalPages`를 반환한다.
- 마지막 페이지를 넘어선 `page`는 오류가 아니라 빈 `items`로 응답한다.

### 고객 결제 이력

```http
GET /api/v1/customers/1/payments?page=0&size=20
```

고객에게 필요한 결제 결과만 제공하며 고객 식별자, PG 거래 정보와 내부 오류 정보는 노출하지 않는다. 존재하지 않는 고객은 `404 CUSTOMER_NOT_FOUND`로 응답하여 같은 경로의 지갑 API와 규칙을 맞춘다.

```json
{
  "code": "OK",
  "message": "정상적으로 처리되었습니다.",
  "returnObject": {
    "items": [
      {
        "paymentId": "a2f30221-31b4-45f3-a591-cab14d40b42e",
        "amount": 10000,
        "status": "COMPLETED",
        "failureReason": null,
        "createdAt": "2026-08-13T10:10:00+09:00",
        "updatedAt": "2026-08-13T10:10:01+09:00"
      }
    ],
    "page": 0,
    "size": 20,
    "totalElements": 1,
    "totalPages": 1
  }
}
```

### 운영자 결제 이력

```http
GET /api/v1/admin/payments?customerId=1&status=FAILED&failureReason=SYSTEM_ERROR&from=2026-08-01T00:00:00%2B09:00&to=2026-08-31T23:59:59%2B09:00&page=0&size=20
```

모든 검색 조건은 선택이며 생성 시각 내림차순으로 반환한다. 목록에는 운영자가 이상 결제를 식별하는 데 필요한 요약 정보를 제공하되 오류 메시지는 상세에만 둔다.

`from`과 `to`는 ISO 8601 형식이며 offset의 `+`를 `%2B`로 인코딩해야 한다. 인코딩하지 않으면 `+`가 공백으로 해석되어 `400 INVALID_REQUEST`가 된다.

고객 이력과 달리 존재하지 않는 `customerId`를 지정해도 오류가 아니라 빈 목록으로 응답한다. 목록 조회에서 조건에 맞는 결제가 없는 것과 같은 결과이기 때문이다.

취소에 실패한 결제는 상태가 `COMPLETED`로 돌아오고 `CANCEL_` 접두어 오류 코드를 가진다. `status=COMPLETED`로 좁힌 뒤 `errorCode`가 채워진 건으로 식별한다.

```json
{
  "code": "OK",
  "message": "정상적으로 처리되었습니다.",
  "returnObject": {
    "items": [
      {
        "paymentId": "a2f30221-31b4-45f3-a591-cab14d40b42e",
        "customerId": 1,
        "amount": 10000,
        "status": "FAILED",
        "failureReason": "SYSTEM_ERROR",
        "pgTransactionId": null,
        "errorCode": "PG_REQUEST_FAILED",
        "createdAt": "2026-08-13T10:10:00+09:00",
        "updatedAt": "2026-08-13T10:10:03+09:00"
      }
    ],
    "page": 0,
    "size": 20,
    "totalElements": 1,
    "totalPages": 1
  }
}
```

### 운영자 결제 상세

```http
GET /api/v1/admin/payments/{paymentId}
```

목록의 요약 정보와 함께 PG 처리 및 지갑 변경에 필요한 상세 정보를 반환한다.

```json
{
  "code": "OK",
  "message": "정상적으로 처리되었습니다.",
  "returnObject": {
    "paymentId": "a2f30221-31b4-45f3-a591-cab14d40b42e",
    "customerId": 1,
    "amount": 10000,
    "status": "FAILED",
    "failureReason": "SYSTEM_ERROR",
    "idempotencyKey": "payment-request-001",
    "pgTransactionId": null,
    "pgRequestedAt": "2026-08-13T10:10:01+09:00",
    "errorCode": "PG_REQUEST_FAILED",
    "errorMessage": "외부 PG 승인 요청을 처리하지 못했습니다. SocketTimeoutException: Read timed out",
    "walletTransactions": [],
    "createdAt": "2026-08-13T10:10:00+09:00",
    "updatedAt": "2026-08-13T10:10:03+09:00"
  }
}
```

`errorMessage`는 오류 코드의 설명과 근본 원인 요약을 함께 담으며 500자를 넘으면 잘라 저장한다.

`walletTransactions`에는 해당 결제로 발생한 차감 또는 환불 내역만 포함한다.

```json
{
  "transactionId": 101,
  "type": "PAYMENT",
  "amount": 10000,
  "balanceBefore": 50000,
  "balanceAfter": 40000,
  "createdAt": "2026-08-13T10:10:02+09:00"
}
```

## 6. 비정상 중단 결제

서버 강제 종료나 DB 장애로 최종 상태를 저장하지 못하면 결제가 `PROCESSING`으로, PG 취소 결과가 확정되지 않으면 `CANCELING`으로 남는다. 정상적인 PG timeout 응답은 이 대상이 아니라 `FAILED / SYSTEM_ERROR`로 처리한다.

운영자는 이 결제를 상태로 검색해 찾는다.

```http
GET /api/v1/admin/payments?status=PROCESSING
```

PG 상태를 조회해 최종 상태를 확정하는 복구 API는 구현하지 않았다. 제외 근거는 `design.md` 7절에 있다.

## 7. 입력 검증과 오류 코드

| HTTP 상태 | 코드 | 발생 조건 |
|---|---|---|
| `400 Bad Request` | `INVALID_REQUEST` | 필수값 누락, 형식 오류, 0 이하 금액, 범위를 벗어난 `page`·`size`, 해석할 수 없는 검색 조건 값 |
| `404 Not Found` | `CUSTOMER_NOT_FOUND` | 고객 또는 그 고객의 지갑이 존재하지 않음 |
| `404 Not Found` | `PAYMENT_NOT_FOUND` | 결제가 존재하지 않음 |
| `409 Conflict` | `INVALID_PAYMENT_STATUS` | 현재 상태에서 요청을 처리할 수 없음 |
| `409 Conflict` | `IDEMPOTENCY_CONFLICT` | 동일 멱등키에 다른 요청 내용 사용 |
| `502 Bad Gateway` | `EXTERNAL_PAYMENT_ERROR` | 외부 PG 호출 실패가 확정됨 |
| `500 Internal Server Error` | `INTERNAL_SERVER_ERROR` | 예상하지 못한 내부 오류 |

고객과 지갑은 1:1이며 지갑은 초기 데이터로 함께 제공하므로 지갑 전용 오류 코드를 두지 않는다. 지갑을 찾지 못하는 상황은 고객이 없는 상황과 같다.

잔액 부족과 PG 거절에는 오류 코드를 두지 않는다. 결제 원장이 만들어지고 결론까지 도달한 결과이므로 4절대로 `201`과 `failureReason`으로 전달한다. 실패 사유는 `INSUFFICIENT_BALANCE`, `EXTERNAL_REJECTED`, `SYSTEM_ERROR` 세 가지이며 결제 원장에 저장된다.

`Idempotency-Key`는 공백이 아닌 100자 이하 문자열이어야 한다. 동일 키와 동일 요청이 반복되면 최초 요청으로 생성된 결제 결과를 반환한다. 기존 결제가 `PENDING`이면 해당 결제의 처리를 재개하며, `PENDING → PROCESSING` 조건부 변경에 성공한 요청만 PG를 호출한다.

## 8. 외부 PG 계약

Backend가 연동하는 가상 PG는 다음 기능을 제공한다고 가정한다.

| Method | URI | 설명 |
|---|---|---|
| `POST` | `/payments/authorizations` | 결제 승인 요청 |
| `POST` | `/payments/{pgTransactionId}/cancellations` | 결제 취소 요청 |

승인과 취소 요청에는 내부 결제 ID를 멱등 식별자로 전달한다. PG 응답은 승인, 거절, 취소 결과와 PG 거래 식별자를 포함한다. 로컬 실행과 테스트에서는 동일 계약의 모의 서버를 사용한다.

PG 상태 조회(`GET /payments/{merchantPaymentId}`)는 부르는 쪽인 복구 기능을 구현하지 않아 계약에서 제외했다.
