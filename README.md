# 결제 시스템

가상의 외부 PG API와 고객 지갑을 연동하여 결제를 처리하고, 결제 상태와 실패 사유를 관리하는 백엔드 시스템입니다.

이 프로젝트는 외부 시스템과 내부 데이터베이스 사이의 트랜잭션 단절, 동시 결제에 따른 잔액 정합성, 중복 요청 방지를 주요 문제로 다룹니다.

> 현재 문서는 구현 전 설계를 기준으로 작성한 초안입니다. 구현 완료 후 실제 동작, 실행 결과와 API 예시를 기준으로 갱신합니다.

## 1. 구현 범위

- 외부 PG 승인 결과에 따른 결제 완료 및 실패 처리
- 고객 지갑 충전, 결제 차감 및 취소 환불
- 결제 원장과 지갑 잔액 변경 이력 관리
- 고객 및 운영자의 결제 이력 조회
- 동시 요청에 대한 지갑 잔액 정합성 보장
- 멱등키를 이용한 중복 결제 및 중복 환불 방지
- 비정상 중단으로 최종 상태가 저장되지 않은 결제의 식별과 수동 복구

세부 기능과 정책은 [기능 요구사항](docs/requirements.md)을 참고해 주세요.

## 2. 기술 스택

- Java 17+
- Spring Boot 3.x
- Spring Web
- Spring Data JPA
- H2 Database
- Gradle
- JUnit 5

구현 과정에서 추가한 라이브러리는 사용 목적과 함께 이 항목에 기록합니다.

## 3. 아키텍처

과제 규모에 맞게 단일 Gradle 모듈을 사용하며, 결제와 지갑을 도메인별 패키지로 분리합니다.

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

- Presentation: 요청 검증과 응답 변환
- Application: 유스케이스와 트랜잭션 조율
- Domain: 결제 상태 전이와 지갑 잔액 규칙
- Infrastructure: DB 접근과 외부 PG API 연동

외부 PG는 `ExternalPaymentGateway` 인터페이스로 추상화하여 도메인 및 애플리케이션 로직이 HTTP 구현에 직접 의존하지 않도록 구성합니다.

상세 데이터 모델과 설계 결정은 [설계 문서](docs/design.md)를 참고해 주세요.

## 4. 결제 처리 흐름

```mermaid
sequenceDiagram
    participant Client
    participant Backend
    participant PG as External PG
    participant DB

    Client->>Backend: 결제 요청
    Backend->>DB: PENDING 결제 저장
    Backend->>DB: PROCESSING 변경
    Backend->>PG: 결제 승인 요청
    PG-->>Backend: 승인 결과
    Backend->>DB: 지갑 차감 및 결제 상태 확정
    Backend-->>Client: 결제 결과 반환
```

외부 PG 호출 중에는 DB 트랜잭션과 잠금을 유지하지 않습니다. PG 승인 후 지갑 잔액 확인, 차감 내역 저장과 결제 상태 변경은 하나의 트랜잭션으로 처리합니다.

## 5. 결제 상태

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

- `PENDING`: 결제 원장을 생성했으며 PG 요청 전인 상태
- `PROCESSING`: PG 호출을 시작했으며 최종 내부 처리 결과를 아직 저장하지 않은 상태
- `COMPLETED`: PG 승인과 지갑 차감이 완료된 상태
- `FAILED`: 결제 실패가 확정된 상태
- `CANCELING`: PG 취소 요청 후 최종 결과가 확정되지 않은 상태
- `CANCELED`: PG 취소와 지갑 환불이 완료된 상태

`PROCESSING`은 PG 호출 직전에 저장하는 내부 중간 상태입니다. PG timeout이나 처리 가능한 내부 오류는 `FAILED / SYSTEM_ERROR`로 확정하며, 서버 강제 종료나 DB 장애로 최종 상태를 저장하지 못한 경우에만 `PROCESSING`이 남을 수 있습니다.

## 6. 정합성과 동시성

### 지갑 정합성

- 잔액 확인과 변경 시 지갑 행에 비관적 쓰기 락을 적용합니다.
- 잔액 변경, 지갑 거래 내역 저장과 결제 상태 변경을 하나의 트랜잭션으로 처리합니다.
- 지갑 잔액과 거래 금액에 DB 제약조건을 적용합니다.
- 동일 결제의 차감과 환불 내역은 각각 한 번만 생성할 수 있습니다.

### 멱등성

- 결제 요청은 `Idempotency-Key`를 필수로 받습니다.
- 동일한 키와 요청 내용이면 기존 결제 결과를 반환합니다.
- 동일한 키에 다른 요청 내용이 전달되면 충돌 오류를 반환합니다.
- 기존 결제가 `PENDING`이면 동일 멱등키 재요청에서 처리를 재개하며, 조건부 상태 변경에 성공한 요청만 PG를 호출합니다.
- 내부 결제 ID를 PG 요청의 멱등 식별자로 사용합니다.

## 7. 외부 PG 오류 처리

| 상황 | 처리 |
|---|---|
| PG 승인 | 지갑 차감 후 `COMPLETED` |
| PG 거절 | `FAILED / EXTERNAL_REJECTED` |
| 잔액 부족 | `FAILED / INSUFFICIENT_BALANCE` |
| PG timeout 또는 외부 API 오류 | `FAILED / SYSTEM_ERROR` |
| 처리 가능한 내부 오류 | `FAILED / SYSTEM_ERROR` |
| 서버 강제 종료·DB 장애로 최종 상태 저장 불가 | `PROCESSING` 잔존 가능 |

장시간 `PROCESSING`인 결제는 내부 결제 ID로 PG 상태를 조회하여 완료 또는 실패로 수동 복구합니다. 자동 대사 배치는 과제 범위에서 제외합니다.

## 8. API

구현 완료 후 다음 내용을 추가합니다.

- 전체 endpoint 목록
- 대표 요청 및 응답 예시
- 공통 응답 형식
- 오류 코드와 HTTP 상태
- 멱등키 사용 방법

상세 계약은 [API 명세](docs/api-spec.md)에서 관리하고, README에는 실행 확인에 필요한 대표 예시를 제공합니다.

## 9. 실행 방법

### 요구 환경

- JDK 17 이상

### 테스트

```bash
./gradlew clean test
```

### 애플리케이션 실행

```bash
./gradlew bootRun
```

### 초기 데이터

스키마는 JPA `ddl-auto`로 생성하고, 고객과 지갑은 `src/main/resources/data.sql`로 제공합니다. 고객 생성 API는 제공하지 않으므로 아래 식별자를 사용해 주세요.

| 고객 ID | 지갑 잔액 |
|---|---|
| 1 | 50,000원 |
| 2 | 0원 |

```bash
curl http://localhost:8080/api/v1/customers/1/wallet
```

구현 완료 후 실행 포트, H2 설정과 PG 모의 방법을 추가합니다.

## 10. 테스트

다음 시나리오를 중심으로 단위, 통합, Controller 및 동시성 테스트를 작성합니다.

- PG 승인, 거절 및 timeout 처리
- 정상 결제 시 지갑 차감과 결제 완료
- 잔액 부족 시 지갑 미차감
- 동일 멱등키의 반복 및 동시 요청
- 동일 지갑에 대한 동시 결제
- 지갑 충전과 거래 내역 정합성
- 결제 취소와 중복 환불 방지
- 내부 오류 발생 시 트랜잭션 롤백

구현 완료 후 실제 테스트 결과와 주요 동시성 테스트 조건을 기록합니다.

## 11. 설계 가정 및 제외 범위

- 고객은 초기 데이터로 제공하며 고객 관리 기능은 구현하지 않습니다.
- 통화는 KRW만 지원하며 금액은 원 단위의 양의 정수로 처리합니다.
- 결제 취소는 전액 취소만 지원합니다.
- 인증·권한, 실제 PG 인증, 부분 취소와 다중 통화는 제외합니다.
- 자동 대사 배치, 다중 PG 요청 및 비동기 webhook은 제외합니다.

## 12. 문서

- [기능 요구사항](docs/requirements.md)
- [상세 설계](docs/design.md)
- [API 명세](docs/api-spec.md)
- [테스트 전략](docs/test-strategy.md)
