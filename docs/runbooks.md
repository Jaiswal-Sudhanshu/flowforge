# FlowForge Operational Runbooks

## 1. Starting the Local Platform
```bash
# 1. Start PostgreSQL 16, Redis 7, Kafka (KRaft), Prometheus, and Grafana
make infra-up

# 2. Verify backend compilation, Checkstyle, and unit tests
make verify

# 3. Start Control Plane (:8080)
mvn -pl flowforge-control-plane spring-boot:run

# 4. Start one or more Worker Nodes (:8081, :8082, ...)
FLOWFORGE_WORKER_ID=worker-01 FLOWFORGE_WORKER_PORT=8081 mvn -pl flowforge-worker spring-boot:run
FLOWFORGE_WORKER_ID=worker-02 FLOWFORGE_WORKER_PORT=8082 mvn -pl flowforge-worker spring-boot:run

# 5. Start Operational Console (:5173)
make ui-dev
```

## 2. Verifying Fault Tolerance Scenarios

### A. Idempotent Workflow Submission
Send the same `POST /api/v1/workflows` twice with the same `Idempotency-Key` header. Both responses return the exact same `workflow.id` without duplicating jobs.

### B. Worker Crash → Heartbeat Expiry → Automatic Requeue
1. Stop a running worker abruptly (`kill -9 <pid>`).
2. After `worker-suspect-after` (default `15s`), the worker enters `SUSPECT` and appears amber in the Worker Fleet view.
3. After `worker-dead-after` (default `35s`), the reaper marks the worker `DEAD`, releases its leases and Redis concurrency slots, increments `fencing_token`, and transitions its `RUNNING` jobs back to `PENDING`.
4. A healthy worker claims the requeued job with the new fencing token; any delayed callback from the old zombie worker is rejected with `409 Conflict`.

### C. Exponential Backoff + Full Jitter
Submit the `Chaos Backoff & Poison-Pill Test` template from the UI (or `jobType: "chaos.flaky"` with `{"alwaysFail":true}`). Inspect the job timeline to observe `RUNNING -> RETRY_SCHEDULED -> PENDING` transitions with jittered exponential delays until `maxAttempts` is exhausted, followed by quarantine in `dead_letter_records`.

### D. Poison-Pill Quarantine & DLQ Replay
Jobs with `jobType: "chaos.poison"` fail with `FailureClass.TERMINAL` and quarantine immediately without wasting retry budget. Use **Dead-Letter Queue → Replay** (or `POST /api/v1/dlq/{dlqId}/replay`) to reset attempt count, increment `fencing_token`, and re-enqueue into `PENDING`.

## 3. Useful Endpoints
| Service | URL |
|---|---|
| Control Plane Swagger UI | `http://localhost:8080/swagger-ui.html` |
| Control Plane Health / Readiness | `http://localhost:8080/actuator/health` |
| Control Plane Prometheus Metrics | `http://localhost:8080/actuator/prometheus` |
| Live Event Stream (SSE) | `http://localhost:8080/api/v1/events/stream` |
| Worker Health / Metrics | `http://localhost:8081/actuator/prometheus` |
| Prometheus | `http://localhost:9090` |
| Grafana (`admin` / `admin_dev_password`) | `http://localhost:3000` |
| Operational Console UI | `http://localhost:5173` |

## 4. Deploying `flowforge-ui` to Cloudflare Pages
1. **Option A — Automated via GitHub Actions (`.github/workflows/deploy-cloudflare-pages.yml`)**
   - Add GitHub repository secrets: `CLOUDFLARE_API_TOKEN` (Pages Edit permission) and `CLOUDFLARE_ACCOUNT_ID`.
   - Optionally add repository variable `VITE_API_BASE_URL` pointing to your hosted Control Plane URL (and add your `*.pages.dev` domain to `flowforge.cors-allowed-origins`).
   - Push to `main` (or trigger the workflow manually via `workflow_dispatch`).
2. **Option B — Direct CLI (`wrangler`)**
   ```bash
   cd flowforge-ui
   npm run build
   npx wrangler pages deploy dist --project-name=flowforge-ui --branch=main
   ```
3. Without `VITE_API_BASE_URL` set, the deployed static UI runs cleanly in **Simulation Sandbox** mode with zero console 404 errors.

