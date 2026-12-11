# Architecture Decision Records (ADR) — Valorant Tactical Hub

Цей каталог містить архітектурні рішення (ADR), прийняті під час розробки та хмарного розгортання мікросервісів **Valorant Tactical Hub** (`ua.cdu.edu.fotius.fspm.valorant`).

**Автор:** Мех Антон Михайлович (mekh.anton1123@vu.cdu.edu.ua)

## Індекс ADR

| № | Назва | Статус | Дата |
| :--- | :--- | :--- | :--- |
| [0001](./0001-hateoas-captain-transfer.md) | HATEOAS-керування передачею капітанства та Re-GET синхронізація | `Accepted` | 2026-12-11 |
| [0002](./0002-cloud-deployment-architecture.md) | Хмарна архітектура розгортання (Cloud Run + Neon + Firebase) та двоетапний деплой | `Accepted` | 2026-12-11 |
| [0003](./0003-deep-health-checks-with-db.md) | Глибокі Health-перевірки з БД (`200 OK` / `503 Service Unavailable`) | `Accepted` | 2026-12-11 |

## Пов'язана документація проєкту

- [ADR 000 — Початковий дизайн GCP-деплою](../00-gcp-deploy-design.md)
- [ADR 001 — Frontend Architecture: HATEOAS/HAL-Driven SPA](../01-frontend-architecture.md)
- [ADR 002 — Cloud Deployment Architecture](../02-cloud-architecture.md)
- [UML Activity Diagram — `POST /api/v1/matches/submit`](../01-matches-submit.md)
