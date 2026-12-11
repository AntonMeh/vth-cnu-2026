# ADR 0003: Глибокі Health-перевірки з БД (`200 OK` / `503 Service Unavailable`)

**Статус:** `Accepted`  
**Дата:** 2026-12-11  
**Автор:** Мех Антон Михайлович (mekh.anton1123@vu.cdu.edu.ua)  
**Область:** `roster-service`, `match-analytics-service`, `rank-calculator-service`, Observability  

---

## Context

Початкова реалізація `GET /api/v1/health` у всіх трьох сервісах повертала статичне `200 OK` (`{"status": "UP", "service": "..."}`). Така поверхнева liveness-перевірка не виявляє ситуацій, коли контейнер JVM живий, але підключення до PostgreSQL (Neon або локальний Docker) втрачено, вичерпано пул HikariCP чи невірні креденшали БД. У результаті Cloud Run probes і моніторинг продовжують вважати неробочий інстанс здоровим і спрямовувати на нього трафік.

Водночас у `roster-service` усі маршрути `/api/v1/**` захищені `JwtAuthenticationFilter`, а `rank-calculator-service` є stateless-сервісом і взагалі не має бази даних.

## Decision

1. **Глибока перевірка БД у `roster-service` та `match-analytics-service`:**
   - `HealthController` ін'єктує наявний `javax.sql.DataSource` (HikariCP) і виконує легковаговий запит `SELECT 1` у блокуючому пулі (`@ExecuteOn(TaskExecutors.BLOCKING)`), не блокуючи Netty event-loop.
   - Якщо БД доступна — повертається **`200 OK`** із тілом `{"status": "UP", "service": "<service-name>", "database": "UP"}`.
   - Якщо БД недоступна або виникає SQL/connection-помилка — логується короткий `WARN` без чутливих даних і повертається **`503 Service Unavailable`** із тілом `{"status": "DOWN", "service": "<service-name>", "database": "DOWN"}` (жодних stack trace, JDBC URL чи паролів у HTTP-відповіді).
2. **Збереження stateless-перевірки в `rank-calculator-service`:**
   - `rank-calculator-service` не має `DataSource`, тому його `GET /api/v1/health` залишається без БД-перевірки та повертає `200 OK` із `{"status": "UP", "service": "rank-calculator-service"}`.
3. **Публічний доступ без JWT у `roster-service`:**
   - `JwtAuthenticationFilter` явно пропускає `/api/v1/health` без заголовка `Authorization`, щоб зовнішні health probes (Cloud Run, балансувальники, моніторинг) могли опитувати ендпоінт без токенів.
4. **Автоматизоване тестування обох станів (`200` і `503`):**
   - Інтеграційні тести (`RosterControllerTest`, `MatchControllerTest`) перевіряють `200 OK` і `"database": "UP"` проти реального PostgreSQL Testcontainer.
   - Модульні тести (`HealthControllerTest` у `roster-service` та `match-analytics-service`) перевіряють повернення `503 Service Unavailable`, `"status": "DOWN"`, `"database": "DOWN"` при імітації збою `DataSource`.

## Alternatives Considered

1. **Залишити статичне `200 OK` без перевірки БД:**
   - *Відхилено:* не дозволяє виявити деградацію або недоступність PostgreSQL через `/api/v1/health`.
2. **Підключити `micronaut-management` із повним набором actuator-ендпоінтів:**
   - *Відхилено:* додає зайві залежності та конфігурацію, а також потенційно відкриває службову метаінформацію; кастомний `HealthController` із `SELECT 1` дає точний контроль над JSON-контрактом і безпекою відповіді.
3. **Виконувати важкі бізнес-запити до таблиць (`COUNT(*)`) у health-чеку:**
   - *Відхилено:* створює зайве навантаження на БД при частих пробах; `SELECT 1` мінімальний і перевіряє саме життєздатність з'єднання та пулу HikariCP.

## Consequences

- **Плюси:**
  - Cloud Run та засоби моніторингу отримують реальний сигнал про стан БД (`200` vs `503`).
  - Відсутній витік секретів або stack trace у відповідях при збої БД.
  - Нуль нових зовнішніх бібліотек — використано стандартний `javax.sql.DataSource`.
- **Мінуси / Компроміси:**
  - Кожен виклик `GET /api/v1/health` у сервісах із БД бере з'єднання з пулу HikariCP та виконує `SELECT 1` (додає кілька мілісекунд і може пробуджувати призупинений Neon compute).
