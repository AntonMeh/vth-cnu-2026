# ADR 0001: HATEOAS-керування передачею капітанства та Re-GET синхронізація

**Статус:** `Accepted`  
**Дата:** 2026-12-11  
**Автор:** Мех Антон Михайлович (mekh.anton1123@vu.cdu.edu.ua)  
**Область:** `roster-service`, `frontend` (HATEOAS / Pure View)  

---

## Context

У `roster-service` передавати права капітана (`PUT /api/v1/rosters/{id}/captain`) дозволено лише поточному капітану ростеру й лише в статусі `DRAFT`, а цільовий гравець має бути активним учасником ростеру та відрізнятися від поточного капітана.

На фронтенді (`frontend/src/main.js`) потрібно реалізувати UI-дію «Make Captain» так, щоб клієнт залишався **Pure View** (без дублювання бізнес-правил перевірки ролей і переходів станів) і миттєво відображав новий розподіл прав після зміни капітана.

## Decision

1. **Сервер як єдине джерело істини через HAL `_links`:**
   - `RosterController.toHalResponse(...)` додає посилання `_links.transfer_captain` (`href: "/api/v1/rosters/{id}/captain"`, `method: "PUT"`) лише тоді, коли `roster.getStatus() == RosterStatus.DRAFT` і `roster.isCaptain(viewerId)` дорівнює `true`.
   - `renderRosterUI(roster)` у `frontend/src/main.js` рендерить кнопку `Make Captain` **виключно** за наявності `roster._links?.transfer_captain` і лише на картках учасників із `member.playerId !== roster.captainId`. На картці капітана відображається бейдж `CAPTAIN`.
2. **Виконання дії за серверним лінком:**
   - `transferCaptain(...)` викликає `apiFetch(resolveHalUrl(link.href))` із методом `PUT`, заголовками `Authorization: Bearer <token>` і `X-Player-Id` та JSON-тілом `{"newCaptainId": "<playerId>"}`, блокуючи кнопку (`disabled`) на час запиту.
3. **Re-GET синхронізація після мутації:**
   - Після успішної відповіді (`200 OK` або `204 No Content`) фронтенд викликає `await loadRoster()` (`GET /api/v1/rosters/{id}`). Сервер повертає актуальний `captainId` і переобчислений `_links`, тому бейдж `CAPTAIN` переміщується до нового капітана, а капітанські дії (`transfer_captain`, `lock_in`) автоматично зникають у попереднього капітана.
4. **Безпечна обробка помилок:**
   - Для `400 Bad Request`, `403 Forbidden`, `409 Conflict` клієнт парсить `ErrorDto` (`code`, `message`) і показує зрозумілий банер у `#captain-status` без падіння сторінки.

## Alternatives Considered

1. **Клієнтська перевірка прав (`roster.status === 'DRAFT' && roster.captainId === CURRENT_USER_ID`) і захардкоджений URL:**
   - *Відхилено:* дублює бізнес-правила домену на фронтенді, порушує принцип HATEOAS (Richardson Maturity Model Level 3) і призводить до розсинхронізації при зміні рольової моделі або URL на бекенді.
2. **Оптимістичне оновлення локального стану `currentRoster` без Re-GET:**
   - *Відхилено:* клієнту довелося б самостійно вгадувати, які саме `_links` (`lock_in`, `transfer_captain`, `remove_agent_*`) мають залишитися чи зникнути після передачі прав.

## Consequences

- **Плюси:**
  - Фронтенд не містить бізнес-логіки та жорстко прописаних маршрутів мутацій.
  - Автоматична узгодженість UI з доменом `Roster` після будь-якої зміни прав.
  - Просте тестування контракту `_links → DOM` через Vitest (`frontend/src/main.test.js`).
- **Мінуси / Компроміси:**
  - Додатковий HTTP-запит (1 RTT на `loadRoster()`) після успішної передачі капітанства.
  - Фронтенд залежить від коректної генерації `_links` на бекенді (покрито інтеграційними тестами `RosterControllerTest`).
