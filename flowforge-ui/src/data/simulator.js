// Pure tick engine for the Interactive Sandbox.
// Mirrors FlowForge domain-ontology transitions so submitted DAGs, retries, DLQ quarantines,
// and worker heartbeats evolve realistically when no live Control Plane URL is connected.

function deriveWorkflowStatus(statuses) {
  if (!statuses.length) return 'PENDING';
  const total = statuses.length;
  const succeeded = statuses.filter((s) => s === 'SUCCEEDED').length;
  const dead = statuses.filter((s) => s === 'DEAD_LETTERED').length;
  const cancelled = statuses.filter((s) => s === 'CANCELLED').length;
  const active = statuses.filter((s) => s === 'DISPATCHED' || s === 'RUNNING' || s === 'RETRY_SCHEDULED').length;
  const waiting = statuses.filter((s) => s === 'BLOCKED' || s === 'PENDING').length;

  if (succeeded === total) return 'COMPLETED';
  if (cancelled === total) return 'CANCELLED';
  if (active > 0) return 'RUNNING';
  if (dead > 0 && waiting === 0) return succeeded > 0 ? 'PARTIALLY_FAILED' : 'FAILED';
  if (succeeded + cancelled === total && cancelled > 0) return 'PARTIALLY_FAILED';
  if (succeeded > 0 || dead > 0) return 'RUNNING';
  return 'PENDING';
}

export function tickSandboxState(prev) {
  const nowMs = Date.now();
  const nowIso = new Date(nowMs).toISOString();

  const healthyWorkers = prev.workers.filter((w) => w.status === 'HEALTHY');
  const updatedWorkers = prev.workers.map((w) =>
    w.status === 'HEALTHY' ? { ...w, lastHeartbeatAt: nowIso, updatedAt: nowIso } : w
  );

  let jobs = prev.jobs.map((j) => ({ ...j }));
  const dlq = [...prev.dlq];
  const events = [...prev.events];
  const transitionsByJob = { ...prev.transitionsByJob };
  const attemptsByJob = { ...prev.attemptsByJob };
  let mutated = false;

  const pushEvent = (eventType, aggregateType, aggregateId, fencingToken, payload) => {
    events.unshift({
      eventId: `ev-${nowMs}-${Math.random().toString(36).slice(2, 7)}`,
      eventType,
      aggregateType,
      aggregateId,
      fencingToken: fencingToken ?? null,
      occurredAt: nowIso,
      payloadJson: JSON.stringify(payload || {}),
    });
  };

  const pushTransition = (jobId, fromState, toState, reason, actor) => {
    const existing = transitionsByJob[jobId] ? [...transitionsByJob[jobId]] : [];
    existing.push({
      id: `tr-${nowMs}-${Math.random().toString(36).slice(2, 7)}`,
      fromState,
      toState,
      reason,
      actor,
      occurredAt: nowIso,
    });
    transitionsByJob[jobId] = existing;
  };

  // 1. Promote due retries.
  jobs.forEach((job) => {
    if (job.status === 'RETRY_SCHEDULED' && job.nextRetryAt && new Date(job.nextRetryAt).getTime() <= nowMs) {
      job.status = 'PENDING';
      job.nextRetryAt = null;
      job.updatedAt = nowIso;
      pushTransition(job.id, 'RETRY_SCHEDULED', 'PENDING', 'Backoff window elapsed; ready for retry', 'retry-promoter');
      mutated = true;
    }
  });

  // 2. Advance at most two active jobs per tick so changes are calm and observable.
  let changesThisTick = 0;
  for (const job of jobs) {
    if (changesThisTick >= 2) break;

    if (job.status === 'PENDING' && healthyWorkers.length > 0) {
      const nextToken = (job.fencingToken || 0) + 1;
      job.status = 'DISPATCHED';
      job.fencingToken = nextToken;
      job.updatedAt = nowIso;
      pushTransition(job.id, 'PENDING', 'DISPATCHED', `Dispatched to flowforge.jobs.${job.priority.toLowerCase()} (token=${nextToken})`, 'scheduler');
      pushEvent('JobDispatched', 'JOB', job.id, nextToken, { queue: job.queueName });
      mutated = true;
      changesThisTick++;
    } else if (job.status === 'DISPATCHED' && healthyWorkers.length > 0) {
      const worker = healthyWorkers[Math.floor(Math.random() * healthyWorkers.length)];
      job.status = 'RUNNING';
      job.assignedWorkerId = worker.workerId;
      job.attemptCount = (job.attemptCount || 0) + 1;
      job.startedAt = nowIso;
      job.updatedAt = nowIso;
      const attempts = attemptsByJob[job.id] ? [...attemptsByJob[job.id]] : [];
      attempts.unshift({
        id: `att-${nowMs}-${job.attemptCount}`,
        attemptNumber: job.attemptCount,
        workerId: worker.workerId,
        fencingToken: job.fencingToken,
        outcome: 'RUNNING',
        durationMs: null,
        startedAt: nowIso,
        finishedAt: null,
      });
      attemptsByJob[job.id] = attempts;
      pushTransition(job.id, 'DISPATCHED', 'RUNNING', `Claimed by ${worker.workerId} with fencing token ${job.fencingToken}`, worker.workerId);
      pushEvent('JobStarted', 'JOB', job.id, job.fencingToken, { workerId: worker.workerId });
      mutated = true;
      changesThisTick++;
    } else if (job.status === 'RUNNING' && nowMs - new Date(job.startedAt || job.updatedAt).getTime() >= 4500) {
      const durationMs = Math.max(120, nowMs - new Date(job.startedAt || nowIso).getTime());
      const attempts = attemptsByJob[job.id] ? [...attemptsByJob[job.id]] : [];
      const currentAtt = attempts[0];

      if (job.jobType === 'chaos.poison') {
        job.status = 'DEAD_LETTERED';
        job.assignedWorkerId = null;
        job.completedAt = nowIso;
        job.lastErrorCode = 'INVALID_PAYLOAD_SCHEMA';
        job.lastErrorMessage = 'Poison-pill payload failed strict schema contract';
        job.updatedAt = nowIso;
        if (currentAtt) {
          attempts[0] = { ...currentAtt, outcome: 'FAILED_TERMINAL', errorCode: job.lastErrorCode, durationMs, finishedAt: nowIso };
          attemptsByJob[job.id] = attempts;
        }
        dlq.unshift({
          id: `dlq-${nowMs}`,
          jobId: job.id,
          workflowId: job.workflowId,
          tenantId: job.tenantId,
          jobType: job.jobType,
          queueName: job.queueName,
          payloadJson: job.payloadJson,
          failureClass: 'TERMINAL',
          errorCode: job.lastErrorCode,
          errorMessage: job.lastErrorMessage,
          totalAttempts: job.attemptCount,
          replayCount: 0,
          quarantinedAt: nowIso,
          replayedAt: null,
          replayedBy: null,
        });
        pushTransition(job.id, 'RUNNING', 'DEAD_LETTERED', 'Terminal poison-pill failure: INVALID_PAYLOAD_SCHEMA', 'worker');
        pushEvent('JobDeadLettered', 'JOB', job.id, job.fencingToken, { errorCode: job.lastErrorCode });
      } else if (job.jobType === 'chaos.flaky' && (job.payloadJson || '').includes('"alwaysFail":true')) {
        if (job.attemptCount >= job.maxAttempts) {
          job.status = 'DEAD_LETTERED';
          job.assignedWorkerId = null;
          job.completedAt = nowIso;
          job.lastErrorCode = 'DOWNSTREAM_503';
          job.lastErrorMessage = `Retry budget exhausted after ${job.attemptCount} attempts`;
          job.updatedAt = nowIso;
          if (currentAtt) {
            attempts[0] = { ...currentAtt, outcome: 'FAILED_TERMINAL', errorCode: 'DOWNSTREAM_503', durationMs, finishedAt: nowIso };
            attemptsByJob[job.id] = attempts;
          }
          dlq.unshift({
            id: `dlq-${nowMs}`,
            jobId: job.id,
            workflowId: job.workflowId,
            tenantId: job.tenantId,
            jobType: job.jobType,
            queueName: job.queueName,
            payloadJson: job.payloadJson,
            failureClass: 'TRANSIENT',
            errorCode: 'DOWNSTREAM_503',
            errorMessage: job.lastErrorMessage,
            totalAttempts: job.attemptCount,
            replayCount: 0,
            quarantinedAt: nowIso,
            replayedAt: null,
            replayedBy: null,
          });
          pushTransition(job.id, 'RUNNING', 'DEAD_LETTERED', job.lastErrorMessage, 'worker');
          pushEvent('JobDeadLettered', 'JOB', job.id, job.fencingToken, { errorCode: 'DOWNSTREAM_503' });
        } else {
          const capMs = Math.min(20000, 3000 * Math.pow(2, job.attemptCount - 1));
          const backoffMs = Math.max(2500, Math.round(Math.random() * capMs));
          job.status = 'RETRY_SCHEDULED';
          job.assignedWorkerId = null;
          job.nextRetryAt = new Date(nowMs + backoffMs).toISOString();
          job.lastErrorCode = 'DOWNSTREAM_503';
          job.lastErrorMessage = `Full-jitter backoff ${(backoffMs / 1000).toFixed(1)}s before attempt ${job.attemptCount + 1}`;
          job.updatedAt = nowIso;
          if (currentAtt) {
            attempts[0] = { ...currentAtt, outcome: 'FAILED_TRANSIENT', errorCode: 'DOWNSTREAM_503', durationMs, finishedAt: nowIso };
            attemptsByJob[job.id] = attempts;
          }
          pushTransition(job.id, 'RUNNING', 'RETRY_SCHEDULED', job.lastErrorMessage, 'worker');
          pushEvent('JobRetryScheduled', 'JOB', job.id, job.fencingToken, { backoffMs });
        }
      } else {
        const completedWorker = job.assignedWorkerId || 'worker-eu-01';
        job.status = 'SUCCEEDED';
        job.completedAt = nowIso;
        job.resultJson = job.jobType === 'compute.digest'
          ? '{"sha256":"4e07408562bedb8b60ce05c1decfe3ad"}'
          : '{"delivered":true,"statusCode":200}';
        job.updatedAt = nowIso;
        if (currentAtt) {
          attempts[0] = { ...currentAtt, outcome: 'SUCCEEDED', durationMs, finishedAt: nowIso };
          attemptsByJob[job.id] = attempts;
        }
        pushTransition(job.id, 'RUNNING', 'SUCCEEDED', `Completed successfully in ${durationMs}ms`, completedWorker);
        pushEvent('JobSucceeded', 'JOB', job.id, job.fencingToken, { durationMs });

        // Unlock downstream BLOCKED DAG jobs whose upstream dependencies all SUCCEEDED.
        const edges = prev.edgesByWorkflow[job.workflowId] || [];
        jobs.forEach((candidate) => {
          if (candidate.workflowId !== job.workflowId || candidate.status !== 'BLOCKED') return;
          const upstreams = edges.filter((e) => e.jobId === candidate.id).map((e) => e.dependsOnJobId);
          if (upstreams.length > 0 && upstreams.every((uid) => jobs.find((x) => x.id === uid)?.status === 'SUCCEEDED')) {
            candidate.status = 'PENDING';
            candidate.updatedAt = nowIso;
            pushTransition(candidate.id, 'BLOCKED', 'PENDING', 'All upstream dependencies succeeded', 'control-plane');
          }
        });
      }
      mutated = true;
      changesThisTick++;
    }
  }

  const workflows = prev.workflows.map((wf) => {
    const wfJobs = jobs.filter((j) => j.workflowId === wf.id);
    const nextStatus = deriveWorkflowStatus(wfJobs.map((j) => j.status));
    if (nextStatus !== wf.status) {
      mutated = true;
      return { ...wf, status: nextStatus, updatedAt: nowIso };
    }
    return wf;
  });

  if (!mutated) {
    return { ...prev, workers: updatedWorkers, updatedAt: nowIso };
  }

  return {
    ...prev,
    workflows,
    jobs,
    workers: updatedWorkers,
    dlq,
    events: events.slice(0, 60),
    transitionsByJob,
    attemptsByJob,
    updatedAt: nowIso,
  };
}
