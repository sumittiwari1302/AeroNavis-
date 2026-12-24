# AeroNavis | Planning guide

Revision 2 · Documentation only · Performance and accuracy targets await testing

## Product promise under evaluation

Drivers who prepare a region can search and route without internet access. When satellite positioning becomes unreliable, the app should indicate uncertainty and pause before giving unsupported directions.

## Reading order

1. [Product requirements](PRD.md) define users, scope and connectivity scenarios.
2. [Evidence and field validation](RESEARCH_FEASIBILITY_RISKS.md) distinguishes research findings from proposed accuracy targets.
3. [Technology decisions](TECH_STACK_DECISION_MATRIX.md) identifies open choices, especially offline routing.
4. [Technical requirements](TRD.md) specifies sensor timing, estimation and performance budgets.
5. [System design](SYSTEM_DESIGN.md) defines guidance decisions and conditions for Google 3D.
6. [Storage and service boundaries](BACKEND_DATABASE_SCHEMA.md) covers pack integrity, local records and retention.
7. [Driver journeys](APP_FLOW.md) shows setup, signal loss, recovery and trip completion.
8. [Android and web design](UI_UX_DESIGN_BRIEF.md) includes public page copy, policy drafts and release checks.
9. [Delivery plan](IMPLEMENTATION_PLAN.md) orders work by dependency and evidence.
10. [Traceability matrix](REQUIREMENT_TRACEABILITY_MATRIX.md) connects release decisions to tests.

## Decisions still open

Choose a pilot region, supported phones, offline routing engine and reference system before claiming accuracy. Confirm imagery rights before offering Google 3D. Confirm the domain, legal operator, support channels and actual data practices before publishing the website. No deployment or measured results are implied.
