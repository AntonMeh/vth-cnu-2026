# ADR-04: Об'єднання `rank-calculator-service` із `match-analytics-service`

**Статус:** `Proposed`  
**Дата:** 2026-12-11  
**Автор:** Мех Антон Михайлович (mekh.anton1123@vu.cdu.edu.ua)  
**Контекст завдання:** Лабораторна робота №2, завдання 2.2 (аналіз декомпозиції сервісів — Варіант Б: злиття)  
**Область:** `match-analytics-service`, `rank-calculator-service`, `roster-service`, Google Cloud Run deployment  

---

## 1. Контекст (Context)

У поточній реалізації **Valorant Tactical Hub (VTH)** (`ua.cdu.edu.fotius.fspm.valorant`) розгорнуто як три окремі Micronaut-мікросервіси в **Google Cloud Run** (регіон `europe-west3`, `--min-instances=0`, `--max-instances=3`, `--cpu-boost`), дві ізольовані бази **Neon PostgreSQL** за патерном *Database per Service* та фронтенд SPA на **Firebase Hosting**:

1. **`roster-service`** (порт `8080`, БД `roster_db`) — життєвий цикл ростеру (`DRAFT` → `LOCKED` → `ARCHIVED`), JWT-автентифікація (`JwtAuthenticationFilter`), HATEOAS `_links`.
2. **`match-analytics-service`** (порт `8081`, БД `analytics_db`) — прийом результатів матчів (`POST /api/v1/matches/submit`), історія ігор гравця (`GET /api/v1/matches/history/{playerId}`) та оркестрація збереження матчу в `MatchApplicationService`.
3. **`rank-calculator-service`** (порт `8082`, **без БД**) — повністю stateless-сервіс, що містить єдиний бізнес-ендпоінт `POST /internal/v1/calculate-rating` у `RankController` (`ua.cdu.edu.fotius.fspm.valorant.rank.infrastructure.rest.RankController`) та функціональний інтерфейс `RatingPolicy` (`ua.cdu.edu.fotius.fspm.valorant.rank.domain.RatingPolicy`).

### Виявлене вузьке місце

У сценарії `POST /api/v1/matches/submit` (`MatchApplicationService.submitMatch()`) сервіс `match-analytics-service` виконує синхронний HTTP-виклик до `rank-calculator-service` через `RankCalculatorClient`:

- **Контракт виклику:** `POST /internal/v1/calculate-rating` із DTO `RankCalculationRequest(isWin, roundMargin, kills, deaths, assists, combatScore, isAfk)` та відповіддю `RankCalculationResponse(deltaRR, tierStatus)`.
- **Фактична логіка `RatingPolicy.defaultCompetitivePolicy(...)`:** детермінована формула в пам'яті з кількох арифметичних операцій (`baseRR = ±(10 + marginBonus)`, `performanceBonus = 5` при `combatScore >= 300 || kd > 2.0`, `afkPenalty = -10`, класифікація `PROMOTED` / `DEMOTED` / `MAINTAINED`).
- **Обв'язка надійності:** через мережеву межу `RankCalculatorClient` змушений мати `@Retryable(attempts = "3", delay = "1s", multiplier = "2.0")`, а виклик вбудований у загальний потік оркестрації `submitMatch()` поруч із перевіркою статусу `LOCKED`, архівацією ростеру та Saga-компенсацією (`unarchiveRoster`) при збої збереження в `analytics_db`.

Виокремлення цієї формули в окремий мікросервіс створює класичний антипатерн **«наносервіс» (Nanoservice)**:
- зайвий синхронний мережевий стрибок (HTTP + JSON-серіалізація/десеріалізація) на критичному шляху збереження матчу;
- ризик **каскадного холодного старту (Cold Start)** третього JVM-контейнера в Cloud Run при `--min-instances=0`, що додає секунди до latency й наближає запит до таймауту фронтенду (`30s`);
- додаткову точку часткової відмови, яка потребує retry-механіки та ускладнює діагностику збоїв у розподіленому потоці.

---

## 2. Рішення (Decision)

Запропоновано **Варіант Б — об'єднати `rank-calculator-service` із `match-analytics-service`**, перейшовши від трисервісної до **двосервісної архітектури**:

1. **Перенесення доменної логіки всередину `match-analytics-service`:**
   - Перенести `RatingPolicy` (із формулою розрахунку `DeltaRR` та перевіркою `deaths <= 24`) у виділений ізольований доменний пакет усередині `match-analytics-service` (наприклад, `ua.cdu.edu.fotius.fspm.valorant.analytics.domain.ranking`) за чітким інтерфейсом `RatingCalculator` / `RatingPolicy`.
   - Зареєструвати реалізацію як `@Singleton`-бін (`jakarta.inject.Singleton`) із конфігурованими коефіцієнтами в `application.yml` та ін'єктувати її в `MatchApplicationService` замість `RankCalculatorClient`. Така інкапсуляція за портом/інтерфейсом гарантує легке зворотне виділення в окремий сервіс у майбутньому без змін у бізнес-оркестрації.

2. **Зміна контрактів взаємодії:**
   - **Внутрішній HTTP-контракт видаляється:** ендпоінт `POST /internal/v1/calculate-rating`, `RankController`, `RankCalculatorClient` та змінна середовища `RANK_CALCULATOR_URL` (`rank.calculator.url`) виводяться з експлуатації. Розрахунок `DeltaRR` стає звичайним in-process викликом.
   - **Зовнішній контракт залишається без змін:** `POST /api/v1/matches/submit`, формат JSON-запиту/відповіді (`matchId`, `deltaRR`, `tierStatus`) та взаємодія з Frontend SPA і `roster-service` зберігаються на 100%.

3. **Зберігання даних і транзакційність:**
   - Оскільки `rank-calculator-service` був повністю stateless і не мав власної БД, схема **`analytics_db`** залишається єдиним сховищем для `match-analytics-service`, а міграції Flyway не потребують змін.
   - Розрахунок `DeltaRR`, створення агрегату `Match` і запис у `analytics_db` виконуються в межах одного процесу без ризику мережевої часткової відмови між розрахунком рейтингу та збереженням матчу.
   - **`roster-service` (`roster_db`) залишається окремим мікросервісом** зі своєю БД та життєвим циклом.

### Схема архітектури «До (3 сервіси)» та «Після (2 сервіси)»

```mermaid
flowchart LR
    subgraph Before["До: 3 сервіси (поточна архітектура)"]
        direction LR
        FE1["Frontend SPA"] -->|"POST /api/v1/matches/submit"| MA1["match-analytics-service"]
        FE1 -->|"GET / PUT /api/v1/rosters"| RS1["roster-service"]
        MA1 -->|"HTTP: get / archive / unarchive"| RS1
        MA1 -->|"POST /internal/v1/calculate-rating (Retry + Cold Start)"| RC1["rank-calculator-service (stateless)"]
        RS1 --> DBR1[("roster_db")]
        MA1 --> DBA1[("analytics_db")]
    end

    subgraph After["Після: 2 сервіси (запропоноване злиття)"]
        direction LR
        FE2["Frontend SPA"] -->|"POST /api/v1/matches/submit"| MA2["match-analytics-service + RatingCalculator"]
        FE2 -->|"GET / PUT /api/v1/rosters"| RS2["roster-service"]
        MA2 -->|"HTTP: get / archive / unarchive"| RS2
        RS2 --> DBR2[("roster_db")]
        MA2 --> DBA2[("analytics_db")]
    end
```

---

## 3. Архітектурний аналіз за 4 критеріями

| Критерій | Поточний стан (3 сервіси) | Після злиття (2 сервіси) | Висновок |
| :--- | :--- | :--- | :--- |
| **1. DDD Bounded Contexts і Volatility** | Штучно розірваний один контекст; синхронні зміни DTO в обох сервісах | Єдиний контекст *Match Analytics & Rating*; незалежний *Roster Management* | Зменшення зв'язності між релізами |
| **2. Scale Cube (X / Y / Z)** | Надмірна гранулярність по осі Y для мікросекундної формули | Коректний поділ по осі Y (2 сервіси), вільне клонування по осі X, Z незмінна | Оптимальна гранулярність |
| **3. Мережа, відмовостійкість, Cold Start** | 3 синхронні HTTP-виклики, `@Retryable`, каскадний 3-й cold start у Cloud Run | 2 синхронні HTTP-виклики (лише до `roster-service`), 0 мережевих збоїв рейтингу | Нижча latency і вища надійність |
| **4. Когнітивне навантаження та Ops** | 3 сервіси, 3 Jib-образи, 3 health-ендпоінти, 3 конфіги Cloud Run | 2 сервіси, 2 Jib-образи, простіший `Makefile` і локальний запуск | Мінус ~33% операційних витрат |

### 3.1. DDD Bounded Contexts та темп змін (Volatility)
- **Відсутність самостійного контексту:** `rank-calculator-service` не має власних агрегатів, життєвого циклу даних чи персистентності — він оперує тими самими поняттями єдиної мови (*Ubiquitous Language*), що й `match-analytics-service` (`Match`, `roundMargin`, `kills/deaths/assists`, `combatScore`, `isAfk`, `DeltaRR`, `tierStatus`).
- **Спільний темп змін (Lock-step Volatility):** єдиним споживачем сервісу є `match-analytics-service`. Будь-яке розширення моделі матчу (наприклад, додавання показника перших вбивств чи карти до формули рейтингу) змушує одночасно змінювати `SubmitMatchCommand`, `RankCalculatorClient.RankCalculationRequest`, `RankController.RankCalculationRequest` та `RatingPolicy.MatchStats` і синхронно релізити два сервіси. Це типова ознака *розподіленого моноліту*.

### 3.2. Модель масштабованості Scale Cube (осі X, Y, Z)
- **Вісь X (горизонтальне клонування):** об'єднаний `match-analytics-service` так само горизонтально масштабується в Google Cloud Run через `--max-instances=3`. Обчислення `RatingPolicy` виконується за мікросекунди CPU і не створює жодного обчислювального вузького місця, яке вимагало б окремого пулу інстансів.
- **Вісь Y (функціональний поділ):** ми свідомо зменшуємо надмірну гранулярність по осі Y (з 3 сервісів до 2), але зберігаємо правильний функціональний поділ між двома справжніми контекстами — `roster-service` (оперативне керування складами) та `match-analytics-service` (обробка, оцінка та зберігання матчів).
- **Вісь Z (партиціонування / шардинг даних):** вісь Z не зачіпається, оскільки `rank-calculator-service` був stateless і не володів даними. При майбутньому зростанні обсягу матчів шардинг `analytics_db` за `player_id` або `match_id` виконується незалежно від інкапсульованого `RatingCalculator`.

### 3.3. Мережеві витрати, відмовостійкість та холодний старт
- **Мінус 1 синхронний HTTP-хоп:** у сценарії `POST /api/v1/matches/submit` кількість міжсервісних викликів скорочується з 3 до 2 (залишаються лише перевірка й архівація ростеру в `roster-service`), зникають накладні витрати на HTTP-з'єднання та JSON-серіалізацію DTO рейтингу.
- **Усунення каскадного Cold Start:** при політиці `min-instances=0` у Cloud Run зникає сценарій, коли пробуджений `match-analytics-service` змушений додатково чекати ~4–6 секунд на старт контейнера `rank-calculator-service`.
- **Спрощення відмовостійкості:** зникає цілий клас часткових мережевих збоїв (HTTP 502/503 при пробудженні, read-timeout, вичерпання 3 спроб `@Retryable` у `RankCalculatorClient`) перед кроком архівації ростеру та запису в `analytics_db`.

### 3.4. Когнітивне навантаження та операційна складність
- **Менше артефактів інфраструктури:** кількість мікросервісів, контейнерних образів Gradle Jib у Google Artifact Registry (`cnu-repo`), сервісів Cloud Run, health-ендпоінтів і кроків у `Makefile` (Phase 1 деплою) зменшується на третину — із 3 до 2.
- **Простіший локальний цикл розробки:** менше процесів у локальному запуску, немає потреби синхронізувати дві копії DTO (`RankCalculationRequest` / `RankCalculationResponse`), а тестування формули рейтингу зводиться до швидких Plain-Java unit-тестів без підняття HTTP-клієнта чи мок-сервера.
- **Бази даних без змін:** у Neon PostgreSQL і надалі залишаються 2 ізольовані БД (`roster_db`, `analytics_db`).

---

## 4. Розглянуті альтернативи (Alternatives Considered)

1. **Залишити поточний поділ на 3 сервіси (Status Quo):**
   - *Відхилено:* зберігає антипатерн наносервісу, зайвий мережевий хоп, `@Retryable`-обв'язку та ризик третього cold start у Cloud Run без реальної потреби в незалежному масштабуванні простої формули.
2. **Виділити новий сервіс `leaderboard-service` (Варіант А — розбиття):**
   - *Відхилено на поточному етапі:* у VTH ще немає високого читацького навантаження на глобальні таблиці лідерів або CQRS-проєкцій, які виправдовували б появу 4-го контейнера, окремої БД/кешу та асинхронної реплікації даних матчів. За принципом YAGNI доцільно спочатку усунути надмірну фрагментацію, а не посилювати її.

---

## 5. Наслідки (Trade-offs)

### Переваги (`+`)
- **Нижча latency:** усунення 1 синхронного HTTP-виклику та JSON-серіалізації на кожному `POST /api/v1/matches/submit`.
- **Відсутність каскадного cold start:** на один JVM-контейнер менше в Cloud Run при `min-instances=0`.
- **Простіша обробка помилок:** розрахунок `DeltaRR` виконується в пам'яті процесу без мережевих таймаутів, `@Retryable` та проміжних помилок інтеграції.
- **Менше ресурсів і витрат на деплой/підтримку:** на третину менше Jib-образів, Cloud Run конфігурацій, змінних середовища (`RANK_CALCULATOR_URL` більше не потрібен) і дублювання DTO.
- **Збереження чистоти Hexagonal Architecture:** ізоляція формули за інтерфейсом `RatingCalculator` / `RatingPolicy` зберігає тестованість і низьку зв'язність усередині `match-analytics-service`.

### Компроміси та мінуси (`-`)
- **Неможливість незалежного масштабування рейтингу:** якщо формула перетвориться на важкі CPU/ML-обчислення, її не можна буде масштабувати окремо від прийому матчів без зворотного виділення.
- **Прив'язка до стеку Java/JVM:** модуль рейтингу ділить рантайм із `match-analytics-service` (не можна переписати його на Python/Go без повторного винесення в окремий сервіс).
- **Спільний цикл деплою:** зміна логіки розрахунку рейтингу вимагає перезбірки й редеплою всього `match-analytics-service` (частково пом'якшується винесенням числових ваг у `application.yml`).
- **Потреба у повторному виділенні при зростанні системи:** поява нових споживачів рейтингу вимагатиме рефакторингу модуля назад у сервіс (спрощено завдяки інтерфейсу `RatingCalculator`).

---

## 6. Умови перегляду рішення (Revisit Triggers)

Повернення до окремого `rank-calculator-service` буде архітектурно виправданим за виконання хоча б одного з трьох критеріїв:

1. **Поява 2+ незалежних споживачів рейтингу:** розрахунок `DeltaRR` / MMR знадобиться іншим сервісам системи (наприклад, `tournament-service`, `leaderboard-service`) або зовнішнім клієнтам напряму.
2. **Перехід на важкі CPU/GPU або Python ML-моделі:** проста формула заміниться ресурсомісткою моделлю машинного навчання (наприклад, Glicko-2 / TrueSkill / ML-предиктор), що потребуватиме окремого технологічного стеку та незалежного масштабування по осі X.
3. **Поява окремої команди рейтингової системи:** за балансування рангів відповідатиме автономна команда з власним графіком релізів та/або власною БД історії сезонів і рангів.
