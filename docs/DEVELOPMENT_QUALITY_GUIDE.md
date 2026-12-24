# Development Quality Guide — AeroNavis

This guide documents the automated code review, CI/CD, security, and branch protection architecture for **AeroNavis** (`sumittiwari1302/AeroNavis-`, **public** repository).

## 1. Quality Architecture (Free-Tier First)

| Tool | Responsibility | Free-Tier Status |
| :--- | :--- | :--- |
| **CodeRabbit** | AI PR summaries, walkthroughs, inline logic/architecture review (`.coderabbit.yaml`). | Free OSS plan for public repos. |
| **GitHub Actions** | PR metadata, YAML/Markdown checks, dependency review, scheduled health checks. | Unlimited standard runners for public repos. |
| **Dependabot** | Automated dependency update PRs (`.github/dependabot.yml`). | Free for public repos. |
| **CodeQL** | Static Application Security Testing (SAST) — *activate when Kotlin/Python code is added*. | Free for public repos. |

## 2. Six-Gate Pull Request Pipeline

1. **Gate 1 — Basic Validation**: PR title/description (`pr-validation.yml`), YAML & Markdown link checks (`documentation-checks.yml`).
2. **Gate 2 — Compilation & Build**: *Pending* (`android-ci.yml` & `python-ml-ci.yml` to be added in Phase 1).
3. **Gate 3 — Automated Tests**: *Pending* (JUnit ES-EKF tests, pytest preprocessing/shape tests).
4. **Gate 4 — Security & Dependencies**: `actions/dependency-review-action` (`security-checks.yml`) + Dependabot.
5. **Gate 5 — AI Code Review**: CodeRabbit automated review (advisory; never auto-approves).
6. **Gate 6 — Human Review**: Required approval from `@sumittiwari1302` / `CODEOWNERS`.

## 3. Manual GitHub Setup Required

1. **Install CodeRabbit**: Install the [CodeRabbit GitHub App](https://github.com/apps/coderabbitai) on `sumittiwari1302/AeroNavis-` under the free OSS plan.
2. **Enable Branch Protection on `main`**:
   - Go to **Settings → Branches → Add branch protection rule** for `main`.
   - Enable **Require a pull request before merging** (minimum 1 approval).
   - Enable **Require status checks to pass before merging**: select `Validate PR Metadata`, `Validate YAML and Markdown`, and `Dependency Review`.
   - Enable **Require conversation resolution before merging**.
   - Disable force pushes and branch deletions.
3. **Enable Dependabot Alerts**: **Settings → Code security and analysis → Dependabot alerts**.

## 4. Activating Future Workflows (When Code Is Added)

- **Android (`app/`)**: Add `.github/workflows/android-ci.yml` (`./gradlew testDebugUnitTest lintDebug`) and uncomment `gradle` in `.github/dependabot.yml`.
- **Python/ML (`ml/`)**: Add `.github/workflows/python-ml-ci.yml` (using small synthetic fixtures only; never download Kaggle datasets or run full training in PRs) and uncomment `pip` in `.github/dependabot.yml`.
- **CodeQL**: Add `github/codeql-action` for `java-kotlin` and `python` once source files exist.
