# 택배왔숑 (TaekBaeWatShong)

택배왔숑은 광주소프트웨어마이스터고등학교로 배송되는 택배가 방치되거나 분실되지 않도록 관리하는 서비스입니다. 학생과 선생님이 학교로 주문한 택배마다 주인, 도착 시각, 보관 구역, 수령 여부를 기록합니다. 오래 찾아가지 않은 택배는 알림을 보내 수령하도록 안내합니다.

이 저장소는 택배왔숑의 백엔드 API 서버입니다. 프론트엔드는 학생과 선생님이 쓰는 **사용자 앱**, 관리자와 택배 기사님이 쓰는 **관리자 앱** 두 가지이며, 둘 다 이 서버 하나를 사용합니다.

## 사용자

| 역할 | 로그인 | 설명 |
|---|---|---|
| 학생 (`STUDENT`) | Google, DataGSM | 택배를 등록하고, 내 택배를 조회·수령하고, 분실 신고를 합니다. |
| 선생님 (`TEACHER`) | Google, DataGSM | 학생과 같은 기능을 사용합니다. |
| 관리자 (`ADMIN`) | Google, DataGSM, 이메일 (초대 코드로 등록) | 학생생활안전부 선생님, 학생회 학생생활안전부 학생, VOID 팀, 택배 기사님이 사용합니다. 전체 택배 관리, 구역 배정, 분실 신고 처리를 담당합니다. 관리자 앱의 도착 스캔과 택배기사 QR 화면은 VOID-GSM/TaekBaeWatShong_APP#118에서 삭제되어, 도착 처리는 택배함 키오스크와 자동 조회가 맡습니다. 관리자 유형(`adminType`)은 택배기사(`DRIVER`), 학생생활안전부(`STAFF`), 택배함 키오스크 기기(`KIOSK`)로 나뉘며, 초대 코드를 발급할 때 정합니다. `KIOSK` 계정은 관리자 API 중 키오스크 스캔(`PATCH /parcel/kiosk/scan`)과 미스캔 의심 사진 업로드(`POST /parcel/kiosk/alerts`)만 쓸 수 있습니다. 택배 관리·분실 신고·채팅 신고 처리와 1:1 채팅은 학생생활안전부 관리자만 할 수 있습니다. |

이메일·비밀번호 로그인(`/auth/email/**`)도 함께 제공합니다.

## 주요 기능

- **인증**: Google·DataGSM OAuth 로그인을 제공합니다. 로그인 후 일회용 코드를 JWT로 교환합니다. 로그인하면 액세스 토큰(1시간)과 refresh token(30일)을 함께 받고, 앱은 액세스 토큰이 만료되면 `POST /auth/refresh`로 새 토큰을 받아 로그인을 유지합니다. refresh token은 쓸 때마다 새 것으로 바뀌고 만료도 30일 연장되며, 로그아웃(`POST /auth/logout`)하면 폐기됩니다. 사용자 앱과 관리자 앱은 리다이렉트 주소가 따로 있고, 관리자는 DB의 역할(`ADMIN`)로 판별합니다. 처음 관리자로 등록할 때는 첫 관리자 계정이 발급한 초대 코드가 필요합니다. 코드 하나는 발급 시 정한 인원(기본 1명, 최대 20명)까지 사용할 수 있고, 24시간 뒤 만료됩니다. 앱 안에서 회원 탈퇴(`DELETE /api/users/me`)를 하면 택배·알림·신고 등 본인 기록은 삭제되고, 채팅과 운영 기록은 남긴 채 계정을 "탈퇴한 사용자"로 익명화합니다.
- **택배 등록**: 운송장 번호, 택배사, 상품명(선택)을 입력해 등록합니다. 운송장은 스마트택배 배송 조회 API로 검증하고, 이미 배송 완료된 운송장은 등록할 수 없습니다.
- **배송 단계**: 도착 전 택배의 배송 단계(집화, 배송 중 등)를 스마트택배에서 주기적으로 조회해 택배 목록에 내려 줍니다. 배송 완료로 조회되면 스캔하지 않아도 도착 처리되고, 반대로 스캔하면 조회 결과와 관계없이 도착 처리됩니다.
- **택배 조회**: 내 택배 목록을 볼 수 있고, 관리자는 전체 택배를 상태별로 조회합니다. 수령한 택배는 수령 후 3일 동안만 목록에 나타납니다.
- **도착 처리**: 택배함 키오스크에서 운송장 바코드를 스캔하면 도착 처리됩니다(아래 키오스크 스캔). 스캔하지 않아도 스마트택배 자동 조회(기본 매일 12시·18시, `PARCEL_TRACKING_CRON`)에서 배송 완료로 나오면 도착 처리됩니다. 관리자용 도착 처리 API(`PATCH /parcel/complete`, `PATCH /parcel/complete/bulk`)는 남아 있지만, 관리자 앱의 스캔 화면이 삭제되어 지금 앱에서는 쓰지 않습니다.
- **키오스크 스캔**: 택배함 키오스크가 바코드를 스캔하면(`PATCH /parcel/kiosk/scan`) 서버가 택배 상태를 보고 도착 전이거나 자동 도착 후 첫 스캔이면 도착 처리, 보관 중이면 가져갈 사람의 수령 QR을 요구합니다. 앱에서 발급한 개인 수령 QR(`/parcel/claim-qr`, 5분 만료, 한 번 수령하면 폐기)을 키오스크에 보여 주면 수령 처리되고, 누가 가져갔는지 기록됩니다.
- **대리 수령**: 주인이 사용자 앱의 택배 카드에서 이름이나 학번으로 사람을 찾아 택배마다 대리 수령인을 한 명 지정하면(`PATCH /parcel/{parcelId}/delegate`), 그 사람도 자기 QR로 가져갈 수 있습니다. 지정된 사람은 알림을 받고, 부탁받은 택배 목록에서 보관 구역을 확인하거나 부탁을 거절합니다. 대신 수령하면 주인에게 가져간 사람의 이름이 알림으로 갑니다.
- **보관 구역**: 선반 2개 × 3단으로 이루어진 A~F 구역별로 택배 수와 목록을 보여 주며, 구역을 다시 배정할 수 있습니다.
- **택배 수령**: 보관 장소에서 택배를 찾은 뒤, 사용자 앱의 '택배 회수' 화면에 나온 수령 QR을 택배함 키오스크에 보여 주고 꺼낸 택배의 바코드를 키오스크에서 찍으면 수령 처리됩니다. 수령 QR은 5분 뒤 만료되고, 화면을 켜 두면 앱이 자동으로 새로 받습니다. QR 하나로 택배 하나를 수령합니다. 앱에서 바코드를 직접 찍어 수령하는 API(`PATCH /parcel/claim`)는 남아 있지만 지금 앱에서는 쓰지 않습니다. 도착 후 지난 일수(`unclaimedDays`)도 함께 내려 줍니다.
- **분실 신고**: 분실 예상 시각과 내용을 적어 신고합니다. 관리자는 신고 목록을 확인하고 처리 상태를 접수 → 처리 중 → 완료로 바꿉니다.
- **1:1 채팅**: 학생생활안전부 관리자(`adminType` `STAFF`)와 학생·선생님이 대화할 수 있고(택배기사·키오스크 관리자는 채팅을 쓰지 않습니다), DataGSM으로 로그인한 학생과 선생님끼리도 대화할 수 있습니다. 메시지는 REST로 보내고, 실시간 수신은 STOMP(WebSocket)로 받습니다. 자세한 내용은 [실시간 채팅 연동 가이드](docs/CHAT-REALTIME.md)를 참고하세요.
- **알림**: 택배 등록·도착·구역 배정·수령 시 앱 내 알림을 남깁니다. 찾아가지 않은 택배는 스케줄러가 정해진 경과일(기본 1·3·5일)마다 다시 알립니다. 푸시 알림에 쓸 디바이스 토큰도 등록할 수 있고, 푸시 수신 여부는 계정별로 켜고 끌 수 있습니다(꺼도 앱 내 알림은 남습니다).
- **택배기사 QR** (서버 API만 제공, 앱 화면 없음): 택배기사 QR 코드(300×300 PNG) 발급(`POST /qr`)과 QR 스캔 방문 기록(`POST /qr/scan`) API가 있습니다. 관리자 앱의 발급·스캔 화면은 VOID-GSM/TaekBaeWatShong_APP#118에서 삭제되었습니다.

## 기술 스택

| 분류 | 기술 |
|---|---|
| Language & Framework | Kotlin 1.9.23, Spring Boot 3.2.5 (Java 21) |
| ORM | Spring Data JPA / Hibernate |
| Database | MySQL |
| Auth | Spring Security, OAuth2 Client (Google, DataGSM), JWT (JJWT 0.12.6) |
| 실시간 | Spring WebSocket + STOMP (simple broker) |
| 외부 연동 | 스마트택배(스윗트래커) 배송 조회 API |
| QR 코드 | ZXing |
| API 문서 | Springdoc OpenAPI (Swagger UI) |
| Lint | ktlint |
| Test | JUnit 5, Spring Security Test |
| Build & Deploy | Gradle (Kotlin DSL), GitHub Actions, systemd |

## 프로젝트 구조

```
com.example.taekbaewatshongserver
├── domain        # 도메인별 controller, dto(request/response), entity, repository, service
│   ├── parcel        # 택배 등록·도착·구역·수령, 스마트택배 운송장 검증·배송 단계 조회
│   ├── report        # 분실 신고
│   ├── chat          # 1:1 채팅, 실시간 이벤트 발행
│   ├── notification  # 알림, 디바이스 토큰, 미수령 재알림 스케줄러
│   ├── driver        # 택배기사 QR 발급·스캔
│   ├── admin         # 관리자 초대 코드 발급·사용
│   ├── auth          # refresh token 재발급·로그아웃
│   └── user          # 사용자
└── global        # config, exception, security(jwt, oauth, email, websocket)
```

## 시작하기

### 요구 사항

- JDK 21
- MySQL 8

### 환경 변수

설정은 `src/main/resources/application.yml`에서 환경 변수로 주입됩니다. 프로젝트 루트에 `.env` 파일을 두면 `bootRun`과 IDE 실행 시 자동으로 읽습니다. `.env`는 git에 올라가지 않습니다.

**필수** (없으면 서버가 뜨지 않습니다)

| 분류 | 변수 |
|---|---|
| DB | `DB_URL`(JDBC URL), `DB_USERNAME`, `DB_PASSWORD` |
| 인증 | `JWT_SECRET`(32바이트 이상), `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `DATAGSM_CLIENT_ID`, `DATAGSM_CLIENT_SECRET` |
| Apple 관리자 로그인 | `APPLE_CLIENT_ID`(Services ID), `APPLE_TEAM_ID`, `APPLE_KEY_ID`, `APPLE_PRIVATE_KEY`(.p8 파일에서 `-----BEGIN/END PRIVATE KEY-----` 줄과 줄바꿈을 모두 뺀 한 줄. 배포 서버의 systemd가 `\n`을 깨뜨리므로 `\n`은 쓰지 않습니다), `APPLE_TOKEN_ENCRYPTION_KEY`(탈퇴 때 Apple 토큰을 폐기하려고 저장하는 Apple refresh token의 암호화 키. `openssl rand -base64 32`로 만든 값. 바꾸면 이미 저장된 토큰을 폐기하지 못합니다) — 하나라도 없거나 키 형식이 틀리면 기동이 실패합니다 |

**선택** (기본값이 있습니다)

| 변수 | 기본값 | 설명 |
|---|---|---|
| `OAUTH2_REDIRECT_URI` | `http://localhost:3000/oauth2/redirect` | 사용자 앱 로그인 후 리다이렉트 주소 |
| `ADMIN_OAUTH2_REDIRECT_URI` | `http://localhost:3001/oauth2/redirect` | 관리자 앱 로그인 후 리다이렉트 주소 |
| `SESSION_COOKIE_SAME_SITE` | `none` | 로그인 중에만 쓰는 세션 쿠키(JSESSIONID)의 SameSite. Apple 콜백(다른 사이트에서 오는 POST)에 쿠키가 실리려면 `none`이어야 합니다 |
| `SESSION_COOKIE_SECURE` | `true` | 세션 쿠키 Secure 속성. SameSite=None은 Secure가 필수라 HTTPS(또는 localhost)에서만 동작합니다 |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:3000,http://localhost:3001` | CORS·WebSocket 허용 Origin (쉼표로 구분) |
| `MAIL_USERNAME` | (비어 있음) | 회원가입 인증번호를 보내는 메일 계정. **비어 있으면 앱은 뜨지만 인증번호 발송이 503으로 거절되어 이메일 회원가입을 할 수 없습니다.** |
| `MAIL_PASSWORD` | (비어 있음) | 메일 계정 비밀번호. Gmail이면 계정 비밀번호가 아니라 2단계 인증을 켠 뒤 만드는 **앱 비밀번호**(16자리)입니다 |
| `MAIL_HOST` · `MAIL_PORT` | `smtp.gmail.com` · `587` | SMTP 서버 (STARTTLS) |
| `MAIL_FROM` | `MAIL_USERNAME` 값 | 보낸 사람 주소. Gmail SMTP는 로그인한 계정 주소만 허용합니다 |
| `MAIL_VERIFICATION_PER_IP_HOURLY_LIMIT` | `30` | IP 하나가 한 시간에 요청할 수 있는 인증번호 발송 수. 넘으면 429 |
| `MAIL_VERIFICATION_DAILY_LIMIT` | `300` | 서비스 전체가 하루에 보낼 수 있는 인증번호 메일 수. 메일 계정 발송 한도(Gmail 개인 계정은 하루 약 500통)보다 낮게 둡니다 |
| `SMART_TAEKBAE_API_KEY` | (비어 있음) | 스마트택배 배송 조회 API 키. **비어 있으면 모든 운송장을 통과시키고 배송 단계도 조회하지 않습니다.** |
| `PARCEL_TRACKING_CRON` | `0 0 12,18 * * *` | 배송 단계 조회 시각 (매일 12시·18시). 한 번 돌 때마다 도착 전 택배 수만큼 API 사용량을 씁니다. 사용량을 다 쓰면 운송장 검증도 건너뜁니다 |
| `OPENAI_API_KEY` | (비어 있음) | 챗봇이 쓰는 OpenAI API 키(유료). **비어 있으면 챗봇이 답변 대신 담당자 연결만 안내합니다.** |
| `CHATBOT_MODEL` | `gpt-5-mini` | 챗봇 모델. function calling을 지원해야 합니다. 비추론 모델(`gpt-4.1-mini` 등)로 바꾸면 `CHATBOT_REASONING_EFFORT`를 빈 값으로 두세요 |
| `CHATBOT_REASONING_EFFORT` | `low` | 추론 모델의 `reasoning_effort`. 비우면 보내지 않습니다 |
| `CHATBOT_DAILY_LIMIT_PER_USER` | `10` | 학생 한 명이 하루에 챗봇 답변을 받을 수 있는 질문 수 |
| `CHATBOT_DAILY_GLOBAL_LLM_CALL_LIMIT` | `1000` | 서비스 전체가 하루(UTC 자정 초기화)에 OpenAI로 보내는 요청 수로, 유료 키의 하루 비용 상한입니다. 실패한 요청과 재시도도 셉니다. 다 쓰면 챗봇이 담당자 연결만 안내합니다. 서버 메모리에서 세므로 재시작하면 0부터 다시 셉니다 |
| `CHAT_BANNED_WORDS_LOCATION` | `classpath:chat/banned-words.txt` | 채팅 금칙어 목록 파일. 배포 서버에서 `file:/경로/banned-words.txt`로 바꾸면 재배포 없이 파일만 고쳐 목록을 바꿀 수 있습니다(형식은 기본 파일 주석 참고). 금칙어가 들어간 메시지는 400으로 거부되고, 챗봇 상담 요약은 `*`로 가려 보냅니다 |
| `CHAT_BANNED_WORDS_RELOAD_INTERVAL_MS` | `60000` | 금칙어 목록 파일을 다시 읽는 주기(ms). 다시 읽다 실패하면 직전 목록을 유지합니다 |
| `APPLE_TOKEN_REVOKE_RETRY_CRON` | `0 0 * * * *` | 탈퇴한 Apple 계정의 토큰 폐기가 실패했을 때 다시 시도하는 주기 (매시 정각, Asia/Seoul) |
| `APPLE_TOKEN_REVOKE_MAX_ATTEMPTS` | `48` | 토큰 폐기 최대 시도 횟수. 넘으면 ERROR 로그를 남기고 멈추며, `apple_tokens` 행은 남습니다 |
| `UNCLAIMED_REMINDER_CRON` | `0 0 8-20 * * *` | 미수령 재알림 실행 시각 (매일 08~20시 매시 정각). 실행 간격은 24시간 이하여야 단계가 빠지지 않음 |
| `UNCLAIMED_REMINDER_DAYS` | `1,3,5` | 도착 후 며칠째에 재알림을 보낼지 |

관리자 허용 목록 환경 변수(`ADMIN_EMAILS`)는 없어졌습니다. 첫 관리자는 `application.yml`의 `app.admin.bootstrap-email` 고정값(`teamvoid0107@gmail.com`)으로 Google·DataGSM 관리자 로그인을 해서 등록합니다. 이 이메일은 **DB에 관리자가 한 명도 없을 때만** 관리자로 인정되고, 이메일·비밀번호 가입에는 적용되지 않습니다. 이후 관리자는 초대 코드로 등록하며, 초대 코드(`POST /admin/invite-codes`)는 **첫 관리자 계정만** 발급할 수 있습니다.

> **Apple로 관리자를 등록할 때:** 첫 로그인은 꼭 유효한 초대 코드와 함께 하세요. Apple은 이름을 처음 인가할 때 한 번만 보내므로, 그 로그인이 거절되면(`not_admin`, `invalid_invite_code`) 다음 로그인에서는 이름을 받지 못해 이메일 앞부분(이메일 가리기를 쓰면 "관리자")이 이름이 됩니다. 이름을 되돌리려면 Apple 계정 설정의 "Apple로 로그인"에서 이 앱의 사용을 중단한 뒤 다시 로그인합니다.

> **배포 전 확인:** 운영 DB에 이미 관리자가 있는데 그중에 첫 관리자 계정(`teamvoid0107@gmail.com`)이 없으면, 부트스트랩도 적용되지 않고 초대 코드를 발급할 사람도 없습니다. 첫 관리자 계정이 강등되거나 삭제된 경우도 같습니다. 이때는 그 계정을 수동 SQL로 관리자로 만들어야 합니다.
>
> 1. 계정이 아직 없으면 **사용자 앱 로그인**으로 먼저 만듭니다. 예: `/auth/login?provider=google&role=TEACHER` 또는 `/auth/login?provider=datagsm`. 관리자 앱(`/auth/admin/login`)으로 로그인하면, 관리자가 이미 있으므로 `not_admin`으로 끝나고 계정도 생기지 않습니다.
> 2. 아래 SQL을 실행하고, **변경된 행이 1개인지** 확인합니다. 0개라면 계정이 없거나 LOCAL 계정입니다.
>
> ```sql
> UPDATE users SET role = 'ADMIN' WHERE LOWER(email) = 'teamvoid0107@gmail.com' AND provider <> 'LOCAL';
> ```
>
> 같은 이메일의 `provider = 'LOCAL'` 계정은 승격하지 마세요. 이메일 가입은 소유를 확인하지 않으므로, 그 계정의 비밀번호를 아는 사람이 관리자가 됩니다.

### 설치 및 실행

```bash
git clone https://github.com/VOID-GSM/TaekBaeWatShong_SERVER.git
cd TaekBaeWatShong_SERVER
./gradlew bootRun
```

DB 스키마는 `ddl-auto: update`로 서버가 시작될 때 자동으로 반영됩니다.

기본 포트는 `8080`이며, 서버를 실행한 뒤 아래 주소에서 API 문서를 확인할 수 있습니다.

http://localhost:8080/swagger-ui.html

### 테스트

```bash
./gradlew ktlintCheck   # 코드 스타일 검사
./gradlew test          # 테스트 실행
```

`TaekBaeWatShongServerApplicationTests`는 Spring 컨텍스트 전체를 띄우므로 MySQL과 필수 환경 변수가 있어야 합니다. 나머지 단위 테스트(채팅, WebSocket 인증, CORS, OAuth 등)는 DB 없이도 실행됩니다.

## CI/CD

- **CI**: `main`, `develop`에 푸시하거나 이 두 브랜치로 PR을 올리면 MySQL 서비스 컨테이너를 띄운 뒤 `ktlintCheck` → `test` → `bootJar` 순서로 실행합니다.
- **CD**: `develop`이나 `main`에 푸시되고 CI를 통과하면 jar를 GSMSV 서버에 SSH로 올리고 systemd 사용자 서비스로 재시작합니다. `develop`은 개발 서버, `main`은 운영 서버에 배포됩니다. 새 버전이 기동에 실패하면 직전 jar로 자동 롤백합니다.
- 각 단계의 결과는 디스코드로 알림이 갑니다.

## 문서

| 문서 | 내용 |
|---|---|
| [docs/PRODUCT.md](docs/PRODUCT.md) | 제품 명세 (사용자 앱·관리자 앱 기능, 비즈니스 규칙) |
| [docs/DOMAIN-MODEL.md](docs/DOMAIN-MODEL.md) | 도메인 모델, 택배 상태 전이 |
| [docs/IMPLEMENTATION-STATUS.md](docs/IMPLEMENTATION-STATUS.md) | 명세 대비 구현 현황 |
| [docs/CHAT-REALTIME.md](docs/CHAT-REALTIME.md) | 실시간 채팅(STOMP) 연동 가이드 |
| [AGENTS.md](AGENTS.md) | 코딩 컨벤션, 커밋·PR 규칙 |

## 팀

[VOID](https://github.com/VOID-GSM) — 광주소프트웨어마이스터고등학교
