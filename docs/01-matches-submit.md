# UML Activity Diagram (Swim Lanes) — `POST /api/v1/matches/submit`

## Короткий опис сценарію

Діаграма описує наскрізний розподілений сценарій подачі результату матчу (**Submit Match**) у системі **Valorant Tactical Hub**, охоплюючи взаємодію між п'ятьма учасниками:

1. **`Frontend SPA (Client)`** — ініціює запит за HATEOAS-лінком `_links.submit_match`, передаючи `Authorization: Bearer <token>`, валідує відповідь (`isValidMatchResult`), рендерить результат або картку помилки та після успіху виконує **HATEOAS Re-GET** (`loadRoster()` → `GET /api/v1/rosters/r-101`) для оновлення стану UI.
2. **`match-analytics-service`** — оркеструє сценарій: виконує перевірку Bearer-токена (`401`), fail-fast доменну валідацію (`400`), перевірку статусу ростеру (`GET /api/v1/rosters/{id}`), делегує розрахунок RR, переводить ростер у `ARCHIVED` **перед** записом у БД, зберігає матч у транзакції та забезпечує **Saga-компенсацію** (`POST /api/v1/rosters/{id}/unarchive`) у разі SQL-збою.
3. **`roster-service`** — перевіряє JWT через `JwtAuthenticationFilter` (`401`/`403`), повертає стан ростеру (`DRAFT` / `LOCKED` / `ARCHIVED` або `404`), виконує перехід `LOCKED → ARCHIVED` (`POST /api/v1/rosters/{id}/archive` із захистом від race condition `409 Conflict`) та відкат `ARCHIVED → DRAFT` (`POST /api/v1/rosters/{id}/unarchive`).
4. **`rank-calculator-service`** — безстановий сервіс обчислення рейтингу (`POST /internal/v1/calculate-rating`), який перевіряє обмеження `@Valid` і правило `deaths <= 24` (`400 Bad Request` при порушенні) та повертає `deltaRR` і `tierStatus`.
5. **`analytics_db (PostgreSQL)`** — виконує атомарну SQL-транзакцію вставки записів у таблиці `matches` і `match_players` (`COMMIT` або `ROLLBACK`, що запускає Saga-компенсацію).

## Візуалізація діаграми

![UML Activity Diagram — POST /api/v1/matches/submit](./01-matches-submit.png)

## Вихідний код PlantUML

```plantuml
@startuml
title UML Activity Diagram — POST /api/v1/matches/submit (Swim Lanes)

<style>
activityDiagram {
  BackgroundColor #FFFFFF
  BorderColor #334155
  FontColor #0F172A
  diamond {
    BackgroundColor #FEF9C3
    LineColor #CA8A04
  }
  .error {
    BackgroundColor #FEE2E2
    LineColor #DC2626
  }
  .warn {
    BackgroundColor #FEF3C7
    LineColor #D97706
  }
  .success {
    BackgroundColor #DCFCE7
    LineColor #16A34A
  }
}
</style>

skinparam arrowColor #475569
skinparam swimlaneBorderColor #94A3B8
skinparam swimlaneTitleFontStyle bold
skinparam roundCorner 10

|#EFF6FF|Frontend SPA (Client)|
start
:Користувач натискає **Submit Match**\n(відправка форми match-form);
:Валідувати currentRoster, числові поля\n(roundMargin, kills, deaths, assists, combatScore)\nта наявність HAL _links.submit_match;

if (Форма валідна та _links.submit_match існує?) then ([ні: невалідна форма / відсутній лінк])
  :Відобразити картку помилки\n**"Match Submission Failed"** у #match-result-card; <<error>>
  stop
else ([так: дані коректні])
  :Виконати apiFetch(resolveHalUrl(_links.submit_match.href))\n**POST /api/v1/matches/submit**\nHeader: Authorization: Bearer <token>\nBody: MatchSubmissionRequest (timeout 30s);
endif

|#F5F3FF|match-analytics-service|
if (Authorization: Bearer <token>\nприсутній і не порожній?) then ([ні: відсутній або не Bearer])
  :Повернути **401 Unauthorized**\n("Missing or invalid Bearer token"); <<error>>
  |Frontend SPA (Client)|
  :Відобразити картку помилки\n**"Match Submission Failed"** (401); <<error>>
  stop
else ([так: Bearer token передано])
  |match-analytics-service|
  :Fail-fast валідація доменних даних\n(RosterId, PlayerId, PlayerPerformance, mapName, roundMargin);
endif

|match-analytics-service|
if (Доменні дані валідні?) then ([ні: DomainException])
  :Повернути **400 Bad Request**\n(ErrorDto: INVALID_*); <<error>>
  |Frontend SPA (Client)|
  :Відобразити картку помилки\n**"Match Submission Failed"** (400); <<error>>
  stop
else ([так: дані валідні])
  |match-analytics-service|
  :Викликати RosterServiceClient.getRoster(rosterId, token)\n**GET /api/v1/rosters/{id}** (@Retryable, 3 спроби);
endif

|#ECFDF5|roster-service|
:JwtAuthenticationFilter перевіряє\nAuthorization: Bearer <token> через JwtTokenService;

if (Токен валідний і доступ дозволено?) then ([ні: 401 Unauthorized / 403 Forbidden])
  :Відхилити запит із **401 Unauthorized**\n(MISSING_TOKEN / INVALID_TOKEN) або **403 Forbidden**; <<error>>
  |match-analytics-service|
  :Обробити HttpClientResponseException:\nповернути **400 Bad Request**\n("Could not verify roster status"); <<error>>
  |Frontend SPA (Client)|
  :Відобразити картку помилки\n**"Match Submission Failed"** (400); <<error>>
  stop
else ([так: автентифіковано])
  |roster-service|
  :RosterController.getRoster(id)\nотримує ростер із БД;
endif

|roster-service|
if (Ростер знайдено в БД?) then ([ні: 404 Not Found / збій зв'язку])
  :Повернути **404 Not Found**\n(ROSTER_NOT_FOUND); <<error>>
  |match-analytics-service|
  :Обробити виняток:\nповернути **400 Bad Request**\n("Roster not found" / "Could not verify roster status"); <<error>>
  |Frontend SPA (Client)|
  :Відобразити картку помилки\n**"Match Submission Failed"** (400); <<error>>
  stop
else ([так: 200 OK])
  |roster-service|
  :Повернути **200 OK** з RosterResponse\n(status: DRAFT / LOCKED / ARCHIVED); <<success>>
endif

|match-analytics-service|
if (Статус ростеру == ARCHIVED?) then ([так: status == ARCHIVED])
  :Повернути **409 Conflict**\n("Match already submitted for roster"); <<warn>>
  |Frontend SPA (Client)|
  :Обробити res.status === 409:\nвідобразити жовту картку\n**"Match Already Submitted"**; <<warn>>
  stop
else ([ні: не ARCHIVED])
  |match-analytics-service|
  :Перевірити, чи статус ростеру == LOCKED;
endif

|match-analytics-service|
if (Статус ростеру == LOCKED?) then ([ні: DRAFT або інший статус])
  :Повернути **400 Bad Request**\n("Roster must be LOCKED before match submission"); <<error>>
  |Frontend SPA (Client)|
  :Відобразити картку помилки\n**"Match Submission Failed"** (400); <<error>>
  stop
else ([так: status == LOCKED])
  |match-analytics-service|
  :Викликати RankCalculatorClient.calculateRating(...)\n**POST /internal/v1/calculate-rating** (@Retryable, 3 спроби);
endif

|#FFF7ED|rank-calculator-service|
:RankController.calculateRating перевіряє @Valid\n(roundMargin 1..13, kills/deaths/assists 0..100,\ncombatScore 0..1000) та deaths <= 24;

if (Статистика матчу валідна?) then ([ні: порушено межі або deaths > 24])
  :Повернути **400 Bad Request**\n(IMPOSSIBLE_MATCH_STATS / помилка валідації); <<error>>
  |match-analytics-service|
  :Прокинути помилку розрахунку рейтингу клієнту; <<error>>
  |Frontend SPA (Client)|
  :Відобразити картку помилки\n**"Match Submission Failed"**; <<error>>
  stop
else ([так: метрики коректні])
  |rank-calculator-service|
  :Обчислити deltaRR та tierStatus\n(PROMOTED / MAINTAINED / DEMOTED)\nчерез RatingPolicy.defaultCompetitivePolicy;
  :Повернути **200 OK** з RankCalculationResponse; <<success>>
endif

|match-analytics-service|
:Створити доменну сутність Match.record(...)\nта архівувати ростер ПЕРЕД записом у БД:\n**POST /api/v1/rosters/{id}/archive** (@Retryable, 3 спроби);

|roster-service|
:RosterController.archive перевіряє токен\nта викликає roster.archive();

if (Ростер уже ARCHIVED?) then ([так: 409 Conflict — race condition])
  :Повернути **409 Conflict**\n(ROSTER_ALREADY_ARCHIVED); <<warn>>
  |match-analytics-service|
  :Перехопити 409 і повернути **409 Conflict**\n("Match already submitted for roster"); <<warn>>
  |Frontend SPA (Client)|
  :Обробити res.status === 409:\nвідобразити жовту картку\n**"Match Already Submitted"**; <<warn>>
  stop
else ([ні: перевірка інших помилок])
  |roster-service|
  :Спроба зберегти статус ARCHIVED у rosters_db;
endif

|roster-service|
if (Виникла інша помилка архівування\n400 / 401 / 403 / 500 / мережа?) then ([так: помилка архівування])
  :Повернути відповідний HTTP-статус помилки; <<error>>
  |match-analytics-service|
  :Повернути **400 Bad Request**\n("Failed to archive roster"); <<error>>
  |Frontend SPA (Client)|
  :Відобразити картку помилки\n**"Match Submission Failed"** (400); <<error>>
  stop
else ([ні: 204 No Content])
  |roster-service|
  :Підтвердити архівування (**204 No Content**); <<success>>
endif

|match-analytics-service|
:Розпочати локальну транзакцію БД\nJdbiMatchRepository.save(match) -> jdbi.useTransaction(...);

|#F1F5F9|analytics_db (PostgreSQL)|
:BEGIN TRANSACTION;
:INSERT INTO matches (id, roster_id, map_name, result, round_margin);
:INSERT INTO match_players (id, match_id, player_id, kills, deaths, assists, combat_score, delta_rr, tier_status);

if (SQL-транзакція успішна?) then ([ні: SQL-помилка / ROLLBACK])
  :ROLLBACK TRANSACTION\nта згенерувати SQL-виняток; <<error>>
  |match-analytics-service|
  :**Saga-компенсація:**\nвикликати RosterServiceClient.unarchiveRoster(rosterId, token)\n**POST /api/v1/rosters/{id}/unarchive**; <<warn>>
  |roster-service|
  :RosterController.unarchive виконує roster.unarchive()\n(ARCHIVED -> DRAFT) і повертає **204 No Content**; <<warn>>
  |match-analytics-service|
  :Залогувати результат компенсації та повернути\n**500 Internal Server Error** ("Failed to persist match"); <<error>>
  |Frontend SPA (Client)|
  :Відобразити картку помилки\n**"Match Submission Failed"** (500); <<error>>
  stop
else ([так: COMMIT])
  |analytics_db (PostgreSQL)|
  :COMMIT TRANSACTION; <<success>>
endif

|match-analytics-service|
:Повернути **200 OK** із\nMatchSubmissionResponse(matchId, deltaRR, tierStatus); <<success>>

|Frontend SPA (Client)|
:Перевірити res.ok && isValidMatchResult(data)\nта викликати renderMatchResult(data) (deltaRR, tierStatus); <<success>>
:Оновити стан ростеру через **HATEOAS Re-GET**:\nloadRoster() -> **GET /api/v1/rosters/r-101**\n(X-Player-Id, Authorization: Bearer <token>);

|roster-service|
:Повернути **200 OK** з оновленим RosterResponseDto\n(status: ARCHIVED, нові _links без submit_match); <<success>>

|Frontend SPA (Client)|
:renderRosterUI(currentRoster) — відобразити статус\nARCHIVED та приховати форму подачі матчу; <<success>>
stop
@enduml
```
