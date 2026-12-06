# Multi-tenant SaaS Starter — Technical Task Breakdown

## Epic Overview

> Migration baseline: see [`backend/db/BASELINE.md`](backend/db/BASELINE.md) — tenant and global Flyway series squashed to `V1__baseline.sql` in Phase 86 (Epic 605); post-squash tenant migrations `V2`–`V11` and global `V2`–`V3` have landed (Phase 88 closure C.6; Phase 89 closure C.3: tenant V10 632B, V11 634C, global V3 633A); next free tenant **V12**, global **V4** [**corrected 2026-11-13 (Phase 90 644B):** tenant `V12`–`V15` and global `V4`–`V6` have since landed (G89 fix batches after the Phase 89 closure; the last ones in #1757). Next free: tenant **V16**, global **V7**. Phase 90 added none] [**corrected 2026-11-20 (Phase 92 652F):** tenant `V16`–`V29` and global `V7` have since landed (Phase 92 closure C.4). Next free: tenant **V30**, global **V8**]. Pre-squash history: tag `horizontal-platform-final`.

| Epic | Name | Scope | Deps | Effort | Slices   | Status                                                                                                                             |
|------|------|-------|------|--------|----------|------------------------------------------------------------------------------------------------------------------------------------|
| **Phase 1 — Core Platform** | | | | | | See [tasks/phase1-core-platform.md](tasks/phase1-core-platform.md)                                                                 |
| 1 | Scaffolding & Local Dev | Both | — | M | —        | **Done**                                                                                                                           |
| 2 | Auth & Clerk Integration | Frontend | 1 | M | —        | **Done**                                                                                                                           |
| 3 | Organization Management | Frontend | 2 | S | —        | **Done**                                                                                                                           |
| 4 | Webhook Infrastructure | Frontend | 1, 2 | M | 4A, 4B   | **Done**                                                                                                                           |
| 5 | Tenant Provisioning | Backend | 1, 6 | L | 5A, 5B, 5C | **Done**                                                                                                                           |
| 6 | Multitenancy Backend | Backend | 1 | L | —        | **Done**                                                                                                                           |
| 7 | Core API — Projects | Backend | 6 | M | 7A, 7B   | **Done**                                                                                                                           |
| 8 | Core API — Documents | Backend | 7, 9 | M | 8A, 8B   | **Done**                                                                                                                           |
| 9 | S3 Integration | Backend | 1 | S | —        | **Done**                                                                                                                           |
| 10 | Dashboard & Projects UI | Frontend | 3, 7 | M | 10A, 10B, 10C | **Done**                                                                                                                           |
| 11 | Documents UI | Frontend | 10, 8 | M | 11A, 11B | **Done**                                                                                                                           |
| 12 | Team Management UI | Frontend | 3 | S | —        | **Done**                                                                                                                           |
| 13 | Containerization | Both | 1 | S | —        | **Done**                                                                                                                           |
| 14 | AWS Infrastructure | Infra | 13 | XL | 14A–14D  | **Done**                                                                                                                           |
| 15 | Deployment Pipeline | Infra | 13, 14 | L | 15A, 15B | **Done**                                                                                                                           |
| 16 | Testing & Quality | Both | 7, 8, 10, 11 | L | 16A–16C  |                                                                                                                                    |
| 17 | Members Table + Webhook Sync | Both | 4, 5 | M | 17A, 17B | **Done**                                                                                                                           |
| 18 | MemberFilter + MemberContext | Backend | 17 | M | 18A, 18B | **Done**                                                                                                                           |
| 19 | Project Members Table + API | Backend | 18 | M | 19A, 19B | **Done**                                                                                                                           |
| 20 | Project Access Control | Backend | 19 | L | 20A, 20B | **Done**                                                                                                                           |
| 21 | Frontend — Project Members Panel | Frontend | 19, 20 | M | 21A, 21B | **Done**                                                                                                                           |
| 22 | Frontend — Filtered Project List | Frontend | 20, 21 | S | —        | **Done**                                                                                                                           |
| **Phase 2 — Billing & Tiered Tenancy** | | | | | | See [tasks/phase2-billing-tiered-tenancy.md](tasks/phase2-billing-tiered-tenancy.md)                                               |
| 23 | Tier Data Model & Plan Sync | Both | — | M | 23A, 23B | **Done**                                                                                                                           |
| 24 | Shared Schema & Row-Level Isolation | Backend | 23 | L | 24A, 24B, 24C | **Done**                                                                                                                           |
| 25 | Plan Enforcement | Both | 24 | S | — | **Done**                                                                                                                           |
| 26 | Billing UI & Feature Gating | Frontend | 23 | M | 26A, 26B | **Done**                                                                                                                           |
| 27 | Tier Upgrade — Starter to Pro | Backend | 23, 24 | M | — | Done (PR #53)                                                                                                                      |
| **Change Request — Self-Managed Subscriptions** | | | | | |                                                                                                                                    |
| 28 | Self-Hosted Subscriptions & Clerk Billing Removal | Both | 23, 25 | M | 28A, 28B, 28C | **Done**                                                                                                                           |
| 29 | Self-Service Plan Upgrade (Simulated) | Both | 28 | S | 29A, 29B | **Done**                                                                                                                           |
| **Phase 3 — Frontend Design Overhaul** | | | | | | See [tasks/phase3-frontend-design-overhaul.md](tasks/phase3-frontend-design-overhaul.md)                                           |
| 30 | Design Foundation | Frontend | — | M | 30A, 30B | **Done**                                                                                                                           |
| 31 | App Shell Redesign | Frontend | 30 | M | — | **Done**                                                                                                                           |
| 32 | Landing Page | Frontend | 30 | L | 32A, 32B | **Done**                                                                                                                           |
| 33 | Core App Pages Redesign | Frontend | 30, 31 | L | 33A, 33B | **Done**                                                                                                                           |
| 34 | Supporting Pages Redesign | Frontend | 30, 31 | M | 34A, 34B | **Done**                                                                                                                           |
| 35 | Auth Pages & Dialog Restyling | Frontend | 30 | M | 35A, 35B | **Done**                                                                                                                           |
| 36 | Polish & Accessibility | Frontend | 30–35 | M | — | **Done**                                                                                                                           |
| **Phase 4 — Customers, Document Scopes & Tasks** | | | | | | See [tasks/phase4-customers-tasks-portal.md](tasks/phase4-customers-tasks-portal.md)                                               |
| 37 | Customer Backend — Entity, CRUD & Linking | Backend | — | M | 37A, 37B | **Done** (PR #73, #74)                                                                                                             |
| 38 | Customer Frontend — List, Detail & Dialogs | Frontend | 37 | M | 38A, 38B | **Done** (PR #75, #76)                                                                                                             |
| 39 | Task Backend — Entity, CRUD, Claim & Release | Backend | — | M | 39A, 39B | **Done** (PR #77, #78)                                                                                                             |
| 40 | Task Frontend — List, Creation & Claim UI | Frontend | 39 | M | 40A, 40B | **Done** (PR #79, #80)                                                                                                             |
| 41 | Document Scope Extension — Backend | Backend | 37 | M | 41A, 41B | **Done** (PR #81, #82)                                                                                                             |
| 42 | Document Scope Extension — Frontend | Frontend | 38, 41 | M | 42A, 42B | **Done** (PR #83, #84)                                                                                                             |
| 43 | Customer Portal Groundwork | Both | 37, 41 | L | 43A, 43B, 43C | **Done** (PR #85, #86, #87)                                                                                                        |
| **Phase 5 — Task & Time Lifecycle** | | | | | | See [tasks/phase5-task-time-lifecycle.md](tasks/phase5-task-time-lifecycle.md)                                                     |
| 44 | TimeEntry Backend — Entity, CRUD & Validation | Backend | — | M | 44A, 44B | **Done** (PR #88, #89)                                                                                                             |
| 45 | TimeEntry Frontend — Log Time Dialog & Task Time List | Frontend | 44 | M | 45A, 45B | **Done** (PR #90, #91)                                                                                                             |
| 46 | Project Time Summary — Backend | Backend | 44 | M | 46A | **Done** (PR #92)                                                                                                                  |
| 47 | Project Time Summary — Frontend | Frontend | 46 | S | 47A | **Done** (PR #94)                                                                                                                  |
| 48 | My Work — Backend | Backend | 44 | M | 48A | **Done** (PR #93)                                                                                                                  |
| 49 | My Work — Frontend | Frontend | 48 | M | 49A, 49B | **Done** (PR #95, #96)                                                                                                             |
| **Phase 6 — Audit & Compliance Foundations** | | | | | | See [tasks/phase6-audit-compliance-foundations.md](tasks/phase6-audit-compliance-foundations.md)                                   |
| 50 | Audit Infrastructure — Entity, Service & Migration | Backend | — | M | 50A, 50B | **Done** (PR #100, #101)                                                                                                           |
| 51 | Domain Event Integration — Services | Backend | 50 | L | 51A, 51B | **Done** (PR #102, #103)                                                                                                           |
| 52 | Security Event Integration | Backend | 50 | S | 52A | **Done** (PR #104)                                                                                                                 |
| 53 | Audit Query API | Backend | 50 | M | 53A, 53B | **Done** (PR #105, #106)                                                                                                           |
| **Phase 6.5 — Notifications, Comments & Activity** | | | | | | See [tasks/phase6.5-notifications-comments-activity.md](tasks/phase6.5-notifications-comments-activity.md)                         |
| 59 | Comment Backend — Entity, Migration & CRUD API | Backend | — | M | 59A, 59B | **Done** (PR #107, #109)                                                                                                           |
| 60 | Comment Frontend — CommentSection & Integration | Frontend | 59 | M | 60A, 60B | **Done** (PR #118, #119)                                                                                                           |
| 61 | Domain Events & Notification Backend — Events, Entity, Migration & Handler | Backend | — | L | 61A, 61B, 61C | **Done** (PR #110, #111, #112)                                                                                                     |
| 62 | Notification API & Preferences Backend | Backend | 61 | M | 62A, 62B | **Done** (PR #113, #114)                                                                                                           |
| 63 | Notification Frontend — Bell, Page & Preferences UI | Frontend | 62 | M | 63A, 63B | **Done** (PR #120, #121)                                                                                                           |
| 64 | Activity Feed Backend — Service, Formatter & API | Backend | 59 (V15) | M | 64A, 64B | **Done** (PR #115, #116)                                                                                                           |
| 65 | Activity Feed Frontend — Activity Tab & Components | Frontend | 64 | S | 65A | **Done** (PR #122)                                                                                                                 |
| 66 | Email Notification Stubs — Channel Abstraction & Templates | Backend | 61 | S | 66A | **Done** (PR #117)                                                                                                                 |
| **Phase 7 — Customer Portal Backend Prototype** | | | | | | See [tasks/phase7-customer-portal-backend.md](tasks/phase7-customer-portal-backend.md)                                             |
| 54 | PortalContact & Persistent Magic Links | Backend | -- | M | 54A, 54B | **Done** (PR #123, #124)                                                                                                           |
| 55 | Portal Read-Model Schema & DataSource | Backend | 54 | M | 55A, 55B | **Done** (PR #125, #126)                                                                                                           |
| 56 | Domain Events & Event Handlers | Backend | 55 | L | 56A, 56B, 56C | **Done** (PR #127, #128, #129)                                                                                                     |
| 57 | Portal Comments, Summary & Profile APIs | Backend | 56 | M | 57A, 57B | **Done** (PR #130, #131)                                                                                                           |
| 58 | Thymeleaf Dev Harness | Backend | 54, 57 | S | 58A | **Done** (PR #132)                                                                                                                 |
| **Phase 8 — Rate Cards, Budgets & Profitability** | | | | | | See [tasks/phase8-rate-cards-budgets-profitability.md](tasks/phase8-rate-cards-budgets-profitability.md)                           |
| 67 | OrgSettings & Rate Entity Foundation | Backend | -- | L | 67A, 67B, 67C, 67D | **Done** (PRs #133–#136)                                                                                                           |
| 68 | Rate Management Frontend — Settings, Project & Customer Rates | Frontend | 67 | M | 68A, 68B | **Done** (PRs #138, #139)                                                                                                          |
| 69 | TimeEntry Rate Snapshots & Billable Enrichment | Backend | 67 | M | 69A, 69B | **Done** (PRs #137, #140)                                                                                                          |
| 70 | TimeEntry Frontend — Billable UX & Rate Preview | Frontend | 69 | S | 70A | **Done** (PR #141)                                                                                                                 |
| 71 | Project Budgets — Entity, Status & Alerts | Backend | 69 | M | 71A, 71B | **Done** (PRs #143, #145)                                                                                                          |
| 72 | Budget Frontend — Configuration & Status Visualization | Frontend | 71 | S | 72A | **Done** (PR #147)                                                                                                                 |
| 73 | Profitability Backend — Reports & Aggregation Queries | Backend | 69 | M | 73A, 73B | **Done** (PRs #144, #146)                                                                                                          |
| 74 | Profitability & Financials Frontend — Pages & Tabs | Frontend | 73, 72, 68 | L | 74A, 74B, 74C | **Done** (PRs #148–#150)                                                                                                           |
| **Phase 9 — Operational Dashboards** | | | | | | See [tasks/phase9-operational-dashboards.md](tasks/phase9-operational-dashboards.md)                                               |
| 75 | Health Scoring & Project Health Endpoints | Backend | -- | M | 75A, 75B | **Done**                                                                                                                           |
| 76 | Company Dashboard Backend | Backend | 75 | L | 76A, 76B | **Done**                                                                                                                           |
| 77 | Shared Dashboard Components | Frontend | -- | M | 77A, 77B | **Done**                                                                                                                           |
| 78 | Company Dashboard Frontend | Frontend | 76, 77 | M | 78A, 78B | **Done**                                                                                                                           |
| 79 | Project Overview Tab | Both | 75, 77 | M | 79A, 79B | **Done**                                                                                                                           |
| 80 | Personal Dashboard | Both | 79A, 77 | M | 80A, 80B | **Done**                                                                                                                           |
| **Phase 10 — Invoicing & Billing from Time** | | | | | | See [tasks/phase10-invoicing-billing.md](tasks/phase10-invoicing-billing.md)                                                       |
| 81 | Invoice Entity Foundation & Migration | Backend | -- | M | 81A, 81B | **Done** (PRs #167, #168)                                                                                                          |
| 82 | Invoice CRUD & Lifecycle Backend | Backend | 81 | L | 82A, 82B | **Done** (PRs #169, #170)                                                                                                          |
| 83 | Unbilled Time & Invoice Generation | Both | 82 | L | 83A, 83B | **Done** (PRs #171, #173)                                                                                                          |
| 84 | Invoice Detail & List Pages | Frontend | 83 | M | 84A | **Done** (PR #176)                                                                                                                 |
| 85 | Audit, Notification & HTML Preview | Both | 82 | L | 85A, 85B, 85C | **Done** (PRs #172, #174, #177)                                                                                                    |
| 86 | Time Entry Billing UX | Both | 81A, 82 | M | 86A, 86B | **Done** (PRs #175, #178)                                                                                                          |
| **Phase 11 — Tags, Custom Fields & Views** | | | | | | See [tasks/phase11-tags-custom-fields-views.md](tasks/phase11-tags-custom-fields-views.md)                                         |
| 87 | Field Definition & Custom Field Backend | Backend | -- | L | 87A, 87B, 87C | **Done** (PRs #179, #181, #183)                                                                                                    |
| 88 | Tags Backend | Backend | -- | M | 88A, 88B | **Done** (PRs #180, #185)                                                                                                          |
| 89 | Saved Views Backend | Backend | 87C, 88B | M | 89A, 89B | **Done** (PRs #187, #189)                                                                                                          |
| 90 | Field Pack Seeding | Backend | 87A | S | 90A | **Done** (PR #182)                                                                                                                 |
| 91 | Custom Fields Frontend | Frontend | 87, 90 | L | 91A, 91B | **Done** (PRs #184, #186)                                                                                                          |
| 92 | Tags & Saved Views Frontend | Frontend | 88, 89 | L | 92A, 92B | **Done** (PRs #188, #190)                                                                                                          |
| **Phase 12 — Document Templates & PDF Generation** | | | | | | See [tasks/phase12-document-templates.md](tasks/phase12-document-templates.md)                                                     |
| 93 | DocumentTemplate Entity Foundation | Backend | -- | L | 93A, 93B | **Done** (PRs #191, #192)                                                                                                          |
| 94 | Rendering Pipeline & Generation | Backend | 93 | L | 94A, 94B | **Done** (PRs #193, #195)                                                                                                          |
| 95 | Frontend — Template & Generation UI | Frontend | 93, 94 | L | 95A, 95B | **Done** (PRs #196, #197)                                                                                                          |
| **Phase 13 — Dedicated Schema for All Tenants** | | | | | | See [tasks/phase13-dedicated-schema-only.md](tasks/phase13-dedicated-schema-only.md)                                               |
| 96 | Infrastructure Removal & Provisioning Simplification | Backend | -- | M | 96A | **Done**                                                                                                                           |
| 97 | Entity, Repository & Call-Site Cleanup | Backend | 96 | L | 97A, 97B, 97C | **Done**                                                                                                                           |
| 98 | Migration Rewrite & Renumber | Backend | -- | M | 98A | **Done**                                                                                                                           |
| 99 | Test Cleanup, Verification & Documentation | Backend | 96, 97, 98 | M | 99A, 99B | **Done**                                                                                                                           |
| **Phase 14 — Customer Compliance & Lifecycle** | | | | | | See [tasks/phase14-customer-compliance-lifecycle.md](tasks/phase14-customer-compliance-lifecycle.md)                               |
| 100 | Customer Lifecycle Foundation | Backend | -- | M | 100A, 100B | **Done** (PRs #208, #209)                                                                                                          |
| 101 | Checklist Template Engine | Backend | 100 | M | 101A, 101B |                                                                                                                                    |
| 102 | Checklist Instance Engine | Backend | 101 | M | 102A, 102B |                                                                                                                                    |
| 103 | Compliance Pack Seeding & Instantiation | Backend | 101 | M | 103A, 103B | **Done** (PRs #214, #215)                                                                                                          |
| 104 | Data Subject Requests | Backend | 100 | M | 104A, 104B | 104A **Done** (PR #216)                                                                                                            |
| 105 | Retention & Dormancy | Backend | 100 | M | 105A, 105B | 105A **Done** (PR #218)                                                                                                            |
| 106 | Lifecycle & Checklist Frontend | Frontend | 102, 103 | M | 106A, 106B | **Done** (PRs #220, #221)                                                                                                          |
| 107 | Data Requests & Settings Frontend | Frontend | 104, 105 | M | 107A, 107B | **Done** (PRs #222, #223)                                                                                                          |
| 108 | Compliance Dashboard | Frontend | 106, 107 | S | 108A | **Done** (PR #224)                                                                                                                 |
| **Phase 15 — Contextual Actions & Setup Guidance** | | | | | | See [tasks/phase15-contextual-actions-setup-guidance.md](tasks/phase15-contextual-actions-setup-guidance.md)                       |
| 109 | Project Setup Status & Unbilled Time — Backend | Backend | -- | M | 109A, 109B | **Done** (PRs #225, #226)                                                                                                          |
| 110 | Customer Readiness & Document Generation Readiness — Backend | Backend | -- | M | 110A, 110B | **Done** (PRs #227, #228)                                                                                                          |
| 111 | Reusable Frontend Components & API Client | Frontend | 109, 110 | M | 111A | **Done** (PR #229)                                                                                                                 |
| 112 | Project Detail Page Integration | Frontend | 111 | S | 112A | **Done** (PR #230)                                                                                                                 |
| 113 | Customer Detail Page Integration | Frontend | 111 | S | 113A | **Done** (PR #231)                                                                                                                 |
| 114 | Empty State Rollout | Frontend | 111 | S | 114A | **Done** (PR #232)                                                                                                                 |
| **Phase 16 — Project Templates & Recurring Schedules** | | | | | | See [tasks/phase16-project-templates-recurring-schedules.md](tasks/phase16-project-templates-recurring-schedules.md) — **Partially removed in Phase 86** (recurring schedules; templates kept) — archived at `horizontal-platform-final` |
| 115 | Entity Foundation & Utilities | Backend | -- | M | 115A, 115B | **Done** (PRs #235, #236)                                                                                                          |
| 116 | Template CRUD & Save from Project | Backend | 115 | M | 116A, 116B | **Done** (PRs #237, #238)                                                                                                          |
| 117 | Template Instantiation | Backend | 116 | S | 117A | **Done** (PR #239)                                                                                                                 |
| 118 | Schedule CRUD & Lifecycle | Backend | 115 | M | 118A, 118B | **Done** (PRs #240, #241)                                                                                                          |
| 119 | Scheduler Execution Engine | Backend | 117, 118 | M | 119A | **Done** (PR #242)                                                                                                                 |
| 120 | Template Management UI | Frontend | 116, 117 | M | 120A, 120B | **Done** (PRs #243, #244)                                                                                                          |
| 121 | Schedule Management UI | Frontend | 118, 119 | M | 121A, 121B | **Done** (PRs #245, #246)                                                                                                          |
| **Phase 17 — Retainer Agreements & Billing** | | | | | | See [tasks/phase17-retainer-agreements-billing.md](tasks/phase17-retainer-agreements-billing.md) — **Removed in Phase 86** — archived at `horizontal-platform-final` |
| 122 | Entity Foundation & Migration | Backend | -- | M | 122A, 122B | **Done** (PRs #247, #248)                                                                                                          |
| 123 | Retainer CRUD & Lifecycle | Backend | 122 | M | 123A, 123B | **Done** (PRs #249, #250)                                                                                                          |
| 124 | Consumption Tracking & Summary | Backend | 123 | M | 124A, 124B | **Done** (PRs #251, #252)                                                                                                          |
| 125 | Period Close & Invoice Generation | Backend | 124 | L | 125A, 125B | **Done** (PRs #253, #254)                                                                                                          |
| 126 | Retainer Dashboard & Create UI | Frontend | 123, 124, 125 | M | 126A, 126B | **Done** (PRs #255, #256)                                                                                                          |
| 127 | Customer Retainer Tab & Detail Page | Frontend | 126 | M | 127A, 127B | **Done** (PRs #257, #258)                                                                                                          |
| 128 | Time Entry Indicators & Notifications | Both | 124, 127 | M | 128A, 128B | **Done** (PRs #259, #260)                                                                                                          |
| **Phase 18 — Task Detail Experience** | | | | | | See [tasks/phase18-task-detail-experience-missing-functionality.md](tasks/phase18-task-detail-experience-missing-functionality.md) |
| 129 | Assignee Selection & Backend Prep | Both | -- | S | 129A | **Done** (PR #261)                                                                                                                 |
| 130 | Task Detail Sheet Core | Frontend | 129 | L | 130A, 130B | **Done** (PRs #262, #263)                                                                                                          |
| 131 | Tags, Custom Fields & Saved Views | Frontend | 130 | M | 131A, 131B | **Done** (PRs #264, #265)                                                                                                          |
| 132 | My Work Enhancements | Frontend | 131 | S | 132A | **Done** (PR #266)                                                                                                                 |
| **Phase 19 — Reporting & Data Export** | | | | | | See [tasks/phase19-reporting-data-export.md](tasks/phase19-reporting-data-export.md)                                               |
| 133 | ReportDefinition Entity Foundation | Backend | — | M | 133A, 133B | **Done** (PRs #283, #284)                                                                                                          |
| 134 | Report Execution Framework + Timesheet Query | Backend | 133 | M | 134A, 134B | **Done** (PRs #285, #286)                                                                                                          |
| 135 | Invoice Aging + Project Profitability Queries | Backend | 134 | M | 135A | **Done** (PR #287)                                                                                                                 |
| 136 | Rendering & Export Pipeline | Backend | 134 | M | 136A, 136B | **Done** (PRs #288, #289)                                                                                                          |
| 137 | Reports Frontend | Frontend | 133, 134 | M | 137A, 137B | **Done** (PRs #290, #291)                                                                                                          |
| **Phase 20 — Auth Abstraction & E2E Testing Infrastructure** | | | | | | See [tasks/phase20-e2e-auth-abstraction.md](tasks/phase20-e2e-auth-abstraction.md)                                                 |
| 138 | Auth Abstraction Layer — Interface + Clerk Provider | Frontend | — | M | 138A, 138B | **Done** (PRs #292, #293)                                                                                                          |
| 139 | 44-File Mechanical Refactor | Frontend | 138 | M | 139A, 139B | **Done** (PRs #294, #295)                                                                                                          |
| 140 | Mock IDP Container + Backend E2E Profile | Infra | — | S | 140A | **Done** (PR #296)                                                                                                                 |
| 141 | Frontend Mock Provider — Server + Middleware | Frontend | 138 | M | 141A, 141B | **Done** (PRs #297, #298)                                                                                                          |
| 142 | Frontend Mock Provider — Client Components | Frontend | 138 | S | 142A | **Done** (PR #299)                                                                                                                 |
| 143 | Docker Compose E2E Stack + Boot-Seed Container | Infra | 140, 141, 142 | M | 143A | **Done** (PR #300)                                                                                                                 |
| 144 | Playwright Fixtures + Smoke Tests | Frontend/E2E | 143 | S | 144A | **Done** (PR #301)                                                                                                                 |
| **Phase 21 — Integration Ports, BYOAK Infrastructure & Feature Flags** | | | | | | See [tasks/phase21-integration-ports-byoak.md](tasks/phase21-integration-ports-byoak.md)                                           |
| 145 | StorageService Port + S3 Refactoring | Backend | — | M | 145A, 145B | **Done** (PRs #302, #303)                                                                                                          |
| 146 | SecretStore Port + Encrypted Database Implementation | Backend | — | S | 146A | **Done** (PR #304)                                                                                                                 |
| 147 | Integration Port Interfaces + NoOp Stubs | Backend | — | M | 147A, 147B | **Done** (PRs #305, #306)                                                                                                          |
| 148 | OrgIntegration Entity + IntegrationRegistry + BYOAK Infrastructure | Backend | 147 | M | 148A, 148B | **Done** (PRs #307, #308)                                                                                                          |
| 149 | Feature Flags + IntegrationGuardService | Backend | — | S | 149A | **Done** (PR #309)                                                                                                                 |
| 150 | Integration Management API (Controller + Service) | Backend | 146, 148 | M | 150A, 150B | **Done** (PRs #310, #311)                                                                                                          |
| 151 | Audit Integration for Config Events | Backend | 150 | S | 151A | **Done** (PR #312)                                                                                                                 |
| 152 | Integrations Settings UI | Frontend | 149, 150 | M | 152A, 152B | **Done** (PRs #313, #314)                                                                                                          |
| **Phase 22 — Customer Portal Frontend** | | | | | | See [tasks/phase22-customer-portal-frontend.md](tasks/phase22-customer-portal-frontend.md)                                         |
| 153 | Portal Read-Model Extension -- Invoice Sync + Endpoints | Backend | -- | M | 153A, 153B | **Done** (PRs #323, #324)                                                                                                          |
| 154 | Portal Read-Model Extension -- Task Sync + Endpoint | Backend | 153A | S | 154A | **Done** (PR #325)                                                                                                                 |
| 155 | Portal Branding Endpoint + Comment POST | Backend | -- | S | 155A | **Done** (PR #326)                                                                                                                 |
| 156 | Portal App Scaffolding + Auth Flow | Portal | 155 | M | 156A, 156B | **Done** (PRs #327, #328)                                                                                                          |
| 157 | Portal Shell, Branding + Project List Page | Portal | 156 | M | 157A | **Done** (PR #329)                                                                                                                 |
| 158 | Portal Project Detail Page | Portal | 157, 154, 155 | M | 158A | **Done** (PR #330)                                                                                                                 |
| 159 | Portal Invoice List + Detail Pages | Portal | 157, 153 | M | 159A | **Done** (PR #331)                                                                                                                 |
| 160 | Portal Profile, Responsive Polish + Docker | Portal | 156-159 | S | 160A | **Done** (PR #332)                                                                                                                 |
| **Phase 23 — Custom Field Maturity & Data Integrity** | | | | | | See [tasks/phase23-custom-field-maturity.md](tasks/phase23-custom-field-maturity.md)                                               |
| 161 | Auto-Apply Field Groups & V38 Migration | Backend | -- | L | 161A, 161B | **Done** (PRs #333, #334)                                                                                                          |
| 162 | Field Group Dependencies | Backend + Frontend | 161 | S | 162A | **Done** (PR #335)                                                                                                                 |
| 163 | Conditional Field Visibility | Backend + Frontend | 161 | M | 163A, 163B, 163C | **Done** (PRs #336, #337, #338)                                                                                                    |
| 164 | Invoice Custom Fields & Task Pack | Backend + Frontend | 161 | M | 164A, 164B, 164C | **Done** (PRs #339, #340, #341)                                                                                                    |
| 165 | Template Required Fields & Generation Validation | Backend + Frontend | 161, 164A | L | 165A, 165B, 165C | **Done** (PRs #342, #343, #344)                                                                                                    |
| 166 | Rate Warnings & Bug Fixes | Backend + Frontend | -- | M | 166A, 166B | **Done** (PRs #345, #346)                                                                                                          |
| **Phase 24 — Outbound Email Delivery** | | | | | | See [tasks/phase24-outbound-email-delivery.md](tasks/phase24-outbound-email-delivery.md)                                           |
| 167 | EmailProvider Port + SMTP Adapter | Backend | -- | M | 167A, 167B | **Done** (PRs #348, #349)                                                                                                          |
| 168 | Email Template Rendering | Backend | -- | M | 168A, 168B | **Done** (PRs #350, #351)                                                                                                          |
| 169 | EmailNotificationChannel + Delivery Log + Migration | Backend | 167, 168 | L | 169A, 169B | **Done** (PRs #352, #353)                                                                                                          |
| 170 | Invoice Delivery + Portal Magic Link Email | Backend | 169 | M | 170A, 170B | **Done** (PRs #354, #355)                                                                                                          |
| 171 | SendGrid BYOAK + Bounce Webhooks | Backend | 169 | M | 171A, 171B | **Done** (PRs #356, #357)                                                                                                          |
| 172 | Unsubscribe + Admin Endpoints | Backend | 169 | M | 172A, 172B | **Done** (PRs #358, #359)                                                                                                          |
| 173 | Frontend — Email Toggle + Integration Card + Delivery Log | Frontend | 172 | M | 173A, 173B | **Done** (PRs #360, #361)                                                                                                          |
| **Phase 25 — Online Payment Collection** | | | | | | See [tasks/phase25-online-payment-collection.md](tasks/phase25-online-payment-collection.md)                                       |
| 174 | PaymentGateway Port + NoOp Adapter + InvoiceService Migration | Backend | -- | M | 174A, 174B | **Done** (PRs #362, #363)                                                                                                          |
| 175 | PaymentEvent Entity + Migration + Invoice Extension | Backend | 174 | M | 175A, 175B | **Done** (PRs #364, #365)                                                                                                          |
| 176 | Stripe Adapter | Backend | 174 | M | 176A, 176B | **Done** (PRs #366, #367)                                                                                                          |
| 177 | PayFast Adapter | Backend | 174 | M | 177A, 177B | **Done** (PRs #368, #369)                                                                                                          |
| 178 | Payment Link Generation + Webhook Reconciliation | Backend | 174, 175 | L | 178A, 178B | **Done** (PRs #370, #371)                                                                                                          |
| 179 | Portal Payment Flow + Read-Model Extension | Both | 178 | M | 179A, 179B | **Done** (PRs #372, #373)                                                                                                          |
| 180 | Integration Settings UI + Invoice Payment UX | Frontend | 178 | M | 180A, 180B | **Done** (PRs #374, #375)                                                                                                          |
| **Phase 26 — Invoice Tax Handling** | | | | | | See [tasks/phase26-invoice-tax-handling.md](tasks/phase26-invoice-tax-handling.md)                                                 |
| 181 | TaxRate Entity Foundation + Migration | Backend | — | M | 181A, 181B | **Done** (PRs #376, #377)                                                                                                          |
| 182 | Tax Calculation Engine + InvoiceLine Extension | Backend | 181 | M | 182A, 182B | **Done** (PRs #378, #379)                                                                                                          |
| 183 | Tax Application in Invoice Flows | Backend | 182 | L | 183A, 183B | **Done** (PRs #380, #381)                                                                                                          |
| 184 | Invoice Preview, PDF + Portal Tax Display | Backend + Portal | 183 | M | 184A, 184B | **Done** (PRs #382, #383)                                                                                                          |
| 185 | Tax Settings + Rate Management Frontend | Frontend | 181 | M | 185A, 185B | **Done** (PRs #384, #385)                                                                                                          |
| 186 | Invoice Editor Tax UI | Frontend | 183, 185 | M | 186A | **Done** (PR #386)                                                                                                                 |
| **Phase 27 — Document Clauses** | | | | | | See [tasks/phase27-document-clauses.md](tasks/phase27-document-clauses.md)                                                         |
| 187 | Clause Entity Foundation + Migration | Backend | -- | M | 187A, 187B | **Done** (PRs #387, #388)                                                                                                          |
| 188 | Template-Clause Association API | Backend | 187 | M | 188A | **Done** (PR #389)                                                                                                                 |
| 189 | Generation Pipeline Extension | Backend | 187, 188 | L | 189A, 189B | **Done** (PRs #393, #394)                                                                                                          |
| 190 | Clause Pack Seeder | Backend | 187, 188 | M | 190A | **Done** (PR #395)                                                                                                                 |
| 191 | Clause Library Frontend | Frontend | 187 | M | 191A, 191B | **Done** (PRs #390, #391)                                                                                                          |
| 192 | Template Clauses Tab + Generation Dialog Frontend | Frontend | 188, 189, 191 | L | 192A, 192B | **Done** (PRs #392, #396)                                                                                                          |
| **Phase 28 — Document Acceptance (Lightweight E-Signing)** | | | | | | See [tasks/phase28-document-acceptance.md](tasks/phase28-document-acceptance.md)                                                   |
| 193 | AcceptanceRequest Entity Foundation + Migration | Backend | -- | M | 193A, 193B | **Done** (PRs #397, #398)                                                                                                          |
| 194 | AcceptanceService Core Workflow + Email | Backend | 193 | L | 194A, 194B | **Done** (PRs #399, #400)                                                                                                          |
| 195 | Certificate Generation + Portal Read-Model Sync | Backend | 194 | M | 195A, 195B | **Done** (PRs #401, #402)                                                                                                          |
| 196 | Firm-Facing REST API + Audit + Notifications | Backend | 194, 195 | M | 196A, 196B | **Done** (PRs #403, #404)                                                                                                          |
| 197 | Portal Acceptance Controller + Expiry Processor | Backend | 194, 195 | M | 197A | **Done** (PR #405)                                                                                                                 |
| 198 | Frontend — Send for Acceptance + Status Tracking | Frontend | 196 | M | 198A, 198B | **Done** (PRs #406, #407)                                                                                                          |
| 199 | Portal — Acceptance Page + Pending List | Portal | 197 | M | 199A, 199B | **Done** (PRs #408, #409)                                                                                                          |
| 200 | Frontend — OrgSettings Acceptance Config | Frontend | 196 | S | 200A | **Done** (PR #410)                                                                                                                 |
| **Phase 29 — Entity Lifecycle & Relationship Integrity** | | | | | | See [tasks/phase29-entity-lifecycle-integrity.md](tasks/phase29-entity-lifecycle-integrity.md)                                     |
| 201 | Task Lifecycle Foundation — Migration, Enums & Entity | Backend | -- | M | 201A, 201B | **Done** (PRs #411, #412)                                                                                                          |
| 202 | Task Lifecycle Service + Transition Endpoints | Backend | 201 | L | 202A, 202B | **Done** (PRs #413, #415)                                                                                                          |
| 203 | Project Lifecycle Foundation — Migration, Enums & Entity | Backend | -- | M | 203A, 203B | **Done** (PRs #416, #417)                                                                                                          |
| 204 | Project Lifecycle Service + Transition Endpoints | Backend | 203, 201 | L | 204A, 204B | **Done** (PRs #418, #419)                                                                                                          |
| 205 | Project-Customer Link + Due Date | Backend | 203 | M | 205A, 205B | **Done** (PRs #420, #421)                                                                                                          |
| 206 | Delete Protection & Cross-Entity Guards | Backend | 201, 203, 205 | M | 206A, 206B | **Done** (PRs #422, #423)                                                                                                          |
| 207 | Task Lifecycle Frontend | Frontend | 202 | M | 207A, 207B | **Done** (PRs #424, #425)                                                                                                          |
| 208 | Project Lifecycle Frontend | Frontend | 204, 205 | L | 208A, 208B | **Done** (PRs #426, #427)                                                                                                          |
| **Phase 31 — Document System Redesign: Rich Editor & Unified UX** | | | | | | See [tasks/phase31-document-system-redesign.md](tasks/phase31-document-system-redesign.md)                                         |
| 209 | Database Migration & Pack Conversion | Backend | -- | L | 209A, 209B | **Done** (PRs #428, #429)                                                                                                          |
| 210 | TiptapRenderer & Variable Endpoint | Backend | 209 | L | 210A, 210B | **Done** (PRs #430, #431)                                                                                                          |
| 211 | Entity Updates & Template-Clause Sync | Backend | 209 | M | 211A, 211B | **Done** (PRs #432, #433)                                                                                                          |
| 212 | Rendering Pipeline Switch & Legacy Import | Backend | 210, 211 | M | 212A, 212B | **Done** (PRs #434, #435)                                                                                                          |
| 213 | Tiptap Editor Foundation | Frontend | -- | L | 213A, 213B, 213C | **Done** (PRs #436, #437, #438)                                                                                                    |
| 214 | Template Editor Rewrite | Frontend | 210B, 211, 213 | L | 214A, 214B | **Done** (PRs #439, #440)                                                                                                          |
| 215 | Clause Library & Editor Rewrite | Frontend | 213 | M | 215A, 215B | **Done** (PRs #441, #442)                                                                                                          |
| 216 | Generation Dialog & Preview | Frontend | 213, 214 | M | 216A, 216B | **Done** (PRs #443, #444)                                                                                                          |
| 217 | Backend Test Migration & Cleanup | Backend | 212 | M | 217A, 217B | **Done** (PRs #445, #446)                                                                                                          |
| **Phase 30 — Expenses, Recurring Tasks & Daily Work Completeness** | | | | | | See [tasks/phase30-expenses-recurring-calendar.md](tasks/phase30-expenses-recurring-calendar.md)                                   |
| 218 | Expense Entity Foundation & Migration | Backend | -- | M | 218A, 218B | **Done** (PRs #447, #448)                                                                                                          |
| 219 | Expense Service, Controller & CRUD API | Backend | 218 | L | 219A, 219B | **Done** (PRs #449, #450)                                                                                                          |
| 220 | Expense Frontend — Project Expenses Tab | Frontend | 219 | M | 220A, 220B | **Done** (PRs #451, #452)                                                                                                          |
| 221 | Expense Billing Integration — InvoiceLine Extension & Invoice Pipeline | Backend | 218 | L | 221A, 221B | **Done** (PRs #453, #454)                                                                                                          |
| 222 | Expense Billing Frontend — Unbilled Summary & Invoice Generation | Frontend | 221, 220 | M | 222A | **Done** (PR #455)                                                                                                                 |
| 223 | Recurring Task Foundation — Migration & Entity | Backend | -- | M | 223A, 223B | **Done** (PRs #456, #457)                                                                                                          |
| 224 | Recurring Task Service & Controller | Backend | 223 | M | 224A, 224B | **Done** (PRs #458, #459)                                                                                                          |
| 225 | Recurring Task Frontend | Frontend | 224 | M | 225A | **Done** (PR #460)                                                                                                                 |
| 226 | Time Reminder Scheduler & OrgSettings | Backend | -- | M | 226A, 226B | **Done** (PRs #461, #462)                                                                                                          |
| 227 | Time Reminder Frontend — Settings & Preferences | Frontend | 226 | S | 227A | **Done** (PR #463)                                                                                                                 |
| 228 | Calendar View — Backend Endpoint | Backend | -- | M | 228A | **Done** (PR #464)                                                                                                                 |
| 229 | Calendar View — Frontend Page | Frontend | 228 | M | 229A, 229B | **Done** (PRs #465, #466)                                                                                                          |
| **Phase 32 — Proposal → Engagement Pipeline** | | | | | | See [tasks/phase32-proposal-engagement-pipeline.md](tasks/phase32-proposal-engagement-pipeline.md) — **Removed in Phase 86** — archived at `horizontal-platform-final` |
| 230 | Proposal Entity Foundation & Migration | Backend | -- | M | 230A, 230B | **Done** (PRs #467, #468)                                                                                                          |
| 231 | Proposal CRUD & Lifecycle Backend | Backend | 230 | L | 231A, 231B | **Done** (PRs #469, #470)                                                                                                          |
| 232 | Send Flow & Portal Read-Model Sync | Backend | 231 | M | 232A, 232B | **Done** (PRs #471, #472)                                                                                                          |
| 233 | Acceptance Orchestration | Backend | 231 | L | 233A, 233B | **Done** (PRs #473, #474)                                                                                                          |
| 234 | Portal Proposal Backend & Expiry Processor | Backend | 232, 233 | M | 234A, 234B | **Done** (PRs #475, #476)                                                                                                          |
| 235 | Audit, Notifications & Activity Integration | Backend | 231 | S | 235A | **Done** (PR #477)                                                                                                                 |
| 236 | Proposals Frontend — List & Pipeline Stats | Frontend | 231 | M | 236A, 236B | **Done** (PRs #478, #479)                                                                                                          |
| 237 | Proposals Frontend — Create/Edit & Detail Pages | Frontend | 232, 236 | L | 237A, 237B | **Done** (PRs #480, #481)                                                                                                          |
| 238 | Proposals Frontend — Customer Tab & Project Link | Frontend | 236 | S | 238A | **Done** (PR #482)                                                                                                                 |
| 239 | Portal Frontend — Proposal Pages | Portal | 234 | M | 239A, 239B | **Done** (PRs #483, #484)                                                                                                          |
| **Phase 33 — Data Completeness & Prerequisite Enforcement** | | | | | | See [tasks/phase33-data-completeness-prerequisites.md](tasks/phase33-data-completeness-prerequisites.md)                           |
| 240 | Prerequisite Infrastructure — Migration, Enum & Core Service | Backend | -- | M | 240A, 240B | **Done** (PRs #485, #486)                                                                                                          |
| 241 | Prerequisite REST API & Field Definition Extension | Backend | 240 | M | 241A, 241B | **Done** (PRs #487, #489)                                                                                                          |
| 242 | Lifecycle Transition Gate | Backend | 241 | M | 242A, 242B | **Done** (PRs #490, #491)                                                                                                          |
| 243 | Engagement Prerequisites — Template Extension & Checks | Backend | 241 | M | 243A, 243B | **Done** (PRs #492, #493)                                                                                                          |
| 244 | Action-Point Prerequisite Wiring | Backend | 241 | M | 244A, 244B | **Done** (PRs #494, #495)                                                                                                          |
| 245 | PrerequisiteModal & Shared Frontend Components | Frontend | 241 | M | 245A, 245B | **Done** (PRs #496, #497)                                                                                                          |
| 246 | Smart Customer Intake Dialog | Frontend | 241, 245 | M | 246A, 246B | **Done**                                                                                                                           |
| 247 | Prerequisite Configuration UI | Frontend | 245 | S | 247A | **Done** (PR #500)                                                                                                                 |
| 248 | Lifecycle Transition Frontend Integration | Frontend | 242, 245 | S | 248A | **Done** (PR #501)                                                                                                                 |
| 249 | Engagement & Action-Point Frontend Integration | Frontend | 243, 244, 245 | M | 249A, 249B | **Done** (PRs #502, #503)                                                                                                          |
| 250 | Completeness Visibility — Backend Queries | Backend | 241 | M | 250A | **Done** (PR #504)                                                                                                                 |
| 251 | Completeness Visibility — Frontend & Dashboard | Frontend | 250, 245 | M | 251A, 251B | **Done** (PRs #505, #506)                                                                                                          |
| **Phase 34 — Client Information Requests** | | | | | | **Done** — See [tasks/phase34-client-information-requests.md](tasks/phase34-client-information-requests.md)                        |
| 252 | RequestTemplate Entity Foundation & Pack Seeder | Backend | -- | M | 252A, 252B | **Done** (PRs #539, #540)                                                                                                           |
| 253 | InformationRequest Entity & Lifecycle Backend | Backend | 252 | L | 253A, 253B | **Done** (PRs #541, #542)                                                                                                           |
| 254 | Domain Events, Portal Read-Model Sync & Portal API | Backend | 253 | L | 254A, 254B | **Done** (PRs #543, #544)                                                                                                           |
| 255 | Notifications, Audit & Reminder Scheduler | Backend | 253, 254 | M | 255A, 255B | **Done** (PRs #545, #546)                                                                                                           |
| 256 | Project Template Integration & OrgSettings Extension | Backend | 253, 255 | M | 256A | **Done** (PR #547)                                                                                                                 |
| 257 | Request Template Management UI | Frontend | 252 | M | 257A | **Done** (PR #548)                                                                                                                 |
| 258 | Firm-Side Request Pages & Review UI | Frontend | 253, 257 | L | 258A, 258B | **Done** (PRs #549, #550)                                                                                                           |
| 259 | Portal Request Pages (Upload & Submit) | Frontend | 254 | M | 259A, 259B | **Done** (PRs #551, #552)                                                                                                           |
| 260 | Dashboard Widget, Settings & Template Editor Integration | Frontend | 255, 256, 258 | M | 260A, 260B | **Done** (PRs #553, #554)                                                                                                             |
| **Phase 35 — Keycloak Auth Provider Migration** | | | | | | See [tasks/phase35-keycloak-auth-migration.md](tasks/phase35-keycloak-auth-migration.md)                                           |
| 261–267 | Keycloak SPI, Backend Integration, Frontend Integration, E2E, Docs | Both | -- | L | 261A–267A | **Reverted** (PRs #507–#519)                                                                                                       |
| **Phase 36 — Keycloak + Spring Cloud Gateway BFF Migration** | | | | | | See [tasks/phase36-keycloak-gateway-bff.md](tasks/phase36-keycloak-gateway-bff.md)                                                 |
| 268 | Spring Cloud Gateway BFF — Module Scaffolding & Security | Backend (Gateway) | -- | L | 268A, 268B | **Done** (268A: PR #522, 268B: PR #523)                                                                                             |
| 269 | Gateway Session Storage & Route Configuration | Backend (Gateway) | 268 | M | 269A, 269B | **Done** (PR #524)                                                                                                                 |
| 270 | Gateway BFF Endpoints & Admin Proxy | Backend (Gateway) | 269 | M | 270A, 270B | **Done** (PR #525)                                                                                                                 |
| 271 | JIT Tenant & Member Provisioning | Backend | -- | M | 271A, 271B | **Done** (PR #527)                                                                                                                 |
| 272 | Keycloak 26.5 Upgrade & Realm Configuration | Infra | -- | S | 272A | **Done** (PR #526)                                                                                                                 |
| 273 | Docker Compose Gateway Integration | Infra | 268, 272 | S | 273A | **Done** (PR #528)                                                                                                                 |
| 274 | Frontend BFF Auth Provider & API Client | Frontend | 269, 270 | M | 274A, 274B | **Done** (PR #529)                                                                                                                 |
| 275 | Frontend BFF Middleware & Login/Logout Flows | Frontend | 274 | M | 275A, 275B | **Done** (PR #531)                                                                                                                 |
| 276 | Frontend Team Management Rewiring | Frontend | 270, 275 | M | 276A | **Done** (PR #533)                                                                                                                 |
| 277 | Keycloakify Theme Project — Login & Registration | Infra/Frontend | 272 | L | 277A, 277B | **Done**                                                                                                                               |
| 278 | Keycloak Email Templates & Theme Deployment | Infra | 277 | S | 278A | **Done** (PR #534)                                                                                                                 |
| 279 | Integration Testing & Verification | Both | 271, 273, 275, 276 | M | 279A, 279B | **Done** (PRs #535, #536)                                                                                                              |
| **Phase 37 — Workflow Automations v1** | | | | | | See [tasks/phase37-workflow-automations.md](tasks/phase37-workflow-automations.md)                                                 |
| 280 | Automation Entity Foundation & Migration | Backend | -- | M | 280A, 280B | **Done** (PRs #555, #556) |
| 281 | Trigger Matching & Condition Evaluation Engine | Backend | 280 | L | 281A, 281B | **Done** (PRs #557, #558) |
| 282 | Action Executors & Variable Resolution | Backend | 280, 281 | L | 282A, 282B | **Done** (PRs #559, #560) |
| 283 | Delayed Action Scheduler & Cycle Detection | Backend | 282 | M | 283A | **Done** (PR #561) |
| 284 | Rule CRUD API, Template Seeder & Execution Log API | Backend | 280–283 | L | 284A, 284B | **Done** (PRs #562, #563) |
| 285 | Frontend: Rule List, Template Gallery & Settings Nav | Frontend | 284 | M | 285A | **Done** (PR #564) |
| 286 | Frontend: Rule Create/Edit Wizard | Frontend | 285 | L | 286A, 286B | **Done** (PRs #565, #566) |
| 287 | Frontend: Execution Log & Dashboard Widget | Frontend | 285 | M | 287A | **Done** (PR #567) |
| 288 | End-to-End Integration Tests & Edge Cases | Backend | 283, 284 | M | 288A | **Done** (PR #568) |
| **Phase 38 — Resource Planning & Capacity** | | | | | | See [tasks/phase38-resource-planning-capacity.md](tasks/phase38-resource-planning-capacity.md) — **Removed in Phase 86** (utilization report kept) — archived at `horizontal-platform-final` |
| 289 | Entity Foundation & Migration | Backend | -- | M | 289A, 289B | **Done** (PRs #569, #570) |
| 290 | Capacity & Allocation Services | Backend | 289 | L | 290A, 290B, 290C | **Done** (PRs #571, #572, #573) |
| 291 | Utilization Service & Profitability Integration | Backend | 290 | M | 291A, 291B | **Done** (PRs #574, #575) |
| 292 | Allocation Grid UI | Frontend | 290 | L | 292A, 292B | **Done** (PRs #576, #577) |
| 293 | Utilization, Dashboard & Project Staffing UI | Frontend | 291, 292 | M | 293A, 293B | **Done** (PRs #578, #579) |
| 294 | Notifications, Audit Events & Settings UI | Backend + Frontend | 290 | M | 294A, 294B | **Done** (PRs #580, #581) |
| **Phase 39 — Admin-Approved Org Provisioning** | | | | | | See [tasks/phase39-admin-approved-provisioning.md](tasks/phase39-admin-approved-provisioning.md) |
| 295 | Access Request Entity Foundation & Migration | Backend | -- | M | 295A, 295B | **Done** (PR #582) |
| 296 | OTP Verification & Public Access Request API | Backend | 295 | M | 296A, 296B | **Done** (PR #583, #584) |
| 297 | Platform Admin Identity & Security Infrastructure | Backend | 295 | M | 297A, 297B | **Done** (PRs #585, #586) |
| 298 | Approval Pipeline & Platform Admin API | Backend | 296, 297 | M | 298A, 298B | **Done** (PRs #587, #588) |
| 299 | Keycloak Configuration & Gateway Routing | Infra | 297 | S | 299A | **Done** (PR #589) |
| 300 | Public Access Request Form (Frontend) | Frontend | 296 | M | 300A, 300B | **Done** (PRs #590, #591) |
| 301 | Platform Admin Panel (Frontend) | Frontend | 298, 300 | M | 301A, 301B | **Done** (PRs #592, #593) |
| 302 | Self-Service Org Creation Gate & JIT Provisioning Toggle | Backend + Frontend | 298 | S | 302A | **Done** (PR #594) |
| **Phase 40 — Bulk Billing & Batch Operations** | | | | | | See [tasks/phase40-bulk-billing-batch-operations.md](tasks/phase40-bulk-billing-batch-operations.md) |
| 303 | BillingRun Entity Foundation & Migration | Backend | -- | M | 303A, 303B | **Done** (PRs #595, #596) |
| 304 | Preview, Customer Discovery & Unbilled Summary | Backend | 303 | M | 304A, 304B | **Done** (PRs #597, #598) |
| 305 | Entry Selection & Cherry-Pick | Backend | 304 | S | 305A | **Done** (PR #599) |
| 306 | Batch Generation & Cancel | Backend | 305 | M | 306A, 306B | **Done** (PRs #600, #601) |
| 307 | Batch Approve, Send & Notifications | Backend | 306 | M | 307A, 307B | **Done** (PRs #602, #603) |
| 308 | Retainer Batch Close | Backend | 306 | S | 308A | **Done** (PR #604) |
| 309 | Billing Run List & Detail Pages (Frontend) | Frontend | 307 | M | 309A, 309B | **Done** (PRs #605, #606) |
| 310 | Billing Run Wizard (Frontend) | Frontend | 309 | L | 310A, 310B, 310C | **Done** (PRs #607, #608, #609) |
| 311 | Billing Settings & Polish (Frontend) | Frontend | 309 | S | 311A | **Done** (PR #610) |
| **Phase 41 — Organisation Roles & Capability-Based Permissions** | | | | | | See [tasks/phase41-org-roles-capabilities.md](tasks/phase41-org-roles-capabilities.md) |
| 312 | OrgRole Entity Foundation & Migration | Backend | -- | M | 312A, 312B | **Done** (PRs #636, #637) |
| 313 | Capability Resolution & Authorization Infrastructure | Backend | 312 | M | 313A, 313B | **Done** (PRs #638, #639) |
| 314 | @PreAuthorize Migration (Batch 1: Financial, Invoicing, Project) | Backend | 313 | M | 314A, 314B | **Done** (PRs #640, #641) |
| 315 | @PreAuthorize Migration (Batch 2: Customer, Automation, Resource, Team) | Backend | 313 | M | 315A, 315B | **Done** (PRs #642, #643) |
| 316 | OrgRole CRUD API & Member Role Assignment | Backend | 312 | M | 316A, 316B | **Done** (PRs #644, #645) |
| 317 | Audit Events & Notifications | Backend | 316 | S | 317A | **Done** (PR #646) |
| 318 | Frontend Capability Context & Sidebar Gating | Frontend | 313 | M | 318A, 318B | **Done** (PRs #647, #648) |
| 319 | Settings: Roles & Permissions Page | Frontend | 316, 318 | M | 319A, 319B | **Done** (PRs #649, #650) |
| 320 | Team Page: Member Role Management & Invite Extension | Frontend | 316, 318 | M | 320A, 320B | **Done** (PRs #651, #652) |
| **Phase 42 — Word Template Pipeline** | | | | | | See [tasks/phase42-word-template-pipeline.md](tasks/phase42-word-template-pipeline.md) |
| 321 | Entity Extension, Enums & Migration | Backend | -- | M | 321A, 321B | **Done** (PRs #613, #614) |
| 322 | DocxMergeService — Field Discovery & Split-Run Engine | Backend | 321 | L | 322A, 322B | **Done** (PRs #615, #616) |
| 323 | DOCX Upload, Replace & Download Endpoints | Backend | 321, 322 | M | 323A, 323B | **Done** (PRs #617, #618) |
| 324 | DOCX Generation Pipeline & PDF Conversion | Backend | 322, 323 | M | 324A, 324B | **Done** (PRs #619, #621) |
| 325 | Frontend — Upload & Template Management | Frontend | 323 | M | 325A, 325B | **Done** (PRs #622, #623) |
| 326 | Frontend — Generation Dialog & Integration | Frontend | 324, 325 | M | 326A, 326B | **Done** (PRs #624, #625) |
| **Phase 43 — UX Quality Pass: Empty States, Contextual Help & Error Recovery** | | | | | | See [tasks/phase43-ux-quality-pass.md](tasks/phase43-ux-quality-pass.md) |
| 327 | i18n Message Catalog Foundation | Frontend | -- | S | 327A | **Done** (PR #626) |
| 328 | Empty States System & Page Integration | Frontend | 327 | M | 328A, 328B | **Done** (PR #627, #628) |
| 329 | Getting Started Checklist | Both | 327 | M | 329A, 329B | **Done** (PR #629, #630) |
| 330 | Inline Contextual Help | Frontend | 327 | M | 330A, 330B | **Done** (PRs #631, #632) |
| 331 | Error Recovery & Feedback | Frontend | 327 | M | 331A, 331B | **Done** (PR #633, #634) |
| **Phase 44 — Navigation Zones, Command Palette & Settings Modernization** | | | | | | See [tasks/phase44-navigation-zones-command-palette-settings.md](tasks/phase44-navigation-zones-command-palette-settings.md) |
| 332 | Nav-Items Data Model Restructure | Frontend | -- | S | 332A | **Done** (PR #653) |
| 333 | Desktop Sidebar Zone Rendering | Frontend | 332 | M | 333A, 333B | **Done** (PRs #654, #655) |
| 334 | Mobile Sidebar Zone Rendering | Frontend | 332, 333 | S | 334A | **Done** (PR #656) |
| 335 | Command Palette (⌘K) | Frontend | 332 | M | 335A, 335B | **Done** (PRs #657, #658) |
| 336 | Settings Layout Shell & Sidebar | Frontend | -- | M | 336A, 336B | **Done** (PRs #659, #660) |
| 337 | Settings Hub Redirect & Breadcrumb Update | Frontend | 336 | S | 337A | **Done** (PR #661) |
| **Phase 45 — In-App AI Assistant (BYOAK)** | | | | | | See [tasks/phase45-in-app-ai-assistant.md](tasks/phase45-in-app-ai-assistant.md) — **Removed in Phase 86** (provider layer re-homed to `integration/ai/provider`) — archived at `horizontal-platform-final` |
| 338 | AI Key Management & Settings API | Backend | -- | M | 338A, 338B | |
| 339 | LLM Provider Abstraction & Claude Adapter | Backend | -- | M | 339A, 339B | |
| 340 | Tool Framework & Read Tools | Backend | -- | L | 340A, 340B, 340C | |
| 341 | Assistant Service & Chat API | Backend | 338, 339, 340 | M | 341A, 341B | |
| 342 | Write Tools & Confirmation Flow | Backend | 341 | M | 342A, 342B | |
| 343 | Chat UI — Panel & Message Rendering | Frontend | 341 | M | 343A, 343B | |
| 344 | Chat UI — SSE Hook, Confirmation & Settings Page | Frontend | 342, 343 | M | 344A, 344B | |
| **Phase 46 — RBAC Decoupling (Application-Managed Roles)** | | | | | | See [tasks/phase46-rbac-decoupling.md](tasks/phase46-rbac-decoupling.md) |
| 345 | PendingInvitation Entity & Invitation Service | Backend | -- | M | 345A, 345B | **Done** (PR #670) |
| 346 | MemberFilter DB-Only Role Resolution | Backend | 345 | M | 346A, 346B | **Done** (PR #671) |
| 347 | @PreAuthorize Migration (Remaining Controllers) | Backend | 346 | L | 347A, 347B, 347C | **Done** (PR #672, #673, #674) |
| 348 | Member Entity Cleanup & JwtUtils Rename | Backend | 347 | M | 348A, 348B | **Done** (PR #676) |
| 349 | KeycloakAdminClient Backend Move & Org Endpoint | Backend | 345 | M | 349A, 349B | **Done** (PR #675) |
| 350 | Gateway Authorization Removal | Gateway | 349 | M | 350A, 350B | **Done** (PR #677) |
| 351 | Frontend Capabilities-Only Authorization | Frontend | 350A | L | 351A, 351B, 351C | **Done** (PRs #678, #679, #680) |
| 352 | Mock IDP & E2E Fixture Update | Frontend/E2E | 351 | S | 352A | **Done** (PR #681) |
| 353 | Cleanup — Remove ROLE_ORG_* & Role Sync | Backend | 351 | S | 353A, 353B | **Done** (PR #682) |
| **Phase 47 — Vertical QA: Small SA Accounting Firm** | | | | | | See [tasks/phase47-vertical-qa-accounting.md](tasks/phase47-vertical-qa-accounting.md) — **Removed in Phase 86** — archived at `horizontal-platform-final` |
| 354 | Vertical Profile Infrastructure + Field & Compliance Packs | Backend | -- | M | 354A | **Done** (PR #684) |
| 355 | Document Template Pack + Clause Pack | Backend | -- | M | 355A | **Done** (PR #683) |
| 356 | Automation Templates + Request Pack + Profile Manifest | Backend + Frontend | -- | S | 356A | **Done** (PR #685) |
| 357 | 90-Day Lifecycle Script + Agent Execution | Process | 354, 355, 356 | L | 357A | **Done** (PR #686) |
| 358 | Founder Walkthrough Guide + Gap Consolidation | Process | 357 | M | 358A | |
| **Phase 48 — QA Gap Closure (Automation Wiring, SA Invoice, Org Settings, Bulk UX)** | | | | | | See [tasks/phase48-qa-gap-closure.md](tasks/phase48-qa-gap-closure.md) |
| 359 | Automation Wiring: PROPOSAL_SENT + CUSTOMER_STATUS_CHANGED (GAP-001, GAP-003) | Backend | -- | M | 359A | **Done** (PR #704) |
| 360 | Field Date Scanner + FIELD_DATE_APPROACHING Trigger (GAP-002) | Backend | 359 | M | 360A, 360B | **Done** (PRs #705, #706) |
| 361 | SA Invoice Template Wiring (GAP-016) | Backend | -- | S | 361A | **Done** (PR #707) |
| 362 | Proposal Summary Backend + Dashboard Frontend (GAP-013) | Both | -- | M | 362A, 362B | **Done** (PRs #708, #709) |
| 363 | Org Settings Hub Page (GAP-008A) | Frontend | -- | S | 363A | **Done** (PR #710) |
| 364 | Terminology Overrides (GAP-005) | Frontend | -- | M | 364A, 364B | **Done** (PRs #711, #712) |
| 365 | Bulk Time Entry Backend (GAP-015) | Backend | -- | M | 365A | **Done** (PR #713) |
| 366 | Bulk Time Entry Frontend — Weekly Grid (GAP-015) | Frontend | 365 | L | 366A, 366B | **Done** (PRs #714, #715) |
| **Phase 49 — Vertical Architecture: Module Guard, Profile System & First Vertical Profiles** | | | | | | See [tasks/phase49-vertical-architecture.md](tasks/phase49-vertical-architecture.md) |
| 367 | OrgSettings Extension + Module Guard + V75 Migration | Backend | — | S | 367A | **Done** (PR #759) |
| 368 | Profile Registry, Module Registry, Controllers & Provisioning | Backend | 367 | M | 368A, 368B | **Done** (PR #760, #761) |
| 369 | Legal Module Stub Controllers | Backend | 367 | S | 369A | **Done** (PR #762) |
| 370 | Frontend OrgProfileProvider + ModuleGate + Sidebar | Frontend | 367 | S | 370A | **Done** (PR #763) |
| 371 | Legal Stub Pages + Conditional Sections + Settings Profile Switching | Frontend | 368, 370 | M | 371A, 371B | **Done** (PRs #764, #765) |
| 372 | Legal Terminology + End-to-End Integration Tests | Backend + Frontend | 368, 369, 370 | S | 372A, 372B | **Done** (PRs #766, #767) |
| **Phase 50 — Data Protection Compliance** | | | | | | See [tasks/phase50-data-protection-compliance.md](tasks/phase50-data-protection-compliance.md) |
| 373 | Foundation: V76 Migration, OrgSettings Extension, JurisdictionDefaults | Backend | — | S | 373A | **Done** (PR #768) |
| 374 | Data Export Extension | Backend | 373 | M | 374A, 374B | **Done** (PRs #769, #770) |
| 375 | Anonymization Extension | Backend | 373, 374 | M | 375A, 375B | **Done** (PRs #771, #772) |
| 376 | Retention Extension | Backend | 373 | M | 376A, 376B | **Done** (PRs #773, #774) |
| 377 | DSAR Extension | Backend | 373 | S | 377A | **Done** (PR #775) |
| 378 | Processing Activity CRUD + PAIA Manual Generation | Backend | 373 | M | 378A, 378B | **Done** (PRs #776, #777) |
| 379 | Frontend: Data Protection Settings Tab + DSAR Page | Frontend | 373–378 | L | 379A, 379B, 379C | **Done** (PRs #778, #779, #780) |
| 380 | Frontend: Customer Data Protection Actions | Frontend | 374, 375, 379 | M | 380A | **Done** (PR #781) |
| **Phase 51 — Accounting Practice Management Essentials** | | | | | | See [tasks/phase51-accounting-practice-essentials.md](tasks/phase51-accounting-practice-essentials.md) — **Removed in Phase 86** — archived at `horizontal-platform-final` |
| 381 | Foundation: V81 Migration, DeadlineTypeRegistry, FilingStatus, Module Registration | Backend | -- | M | 381A, 381B | **Done** (PRs #790, #791) |
| 382 | Deadline Calculation Service + Controller | Backend | 381 | M | 382A, 382B | **Done** (PRs #792, #793) |
| 383 | Post-Schedule Actions (Engagement Kickoff) | Backend | 381 | M | 383A, 383B | **Done** (PRs #794, #795) |
| 384 | Profile Pack Seeders (Rate + Schedule) | Backend | 381 | M | 384A, 384B | **Done** (PRs #796, #797) |
| 385 | Frontend: Deadline Calendar Page | Frontend | 382 | L | 385A, 385B | **Done** (PRs #798, #799) |
| 386 | Frontend: Schedule Actions UI + Seeding Feedback + Dashboard Widget | Frontend | 383, 384, 385 | M | 386A, 386B | **Done** (PRs #800, #801) |
| **Phase 52 — In-App AI Assistant (BYOAK)** | | | | | | See [tasks/phase52-in-app-ai-assistant.md](tasks/phase52-in-app-ai-assistant.md) — **Removed in Phase 86** (provider layer re-homed to `integration/ai/provider`) — archived at `horizontal-platform-final` |
| 387 | LLM Provider Abstraction: Interface, Records, Registry, Anthropic Adapter | Backend | -- | M | 387A, 387B | **Done** (PRs #802, #803) |
| 388 | Tool Framework + Read Tools (Batch 1: Core Entities) | Backend | 387A | M | 388A, 388B | **Done** (PRs #804, #805) |
| 389 | Read Tools (Batch 2: Financial + Search) + System Guide | Backend | 388A | M | 389A | **Done** (PR #806) |
| 390 | Assistant Service + Chat API + Confirmation Flow | Backend | 387, 388, 389 | L | 390A, 390B | **Done** (PRs #807, #808) |
| 391 | Frontend Chat UI: Provider, Panel, Trigger, SSE Hook | Frontend | 390 | L | 391A, 391B | **Done** (PRs #809, #810) |
| 392 | Write Tools + Settings Enhancement | Both | 390, 391 | M | 392A, 392B | **Done** (PRs #811, #812) |
| **Phase 53 — Dashboard Polish, Navigation Cleanup & Print-Accurate Previews** | | | | | | See [tasks/phase53-dashboard-polish-nav-cleanup.md](tasks/phase53-dashboard-polish-nav-cleanup.md) |
| 393 | Chart Component Library & Foundation | Frontend | -- | M | 393A, 393B | **Done** (PRs #813, #814) |
| 394 | Dashboard Redesigns | Frontend | 393A | L | 394A, 394B | **Done** (PRs #815, #816) |
| 395 | Project Detail & Document Preview | Frontend | 393A (395A only) | M | 395A, 395B | **Done** (PRs #817, #818) |
| 396 | Test Updates & Visual Baselines | Frontend | 393-395 | S | 396A | **Done** (PR #819) |
| **Phase 55 — Legal Foundations: Court Calendar, Conflict Check & LSSA Tariff** | | | | | | See [tasks/phase55-legal-foundations.md](tasks/phase55-legal-foundations.md) |
| 397 | Foundation: V83 Migration + V16 Global + RBAC Capabilities + Module Registration | Backend | -- | M | 397A, 397B | |
| 398 | Court Date Entity + Service + Controller | Backend | 397 | M | 398A, 398B | |
| 399 | Prescription Tracker + Reminder Job | Backend | 398 | M | 399A, 399B | |
| 400 | Adverse Party Registry + CRUD | Backend | 397 | M | 400A, 400B | |
| 401 | Conflict Check Service + Search Algorithm | Backend | 400 | M | 401A, 401B | |
| 402 | Tariff Schedule Entity + Service + CRUD | Backend | 397 | M | 402A, 402B | |
| 403 | Invoice Tariff Integration + InvoiceLine Extension | Backend | 402 | S | 403A | |
| 404 | Legal Pack Content + Tariff Seed Data | Backend | 397 | M | 404A, 404B | |
| 405 | Frontend: Court Calendar + Prescription Pages | Frontend | 398, 399 | L | 405A, 405B | |
| 406 | Frontend: Conflict Check + Adverse Party Pages | Frontend | 400, 401 | L | 406A, 406B | |
| 407 | Frontend: Tariff Pages + Invoice Tariff Selector | Frontend | 402, 403 | M | 407A, 407B | |
| 408 | Frontend: Project Detail Tabs + Sidebar + Dashboard Widget | Frontend | 405, 406, 407 | M | 408A | |
| 409 | Multi-Vertical Coexistence Tests | Backend + Frontend | 397-408 | S | 409A | |
| **Phase 56 — Production Infrastructure & Deployment Pipeline** | | | | | | See [tasks/phase56-production-infrastructure.md](tasks/phase56-production-infrastructure.md) |
| 410 | Terraform Foundation: Naming, Secrets, State Bucket & Bootstrap | Infra | -- | M | 410A, 410B | **Done** (PR #854) |
| 411 | Data Layer: RDS PostgreSQL + ElastiCache Redis | Infra | 410 | M | 411A, 411B | **Done** (PR #855, #856) |
| 412 | Service Extension: ECR, Security Groups, IAM for 5 Services | Infra | 410 | L | 412A, 412B, 412C | **Done** (PRs #857, #858, #859) |
| 413 | ECS Services + ALB Routing Restructure | Infra | 411, 412 | L | 413A, 413B | **Done** (PRs #860, #861) |
| 414 | Keycloak Deployment: ECS Task, Database, Realm Import | Infra + Config | 411, 413 | M | 414A, 414B | **Done** (PRs #862, #863) |
| 415 | Dockerfile Hardening: Health Checks, JAR Fixes, Build Args | Docker | -- | S | 415A | **Done** (PR #864) |
| 416 | CI/CD Pipeline: OIDC, Image Promotion, Terraform Workflow | CI/CD | 412 | L | 416A, 416B, 416C | **Done** (PRs #865, #866, #867) |
| 417 | Observability: Alarms, SNS, Dashboards, Structured Logging | Infra + Config | 413 | M | 417A, 417B | **Done** (PRs #868, #869) |
| 418 | DNS, SSL & Production Cutover | Infra | 413, 416, 417 | M | 418A, 418B | **Done** (PRs #870, #871) |
| **Phase 57 — Tenant Subscription Payments** | | | | | | See [tasks/phase57-tenant-subscription-payments.md](tasks/phase57-tenant-subscription-payments.md) — **PayFast parts removed in Phase 86** (subscription lifecycle, guard, expiry kept — ADR-335) — archived at `horizontal-platform-final` |
| 419 | Data Model & Config Foundation | Backend | -- | M | 419A, 419B | **Done** (PRs #872, #873) |
| 420 | Subscription Lifecycle Service & Billing API | Backend | 419 | L | 420A, 420B | **Done** (PRs #874, #875) |
| 421 | PayFast Platform Integration | Backend | 419, 420 | M | 421A, 421B | **Done** (PRs #876, #877) |
| 422 | Read-Only Enforcement & Scheduled Jobs | Backend | 419, 420 | M | 422A, 422B | **Done** (PRs #878, #879) |
| 423 | Frontend Billing Page & Components | Frontend | 420 | M | 423A, 423B | **Done** (PRs #880, #881) |
| 424 | Frontend Banner, Context & Error Interceptor | Frontend | 423 | M | 424A, 424B | **Done** (PRs #882, #883) |
| 425 | Backend Cleanup — Dead Tier Code | Backend | 419-422 | M | 425A, 425B | **Done** (PRs #884, #885) |
| 426 | Frontend Cleanup — Dead Tier Components & Test Refs | Frontend | 423, 424 | S | 426A | **Done** (PR #886) |
| **Phase 58 — Demo Readiness & Admin Billing Controls** | | | | | | See [tasks/phase58-demo-readiness-admin-billing.md](tasks/phase58-demo-readiness-admin-billing.md) |
| 427 | Billing Method Dimension | Backend | -- | M | 427A, 427B | **Done** (PRs #887, #888) |
| 428 | Admin Billing Management | Backend + Frontend | 427 | L | 428A, 428B | **Done** (PRs #889, #890) |
| 429 | Demo Tenant Provisioning | Backend + Frontend | 427 | L | 429A, 429B | **Done** (PRs #891, #892) |
| 430 | Demo Data Seeding | Backend | 429 | L | 430A, 430B, 430C | **Done** (PRs #893, #894, #895) |
| 431 | Demo Tenant Cleanup | Backend + Frontend | 427 | L | 431A, 431B | **Done** (PRs #896, #897) |
| **Phase 59 — User Help Documentation Site** | | | | | | See [tasks/phase59-user-help-documentation.md](tasks/phase59-user-help-documentation.md) — **Removed in Phase 86** — archived at `horizontal-platform-final` |
| 432 | Doc Site Scaffold & Home Page | Docs | -- | M | 432A, 432B | **Done** (PRs #898, #899) |
| 433 | Getting Started & Core Feature Guides | Docs (Content) | 432 | M | 433A, 433B | **Done** (PRs #900, #901) |
| 434 | Admin & Settings Guides | Docs (Content) | 432 | S | 434A | **Done** (PR #902) |
| 435 | P1 Feature Guides | Docs (Content) | 432 | M | 435A, 435B | **Done** (PRs #903, #904) |
| 436 | P2 Features & Vertical Guides | Docs (Content) | 432 | M | 436A, 436B | **Done** (PRs #905, #906) |
| 437 | Frontend Contextual Deep-Links | Frontend | 432 | M | 437A, 437B | **Done** (PRs #907, #908) |
| **Phase 60 — Trust Accounting (Legal Practice Act Section 86)** | | | | | | See [tasks/phase60-trust-accounting.md](tasks/phase60-trust-accounting.md) |
| 438 | Foundation: V85 Migration + Module Registration + RBAC Capabilities | Backend | -- | M | 438A, 438B | **Done** (PRs #921, #922) |
| 439 | TrustAccount + LpffRate Entity + Service + Controller | Backend | 438 | M | 439A, 439B | **Done** (PRs #923, #924) |
| 440 | TrustTransaction + ClientLedgerCard Entity + Deposit/Transfer Service | Backend | 439 | L | 440A, 440B | **Done** (PRs #925, #926) |
| 441 | Approval Workflow + Payment/FeeTransfer/Refund Recording | Backend | 440 | L | 441A, 441B | **Done** (PRs #928, #929) |
| 442 | Transaction Controller + Approval Endpoints + Client Ledger Controller | Backend | 441 | M | 442A, 442B | **Done** (PRs #931, #932) |
| 443 | Bank Statement Import + CSV Parsers | Backend | 439 | M | 443A, 443B | **Done** (PRs #933, #934) |
| 444 | Auto-Matching + Manual Matching + Reconciliation | Backend | 440, 443 | L | 444A, 444B | **Done** (PRs #935, #936) |
| 445 | Interest Calculation + Posting | Backend | 440 | L | 445A, 445B | **Done** (PRs #937, #938) |
| 446 | Trust Investments | Backend | 441 | M | 446A, 446B | **Done** (PRs #939, #940) |
| 447 | Trust Reports (Section 35) + Event/Notification Handlers | Backend | 442, 444, 445, 446 | M | 447A, 447B | **Done** (PRs #941, #942) |
| 448 | Frontend: Trust Dashboard + Transaction Entry + Approval UX | Frontend | 442 | L | 448A, 448B | **Done** (PRs #944, #945) |
| 449 | Frontend: Client Ledger + Reconciliation Split-Pane | Frontend | 442, 444 | L | 449A, 449B | **Done** (PRs #947, #948) |
| 450 | Frontend: Interest + Investments + Reports Pages | Frontend | 445, 446, 447 | M | 450A, 450B | **Done** (PRs #951, #952) |
| 451 | Frontend: Matter/Customer Trust Tabs + Settings + Sidebar + Coexistence Tests | Frontend | 448, 449, 450 | M | 451A, 451B | **Done** (PRs #954, #956) |
| **Phase 61 — Legal Compliance Refinements: Section 86 Investment Distinction & KYC Verification** | | | | | | See [tasks/phase61-legal-compliance-refinements.md](tasks/phase61-legal-compliance-refinements.md) |
| 452 | Foundation: V86 Migration + InvestmentBasis Enum + TrustAccountingConstants | Backend | -- | S | 452A | **Done** (PR #957) |
| 453 | Interest Calculation Basis Distinction + Audit Trail | Backend | 452 | M | 453A, 453B | **Done** (PR #958) |
| 454 | Investment Register Report + Section 35 Data Pack Updates | Backend | 453 | S | 454A | **Done** (PR #959) |
| 455 | Frontend: Investment Form + Register + Interest Table Updates | Frontend | 453 | M | 455A | **Done** (PR #960) |
| 456 | KYC Adapter Infrastructure: Port, Adapters, Service | Backend | 452 | M | 456A, 456B | **Done** (PR #961) |
| 457 | KYC Controller + Integration Status Endpoint | Backend | 456 | S | 457A | **Done** (PR #962) |
| 458 | Frontend: KYC Verification Dialog + Checklist Integration + Settings Card | Frontend | 457 | M | 458A, 458B | **Done** (PR #963) |
| **Phase 63 — Custom Field Graduation** | | | | | | See [tasks/phase63-custom-field-graduation.md](tasks/phase63-custom-field-graduation.md) |
| 459 | Foundation: Migration + Customer Entity/DTO Updates | Backend | -- | M | 459A, 459B | **Done** (PR #984) |
| 460 | Project/Task/Invoice Entity/DTO Updates + Enums | Backend | 459A | S | 460A | **Done** (PR #985) |
| 461 | Service Layer Updates: Conflict Check, Deadline, Prerequisite | Backend | 459, 460 | M | 461A, 461B | **Done** (PR #986) |
| 462 | Template Context Builders + Variable Metadata + Pack JSON Cleanup | Backend | 459, 460 | M | 462A, 462B | **Done** (PR #987) |
| 463 | Frontend: Customer Form Restructuring + Detail Page | Frontend | 459B, 461 | M | 463A, 463B | **Done** (PR #988) |
| 464 | Frontend: Project/Task/Invoice Form + Detail Updates | Frontend | 460, 461 | M | 464A, 464B | **Done** (PR #989) |
| **Phase 64 — Legal Vertical QA: Terminology, Matter Templates & 90-Day Lifecycle** | | | | | | See [tasks/phase64-legal-vertical-qa.md](tasks/phase64-legal-vertical-qa.md) |
| 465 | Legal Terminology Map Fix & Extension | Frontend | -- | S | 465A | **Done** (PR #964) |
| 466 | Matter-Type Project Template Seeder | Backend | -- | M | 466A, 466B | **Done** (PR #965) |
| 467 | Screenshot Infrastructure + Regression Baselines | E2E/Frontend | -- | S | 467A | **Done** (PR #966) |
| 468 | 90-Day Lifecycle Script Finalization | Process | 465, 466 | M | 468A | **Done** (PR #967) |
| 469 | Lifecycle Execution + Gap Report | Process/E2E | 467, 468 | L | 469A, 469B | **Done** (PR #968) |
| **Phase 62 — Feature Module Gating (Progressive Disclosure)** | | | | | | See [tasks/phase62-feature-module-gating.md](tasks/phase62-feature-module-gating.md) |
| 470 | Module Registry Extension + Toggle API | Backend | -- | M | 470A, 470B | **Done** (PR #990) |
| 471 | Service-Layer Guards for Horizontal Modules | Backend | 470 | M | 471A | **Done** (PR #991) |
| 472 | Settings Features Page + Nav Gating | Frontend | 470 | M | 472A, 472B | **Done** (PR #992) |
| **Phase 65 — Kazi Packs Catalog & Install Pipeline** | | | | | | See [tasks/phase65-packs-catalog-install-pipeline.md](tasks/phase65-packs-catalog-install-pipeline.md) |
| 473 | PackInstall Entity + Migrations | Backend | -- | M | 473A, 473B | **Done** (PR #1040) |
| 474 | PackInstaller Interface + Implementations | Backend | 473 | M | 474A, 474B | **Done** (PR #1041) |
| 475 | PackCatalogService + PackInstallService | Backend | 474 | M | 475A | **Done** (PR #1042) |
| 476 | Profile Provisioning Refactor | Backend | 475 | M | 476A | **Done** (PR #1043) |
| 477 | PackCatalogController + REST API | Backend | 475 | S | 477A | **Done** (PR #1044) |
| 478 | Frontend: Settings > Packs Page | Frontend | 477 | M | 478A, 478B | **Done** (PR #1045) |
| 479 | Integration Tests + E2E | E2E | 477, 478 | S | 479A | **Done** (PR #1046) |
| **Phase 66 — `consulting-za` Vertical Profile (Pack-Only Agency Content)** | | | | | | See [tasks/phase66-consulting-vertical-profile.md](tasks/phase66-consulting-vertical-profile.md) — **Removed in Phase 86** — archived at `horizontal-platform-final` |
| 480 | Profile Manifest + Field Packs | Backend | -- | S | 480A | **Done** (PR #1047) |
| 481 | Rate Pack + Project Template Pack | Backend | 480 | M | 481A, 481B | **Done** (PR #1048) |
| 482 | Automation Pack + Document Template Pack | Backend | 481 | L | 482A, 482B | **Done** (PR #1049) |
| 483 | Clause Pack + Request Pack | Backend | 482 | M | 483A, 483B | **Done** (PR #1050) |
| 484 | Terminology Key + Team Utilization Widget | Frontend | 480 | M | 484A, 484B | **Done** (PR #1051) |
| 485 | QA Lifecycle Retarget + Screenshot Baselines | E2E/Process | 480–484 | M | 485A, 485B | **Done** (PR #1052) |
| **Phase 67 — Legal Depth II: Daily Operational Loop** | | | | | | See [tasks/phase67-legal-depth-ii.md](tasks/phase67-legal-depth-ii.md) |
| 486 | Disbursement Entity + Service + Module Registration | Backend | -- | M | 486A, 486B | **Done** (PRs #1067, #1068) |
| 487 | Disbursement Invoicing Integration | Backend | 486, 489A | M | 487A, 487B | **Done** (PRs #1071, #1072) |
| 488 | Disbursement Frontend | Frontend | 486, 487 | M | 488A, 488B | **Done** (PRs #1073, #1074) |
| 489 | Matter Closure Workflow (Backend) | Backend | 486A | L | 489A, 489B | **Done** (PRs #1069, #1070) |
| 490 | Matter Closure Frontend | Frontend | 489 | M | 490A, 490B | **Done** (PRs #1075, #1076) |
| 491 | Statement of Account | Both | 486B | M | 491A, 491B | **Done** (PRs #1077, #1078) |
| 492 | Conveyancing Pack | Backend | 489A | M | 492A, 492B | **Done** (PRs #1079, #1080) |
| 493 | QA Capstone — Lifecycle + Screenshots + Gap Report | E2E/Process | 486–492 | L | 493A | **Done** (PR #1081) |
| **Phase 68 — Portal Redesign & Vertical Parity** | | | | | | See [tasks/phase68-portal-redesign-vertical-parity.md](tasks/phase68-portal-redesign-vertical-parity.md) |
| 494 | Portal Session Context + Nav Shell | Both | -- | M | 494A, 494B | **Done** |
| 495 | Portal Trust Ledger View (legal-za) | Both | 494A | M | 495A, 495B | **Done** |
| 496 | Portal Retainer Usage View (legal-za + consulting-za) | Both | 494A | M | 496A, 496B | **Done** |
| 497 | Portal Deadline Visibility (accounting-za + legal-za) | Both | 494A | M | 497A, 497B | **Done** |
| 498 | Portal Notifications (digest + per-event + preferences) | Both | 495A or 496A or 497A | L | 498A, 498B, 498C | |
| 499 | Mobile Polish & Responsive Pass | Frontend | 494B, 495B, 496B, 497B, 498B | M | 499A, 499B | 499A **Done** (PR #1093) |
| 500 | Client-POV 90-Day QA Capstone + Screenshots + Gap Report | E2E/Process | 494–499 | L | 500A, 500B | **Done** (PRs #1095, #1096) |
| **Phase 69 — Firm Audit View (Admin Surface)** | | | | | | See [tasks/phase69-firm-audit-view.md](tasks/phase69-firm-audit-view.md) |
| 501 | Audit Metadata Registry + Severity / Group Foundation | Backend | -- | M | 501A | **Done** (PR #1273) |
| 502 | Audit Facets API + Severity-Filtered List | Backend | 501 | M | 502A, 502B | **Done** (PRs #1274, #1275) |
| 503 | Audit Export — CSV Streaming + Reflexive Audit | Backend | 501, 502A | M | 503A | **Done** (PR #1276) |
| 504 | Audit Export — PDF via Tiptap Pipeline | Backend | 501, 502A, 503A | M | 504A | **Done** (PR #1277) |
| 505 | DSAR Audit-Trail Folder Integration | Backend | 501 | M | 505A | **Done** (PR #1278) |
| 506 | Global Audit Log Page — Shell, Filters, Row Expansion, Presets, Export | Frontend | 502B | L | 506A, 506B | **Done** (PRs #1279, #1280) |
| 507 | `<AuditTimeline>` Component + 3 Detail Page Tabs (Customer / Project / Invoice) | Frontend | 502B, 506A | M | 507A | **Done** (PR #1281) |
| 508 | Matter Closure Override Audit Surface (Backend + Frontend, Scope B′) | Both | 507A | M | 508A, 508B | **Done** (PRs #1282, #1283) |
| 509 | Sensitive-Events Dashboard Widget | Frontend | 502B, 506B | S | 509A | **Done** (PR #1284) |
| 510 | Admin-POV 30-Day QA Capstone + Screenshots + Gap Report | E2E/Process | 501–509 | L | 510A, 510B | |
| **Phase 70 — Specialist AI Assistants** | | | | | | See [tasks/phase70-specialist-ai-assistants.md](tasks/phase70-specialist-ai-assistants.md) — **Removed in Phase 86** — archived at `horizontal-platform-final` |
| 511 | Specialist Framework + Inline Launcher Infrastructure | Both | Phase 52, Phase 41/46 | M | 511A, 511B | **Done** (PRs #1290, #1291) |
| 512 | Billing Assistant (Polish + Grouping) | Both | 511A, 515A | M | 512A, 512B | **Done** (PRs #1294, #1295) |
| 513 | Intake Assistant + Vision Fallback | Both | 511A, 515A | L | 513A, 513B | **Done** (PRs #1296, #1297) |
| 514 | Inbox Assistant + Activity Window | Both | 511A, 515A | M | 514A, 514B | **Done** (PRs #1298, #1299) |
| 515 | Automation Hook + Invocation Entity + Review Queue | Both | Phase 37 | L | 515A, 515B, 515C | **Done** (PRs #1292, #1300, #1301) |
| 516 | QA Capstone — SA Admin POV 30-Day Script | E2E/Process | 511–515 | L | 516A, 516B | |
| **Phase 71 — Xero Accounting Integration (One-Way Sync)** | | | | | | See [tasks/phase71-xero-accounting-integration.md](tasks/phase71-xero-accounting-integration.md) |
| 517 | Migration + Entities + Repositories + Port Extensions | Backend | -- | L | 517A, 517B | Done (PR #1325, #1326) |
| 518 | AccountingSyncService + Worker + Event Listeners | Backend | 517 | L | 518A, 518B | Done (PR #1327, #1329) |
| 519 | XeroApiClient + XeroOAuthService | Backend | 517A | M | 519A | Done (PR #1328) |
| 520 | XeroAccountingProvider Adapter + Mappers | Backend | 517A, 519A | M | 520A, 520B | Done (PR #1330, #1331) |
| 521 | Trust Boundary Guard | Backend | 518A | S | 521A | **Done** (PR #1332) |
| 522 | Payment Pull (Poll Worker Completion) | Backend | 518A, 520A | M | 522A | **Done** (PR #1333) |
| 523 | One-Time Customer Import | Backend | 519A, 520A | S | 523A | **Done** (PR #1334) |
| 524 | Frontend — Connection Management + Settings | Both | 519A, 520B | L | 524A, 524B | **Done** (PR #1335, #1336) |
| 525 | Frontend — Sync Log + Status Chips | Both | 518A, 524A | L | 525A, 525B | **Done** (PRs #1337, #1338) |
| **Phase 72 — AI Foundation + Client Intelligence (FICA & Matter Intake)** | | | | | | See [tasks/phase72-ai-foundation-client-intelligence.md](tasks/phase72-ai-foundation-client-intelligence.md) |
| 526 | AiProvider Evolution + AnthropicAiProvider | Backend | -- | L | 526A, 526B | **Done** — 526A (PR #1313), 526B (PR #1314) |
| 527 | AiFirmProfile Entity + API + Frontend | Both | 526A | L | 527A, 527B | **Done** — 527A (PR #1315), 527B (PR #1319) |
| 528 | AiExecution + AiExecutionGate + Cost Metering | Backend | 527A | L | 528A, 528B | **Done** — 528A (PR #1316), 528B (PR #1317) |
| 529 | Skill Execution Infrastructure + StubAiProvider | Backend | 526A, 528A | M | 529A, 529B | **Done** — 529A (PR #1318), 529B (PR #1320) |
| 530 | FICA Verification Skill (Backend + Frontend) | Both | 529A | L | 530A, 530B | **Done** — 530A (PR #1321), 530B (PR #1322) |
| 531 | Matter Intake Skill (Backend + Frontend) | Both | 529A | L | 531A, 531B | **Done** — 531A (PR #1323), 531B (PR #1324) |
| **Phase 73 — Matter Detail Page Redesign (Sidebar + Grouped Tabs)** | | | | | | See [tasks/phase73-matter-detail-redesign.md](tasks/phase73-matter-detail-redesign.md) |
| 532 | Layout Shell + Sidebar | Frontend | -- | L | 532A, 532B | **Done** — 532A (PR #1339), 532B (PR #1340) |
| 533 | Grouped Tab Bar | Frontend | -- | M | 533A, 533B | **Done** — 533A (PR #1341), 533B (PR #1342) |
| 534 | Overview Tab Redesign | Frontend | 532 | M | 534A | **Done** (PR #1343) |
| 535 | Action Button Relocation | Frontend | 532 | M | 535A | **Done** (PR #1344) |
| 536 | Responsive Behaviour + Polish | Frontend | 532, 533 | M | 536A | **Done** (PR #1345) |
| 537 | QA Testplan Updates | Frontend | 532-536 | S | 537A | **Done** (PR #1346) |
| **Phase 74 — AI Intelligence Suite: Contract Review, Drafting & Compliance Audit** | | | | | | See [tasks/phase74-ai-intelligence-suite.md](tasks/phase74-ai-intelligence-suite.md) |
| 538 | V127 Migration + Document Provenance | Backend | -- | M | 538A, 538B | **Done** (PR #1359) |
| 539 | Contract Review Skill (Backend) | Backend | 538A | L | 539A, 539B | **Done** (PRs #1360, #1361) |
| 540 | Drafting Skill (Backend) | Backend | 538A | L | 540A, 540B | **Done** (PRs #1362, #1363) |
| 541 | Compliance Data Collector + Audit Skill (Backend) | Backend | 538A | L | 541A, 541B | **Done** (PRs #1364, #1365) |
| 542 | Compliance Audit Persistence + Finding Lifecycle | Backend | 538A, 541A | L | 542A, 542B | **Done** (PRs #1366, #1367) |
| 543 | Gate Executors + StubAiProvider Extensions | Backend | 539A, 540A, 541A, 542A | M | 543A | **Done** (PR #1368) |
| 544 | Contract Review Frontend | Frontend | 539A | M | 544A | **Done** (PR #1369) |
| 545 | Drafting Frontend | Frontend | 540A | M | 545A | **Done** (PR #1370) |
| 546 | Compliance Dashboard Extension (Frontend) | Frontend | 542A | L | 546A, 546B | **Done** (PR #1371) |
| **Phase 75 — Scalability: Job Queue Fanout + Shard-Aware DB Resolver** | | | | | | See [tasks/phase75-scalability-job-queue-sharding.md](tasks/phase75-scalability-job-queue-sharding.md) |
| 547 | Job Queue Entity Foundation + Migration | Backend | -- | M | 547A, 547B | **Done** (PR #1372) |
| 548 | Job Worker + Handler Infrastructure | Backend | 547 | M | 548A, 548B | **Done** (PR #1373) |
| 549 | Scheduler Migration Batch 1 (5 High-Frequency Jobs) | Backend | 548 | M | 549A, 549B | **Done** (PR #1374) |
| 550 | Scheduler Migration Batch 2 (14 Remaining Jobs) + Admin API | Backend | 549 | L | 550A, 550B, 550C | **Done** (PRs #1375, #1376, #1377) |
| 551 | Shard Config + Registry + Migration | Backend | -- | M | 551A, 551B | **Done** (PR #1378) |
| 552 | Shard-Aware Connection Provider | Backend | 551 | M | 552A, 552B | **Done** (PR #1379) |
| 553 | Shard-Aware Request Scopes + Filter + Runner | Backend | 551, 552 | S | 553A | **Done** (PR #1380) |
| 554 | Shard-Aware Provisioning + Flyway | Backend | 551, 552, 553 | M | 554A, 554B | **Done** (PR #1381) |
| 555 | Integration Tests + Observability | Backend | 550, 554 | M | 555A, 555B | **Done** (PR #1382) |
| **Phase 77 — Customer Detail Page Redesign** | | | | | | See [tasks/phase77-customer-detail-redesign.md](tasks/phase77-customer-detail-redesign.md) |
| 556 | Shared Component Extraction | Frontend | -- | M | 556A, 556B | **Done** (PR #1391) |
| 557 | ClientHeaderCard + ClientOverflowMenu | Frontend | -- | M | 557A, 557B | **Done** (PR #1392) |
| 558 | CustomerGroupedTabs + Tab Panels | Frontend | 556 | M | 558A, 558B | **Done** (PR #1393) |
| 559 | ClientOverviewTab | Frontend | -- | S | 559A | **Done** (PR #1394) |
| 560 | Page Integration + Polish | Frontend | 556, 557, 558, 559 | L | 560A, 560B | **Done** (PRs #1395, #1396) |
| 561 | QA Testplan Updates | Frontend | 556-560 | S | 561A | **Done** (PR #1397) |
| **Phase 78 — Kazi MCP Server (Read-Only Grounded Context for the Firm's Own Claude)** | | | | | | See [tasks/phase78-mcp-server.md](tasks/phase78-mcp-server.md) |
| 562 | MCP Runtime + Transport + Auth Skeleton | Backend | -- | L | 562A, 562B, 562C | **Done** — 562A (PR #1454), 562B (PR #1455), 562C (PR #1456) |
| 563 | Read Catalogue Batch 1 — Project-Access + Org-Wide Tools | Backend | 562 | L | 563A, 563B | **Done** — 563A, 563B (PR #1457) |
| 564 | Read Catalogue Batch 2 — Capability-Gated Tools + Firm-Profile Resource | Backend | 562 | L | 564A, 564B | **Done** — 564A, 564B (PR #1458) |
| 565 | Enablement + POPIA Consent (Backend) | Backend | 562 | M | 565A, 565B | **Done** — 565A, 565B (PR #1459) |
| 566 | MCP Connector Settings Card (Frontend) | Frontend | 565 | M | 566A | **Done** (PR #1461) |
| 567 | Audit / Observability + Isolation / Read-Only Hardening | Backend | 562, 563, 564, 565 | M | 567A, 567B | **Done** — 567A, 567B (PR #1462) |
| **Phase 79 — Session Lifecycle & Auth Experience Hardening** | | | | | | See [tasks/phase79-session-auth-hardening.md](tasks/phase79-session-auth-hardening.md) |
| 568 | Session/Token Lifetimes + Gateway Session Alignment | keycloak-config + gateway | -- | S | 568A, 568B | **Done** (PR #1482) |
| 569 | Graceful Expiry Funnel + Branded `/sign-in` Route + Return-To | Frontend | 568 | L | 569A, 569B | **Done** (PR #1483) |
| 570 | Branded `/signed-out` Page + Logout Redirect Wiring (+ optional PII-log) | Frontend + gateway | 569 | M | 570A, 570B | **Done** (PR #1484) |
| 571 | Change-Password via `kc_action=UPDATE_PASSWORD` | gateway + Frontend | 572 | M | 571A, 571B | **Done** (PR #1486) |
| 572 | Keycloak Theme Visible-Brand Rebrand + Page Coverage | theme | -- | M | 572A, 572B | **Done** (PR #1485) |
| **Phase 80 — CRM / Sales Pipeline** | | | | | | See [tasks/phase80-crm-sales-pipeline.md](tasks/phase80-crm-sales-pipeline.md) — **Removed in Phase 86** — archived at `horizontal-platform-final` |
| 573 | Migration + Entities + Capability + Stage Seeding | Backend | -- | L | 573A, 573B | **Done** (PR #1487) |
| 574 | Deal CRUD + Intake + Filtered List | Backend | 573A | L | 574A, 574B | **Done** (574A #1488, 574B #1500) |
| 575 | DealTransitionService + Customer Nudge + Events/Audit/Activity | Backend | 574A | L | 575A | **Done** (PR #1489) |
| 576 | Deal↔Proposal Link + Win-Loop Event Glue | Backend | 575A | M | 576A | **Done** (PR #1491) |
| 577 | Field / Tag / Saved-View / Audit-Metadata Registration | Backend | 574A, 575A | M | 577A | **Done** (PR #1495) |
| 578 | Pipeline Summary Aggregation + Stage Config Controller | Backend | 574A | M | 578A, 578B | 578A **Done** (PR #1496), 578B **Done** (PR #1498) |
| 579 | Frontend — Board + List + Intake + Stage Settings | Frontend | 574A, 575A, 578A, 578B | L | 579A, 579B | **Done** (PR #1499) |
| 580 | Frontend — Deal Detail + Customer Tab + Dashboard Widget + QA Capstone | Frontend | 576A, 578A, 579A | L | 580A, 580B | **Done** (PR #1502) |
| **Phase 81 — Inbound Correspondence & First Gated MCP Write-Back** | | | | | | See [tasks/phase81-inbound-correspondence-mcp-writeback.md](tasks/phase81-inbound-correspondence-mcp-writeback.md) |
| 581 | Correspondence Entity + Migration + Document Link | Backend | — | M | 581A | **Done** (PR #1504) |
| 582 | MCP Write Capability + Audit Family + `file_correspondence` | Backend | 581A | L | 582A, 582B | **Done** (PR #1505) |
| 583 | `attach_document` (presigned reuse + correspondence stamp) | Backend | 581A, 582A, 582B | M | 583A | **Done** (PR #1506) |
| 584 | `resolve_matter_by_email` (read tool) | Backend | 582A | S | 584A | **Done** (PR #1507) |
| 585 | Gate-over-MCP — `propose_task` + synthetic execution + executor arm | Backend | 581A, 582B | L | 585A, 585B | **Done** (PR #1508) |
| 586 | Frontend — Correspondence Tab + Gate-Origin Display + QA Capstone | Frontend / Both | 581A, 582B, 583A, 585B | L | 586A, 586B, 586C | **Done** (PR #1509) |
| **Phase 82 — Correspondence Read-Back over MCP** | | | | | | See [tasks/phase82-correspondence-readback.md](tasks/phase82-correspondence-readback.md) |
| 587 | Correspondence Read-Back over MCP — `list_correspondence` + `get_correspondence` | Backend | — | M | 587A, 587B | **Done** (PR #1510) |
| **Phase 83 — Collections & Cash Intelligence** | | | | | | See [tasks/phase83-collections-cash-intelligence.md](tasks/phase83-collections-cash-intelligence.md) |
| 588 | Collections Foundation — Migration, Policy Embeddable, Ledger Entity, Registrations, Settings UI | Backend + Frontend | — | L | 588A, 588B, 588C | **Done** — 588A (PR #1534), 588B (PR #1535), 588C (PR #1536) |
| 589 | Scan Engine + Escalation + Payment Cancellation | Backend | 588A, 588B | L | 589A, 589B | **Done** — 589A, 589B (PR #1538) |
| 590 | Drafting Skill + Gated Send Executor | Backend | 589 | L | 590A, 590B | **Done** — 590A, 590B (PR #1539) |
| 591 | Batch Approval + Collections Read APIs + Collections Frontend | Backend + Frontend | 590 | L | 591A, 591B, 591C | **Done** — 591A (PR #1540), 591B (PR #1541), 591C (PR #1542) |
| 592 | Debtor Triage + Trust-Aware Advisor Seam | Backend + Frontend | 589 (592B: 591B) | M | 592A, 592B | **Done** — 592A (PR #1543), 592B (PR #1544) |
| 593 | Weekly Cash Digest | Backend | 589A, 592A | L | 593A, 593B | **Done** — 593A, 593B (PR #1545) |
| 594 | QA Capstone — Observed End-to-End Lifecycle | E2E/Process | 588–593 | M | 594A | **Done** (PR #1546) |
| **Phase 86 — Subtraction: Legal-Only Kazi, Archive the Horizontal Platform, Squash Migrations** | | | | | | See [tasks/phase86-subtraction-legal-only.md](tasks/phase86-subtraction-legal-only.md) |
| 595 | Archive Precondition + Baseline Metrics + Confirmed Seam List | Process / read-only + hook | — | S | 595A, 595B | **Done** (PR #1564) |
| 596 | Remove `crm` (Phase 80) + Pipeline UI | Backend + Frontend (split) | 595 | M | 596A, 596B, 596C | **Done** (PR #1565) |
| 597 | Remove `proposal` (Phase 32) + Legacy In-App Portal + Portal Proposals | Backend + Frontend + Portal (split) | 596 | L | 597A, 597B, 597C, 597D | **Done** (PR #1566) |
| 598 | Remove `retainer` (Phase 17) + Portal Retainer | Backend + Frontend + Portal (split) | 597 | L | 598A, 598B, 598C, 598D | **Done** (PR #1569) |
| 599 | Remove `capacity` (Phase 38) + Resources/Utilization UI | Backend + Frontend (split) | 598 | M | 599A, 599B, 599C | **Done** (PR #1570) |
| 600 | Remove `schedule` recurring half (Phase 16/30), re-home Time Reminders | Backend + Frontend (split) | 599 | M | 600A, 600B, 600C | **Done** (PR #1572) |
| 601 | Remove `assistant` (Phases 45/52/70), re-home `provider` — AI consolidation | Backend + Frontend (split) | 600 | L | 601A, 601B, 601C, 601D | **Done** (PR #1573) |
| 602 | Remove PayFast Platform Subscription Path (Phase 57) | Backend + Frontend (split) | 595 (parallel with 596–601) | M | 602A, 602B, 602C | **Done** (PR #1574) |
| 603 | Remove Thymeleaf Dev Harness (Phase 7) + `docs/` Site (Phase 59) + docsLink policy | Backend + Ops + Frontend (split) | 595 (parallel with 596–602) | M | 603A, 603B, 603C | **Done** (PR #1575) |
| 604 | Single Profile: non-legal profiles/packs/seeders/demo, `deadline/`, automation builder, terminology entries | Backend + Frontend + Portal (split) | 601, 602, 603 | L | 604A, 604B, 604C, 604D, 604E, 604F | **Done** (PR #1576) |
| 605 | Migration Squash → tenant V1 / global V1 | Backend + Ops | 596–604 merged, `main` verify clean | L | 605A, 605B, 605C | **Done** (PR #1577) |
| 606 | Documentation Sweep + ADR Supersession + QA Capstone | Docs + E2E/Process | 605 | M | 606A, 606B, 606C | **Done** (PR #1578; capstone PARTIAL) |
| **Phase 87 — Legal-Native Shell: Matter/Client Vocabulary on the Wire, One Diary, Settings Consolidation** | | | | | | See [tasks/phase87-legal-native-shell.md](tasks/phase87-legal-native-shell.md) — architecture `architecture/phase87-legal-native-shell.md` §12, ADR-337..344; no migrations; **all epics Done** — closure: `tasks/phase87-legal-native-shell.md` § Closure report (build VERIFIED; capstone PARTIAL, not ALL_GREEN) |
| 607 | Wire Rename Batch 1 — Matters Core + Contract Tests (+ caller edits) | Backend + Frontend + External callers (split) | Phase 86 merged (done) | L | 607A, 607B, 607C, 607D, 607E, 607F | **Done** (PRs #1588–#1593; REGRESSION PARTIAL — see 607F) — 607A **Done** (PR #1588), 607B **Done** (PR #1589), 607C **Done** (PR #1590), 607D **Done** (PR #1591), 607E **Done** (PR #1592), 607F **Done** (PR #1593) |
| 608 | Wire Rename Batch 2 — Clients Core (+ caller edits) | Backend + Frontend + External callers (split) | 607 | M | 608A, 608B, 608C, 608D || **Done** — 608A (PR #1594), 608B (PR #1595), 608C (PR #1596), 608D (PR #1597) |
| 609 | Wire Rename Batches 3–5 — Finance, Legal Verticals, Portal API (+ caller edits) | Backend + Frontend + Portal + External callers (split; may ship as 3 PRs) | 608 | L | 609A, 609B, 609C, 609D, 609E, 609F, 609G || **Done** — 609A **Done** (PR #1598), 609B **Done** (PR #1599), 609C **Done** (PR #1600), 609D **Done** (PR #1601), 609E **Done** (PR #1602), 609F **Done** (PR #1603), 609G **Done** (PR #1604) |
| 610 | Frontend + Portal TS Types, API Modules, Route Segments, Redirects | Frontend + Portal (split) | 609 | L | 610A, 610B, 610C, 610D, 610E, 610F, 610G | **Done** (PRs #1605, #1606, #1607, #1608, #1609, #1610, #1611) |
| 611 | Terminology Layer Removal + Single-Vocabulary Lint | Frontend + Portal + packages (split) | 610 | L | 611A, 611B, 611C, 611D, 611E, 611F | **Done** (PRs #1612, #1613, #1614, #1615, #1616, #1617) — 611A.2 "Mandate accepted" badge DEFERRED (needs backend `templateCategory`; owner/re-spec pending) |
| 612 | Navigation IA (Six Zones) + Palette `requiredModule` + Unbilled Work Page | Frontend | 611 | M | 612A, 612B, 612C | **Done** (PRs #1618, #1619, #1620) |
| 613 | One Diary — `GET /api/diary` + `/diary` Page, Calendars Deleted | Backend + Frontend (split) | 612 | L | 613A, 613B, 613C, 613D || **Done** (PRs #1621, #1622, #1623, #1624) |
| 614 | Legal-Native Home — Three Dashboard Reads + Widget Matrix | Backend + Frontend (split) | 613 | M | 614A, 614B, 614C | **Done** — 614A **Done** (PR #1625), 614B **Done** (PR #1626), 614C **Done** (epic gate, no code) |
| 615 | Dense Lists (`MatterListRow`/`ClientListRow`), System Views, Tab Groups, Disbursements | Backend + Frontend (split) | 614 | L | 615A, 615B, 615C, 615D, 615E | **Done** (PRs #1627, #1628, #1629, #1630, #1631) |
| 616 | Settings Consolidation — Five Families, 44 → 17 Routes, 43 Redirects | Frontend | 615 | L | 616A, 616B, 616C, 616D, 616E, 616F | **Done** (PRs #1632, #1634, #1635, #1636, #1637, #1638) |
| 617 | Portal Vocabulary + Nav, QA Capstone, Screenshots, Closure Report | Portal + QA/Process | 616 | M | 617A, 617B, 617C | **Done** (PRs #1639, #1640, #1641) — 617A **Done** (PR #1639), 617B **Done** (PR #1640), 617C **Done** (PR #1641; Keycloak capstone observed: 228 PASS / 53 FAIL / 24 DEFERRED / 2 N/A of 307 after the review reclassified 10 substituted-pre-state PASS rows; not demo-ready; 59 gaps — 5 HIGH · 24 MEDIUM · 30 LOW; 0 of 5 HIGH Phase-87-introduced; Phase-87-introduced: 6 gaps in three classes — list/Home aggregates G-D11/G-D21, shell labels G-A2/G-D17/G-D18, Diary G-D20; closure report in `tasks/phase87-legal-native-shell.md`) |
| **Phase 88 — Demo-Ready: Root-Cause Closure of the Phase 87 Capstone Gaps** | | | | | | See [tasks/phase88-demo-ready-root-cause-closure.md](tasks/phase88-demo-ready-root-cause-closure.md) — architecture `architecture/phase88-demo-ready-root-cause-closure.md` §13, ADR-345..357; vetted register `tasks/phase88-gap-register.md`; tenant V4 (then V5+ once any persistent stack applied V4), global V2; 12 epics / 75 slices; gates 623 (mid-phase re-walk) and 629 (full 90-day re-walk + closure) |
| 618 | Security Seams — Acceptance PDF `frame-ancestors` + Owner-Only Capabilities Client-Side (U12, U18) | Backend + Portal + Frontend (split) | Phase 87 merged (done) | S | 618A, 618B, 618C, 618D | **Done** (PRs #1643, #1644, #1645; 618D = epic gate, no code) |
| 619 | Matter Team — Canonical Project Roles (tenant V4 §1) + Creator Auto-Add + Team Tab + `canManage` Gates (U1 → U2) | Backend + Frontend + E2E (split) | 618 (618A/618C may run while 619A–619C are queued — V4 file naming agreed) | L | 619A, 619B, 619C, 619D, 619E || **Done** — 619A (PR #1646), 619B (PR #1647), 619C (PR #1648), 619D (PR #1649), 619E (PR #1650) |
| 620 | Fee-Note Truth — Payment Terms + Due Date at Approve (V4 §2) + Outstanding Summary + Checklist-First FICA (U3, U4) | Backend + Frontend (split) | 619 (V4 file exists) | M | 620A, 620B, 620C, 620D, 620E | **Done** — 620A (PR #1652), 620B (PR #1653), 620C (PR #1654), 620D (PR #1655), 620E (PR #1656) |
| 621 | Disbursements — Write-Off + Restore UI, PAYMENT Trust Link, Unbilled Strip (U14) | Backend + Frontend + E2E (split) | 620 | M | 621A, 621B, 621C, 621D || **Done** — 621A (PR #1657), 621B (PR #1658), 621C (PR #1659), 621D (PR #1660) |
| 622 | Fee-Note Lines and Payments — Narrative Lines, Balance Model + `PARTIALLY_PAID` (V4 §3 or V5), Every Source Posts Its Amount, Pre-Check Copy (U15) | Backend + Frontend + E2E (split) | 620, 621 | L | 622A, 622B, 622C, 622D, 622E, 622F || **Done** (PRs #1661, #1662, #1663, #1664, #1665, #1666) |
| 623 | Mid-Phase Re-Walk — Days 1–7, 36–47, 61–75 on Keycloak (gate epic, no product code) | QA / Process | 622 | M | 623A, 623B, 623C | **Done** — 623A (PR #1667), 623B (PR #1668), 623C (PR #1669) |
| 624 | Portal — Contact Directory (global V2) + Email-Only Sign-In + Link Builder Sweep + Client Notification Intent + Decline (U11 → U13, U23) | Backend + Frontend + Portal + E2E (split) | 622 (code), 623 (V-number decision) — 624A–624D may be queued after 620 | L | 624A, 624B, 624C, 624D, 624E, 624F, 624G, 624H, 624I || **Done** (PRs #1670, #1671, #1672, #1673, #1674, #1675, #1676, #1677, #1678) |
| 625 | Feed, Audit, Automation + Pack-Reconcile Framework — Publisher Obligation, Legal Formatter, Facet Filters, Client Activity, "Document uploaded" (U5, U6, U7) | Backend + Frontend (split) | 619 (role fix explains G-B13); recommended slot after 624 (migrates 624F's literal key to the helper) | L | 625A, 625B, 625C, 625D, 625E, 625F, 625G | **Done** (PRs #1679, #1680, #1681, #1682, #1683, #1684; 625G = epic gate, no code) |
| 626 | Documents and Rendering — Letterhead (V6 §4) + Brand CSS + Pack Reconcile, Thymeleaf Preview Retired, Closure Arithmetic, OTP Clauses, Preview Wrapper, "Not saved" (U8 → U9 → U10) | Backend + Frontend + E2E (split) | 624 (migration ordering), **625 (reconcile framework)** | L | 626A, 626B, 626C, 626D, 626E, 626F, 626G, 626H | **Done** (PRs #1685, #1686, #1687, #1688, #1689, #1690, #1691, #1692; 626H = un-fixme + epic gate) |
| 627 | Matter Detail, Retention (V7 §5), Exports (BFF), Small Fixes, Comment Attachments (V7 §7) (U16, U17, U19, U20, U24) | Backend + Frontend + Portal + E2E (split) | 626 (migration ordering) — 627A/627D/627E/627F may be queued after 625 | L | 627A, 627B, 627C, 627D, 627E, 627F, 627G (conditional), 627H, 627I, 627J, 627K | **Done** — 627A, 627B, 627C, 627D, 627E, 627F, 627H, 627I, 627J, 627K **Done** (PRs #1693, #1694, #1695, #1696, #1697, #1698, #1699, #1700, #1701, #1702); 627G N/A |
| 628 | Terminology Census + Shell Layout + Guard Extension, Playwright Suites + Seed, Scenario-Amendments Docs PR (U21 → U22) | Frontend + Portal + packages + Backend + E2E + Docs (split) | 627 (last code units), **625 (reconcile framework)** | L | 628A, 628B, 628C, 628D, 628E, 628F, 628G, 628H, 628I | **Done** — 628A **Done** (PR #1703); 628B **Done** (PR #1704); 628C **Done** (PR #1705); 628D **Done** (PR #1706); 628E **Done** (PR #1707); 628F **Done** (PR #1708); 628G **Done** (PR #1709); 628H **Done** (PR #1710); 628I **Done** (Epic 628 gate) |
| 629 | End-of-Phase Re-Walk (all 90 days, Keycloak) + Closure Report + Verify-Marker Audit (gate epic, no product code) | QA / Process / Docs | 628 | M | 629A, 629B, 629C, 629D | **Done** (PRs #1711, #1713, #1714, #1715) — Phase 88 closure **PARTIAL, not demo-ready**: exit test FAIL, 3 HIGH (G88-F12, G88-F33, G88-F48) → follow-up (§ Closure report C.1, C.12) |
| **Phase 89 — Go-Live Readiness: Trust, Compliance, Documents and Portal Correctness** | | | | | | See [tasks/phase89-go-live-readiness.md](tasks/phase89-go-live-readiness.md) — architecture `architecture/phase89-go-live-readiness.md` §14, ADR-358..365, rulings `.arch-rulings-phase89.md` §8 (slice re-cut by verify cost); tenant V10 (632B; V11 for 634C once any persistent stack applied V10), global V3 (633A); legal-za pack v11 (632A) → v12 (632B); 7 epics / 21 slices, 11 backend verifies (founder rulings §9, 2026-11-04: 630B adds the interest-run draft delete; 634E matter comments panel is FE-only); gates 636A (three suites on a fresh stack) and 636B (targeted Keycloak re-walk, 0 HIGH + 0 MEDIUM) + 636C closure; pre-phase PRs #1716–#1721 merged 2026-11-04 (G88-F48/F49, F33, F12, F38, G-D10b, F46, F17, F36, M10, F47) — **Phase 89 closure: PARTIAL, not go-live ready** — exit test FAIL, 3 HIGH (G89-F11, G89-F12, G89-F22) · 6 MEDIUM (G89-F13, F14, F16, F17, F18, F23) open → post-Phase-89 follow-up batch (§ Closure report C.1, C.5) |
| 630 | Trust — Section 35 Pack Wiring + Interest-Run Approval Surface (+ Draft Delete) + Server-Side Running Balance + 422 on Parse Failure (E1) | Backend + Frontend (per gap, together) | Pre-phase PRs #1716–#1721 merged (done) | L | 630A, 630B, 630C (3 verifies) | **Done** — 630A (PR #1722), 630B (PR #1723), 630C (PR #1724) |
| 631 | POPIA — Export 200 + Anonymise Flat Shapes + Wire-Shape Contract Pins + SA Compliance Formatter (E2) | Backend + Frontend (together) + packages | — (∥ 630) | M | 631A, 631B (1 verify) | **Done** — 631A (PR #1725), 631B (PR #1726) |
| 632 | Documents — Letterhead + Required-Party Warning + SoA Period Default (legal-za v11) + Payment Receipt (V10 §1, v12) backend and UI (E3) | Backend + Frontend + Portal | 631 (build order; no code dependency) | L | 632A, 632B, 632C (2 verifies) | **Done** (PRs #1727, #1728, #1729) |
| 633 | Portal — Template Tasks + Task Backfill (global V3) + Court-Date / Prescription Events, Listeners and Backfill + Copy Cluster and Raw-Enum Guard (E4) | Backend + Portal | 632 (build order; 633A/633B independent of 632 code) | L | 633A, 633B, 633C (2 verifies) | **Done** (PRs #1730, #1731, #1732) |
| 634 | Firm-Side MEDIUMs — Field-Group Membership, Matter-Page Cluster (Tiles, Team Badge, Activity Chip), Notification Cluster (Comment Deep Link V10 §2 / V11, Mention Filter), Disbursement Container, Matter Comments Panel (E5) | Backend + Frontend (per gap, together) | 632B (V10 file exists) for 634C; 634D frontend-only may run any time; 634E frontend-only after 634C | L | 634A, 634B, 634C, 634D, 634E (3 verifies; 634E = matter comments panel, no verify) | **Done** — 634A (PR #1733), 634B (PR #1734), 634C (PR #1735), 634D (PR #1736), 634E (PR #1737) |
| 635 | Scenario Amendments Docs PR (decision 7, §5b rows 19–20, P-E.2b/P-E.10) + Verify-Marker Check (E6) | Docs + scripts/skill | 632C, 633C (which steps are built) for 635A; 635B any time | S | 635A, 635B (0 verifies) | **Done** (PRs #1738, #1740) |
| 636 | Exit Gate — Three Suites on a Fresh Stack + Targeted Keycloak Re-Walk + G89 Register + Deck Re-Shoot + Closure (E7; gate epic, no product code) | QA / Process / Docs | 630–635 merged | M | 636A, 636B, 636C (0 verifies) | **Done** (PRs #1741, #1742, #1743) — Phase 89 closure **PARTIAL, not go-live ready**: exit test FAIL, 3 HIGH (G89-F11, G89-F12, G89-F22) · 6 MEDIUM (G89-F13, F14, F16, F17, F18, F23) open → post-Phase-89 fix batches (§ Closure report C.1, C.5) |
| **Phase 90 — Kazi UI Modernization: Design-System Primitives, App Shell, Dashboards and Hero Surfaces** | | | | | | See [tasks/phase90-ui-modernization.md](tasks/phase90-ui-modernization.md) — architecture `architecture/phase90-ui-modernization.md` §15, ADR-367..374, rulings `.arch-rulings-phase90.md`; no migrations (tenant V15 / global V6 untouched), no pack bumps; 8 epics / 21 slices, 2 backend verifies (643A, 643B); prerequisite **P1** `fix/kpi-previous-period-redaction` (standalone PR, gates 640A); bundled slices 637B, 642A, 643A, 643B authorised by founder 2026-11-11 (CLAUDE.md §7); admincn template adapted (Base UI → Radix, ADR-368); closure (644B, `tasks/phase90-ui-modernization.md` § Closure report): **exit criteria met**: gates green on `main` (644A), 20/20 verify markers, 7 surfaces observed at 1024/1440 in light and dark with no illegible or broken regression; cosmetic density regressions listed (B-12), metric targets met; dark mode stays opt-in with 1 illegible (`/my-work`) + 12 degraded (1 theme-independent) long-tail pages listed, and the founder decides whether that blocks enabling it for design partners |
| 637 | Tokens + Kazi Chart Palette, ThemeProvider + Light/Dark/System Toggle, Dead Chart Code Deleted (E1) | packages/ui + Frontend | — | M | 637A, 637B (0 verifies) | **Done** (PRs #1759, #1760) |
| 638 | App Shell — shadcn Sidebar + Floating Header + Command Palette Restyle (E2) | Frontend | 637A (638B also 637B) | M | 638A, 638B (0 verifies) | **Done** (PRs #1761, #1762) |
| 639 | Design-System Primitives — PageHeader, StatCard, EmptyState, DetailHero, Chart Kit (recharts + SVG micro), DataTable (E3) | packages/ui + Frontend | 637A — ∥ 638 | L | 639A, 639B, 639C, 639D (0 verifies) | **Done** (PRs #1763, #1764, #1765, #1766) — 639A Done (PR #1763), 639B Done (PR #1764), 639C Done (PR #1765), 639D Done (PR #1766) |
| 640 | Firm Dashboard — KPI Row + Audience Regrid, Widgets on the Kit, My Work + Loading (E4) | Frontend | **P1 merged**, 639A, 639B, 639D | L | 640A, 640B, 640C (0 verifies) | **Done** (PRs #1767, #1768, #1769) |
| 641 | Matters — List on DataTable + Matter Hero (KPI Strip) + Page Split (E5) | Frontend | 639A, 639C, 639D | M | 641A, 641B (0 verifies) | 641A **Done** (PR #1770); 641B **Done** (PR #1771) — **Epic 641 Done** |
| 642 | Clients — List on DataTable, Client Hero, GroupedTabBar Restyle (E6) | Frontend | 639A, 639C, 641B | M | 642A, 642B, 642C (0 verifies) | 642A **Done** (PR #1772); 642B **Done** (PR #1773); 642C **Done** (PR #1774) — **Epic 642 Done** |
| 643 | Trust Dashboard + Reports/Profitability — Trust-Balance-Trend + Billing-Trend Endpoints, Charts, Reconciliation Card Fix, Tables on DataTable (E7) | Backend + Frontend | 639A, 639B, 639C | L | 643A, 643B, 643C (2 verifies) | **Done** — 643A (PR #1775), 643B (PR #1776), 643C (PR #1777) |
| 644 | Exit Gate — Suites on a Fresh Stack, Observation Matrix, Metrics, Dark-Mode Debt List, Closure (E8; gate epic, no product code) | QA / Process / Docs | 637–643 merged | M | 644A, 644B (0 verifies) | **Done** — 644A (PR #1780), 644B (PR #1781) |
| **Phase 92 — Trust Books That Are Provably Right: Statement-Driven Interest, Non-Client Trust Creditors, Investments On The Books** | | | | | | See [tasks/phase92-trust-books-provably-right.md](tasks/phase92-trust-books-provably-right.md) — runs BEFORE Phase 91 (founder decision 2026-11-16); architecture `architecture/phase92-trust-books-provably-right.md` §16, ADR-375..384 (ADR-375 supersedes 234/235/362/366; ADR-378 amends 230/231); tenant migrations next free V16 (guides V16–V28, V29 conditional), global V7 (648D); `trust-reports` pack 3 → 4 (650C), `legal-za` template pack 15 → 16 (648F); 8 epics / 35 slices (30 certain, 5 conditional), 25 backend verifies + up to 3 conditional — §16.13's 21 slices re-cut by the 25-file size bound; bundled slices authorised by founder 2026-11-16 (CLAUDE.md §7); scenario amendments §16.12.1 authorised 2026-11-16 (651B only); 646A and 651A size bound waived by founder 2026-11-16 (Open Questions #1, #2); exit = the balanced month of §16.9.6 observed on a fresh stack (652E) + three suites + closure (652F). Migrations: tenant V16–V31 landed; next free tenant V32, global V8 (BASELINE.md stale → FU-26); 36 slices, with 652H inserted 2026-11-19 — **Phase 92 closure: COMPLETE; exit bar PASSED 2026-11-23**: re-run on `main` `cb803686c` (gate of record) after the follow-ups #1823–#1845, with 0 open HIGH/MEDIUM trust defects, harness 70/70, and every gate and all five suites green, each on a fresh stack (§ Closure report C.0). History, the 2026-11-20 652F verdict, FAIL: exit-bar item 3 was not met: 18 open trust defects by source severity (3 HIGH: 648A F-6/F-6b → FU-9, 648F R-2 → FU-2, 649B F1/F-652E-5 → FU-13 with a scope gap; 15 MEDIUM), or 21 (5 HIGH) under the register's rubric applied throughout, where follow-up triage should start. 10 of the 18 have a follow-up and 8 have proposed FU-17+ items. Item 2 is partly met: 24/24 paths have a test and 69/69 tests passed, but a recoverable `BANK_CHARGE` unmatch (path 12) has no test and path 11's flag is asserted as a balance (proposed FU-27). Items 1 and 4 are met: the month was observed 16/16, and the registers are carried (§ Closure report C.1, C.8). `backend/db/BASELINE.md` §5 still reads V16/V7; the next PR that touches `backend/` corrects it (652F D-4) |
| 645 | Stop the Harm — Interest-Run Posting Guard, Notice, Baseline Statement (E1) | Backend + Frontend (together) | — | S | 645A (1 verify) | **Done** (PR #1786) |
| 646 | Posting Core, Type Registry, Derived Balances, Non-Client Creditor Ledger and the Equation As At a Date (E2) | Backend + Frontend (per family, together) | 649A for 646A; 649B for 646B | XL | 646A, 646B, 646E, 646C, 646D (5 verifies) | **Done** (PRs #1788, #1790, #1791, #1792, #1793 — 646A, 646B, 646E, 646C, 646D) |
| 647 | Post From the Statement Line — Fund Interest, Sweep, Charges, Unidentified Deposits (E3) | Backend + Frontend (together) | 646D | L | 647A, 647C, 647B, 647D (4 verifies) | 647A **Done** (PR #1794); 647C **Done** (PR #1795); 647B **Done** (PR #1796); 647D **Done** (PR #1797) — **Done** |
| 648 | Investments On the Books — Investment Accounts, Placement and Withdrawal, Interest Per Investment, Client-Facing Surfaces (E4) | Backend + Frontend + Portal + template pack | 646D; 647A for 648B | XL | 648C, 648A, 648E, 648B, 648D, 648F (6 verifies) || 648C **Done** (PR #1798); 648A **Done** (PR #1799); 648E **Done** (PR #1800); 648B **Done** (PR #1801); 648D **Done** (PR #1802); 648F **Done** (PR #1803) — **Epic 648 Done** |
| 649 | Invariant Harness, Reversal Correctness, Integrity Check and Completion Gate (E5) | Backend tests; Backend + Frontend | 645A for 649A; 646A for 649B; 647D + 648B for 649C | L | 649A, 649B, 649C (3 verifies) | 649A **Done** (PR #1787); 649B **Done** (PR #1789); 649C **Done** (PR #1804) — **Epic 649 Done** |
| 650 | Rule 54.15 Monthly List and Lock, Rule 54.28 Schedule, Memo Records, Report Pack v4 (E6) | Backend + Frontend (together) | 649C | L | 650A, 650D, 650B, 650C (4 verifies) || 650A **Done** (PR #1806) · 650D **Done** (PR #1807) · 650B **Done** (PR #1808) · 650C **Done** (PR #1809) · **Done** |
| 651 | Remove the Calculated Interest Run — Screens, Engine, Rates, Docs, Scenario Amendments (E7) | Frontend; Backend; Docs | 650C | L | 651C, 651A, 651E, 651D, 651B (2 verifies) | 651C **Done** (PR #1810) · 651A **Done** (PR #1811) · 651E **Done** (PR #1812) · 651D **Done** (PR #1813) · 651B **Done** (PR #1814) · **Done** |
| 652 | Wizard and Import Defects (reproduce first) and the Exit Gate — the Balanced Month (E8) | Frontend; Backend; e2e; QA / Docs | per slice; 652E after every code slice; 652F last | L | 652A, 652B, 652C, 652D, 652G, 652H (all CONDITIONAL), 652E, 652F (0 verifies + up to 4) | 652A **Done** (PR #1815) · 652B **Done** (PR #1816) · 652C **Done** (PR #1817) · 652D **Done** (PR #1818) · 652G **Done** (PR #1819) · 652H **Done** (PR #1820) · 652E **Done** (PR #1821) · 652F **Done** (PR #1822) · **Epic 652 Done** |
| **Phase 93 — Client & Trust Take-On: Move a Firm Onto Kazi With Books That Reconcile From Day One** | | | | | | See [tasks/phase93-client-trust-take-on.md](tasks/phase93-client-trust-take-on.md). **Sources:** architecture `architecture/phase93-client-trust-take-on.md` §17, ADR-385..391. Supersedes Phase 84. **Sequence:** 92 → 93 → 91. Runs after Phase 92; Phase 91 restyles its take-on tab, sign-off widget and fee-note badge, so keep their testids and labels stable. **Migrations:** next free at build time; the §17.7 guide V30–V35 has shifted to V31–V36 because Phase 92 FU-6b took V30. **Size:** 8 epics, 10 slices (§17.11's 8, with 655A and 657B each split), 9 backend verifies. Est. ≈ 62 h (≈ 68–70 h real), flagged > 40 h; no merge applied (founder 2026-11-22). **Phase 92 follow-ups:** FU-9, FU-16(a)(b) and FU-6a/6b are done; none blocks a slice. **Founder decisions (2026-11-22):** product FDs DEFAULT-ACCEPTED. The 16 legal FDs are accepted for the build but **release-gated** (RG-1..RG-13: no release to a real firm before legal sign-off). **Bundles authorised (founder 2026-11-22):** 653A, 656A and 657D are each one PR; 653A is built as four commits by file family. Nothing blocks the build. |
| 653 | Take-On Foundation — Batches, Sources, Rows, Reader, Capabilities, Tab (E1) | Backend + Frontend (together) | — | XL | 653A (1 verify) | **Done** (PR #1846) |
| 654 | Mapping and Dry-Run Validation (E2) | built inside 653A | 653 | — | — (in 653A) | |
| 655 | Clients With FICA Attestation — Commit Engine, Entry Path, Attestation, Review Queue (E3) | Backend + Frontend (together) | 653A | L | 655A, 655B (2 verifies) | **Done** (PR #1850, PR #1851) |
| 656 | Matters + Go-Live Checklist (E4; E7 checklist) | Backend + Frontend (together) | 655A | M | 656A (1 verify) || **Done** (PR #1852) |
| 657 | Trust Opening Position — Registry, Validation and Blocks, Sign-Off and Commit, Report and First Reconciliation (E5) | Backend + Frontend + Portal test | 653A; 656A for 657B | XL | 657A, 657B, 657C, 657D (4 verifies) | **Done** — 657A (PR #1847); 657B (PR #1853); 657C (PR #1854); 657D (PR #1855) |
| 658 | Debtor Opening Balances — Quiet Issue (E6) | Backend + Frontend (together) | 655A, 656A | M | 658A (1 verify) | **Done** (PR #1857) |
| 659 | Frontend Wizard and Go-Live Checklist (E7) | spread across the dataset slices | — | — | — (in 653A, 655A, 656A, 657B–657D, 658A) | |
| 660 | QA Capstone — Observed End to End (E8) | e2e + QA / Docs | every slice merged | L | 660A (0 verifies; +1 per defect-fix PR) | **Done** (PR #1858) |
| **Phase 91 — Kazi UI Modernization II: Light-Mode Colour Scheme, Kink Register, Settings and the Daily-Use Long Tail** | | | | | | See [tasks/phase91-ui-modernization-ii.md](tasks/phase91-ui-modernization-ii.md). Architecture: `architecture/phase91-ui-modernization-ii.md` §18 (linked from the note line at the top of `architecture/ARCHITECTURE.md`), ADR-392..396 (all Accepted; ADR-392 = the FD-1 pick A1 + dark inset (c)). Ran after Phases 92 and 93 (sequence 92 → 93 → 91, founder 2026-11-20). Frontend-only: no migrations, no pack bumps, no new dependency, 0 backend verifies; PORTAL-GATE in 661B and 669A (`packages/`). 10 epics / 22 slices, **all merged: #1862–#1882** (661A–669B), exit gate 670A. FD-1 RULED 2026-11-25, FD-3 RULED 2026-11-26 (72 in-phase / 49 backlog / 2 won't-fix / 1 closed / 1 fixed); FD-12 waived the >20-slices rule. **Exit (670A, `main` @ `c4595f924`):** suites and gates green at or above the 661B baseline (default 167 + 13 skipped, legal-lifecycle 105, legal-depth-ii 40 + 4, exit-month 16/16; vitest 549 files / 5622, portal 51 / 293), markers 21/21, 811 page loads observed with no blocking phase regression (one dark-only contrast worsening, F-670A-4, ruled non-blocking, D-104 → FU-8), metrics in `qa_cycle/evidence/phase91-ui/metrics.md` (canonical; `PageHeader` 7 → 44 (43 render a `<PageHeader>` tag), EmptyState without `variant` 55 → 0, `dark:` lines 3842 → 2521). FD-8 **not passed** (dark walk: 99 page states / 90 distinct routes, every route fails on the K-21 header badge, 21 routes' page bodies fail) → dark mode stays available but unadvertised. Register final outcomes and follow-ups FU-1… in the closure report C.6; top open items F-666B-B1, F-668A-R1 (HIGH money, own PRs), K-21, K-88 (held). No open founder gates. |
| 661 | Light-Mode Colour Scheme — Prototype, Founder Pick, Scoped Firm-Shell Tokens (E1) | Evidence; Frontend + packages/ui | Phase 93 on `main`; FD-1 for 661B | M | 661A (evidence only), 661B (0 verifies; PORTAL-GATE) | **Done** (PRs #1862, #1863) |
| 662 | Kinks Register — Real-Browser Walk on the Final Scheme (E2) | QA / Docs | 661B | M | 662A (evidence only) | **Done** (PR #1864) |
| 663 | EmptyState Sizing Rule, Variant Guard and Sweep + Cross-Cutting Shell Kinks (E3) | Frontend | 662A + FD-3 | M | 663A, 663B, 663C (0 verifies) | **Done** — 663A **Done** (PR #1865), 663B **Done** (PR #1866), 663C **Done** (PR #1867) |
| 664 | Settings Shell (SettingsSection, Rail, Mobile Family Bar, Underline Tabs) + DataTable Server-Paged Mode (E4) | Frontend | 663A | M | 664A, 664B (0 verifies) | **Done** — 664A (PR #1868), 664B (PR #1869) |
| 665 | Settings Content — 32 Tabs and 11 Sub-Pages on SettingsSection + DataTable (E5) | Frontend | 664A; 664B for 665B, 665F; Phase 93 for 665C | XL | 665A–665F (0 verifies) | **Done** — 665A **Done** (PR #1870), 665B **Done** (PR #1871), 665C **Done** (PR #1872), 665D **Done** (PR #1873), 665E **Done** (PR #1874), 665F **Done** (PR #1875) |
| 666 | Fee Notes — List, Billing Runs, Collections, Unbilled on the Kit + Client-Derived Fee-Note Hero (E6) | Frontend | 663A, 664A | L | 666A, 666B (0 verifies) | **Done** (PRs #1876, #1877) |
| 667 | Trust Sub-Pages — Server-Paged Tables, Client Wrappers, Phase 92 Alignment (E7) | Frontend | 664B | L | 667A, 667B (0 verifies) | **Done** — 667A (PR #1878), 667B (PR #1879) |
| 668 | Diary, My Work, Timesheet, Notifications on the Kit (E8) | Frontend | 663A, 664B | M | 668A (0 verifies) | **Done** — 668A (PR #1880) |
| 669 | Light Pass + EmptyState Guard Finalised (E9) | Frontend | 663A, 664B; every allowlist owner for 669B | M | 669A, 669B (0 verifies) | **Done** — 669A (PR #1881), 669B (PR #1882) |
| 670 | Exit Gate — Fresh-Stack Suites, Observation Matrix, Metrics vs Baseline, Closure (E10; gate epic, no product code) | QA / Process / Docs | every slice merged | M | 670A (0 verifies; FE-GATE + PORTAL-GATE on `main`) | **Done** (PR #1883) |
| **Phase 94 — AI Egress Guard: Client Personal Information Leaves Kazi Only Masked, Tokenised, Lawful and On the Record** | | | | | | See [tasks/phase94-ai-egress-guard.md](tasks/phase94-ai-egress-guard.md). Architecture `architecture/phase94-ai-egress-guard.md` §19, ADR-397..403, rulings `.arch-rulings-phase94.md`. Tenant V43 (renumbered 2026-12-06 after Phase 95 and the attorney-pack batch; V42 taken by RG-b #1950; architecture says V38), no global; packs compliance-za v2, legal-za clauses v4, legal-za templates v21 (v19 on disk after #1951; RG-d takes v20); audit registry 105 → 113. 7 epics / 9 slices, 8 backend verifies, ≈ 62 h (flagged > 40 h; M-4 applied 2026-11-28: E2E-LEGAL at stage checkpoints 671A/672A/673B/674B/676A/677A only; M-1..M-3 not applied). FD-1..FD-21 RULED 2026-11-28 (all accepted; FD-1 moot, no live tenants). Bundles AU-1..AU-5 AUTHORISED (founder 2026-11-28, CLAUDE.md §7). Nothing open blocks a slice. **Release-gated:** RG-1..RG-9 need practising-attorney sign-off before release to a real firm (not build blockers). |
| 671 | Egress Foundation — V43, Categories, Detectors, Policy, Transfer Basis, Unblocks, Ledger Model, AI Data Protection Tab (E1 + E7 minimal) | Backend + Frontend | — (AU-1) | XL | 671A (1 verify) | |
| 672 | Sensitive Matters, Children and "No AI" (E4) | Backend + Frontend | 671A | M | 672A (1 verify) | |
| 673 | Route A Adapter — Block, then Tokenise, Rehydrate and Record (E2 + E7 skill UX) | Backend + Frontend | 671A, 672A | XL | 673A, 673B (2 verifies) | |
| 674 | Route B Adapter — Exclusions and Enablement, then the Classified Writer (E3 + E7 MCP card) | Backend + Frontend | 671A, 672A, 673B | XL | 674A, 674B (2 verifies) | |
| 675 | Egress Log, Client AI Disclosures and DSAR (E5 + E7 log/panel) | Backend + Frontend | 673B, 674B | M | 675A (1 verify) | |
| 676 | POPIA Documents and Wording — Register Sync, PAIA v2, Clauses v4, Engagement Letters v21, Wording Guards (E6) | Backend + Frontend + packs | 671A, 674A | M | 676A (1 verify) | |
| 677 | QA Capstone — Observed End to End (E8) | e2e + QA / Docs | every slice merged | L | 677A (0 verifies; +1 per defect-fix PR) | |
| **Phase 95 — More Than One Trust Account: See, Post, Approve and Reconcile Every Account** | | | | | | **COMPLETE 2026-12-02** — 11/11 slices merged (#1914–#1924), exit PASS (qualified; capstone 684A #1924); follow-ups #1925–#1945 merged 2026-12-02..05; attorney-pack batch planned in `tasks/handover-2026-12-05b-attorney-pack-batch.md`. See [tasks/phase95-multiple-trust-accounts.md](tasks/phase95-multiple-trust-accounts.md). Architecture `architecture/phase95-multiple-trust-accounts.md` §20, ADR-404..409. Tenant migrations next free at build (678A: V40 today; 683B: the one after), no global; packs legal-za templates v17-or-next (681B), trust report pack v5 (682A). 7 epics / 11 slices (678B merged into 678A, 679C into 679A), 9 backend verifies, ≈ 69 h (flagged > 40 h; M-1, M-2, M-6 applied 2026-11-30). **Runs before Phase 94** (founder 2026-11-30). FD-1..FD-16 RULED and AU-1..AU-3 AUTHORISED 2026-11-29. P-1 RULED (a) 2026-11-30: never block a reconciliation; store the firm list only when it ties and nothing was entered late. Nothing open. **Release-gated:** RG-1, RG-2 need practising-attorney sign-off before release to a real firm (not build blockers). |
| 678 | Trust Account Management — One Enforced Primary, Close Guard, Closed Accounts, Opened Date (E1) | Backend + Frontend (together) | — | XL | 678A (1 verify) | **Done** (PR #1914) |
| 679 | Account In View — Switcher Foundation, Bank-Side Screens, Posting Dialogs, Investments (E2 + E3 dialogs) | Backend + Frontend | 678A | XL | 679A, 679B (1 verify) | **Done** (PR #1915, #1916) |
| 680 | Firm-Wide Approvals — Awaiting Approval Page, Panel and Home Count (E3) | Backend + Frontend (together) | 679A | M | 680A (1 verify) | **Done** (PR #1917) |
| 681 | Clients Across Accounts — Balances, Trust Tabs, Statement of Account and Client Trust Statement (E4 + E3 Trust tabs) | Backend + Frontend; packs | 679A, 679B | L | 681A, 681B (2 verifies) | **Done** (681A PR #1918, 681B PR #1919) |
| 682 | Reports and MCP Across Accounts (E5) | Backend + Frontend; Backend | 678A; 681A for 682B | M | 682A, 682B (2 verifies) | **Done** (682A PR #1920, 682B PR #1921) |
| 683 | Trust Creditors, All Accounts — Monthly View and Stored Firm List (E6) | Backend + Frontend (together) | 678A, 679A | M | 683A, 683B (2 verifies) | **Done** (PRs #1922, #1923) |
| 684 | QA Capstone — A Balanced Month With Two Accounts (E7) | e2e + QA / Docs | every slice merged | L | 684A (0 verifies; +1 per defect-fix PR) || **Done** (PR #1924) |

---

See [tasks/reference.md](tasks/reference.md) for the Epic Dependency Graph, Implementation Order, and Risk Register.
