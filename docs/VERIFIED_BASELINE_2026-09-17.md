# Verified Development Baseline — 2026-09-17

This document records a verified local development baseline. It does not claim production readiness.

## Git scope

- Branch: `main`
- Parent commit: `b305a8fa5af903bc2fa4db94136dee1f219b5e2b`
- Baseline commit: the commit containing this document; obtain its immutable hash with `git rev-parse HEAD` after the commit is created.
- Purpose: preserve the currently verified project snapshot so later work starts from a reviewable Git state.
- Push status: local only; no push was performed as part of baseline creation.

The baseline includes the Java backend, Flyway migrations, tests, the formal `vs/` Vue/Vite frontend, Nginx and Compose configuration, local-development scripts, safe example configuration, and project documentation. Local credentials, environment overrides, generated output, caches, logs, and user media are excluded.

## Verification status

| Area | Status | Evidence boundary |
| --- | --- | --- |
| Authentication | PASS | USER/ADMIN login and access-token flow covered by the completed authentication verification. |
| Authorization | PASS | Role checks, `CurrentUser`, `@RequireRole`, and voice ownership checks covered by tests. |
| Refresh Token | PASS | Rotation, token family, replay revocation, row locking, and transaction behavior covered by tests and the prior real MySQL verification. |
| MySQL/Flyway | PASS | Migrations through V14 and refresh-token integration were verified against local MySQL. |
| Redis Integration | PASS | Local Redis integration and health were verified. |
| Frontend | PASS | Frontend tests and Vite production build passed. |
| Local Nginx Integration | PASS | Local Nginx-to-Spring Boot HTTP smoke passed. |
| Docker | NOT VERIFIED | Compose files exist, but this baseline does not include a fresh container acceptance run. |
| HTTPS | NOT VERIFIED | No TLS termination acceptance was performed for this baseline. |
| Multi-instance | NOT VERIFIED | No current multi-node runtime acceptance was performed. |
| OSS | NOT VERIFIED | No current object-storage runtime acceptance was performed. |
| GPT-SoVITS | NOT VERIFIED | No current external-service acceptance was performed. |
| FunASR | NOT VERIFIED | No current external-service acceptance was performed. |
| Production | NOT VERIFIED | Local and controlled verification must not be treated as production proof. |

## Test snapshot before baseline creation

- Backend test suite: 190 tests run, 0 failures, 0 errors, 17 skipped.
- Backend package: PASS.
- Frontend tests: 3 passed.
- Frontend Vite build: PASS.
- Real MySQL/Flyway, Redis, and local Nginx HTTP smoke: PASS.

Baseline creation additionally requires `git diff --check`, `mvn -DskipTests package`, and `pnpm run build` to pass. Their final result is reported in the task handoff rather than embedded as production evidence here.

## Deliberately excluded local state

- `config/application-local.yml` and other credential-bearing local overrides
- `.env` and `.env.*` runtime overrides; `*.env.example` files remain versionable
- `target/`, `vs/node_modules/`, `vs/dist/`, package-manager caches, logs, and temporary files
- the local user audio file `椰奶-原神.wav`
- the unused local frontend draft `vs/Untitled-1.html`
- the non-canonical npm lockfile `vs/package-lock.json`; pnpm is the documented package manager

Future changes should branch or commit from the baseline commit containing this file, not from the earlier dirty `b305a8f` working tree.
