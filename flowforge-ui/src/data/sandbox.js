// Domain-ontology-accurate Simulation Sandbox data & preset DAG templates.
// Used strictly when the Control Plane (:8080) is unreachable or when Simulation mode is explicitly toggled.

const now = () => new Date().toISOString();
const ago = (sec) => new Date(Date.now() - sec * 1000).toISOString();

export const WORKFLOW_PRESETS = [
  {
    id: 'payments',
    label: 'Payment Settlement Pipeline',
    payload: {
      tenantId: 'acme-fintech',
      name: 'payment-settlement-v2',
      version: 2,
      jobs: [
        {
          key: 'fraud-check',
          jobType: 'compute.digest',
          queueName: 'critical-payments',
          priority: 'CRITICAL',
          payloadJson: '{"amountUsd":4820.50,"currency":"USD"}',
          dependsOnKeys: [],
          maxAttempts: 3,
          initialBackoffMs: 1000,
          timeoutMs: 15000,
        },
        {
          key: 'reserve-ledger',
          jobType: 'http.webhook',
          queueName: 'critical-payments',
          priority: 'CRITICAL',
          payloadJson: '{"ledger":"core-usd"}',
          dependsOnKeys: ['fraud-check'],
          maxAttempts: 4,
          initialBackoffMs: 2000,
          timeoutMs: 30000,
        },
        {
          key: 'notify-merchant',
          jobType: 'notify.email',
          queueName: 'default',
          priority: 'NORMAL',
          payloadJson: '{"template":"settlement-ok"}',
          dependsOnKeys: ['reserve-ledger'],
          maxAttempts: 4,
          initialBackoffMs: 2000,
          timeoutMs: 30000,
        },
      ],
    },
  },
  {
    id: 'media-fanout',
    label: 'Media Transcode Fan-Out',
    payload: {
      tenantId: 'studio-stream',
      name: 'video-transcode-fanout',
      version: 1,
      jobs: [
        { key: 'ingest-raw', jobType: 'compute.digest', queueName: 'media-pipeline', priority: 'HIGH', payloadJson: '{"asset":"clip_901.mov"}', dependsOnKeys: [] },
        { key: 'encode-1080p', jobType: 'compute.digest', queueName: 'media-pipeline', priority: 'HIGH', payloadJson: '{"profile":"h264-1080p"}', dependsOnKeys: ['ingest-raw'] },
        { key: 'encode-4k', jobType: 'compute.digest', queueName: 'media-pipeline', priority: 'NORMAL', payloadJson: '{"profile":"hevc-4k"}', dependsOnKeys: ['ingest-raw'] },
        { key: 'publish-manifest', jobType: 'http.webhook', queueName: 'media-pipeline', priority: 'HIGH', payloadJson: '{"cdn":"edge-global"}', dependsOnKeys: ['encode-1080p', 'encode-4k'] },
      ],
    },
  },
  {
    id: 'chaos-dlq',
    label: 'Chaos Backoff & Poison-Pill Test',
    payload: {
      tenantId: 'sre-chaos',
      name: 'fault-injection-suite',
      version: 1,
      jobs: [
        { key: 'transient-retry', jobType: 'chaos.flaky', queueName: 'default', priority: 'HIGH', payloadJson: '{"alwaysFail":true}', dependsOnKeys: [], maxAttempts: 3, initialBackoffMs: 1500 },
        { key: 'poison-pill', jobType: 'chaos.poison', queueName: 'default', priority: 'NORMAL', payloadJson: '{"corrupt":true}', dependsOnKeys: [], maxAttempts: 3, initialBackoffMs: 1000 },
      ],
    },
  },
];

export function createInitialSandboxState() {
  const wf1 = '7c9e6679-7425-40de-944b-e07fc1f90ae7';
  const wf2 = '3fa85f64-5717-4562-b3fc-2c963f66afa6';
  const wf3 = '9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d';

  const workflows = [
    {
      id: wf1,
      tenantId: 'acme-fintech',
      name: 'payment-settlement-v2',
      version: 2,
      idempotencyKey: 'stl-2026-12-23-0041',
      status: 'RUNNING',
      correlationId: 'corr-9182-a',
      createdAt: ago(142),
      updatedAt: ago(4),
    },
    {
      id: wf2,
      tenantId: 'studio-stream',
      name: 'video-transcode-fanout',
      version: 1,
      idempotencyKey: 'vid-88201',
      status: 'COMPLETED',
      correlationId: 'corr-7741-b',
      createdAt: ago(420),
      updatedAt: ago(180),
    },
    {
      id: wf3,
      tenantId: 'sre-chaos',
      name: 'fault-injection-suite',
      version: 1,
      idempotencyKey: 'chaos-1102',
      status: 'PARTIALLY_FAILED',
      correlationId: 'corr-3109-c',
      createdAt: ago(610),
      updatedAt: ago(65),
    },
  ];

  const jobs = [
    {
      id: 'j-101', workflowId: wf1, tenantId: 'acme-fintech', jobKey: 'fraud-check', jobType: 'compute.digest',
      queueName: 'critical-payments', priority: 'CRITICAL', status: 'SUCCEEDED',
      payloadJson: '{"amountUsd":4820.50,"merchant":"M-441"}', resultJson: '{"sha256":"9f86d081884c7d659a2feaa0c55ad015"}',
      attemptCount: 1, maxAttempts: 3, fencingToken: 1, assignedWorkerId: 'worker-eu-01',
      enqueuedAt: ago(140), startedAt: ago(138), completedAt: ago(136), updatedAt: ago(136),
    },
    {
      id: 'j-102', workflowId: wf1, tenantId: 'acme-fintech', jobKey: 'reserve-ledger', jobType: 'http.webhook',
      queueName: 'critical-payments', priority: 'CRITICAL', status: 'RUNNING',
      payloadJson: '{"ledger":"core-usd","amount":4820.50}', resultJson: null,
      attemptCount: 2, maxAttempts: 4, fencingToken: 2, assignedWorkerId: 'worker-eu-01',
      enqueuedAt: ago(135), startedAt: ago(8), completedAt: null, updatedAt: ago(8),
      lastErrorCode: 'DOWNSTREAM_503', lastErrorMessage: 'Requeued after transient timeout on attempt 1',
    },
    {
      id: 'j-103', workflowId: wf1, tenantId: 'acme-fintech', jobKey: 'notify-merchant', jobType: 'notify.email',
      queueName: 'default', priority: 'NORMAL', status: 'BLOCKED',
      payloadJson: '{"template":"settlement-ok"}', resultJson: null,
      attemptCount: 0, maxAttempts: 4, fencingToken: 0, assignedWorkerId: null,
      enqueuedAt: ago(140), startedAt: null, completedAt: null, updatedAt: ago(140),
    },
    {
      id: 'j-201', workflowId: wf2, tenantId: 'studio-stream', jobKey: 'ingest-raw', jobType: 'compute.digest',
      queueName: 'media-pipeline', priority: 'HIGH', status: 'SUCCEEDED',
      payloadJson: '{"asset":"clip_901.mov"}', resultJson: '{"sha256":"a3c9e0144b23901f"}',
      attemptCount: 1, maxAttempts: 4, fencingToken: 1, assignedWorkerId: 'worker-us-02',
      enqueuedAt: ago(420), startedAt: ago(415), completedAt: ago(380), updatedAt: ago(380),
    },
    {
      id: 'j-202', workflowId: wf2, tenantId: 'studio-stream', jobKey: 'encode-1080p', jobType: 'compute.digest',
      queueName: 'media-pipeline', priority: 'HIGH', status: 'SUCCEEDED',
      payloadJson: '{"profile":"h264-1080p"}', resultJson: '{"bytes":18249122}',
      attemptCount: 1, maxAttempts: 4, fencingToken: 1, assignedWorkerId: 'worker-us-02',
      enqueuedAt: ago(379), startedAt: ago(375), completedAt: ago(290), updatedAt: ago(290),
    },
    {
      id: 'j-203', workflowId: wf2, tenantId: 'studio-stream', jobKey: 'encode-4k', jobType: 'compute.digest',
      queueName: 'media-pipeline', priority: 'LOW', status: 'SUCCEEDED',
      payloadJson: '{"profile":"hevc-4k"}', resultJson: '{"bytes":94112840}',
      attemptCount: 1, maxAttempts: 4, fencingToken: 1, assignedWorkerId: 'worker-ap-01',
      enqueuedAt: ago(379), startedAt: ago(340), completedAt: ago(210), updatedAt: ago(210),
    },
    {
      id: 'j-204', workflowId: wf2, tenantId: 'studio-stream', jobKey: 'publish-manifest', jobType: 'http.webhook',
      queueName: 'media-pipeline', priority: 'HIGH', status: 'SUCCEEDED',
      payloadJson: '{"cdn":"edge-global"}', resultJson: '{"delivered":true}',
      attemptCount: 1, maxAttempts: 4, fencingToken: 1, assignedWorkerId: 'worker-eu-01',
      enqueuedAt: ago(209), startedAt: ago(204), completedAt: ago(180), updatedAt: ago(180),
    },
    {
      id: 'j-301', workflowId: wf3, tenantId: 'sre-chaos', jobKey: 'transient-retry', jobType: 'chaos.flaky',
      queueName: 'default', priority: 'HIGH', status: 'RETRY_SCHEDULED',
      payloadJson: '{"alwaysFail":true}', resultJson: null,
      attemptCount: 2, maxAttempts: 4, fencingToken: 2, assignedWorkerId: null,
      nextRetryAt: new Date(Date.now() + 14000).toISOString(),
      enqueuedAt: ago(120), startedAt: ago(45), completedAt: null, updatedAt: ago(22),
      lastErrorCode: 'DOWNSTREAM_503', lastErrorMessage: 'Full-jitter backoff 14.2s before attempt 3',
    },
    {
      id: 'j-302', workflowId: wf3, tenantId: 'sre-chaos', jobKey: 'poison-pill', jobType: 'chaos.poison',
      queueName: 'default', priority: 'NORMAL', status: 'DEAD_LETTERED',
      payloadJson: '{"corrupt":true,"schema":"v0"}', resultJson: null,
      attemptCount: 1, maxAttempts: 3, fencingToken: 1, assignedWorkerId: null,
      enqueuedAt: ago(300), startedAt: ago(288), completedAt: ago(287), updatedAt: ago(287),
      lastErrorCode: 'INVALID_PAYLOAD_SCHEMA', lastErrorMessage: 'Poison-pill payload failed strict schema contract',
    },
  ];

  const edgesByWorkflow = {
    [wf1]: [
      { jobId: 'j-102', dependsOnJobId: 'j-101' },
      { jobId: 'j-103', dependsOnJobId: 'j-102' },
    ],
    [wf2]: [
      { jobId: 'j-202', dependsOnJobId: 'j-201' },
      { jobId: 'j-203', dependsOnJobId: 'j-201' },
      { jobId: 'j-204', dependsOnJobId: 'j-202' },
      { jobId: 'j-204', dependsOnJobId: 'j-203' },
    ],
    [wf3]: [],
  };

  const workers = [
    {
      workerId: 'worker-eu-01', hostname: '10.42.1.14', port: 8081,
      supportedJobTypes: ['compute.digest', 'http.webhook', 'notify.email'],
      queueAffinities: ['critical-payments', 'default', 'media-pipeline'],
      maxConcurrency: 16, activeConcurrency: 6, status: 'HEALTHY',
      registeredAt: ago(3600), lastHeartbeatAt: ago(2), updatedAt: ago(2),
    },
    {
      workerId: 'worker-us-02', hostname: '10.42.2.28', port: 8081,
      supportedJobTypes: ['compute.digest', 'http.webhook', 'chaos.flaky', 'chaos.poison'],
      queueAffinities: ['media-pipeline', 'default'],
      maxConcurrency: 12, activeConcurrency: 4, status: 'HEALTHY',
      registeredAt: ago(3400), lastHeartbeatAt: ago(4), updatedAt: ago(4),
    },
    {
      workerId: 'worker-ap-01', hostname: '10.42.3.09', port: 8081,
      supportedJobTypes: ['compute.digest', 'notify.email'],
      queueAffinities: ['analytics-batch', 'default'],
      maxConcurrency: 8, activeConcurrency: 2, status: 'SUSPECT',
      registeredAt: ago(2900), lastHeartbeatAt: ago(19), updatedAt: ago(4),
    },
    {
      workerId: 'worker-legacy-04', hostname: '10.42.0.99', port: 8081,
      supportedJobTypes: ['compute.digest'],
      queueAffinities: ['analytics-batch'],
      maxConcurrency: 8, activeConcurrency: 0, status: 'DEAD',
      registeredAt: ago(9200), lastHeartbeatAt: ago(95), updatedAt: ago(58),
    },
  ];

  const dlq = [
    {
      id: 'dlq-501', jobId: 'j-302', workflowId: wf3, tenantId: 'sre-chaos',
      jobType: 'chaos.poison', queueName: 'default', payloadJson: '{"corrupt":true,"schema":"v0"}',
      failureClass: 'TERMINAL', errorCode: 'INVALID_PAYLOAD_SCHEMA',
      errorMessage: 'Poison-pill payload failed strict schema contract',
      totalAttempts: 1, replayCount: 0, quarantinedAt: ago(287), replayedAt: null, replayedBy: null,
    },
  ];

  const queues = [
    { queueName: 'critical-payments', maxGlobalConcurrency: 32, maxPerTenantConcurrency: 8, defaultPriority: 'CRITICAL' },
    { queueName: 'media-pipeline', maxGlobalConcurrency: 24, maxPerTenantConcurrency: 6, defaultPriority: 'HIGH' },
    { queueName: 'default', maxGlobalConcurrency: 64, maxPerTenantConcurrency: 16, defaultPriority: 'NORMAL' },
    { queueName: 'analytics-batch', maxGlobalConcurrency: 16, maxPerTenantConcurrency: 4, defaultPriority: 'LOW' },
  ];

  const events = [
    { eventId: 'ev-1', eventType: 'JobStarted', aggregateType: 'JOB', aggregateId: 'j-102', fencingToken: 2, occurredAt: ago(8), payloadJson: '{"workerId":"worker-eu-01"}' },
    { eventId: 'ev-2', eventType: 'JobRetryScheduled', aggregateType: 'JOB', aggregateId: 'j-301', fencingToken: 2, occurredAt: ago(22), payloadJson: '{"backoffMs":14200}' },
    { eventId: 'ev-3', eventType: 'WorkerSuspect', aggregateType: 'WORKER', aggregateId: 'worker-ap-01', fencingToken: null, occurredAt: ago(34), payloadJson: '{"missedMs":19000}' },
    { eventId: 'ev-4', eventType: 'JobRequeued', aggregateType: 'JOB', aggregateId: 'j-102', fencingToken: 2, occurredAt: ago(58), payloadJson: '{"reason":"Worker heartbeat expired: worker-legacy-04"}' },
    { eventId: 'ev-5', eventType: 'WorkerDead', aggregateType: 'WORKER', aggregateId: 'worker-legacy-04', fencingToken: null, occurredAt: ago(58), payloadJson: '{"requeuedJobs":1}' },
    { eventId: 'ev-6', eventType: 'JobDeadLettered', aggregateType: 'JOB', aggregateId: 'j-302', fencingToken: 1, occurredAt: ago(287), payloadJson: '{"errorCode":"INVALID_PAYLOAD_SCHEMA"}' },
    { eventId: 'ev-7', eventType: 'WorkflowSubmitted', aggregateType: 'WORKFLOW', aggregateId: wf1, fencingToken: null, occurredAt: ago(142), payloadJson: '{"name":"payment-settlement-v2","jobCount":3}' },
  ];

  const transitionsByJob = {
    'j-102': [
      { id: 't-1', fromState: null, toState: 'BLOCKED', reason: 'Waiting on upstream fraud-check', actor: 'acme-fintech', occurredAt: ago(142) },
      { id: 't-2', fromState: 'BLOCKED', toState: 'PENDING', reason: 'All upstream dependencies succeeded', actor: 'control-plane', occurredAt: ago(136) },
      { id: 't-3', fromState: 'PENDING', toState: 'DISPATCHED', reason: 'Dispatched to flowforge.jobs.critical (token=1)', actor: 'scheduler', occurredAt: ago(135) },
      { id: 't-4', fromState: 'DISPATCHED', toState: 'RUNNING', reason: 'Claimed by worker-legacy-04', actor: 'worker-legacy-04', occurredAt: ago(133) },
      { id: 't-5', fromState: 'RUNNING', toState: 'PENDING', reason: 'Worker heartbeat expired: worker-legacy-04', actor: 'reaper', occurredAt: ago(58) },
      { id: 't-6', fromState: 'PENDING', toState: 'DISPATCHED', reason: 'Dispatched to flowforge.jobs.critical (token=2)', actor: 'scheduler', occurredAt: ago(10) },
      { id: 't-7', fromState: 'DISPATCHED', toState: 'RUNNING', reason: 'Claimed by worker-eu-01 with fencing token 2', actor: 'worker-eu-01', occurredAt: ago(8) },
    ],
    'j-302': [
      { id: 't-20', fromState: null, toState: 'PENDING', reason: 'Root job ready for scheduling', actor: 'sre-chaos', occurredAt: ago(300) },
      { id: 't-21', fromState: 'PENDING', toState: 'DISPATCHED', reason: 'Dispatched to flowforge.jobs.normal (token=1)', actor: 'scheduler', occurredAt: ago(294) },
      { id: 't-22', fromState: 'DISPATCHED', toState: 'RUNNING', reason: 'Claimed by worker-us-02', actor: 'worker-us-02', occurredAt: ago(288) },
      { id: 't-23', fromState: 'RUNNING', toState: 'DEAD_LETTERED', reason: 'Terminal poison-pill failure: INVALID_PAYLOAD_SCHEMA', actor: 'worker-us-02', occurredAt: ago(287) },
    ],
  };

  const attemptsByJob = {
    'j-102': [
      { id: 'a-2', attemptNumber: 2, workerId: 'worker-eu-01', fencingToken: 2, outcome: 'RUNNING', durationMs: null, startedAt: ago(8), finishedAt: null },
      { id: 'a-1', attemptNumber: 1, workerId: 'worker-legacy-04', fencingToken: 1, outcome: 'LEASE_EXPIRED', errorCode: 'LEASE_EXPIRED', errorMessage: 'Worker missed heartbeat threshold', durationMs: 75000, startedAt: ago(133), finishedAt: ago(58) },
    ],
    'j-302': [
      { id: 'a-3', attemptNumber: 1, workerId: 'worker-us-02', fencingToken: 1, outcome: 'FAILED_TERMINAL', errorCode: 'INVALID_PAYLOAD_SCHEMA', errorMessage: 'Poison-pill payload failed strict schema contract', durationMs: 112, startedAt: ago(288), finishedAt: ago(287) },
    ],
  };

  return { workflows, jobs, edgesByWorkflow, workers, dlq, queues, events, transitionsByJob, attemptsByJob, updatedAt: now() };
}
