# ADR 0002: Хмарна архітектура розгортання (Cloud Run + Neon + Firebase) та двоетапний деплой

**Статус:** `Accepted`  
**Дата:** 2026-12-11  
**Автор:** Мех Антон Михайлович (mekh.anton1123@vu.cdu.edu.ua)  
**Область:** `roster-service`, `match-analytics-service`, `rank-calculator-service`, `frontend`, Cloud Run / Neon / Firebase  

---

## Context

Система **Valorant Tactical Hub** складається з трьох Micronaut-мікросервісів (`roster-service`, `match-analytics-service`, `rank-calculator-service`), двох PostgreSQL-схем (`roster_db`, `analytics_db`) та Vite SPA-фронтенду. Необхідно розгорнути проєкт у хмарі в межах безкоштовного тарифу (free tier), зберегти ізоляцію даних мікросервісів і вирішити взаємну залежність URL між `roster-service` (емітує HATEOAS-посилання `_links.submit_match` на `match-analytics-service`) та `match-analytics-service` (звертається по HTTP до `roster-service` і `rank-calculator-service`).

## Decision

1. **Обчислювальний шар — Google Cloud Run (`europe-west3`):**
   - Усі 3 мікросервіси розгортаються як serverless-контейнери з `--min-instances=0`, `--max-instances=3`, `--memory=512Mi`, `--cpu-boost` (scale-to-zero для мінімальної вартості простою).
   - Контейнерні образи збираються без Dockerfile за допомогою **Gradle Jib** (з фіксацією платформи `linux/amd64` та `VTH_ENVIRONMENT=cloud`) і публікуються в **Google Artifact Registry** (`cnu-repo`).
2. **Дані — Neon PostgreSQL за патерном Database per Service:**
   - `roster-service` підключається до `roster_db` (`ROSTER_JDBC_DATABASE_URL`), `match-analytics-service` — до `analytics_db` (`ANALYTICS_JDBC_DATABASE_URL`), а `rank-calculator-service` залишається повністю stateless без БД.
   - Усі секрети та URL задаються через локальний gitignored `.env.cloud` і передаються як змінні середовища Cloud Run.
3. **Фронтенд — Firebase Hosting:**
   - Vite збирається у режимі `--mode cloud` з інжекцією актуальних Cloud Run URL (`VITE_ROSTER_SERVICE_URL`, `VITE_ANALYTICS_SERVICE_URL`) на етапі білду в `Makefile`.
4. **Двоетапний деплой (Phase 1 / Phase 2 Wiring) для розриву циклічної залежності URL:**
   - **Phase 1:** розгортаються `rank-calculator-service` → `roster-service` (без `ANALYTICS_SERVICE_URL`; поки змінна порожня, `RosterController` коректно не емітує `_links.submit_match`) → `match-analytics-service` (отримує реальні `ROSTER_SERVICE_URL` та `RANK_CALCULATOR_URL`).
   - **Phase 2 Wiring:** `gcloud run services update roster-service --update-env-vars="ANALYTICS_SERVICE_URL=..."` підставляє фінальний URL `match-analytics-service`, після чого `roster-service` починає видавати абсолютне `_links.submit_match`.

## Alternatives Considered

1. **Самостійний Kubernetes (GKE) або VM із Docker Compose:**
   - *Відхилено:* платний простій, високі витрати на адміністрування (TLS, ingress, оновлення ОС) і надлишкова складність для навчальної мікросервісної архітектури.
2. **Спільна монолітна БД для всіх сервісів:**
   - *Відхилено:* порушує принцип автономності мікросервісів (Database per Service) і створює жорстке зв'язування схем.
3. **Хардкод URL або окремий API Gateway перед Cloud Run:**
   - *Відхилено:* хардкод ламає переносимість між студентськими GCP-проєктами, а додатковий API Gateway ускладнює інфраструктуру там, де HATEOAS уже вирішує крос-сервісну навігацію.

## Consequences

- **Плюси:**
  - $0 витрат у простої завдяки `min-instances=0` у Cloud Run та serverless Neon.
  - Повна автоматизація збірки й деплою через `Makefile` + Gradle Jib без ручного написання Dockerfile.
  - Відсутність захардкоджених `localhost` URL у хмарному середовищі.
- **Мінуси / Компроміси:**
  - Холодний старт (~4–6 с після ~15 хв неактивності), який компенсується `--cpu-boost`, `@Retryable` на клієнтах у `match-analytics-service`, `read-timeout: 25s` та `apiFetch` із таймаутом 30 с на фронтенді.
  - Двоетапний деплой потребує чіткого порядку кроків (інкапсульовано в `make deploy-cloud`).
