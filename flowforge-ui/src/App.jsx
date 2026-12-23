import { useCallback, useEffect, useMemo, useState } from 'react';
import ConnectApiModal from './components/ConnectApiModal.jsx';
import DagViewer from './components/DagViewer.jsx';
import JobInspectorDrawer from './components/JobInspectorDrawer.jsx';
import SubmitWorkflowDrawer from './components/SubmitWorkflowDrawer.jsx';
import StatusDistributionBar from './components/ThroughputChart.jsx';
import { createInitialSandboxState } from './data/sandbox.js';
import { tickSandboxState } from './data/simulator.js';

const ENV_API_BASE = (import.meta.env.VITE_API_BASE_URL || '').replace(/\/+$/, '');
const STORAGE_KEY_API = 'flowforge.apiBaseUrl';
const getStoredApiBase = () => {
  try {
    return (window.localStorage.getItem(STORAGE_KEY_API) || '').replace(/\/+$/, '');
  } catch {
    return '';
  }
};

const NAV_ITEMS = [
  { id: 'overview', label: 'Overview' },
  { id: 'workflows', label: 'Workflows & DAG' },
  { id: 'jobs', label: 'Jobs & Timeline' },
  { id: 'workers', label: 'Worker Fleet' },
  { id: 'dlq', label: 'Dead-Letter Queue' },
];

const JOB_STATUS_FILTERS = [
  'ALL',
  'PENDING',
  'DISPATCHED',
  'RUNNING',
  'RETRY_SCHEDULED',
  'BLOCKED',
  'SUCCEEDED',
  'DEAD_LETTERED',
  'CANCELLED',
];

function statusBadgeClass(status) {
  switch (status) {
    case 'SUCCEEDED':
    case 'COMPLETED':
    case 'HEALTHY':
      return 'badge-ok';
    case 'RUNNING':
    case 'DISPATCHED':
    case 'REGISTERING':
      return 'badge-info';
    case 'RETRY_SCHEDULED':
    case 'SUSPECT':
    case 'DRAINING':
    case 'PARTIALLY_FAILED':
    case 'LEASE_EXPIRED':
      return 'badge-warn';
    case 'DEAD_LETTERED':
    case 'FAILED':
    case 'FAILED_TERMINAL':
    case 'DEAD':
    case 'FENCED_OUT':
      return 'badge-danger';
    default:
      return 'badge-neutral';
  }
}

function formatAge(iso) {
  if (!iso) return '—';
  const sec = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 1000));
  if (sec < 60) return `${sec}s ago`;
  if (sec < 3600) return `${Math.floor(sec / 60)}m ago`;
  return `${Math.floor(sec / 3600)}h ago`;
}

function formatTime(iso) {
  if (!iso) return '—';
  return new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit' });
}

function countByStatus(jobs) {
  const counts = {};
  for (const j of jobs) {
    counts[j.status] = (counts[j.status] || 0) + 1;
  }
  return counts;
}

export default function App() {
  const [activeView, setActiveView] = useState('overview');
  const [apiBaseUrl, setApiBaseUrl] = useState(() => getStoredApiBase() || ENV_API_BASE);
  const [mode, setMode] = useState(() => (getStoredApiBase() || ENV_API_BASE || import.meta.env.DEV ? 'checking' : 'sandbox'));
  const [sandbox, setSandbox] = useState(() => createInitialSandboxState());

  const [overview, setOverview] = useState(null);
  const [workflows, setWorkflows] = useState([]);
  const [jobs, setJobs] = useState([]);
  const [workers, setWorkers] = useState([]);
  const [dlq, setDlq] = useState([]);
  const [events, setEvents] = useState([]);

  const [selectedWorkflowId, setSelectedWorkflowId] = useState(null);
  const [selectedWorkflowDetail, setSelectedWorkflowDetail] = useState(null);
  const [inspectedJobDetail, setInspectedJobDetail] = useState(null);
  const [showSubmitModal, setShowSubmitModal] = useState(false);
  const [showConnectModal, setShowConnectModal] = useState(false);

  const [jobStatusFilter, setJobStatusFilter] = useState('ALL');
  const [searchQuery, setSearchQuery] = useState('');
  const [toast, setToast] = useState('');

  const apiUrl = useCallback((path, overrideBase) => {
    const base = (overrideBase !== undefined ? overrideBase : apiBaseUrl).replace(/\/+$/, '');
    return `${base}${path}`;
  }, [apiBaseUrl]);

  const showToast = useCallback((msg) => {
    setToast(msg);
    setTimeout(() => setToast(''), 3200);
  }, []);

  const fetchLive = useCallback(async (overrideBase) => {
    const targetBase = overrideBase !== undefined ? overrideBase : apiBaseUrl;
    if (!targetBase && !import.meta.env.DEV) {
      setMode('sandbox');
      return false;
    }
    try {
      const ovRes = await fetch(apiUrl('/api/v1/cluster/overview', targetBase));
      if (!ovRes.ok) throw new Error(`HTTP ${ovRes.status}`);
      const ov = await ovRes.json();
      const [wfRes, jobsRes, dlqRes, evRes] = await Promise.all([
        fetch(apiUrl('/api/v1/workflows?limit=60', targetBase)),
        fetch(apiUrl('/api/v1/jobs?limit=150', targetBase)),
        fetch(apiUrl('/api/v1/dlq?limit=100', targetBase)),
        fetch(apiUrl('/api/v1/events/recent', targetBase)),
      ]);
      const [wfData, jobsData, dlqData, evData] = await Promise.all([
        wfRes.json(),
        jobsRes.json(),
        dlqRes.json(),
        evRes.json(),
      ]);
      setOverview(ov);
      setWorkflows(wfData);
      setJobs(jobsData);
      setWorkers(ov.workers || []);
      setDlq(dlqData);
      setEvents([...evData].reverse());
      setMode('live');
      if (!selectedWorkflowId && wfData.length > 0) {
        setSelectedWorkflowId(wfData[0].id);
      }
      return true;
    } catch {
      setMode('sandbox');
      return false;
    }
  }, [apiBaseUrl, apiUrl, selectedWorkflowId]);

  const handleConnectApi = useCallback(async (url) => {
    const ok = await fetchLive(url);
    if (ok) {
      setApiBaseUrl(url);
      try {
        window.localStorage.setItem(STORAGE_KEY_API, url);
      } catch {
        // Ignore storage restrictions.
      }
      showToast(`Connected to Control Plane (${url})`);
    }
    return ok;
  }, [fetchLive, showToast]);

  const handleUseSandbox = useCallback(() => {
    setApiBaseUrl('');
    setMode('sandbox');
    try {
      window.localStorage.removeItem(STORAGE_KEY_API);
    } catch {
      // Ignore storage restrictions.
    }
    showToast('Switched to Interactive Sandbox');
  }, [showToast]);

  useEffect(() => {
    if (mode === 'checking') {
      fetchLive();
    }
    const timer = setInterval(() => {
      if (mode === 'live') {
        fetchLive();
      } else if (mode === 'sandbox') {
        setSandbox((prev) => tickSandboxState(prev));
      }
    }, mode === 'live' ? 4000 : 2500);
    return () => clearInterval(timer);
  }, [fetchLive, mode]);

  useEffect(() => {
    if (mode !== 'live') return undefined;
    const es = new EventSource(apiUrl('/api/v1/events/stream'));
    const onEvent = (ev) => {
      try {
        const parsed = JSON.parse(ev.data);
        if (parsed?.eventType) {
          setEvents((prev) => [parsed, ...prev].slice(0, 60));
        }
      } catch {
        // Ignore initial handshake text frame.
      }
    };
    ['WorkflowSubmitted', 'WorkflowStatusChanged', 'JobDispatched', 'JobStarted', 'JobSucceeded',
      'JobRetryScheduled', 'JobDeadLettered', 'JobRequeued', 'JobCancelled',
      'WorkerRegistered', 'WorkerSuspect', 'WorkerDraining', 'WorkerDead', 'DlqReplayed']
      .forEach((name) => es.addEventListener(name, onEvent));
    return () => es.close();
  }, [mode, apiUrl]);

  const activeData = useMemo(() => {
    if (mode === 'live' && overview) {
      return {
        overview,
        workflows,
        jobs,
        workers,
        dlq,
        events,
      };
    }
    const counts = countByStatus(sandbox.jobs);
    const healthy = sandbox.workers.filter((w) => w.status === 'HEALTHY');
    return {
      overview: {
        jobCounts: counts,
        pendingOutboxCount: 0,
        dlqCount: sandbox.dlq.filter((d) => !d.replayedAt).length,
        totalWorkers: sandbox.workers.length,
        healthyWorkers: healthy.length,
        suspectWorkers: sandbox.workers.filter((w) => w.status === 'SUSPECT').length,
        drainingWorkers: sandbox.workers.filter((w) => w.status === 'DRAINING').length,
        deadWorkers: sandbox.workers.filter((w) => w.status === 'DEAD').length,
        totalCapacity: healthy.reduce((s, w) => s + w.maxConcurrency, 0),
        activeCapacity: sandbox.workers.reduce((s, w) => s + w.activeConcurrency, 0),
        queues: sandbox.queues,
      },
      workflows: sandbox.workflows,
      jobs: sandbox.jobs,
      workers: sandbox.workers,
      dlq: sandbox.dlq,
      events: sandbox.events,
    };
  }, [mode, overview, workflows, jobs, workers, dlq, events, sandbox]);

  const currentWorkflowId = selectedWorkflowId || activeData.workflows[0]?.id || null;

  useEffect(() => {
    if (!currentWorkflowId) return;
    if (mode === 'live') {
      fetch(apiUrl(`/api/v1/workflows/${currentWorkflowId}`))
        .then((r) => (r.ok ? r.json() : null))
        .then((data) => data && setSelectedWorkflowDetail(data))
        .catch(() => {});
    } else {
      const wf = sandbox.workflows.find((w) => w.id === currentWorkflowId);
      if (wf) {
        setSelectedWorkflowDetail({
          workflow: wf,
          jobs: sandbox.jobs.filter((j) => j.workflowId === wf.id),
          edges: sandbox.edgesByWorkflow[wf.id] || [],
        });
      }
    }
  }, [currentWorkflowId, mode, sandbox]);

  const inspectJob = async (job) => {
    if (mode === 'live') {
      const res = await fetch(apiUrl(`/api/v1/jobs/${job.id}`));
      if (res.ok) {
        setInspectedJobDetail(await res.json());
      }
    } else {
      setInspectedJobDetail({
        job,
        attempts: sandbox.attemptsByJob[job.id] || [],
        transitions: sandbox.transitionsByJob[job.id] || [
          {
            id: `syn-${job.id}`,
            fromState: null,
            toState: job.status,
            reason: 'Snapshot loaded in simulation sandbox',
            actor: job.assignedWorkerId || 'control-plane',
            occurredAt: job.updatedAt || job.enqueuedAt,
          },
        ],
      });
    }
  };

  const handleSubmitWorkflow = async (payload, idempotencyKey) => {
    if (mode === 'live') {
      const res = await fetch(apiUrl('/api/v1/workflows'), {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          ...(idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {}),
        },
        body: JSON.stringify(payload),
      });
      if (!res.ok) {
        const err = await res.json().catch(() => ({}));
        throw new Error(err.detail || `HTTP ${res.status}`);
      }
      const created = await res.json();
      setSelectedWorkflowId(created.workflow.id);
      await fetchLive();
      showToast(`Submitted workflow "${created.workflow.name}"`);
    } else {
      const nowIso = new Date().toISOString();
      const wfId = crypto.randomUUID ? crypto.randomUUID() : `wf-${Date.now()}`;
      const newJobs = payload.jobs.map((spec, idx) => ({
        id: `j-${Date.now()}-${idx}`,
        workflowId: wfId,
        tenantId: payload.tenantId,
        jobKey: spec.key,
        jobType: spec.jobType,
        queueName: spec.queueName || 'default',
        priority: spec.priority || 'NORMAL',
        status: spec.dependsOnKeys?.length ? 'BLOCKED' : 'PENDING',
        payloadJson: spec.payloadJson || '{}',
        resultJson: null,
        attemptCount: 0,
        maxAttempts: spec.maxAttempts || 4,
        fencingToken: 0,
        assignedWorkerId: null,
        enqueuedAt: nowIso,
        updatedAt: nowIso,
      }));
      const keyToId = new Map(newJobs.map((j) => [j.jobKey, j.id]));
      const edges = [];
      payload.jobs.forEach((spec) => {
        (spec.dependsOnKeys || []).forEach((dep) => {
          if (keyToId.has(dep) && keyToId.has(spec.key)) {
            edges.push({ jobId: keyToId.get(spec.key), dependsOnJobId: keyToId.get(dep) });
          }
        });
      });
      const newWf = {
        id: wfId,
        tenantId: payload.tenantId,
        name: payload.name,
        version: payload.version || 1,
        idempotencyKey: idempotencyKey || null,
        status: 'PENDING',
        correlationId: `corr-${Math.floor(Math.random() * 9000 + 1000)}`,
        createdAt: nowIso,
        updatedAt: nowIso,
      };
      setSandbox((prev) => ({
        ...prev,
        workflows: [newWf, ...prev.workflows],
        jobs: [...newJobs, ...prev.jobs],
        edgesByWorkflow: { ...prev.edgesByWorkflow, [wfId]: edges },
        events: [
          {
            eventId: `ev-${Date.now()}`,
            eventType: 'WorkflowSubmitted',
            aggregateType: 'WORKFLOW',
            aggregateId: wfId,
            fencingToken: null,
            occurredAt: nowIso,
            payloadJson: JSON.stringify({ name: newWf.name, jobCount: newJobs.length }),
          },
          ...prev.events,
        ],
      }));
      setSelectedWorkflowId(wfId);
      setActiveView('workflows');
      showToast(`Simulated workflow "${newWf.name}" (${newJobs.length} jobs)`);
    }
  };

  const handleDrainWorker = async (workerId) => {
    if (mode === 'live') {
      await fetch(apiUrl(`/api/v1/workers/${workerId}/drain`), { method: 'POST' });
      await fetchLive();
    } else {
      const nowIso = new Date().toISOString();
      setSandbox((prev) => ({
        ...prev,
        workers: prev.workers.map((w) => (w.workerId === workerId ? { ...w, status: 'DRAINING', updatedAt: nowIso } : w)),
        events: [
          { eventId: `ev-${Date.now()}`, eventType: 'WorkerDraining', aggregateType: 'WORKER', aggregateId: workerId, occurredAt: nowIso, payloadJson: '{}' },
          ...prev.events,
        ],
      }));
    }
    showToast(`Worker ${workerId} entered graceful draining`);
  };

  const handleReplayDlq = async (record) => {
    if (mode === 'live') {
      await fetch(apiUrl(`/api/v1/dlq/${record.id}/replay`), {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ actor: 'operator-ui' }),
      });
      await fetchLive();
    } else {
      const nowIso = new Date().toISOString();
      setSandbox((prev) => ({
        ...prev,
        dlq: prev.dlq.map((d) => (d.id === record.id ? { ...d, replayCount: d.replayCount + 1, replayedAt: nowIso, replayedBy: 'operator-ui' } : d)),
        jobs: prev.jobs.map((j) => (j.id === record.jobId ? { ...j, status: 'PENDING', attemptCount: 0, fencingToken: j.fencingToken + 1, updatedAt: nowIso } : j)),
        events: [
          { eventId: `ev-${Date.now()}`, eventType: 'DlqReplayed', aggregateType: 'JOB', aggregateId: record.jobId, fencingToken: null, occurredAt: nowIso, payloadJson: JSON.stringify({ dlqId: record.id }) },
          ...prev.events,
        ],
      }));
    }
    showToast(`Replayed DLQ record ${record.id} back to PENDING`);
  };

  const handleCancelJob = async (jobId) => {
    if (mode === 'live') {
      await fetch(apiUrl(`/api/v1/jobs/${jobId}/cancel?actor=operator-ui`), { method: 'POST' });
      await fetchLive();
    } else {
      const nowIso = new Date().toISOString();
      setSandbox((prev) => ({
        ...prev,
        jobs: prev.jobs.map((j) => (j.id === jobId ? { ...j, status: 'CANCELLED', assignedWorkerId: null, updatedAt: nowIso } : j)),
        events: [
          { eventId: `ev-${Date.now()}`, eventType: 'JobCancelled', aggregateType: 'JOB', aggregateId: jobId, occurredAt: nowIso, payloadJson: '{}' },
          ...prev.events,
        ],
      }));
    }
    setInspectedJobDetail(null);
    showToast(`Cancelled job ${jobId}`);
  };

  const filteredJobs = useMemo(() => {
    return activeData.jobs.filter((j) => {
      const statusOk = jobStatusFilter === 'ALL' || j.status === jobStatusFilter;
      const q = searchQuery.trim().toLowerCase();
      const queryOk = !q || j.jobKey.toLowerCase().includes(q) || j.jobType.toLowerCase().includes(q) || j.queueName.toLowerCase().includes(q) || j.id.toLowerCase().includes(q);
      return statusOk && queryOk;
    });
  }, [activeData.jobs, jobStatusFilter, searchQuery]);

  const ov = activeData.overview;
  const activeJobsCount = (ov.jobCounts?.RUNNING || 0) + (ov.jobCounts?.DISPATCHED || 0);
  const utilizationPct = ov.totalCapacity > 0 ? Math.min(100, Math.round((ov.activeCapacity / ov.totalCapacity) * 100)) : 0;

  return (
    <div className="app-shell">
      <aside className="sidebar" aria-label="Primary navigation">
        <div className="brand">
          <div className="brand-mark">FF</div>
          <div>
            <div className="brand-name">FlowForge</div>
            <div className="brand-sub">Workflow Control Plane</div>
          </div>
        </div>

        <div className="nav-section-label">Operations</div>
        <nav className="nav-list">
          {NAV_ITEMS.map((item) => {
            const count =
              item.id === 'dlq'
                ? ov.dlqCount
                : item.id === 'workers'
                  ? ov.totalWorkers
                  : item.id === 'workflows'
                    ? activeData.workflows.length
                    : item.id === 'jobs'
                      ? activeData.jobs.length
                      : null;
            return (
              <button
                key={item.id}
                type="button"
                className={`nav-item ${activeView === item.id ? 'active' : ''}`}
                onClick={() => setActiveView(item.id)}
              >
                <span>{item.label}</span>
                {count != null && (
                  <span className={`nav-badge ${item.id === 'dlq' && count > 0 ? 'danger' : ''}`}>
                    {count}
                  </span>
                )}
              </button>
            );
          })}
        </nav>

        <div className="sidebar-footer">
          <button
            type="button"
            className="conn-indicator"
            style={{ width: '100%', border: '1px solid rgba(255,255,255,0.08)', cursor: 'pointer' }}
            onClick={() => setShowConnectModal(true)}
            title="Configure live Control Plane URL"
          >
            <span className={`conn-dot ${mode === 'live' ? 'live' : 'sandbox'}`} />
            <span>{mode === 'live' ? 'Live Control Plane' : 'Interactive Sandbox'}</span>
          </button>
          <div style={{ padding: '0 4px', fontSize: '11px' }}>
            Kafka KRaft · PostgreSQL 16 · Redis 7
          </div>
        </div>
      </aside>

      <div className="main-area">
        <header className="topbar">
          <div className="topbar-title-group">
            <h1>{NAV_ITEMS.find((n) => n.id === activeView)?.label || 'Overview'}</h1>
          </div>
          <div className="topbar-actions">
            <button type="button" className="btn" onClick={() => setShowConnectModal(true)}>
              {mode === 'live' ? 'Connected' : 'Connect API'}
            </button>
            <button type="button" className="btn" onClick={() => (mode === 'live' ? fetchLive() : setSandbox((prev) => tickSandboxState(prev)))}>
              Refresh
            </button>
            <button type="button" className="btn btn-primary" onClick={() => setShowSubmitModal(true)}>
              + Submit Workflow
            </button>
          </div>
        </header>

        <main className="content">
          {activeView === 'overview' && (
            <>
              <section className="kpi-strip" aria-label="Cluster KPIs">
                <div className="kpi-cell">
                  <div className="kpi-label">Active Executions</div>
                  <div className="kpi-value">{activeJobsCount}</div>
                  <div className="kpi-meta">{ov.jobCounts?.PENDING || 0} pending · {ov.jobCounts?.RETRY_SCHEDULED || 0} retrying</div>
                </div>
                <div className="kpi-cell">
                  <div className="kpi-label">Healthy Workers</div>
                  <div className={`kpi-value ${ov.healthyWorkers > 0 ? 'ok' : 'danger'}`}>
                    {ov.healthyWorkers}/{ov.totalWorkers}
                  </div>
                  <div className="kpi-meta">{ov.suspectWorkers} suspect · {ov.deadWorkers} dead</div>
                </div>
                <div className="kpi-cell">
                  <div className="kpi-label">Fleet Capacity</div>
                  <div className="kpi-value">{utilizationPct}%</div>
                  <div className="kpi-meta">{ov.activeCapacity} / {ov.totalCapacity} slots utilized</div>
                </div>
                <div className="kpi-cell">
                  <div className="kpi-label">Pending Outbox</div>
                  <div className={`kpi-value ${ov.pendingOutboxCount > 20 ? 'warn' : ''}`}>{ov.pendingOutboxCount}</div>
                  <div className="kpi-meta">PostgreSQL → Kafka relay</div>
                </div>
                <div className="kpi-cell">
                  <div className="kpi-label">Dead-Letter Queue</div>
                  <div className={`kpi-value ${ov.dlqCount > 0 ? 'danger' : 'ok'}`}>{ov.dlqCount}</div>
                  <div className="kpi-meta">Quarantined for triage</div>
                </div>
              </section>

              <div className="grid-2">
                <section className="panel">
                  <div className="panel-header">
                    <div>
                      <h2>Job Lifecycle Distribution</h2>
                      <div className="panel-sub">Real-time state breakdown across active and terminal workflows</div>
                    </div>
                  </div>
                  <div className="panel-body">
                    <StatusDistributionBar jobCounts={ov.jobCounts} />
                  </div>
                </section>

                <section className="panel">
                  <div className="panel-header">
                    <div>
                      <h2>Live Event Stream</h2>
                      <div className="panel-sub">SSE lifecycle feed &amp; fencing token activity</div>
                    </div>
                  </div>
                  <div className="event-feed">
                    {activeData.events.slice(0, 12).map((ev) => (
                      <div key={ev.eventId} className="event-row">
                        <span className="event-time">{formatTime(ev.occurredAt)}</span>
                        <span className="event-summary">
                          <strong className="mono" style={{ fontSize: '11.5px' }}>{ev.eventType}</strong>{' '}
                          <span style={{ color: '#6b7280' }}>{ev.aggregateId}</span>
                        </span>
                        {ev.fencingToken != null ? (
                          <span className="badge badge-neutral mono">#{ev.fencingToken}</span>
                        ) : (
                          <span className="badge badge-neutral">{ev.aggregateType}</span>
                        )}
                      </div>
                    ))}
                  </div>
                </section>
              </div>

              <section className="panel">
                <div className="panel-header">
                  <div>
                    <h2>Priority Queue Policies &amp; Concurrency Gates</h2>
                    <div className="panel-sub">Redis Lua atomic limits guarding global and per-tenant execution bursts</div>
                  </div>
                </div>
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Queue Name</th>
                        <th>Default Priority</th>
                        <th>Global Cap</th>
                        <th>Per-Tenant Cap</th>
                        <th>Active Jobs</th>
                        <th>Saturation</th>
                      </tr>
                    </thead>
                    <tbody>
                      {(ov.queues || []).map((q) => {
                        const active = activeData.jobs.filter((j) => j.queueName === q.queueName && (j.status === 'RUNNING' || j.status === 'DISPATCHED')).length;
                        const pct = Math.min(100, Math.round((active / q.maxGlobalConcurrency) * 100));
                        return (
                          <tr key={q.queueName}>
                            <td className="mono" style={{ fontWeight: 600 }}>{q.queueName}</td>
                            <td><span className={`priority-tag priority-${q.defaultPriority}`}>{q.defaultPriority}</span></td>
                            <td className="mono">{q.maxGlobalConcurrency}</td>
                            <td className="mono">{q.maxPerTenantConcurrency}</td>
                            <td className="mono">{active}</td>
                            <td style={{ minWidth: '160px' }}>
                              <div style={{ display: 'flex', alignItems: 'center', gap: '10px' }}>
                                <div className="meter-track"><div className={`meter-fill ${pct > 80 ? 'danger' : pct > 55 ? 'warn' : 'ok'}`} style={{ width: `${pct}%` }} /></div>
                                <span className="mono" style={{ fontSize: '11px', width: '34px' }}>{pct}%</span>
                              </div>
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              </section>
            </>
          )}

          {activeView === 'workflows' && (
            <div className="grid-2" style={{ gridTemplateColumns: 'minmax(0, 0.95fr) minmax(0, 1.35fr)' }}>
              <section className="panel">
                <div className="panel-header">
                  <h2>Submitted Workflows</h2>
                  <span className="panel-sub">{activeData.workflows.length} total</span>
                </div>
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Name</th>
                        <th>Tenant</th>
                        <th>Status</th>
                        <th>Updated</th>
                      </tr>
                    </thead>
                    <tbody>
                      {activeData.workflows.map((wf) => (
                        <tr
                          key={wf.id}
                          className={`clickable ${currentWorkflowId === wf.id ? 'selected' : ''}`}
                          onClick={() => setSelectedWorkflowId(wf.id)}
                        >
                          <td>
                            <div style={{ fontWeight: 600 }}>{wf.name}</div>
                            <div className="mono" style={{ fontSize: '11px', color: '#6b7280' }}>v{wf.version} · {wf.id.slice(0, 8)}</div>
                          </td>
                          <td>{wf.tenantId}</td>
                          <td><span className={`badge ${statusBadgeClass(wf.status)}`}>{wf.status}</span></td>
                          <td className="mono" style={{ fontSize: '11.5px', color: '#6b7280' }}>{formatAge(wf.updatedAt)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </section>

              <section className="panel">
                <div className="panel-header">
                  <div>
                    <h2>{selectedWorkflowDetail?.workflow?.name || 'Workflow Topology'}</h2>
                    <div className="panel-sub">Click any job node to inspect attempts, fencing token, and audit transitions</div>
                  </div>
                  {selectedWorkflowDetail?.workflow && (
                    <span className={`badge ${statusBadgeClass(selectedWorkflowDetail.workflow.status)}`}>
                      {selectedWorkflowDetail.workflow.status}
                    </span>
                  )}
                </div>
                <div className="panel-body">
                  <DagViewer
                    jobs={selectedWorkflowDetail?.jobs || []}
                    edges={selectedWorkflowDetail?.edges || []}
                    onSelectJob={inspectJob}
                  />
                </div>
              </section>
            </div>
          )}

          {activeView === 'jobs' && (
            <section className="panel">
              <div className="panel-header" style={{ flexWrap: 'wrap' }}>
                <div className="toolbar">
                  {JOB_STATUS_FILTERS.map((status) => (
                    <button
                      key={status}
                      type="button"
                      className={`filter-pill ${jobStatusFilter === status ? 'active' : ''}`}
                      onClick={() => setJobStatusFilter(status)}
                    >
                      {status}
                    </button>
                  ))}
                </div>
                <input
                  className="input"
                  placeholder="Filter by key, type, queue…"
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                  style={{ minWidth: '220px' }}
                />
              </div>
              <div className="table-wrap">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>Job Key</th>
                      <th>Type</th>
                      <th>Priority</th>
                      <th>Queue</th>
                      <th>Status</th>
                      <th>Token</th>
                      <th>Attempts</th>
                      <th>Worker</th>
                      <th>Updated</th>
                    </tr>
                  </thead>
                  <tbody>
                    {filteredJobs.map((job) => (
                      <tr key={job.id} className="clickable" onClick={() => inspectJob(job)}>
                        <td>
                          <div style={{ fontWeight: 600 }}>{job.jobKey}</div>
                          <div className="mono" style={{ fontSize: '10.5px', color: '#6b7280' }}>{job.id.slice(0, 10)}</div>
                        </td>
                        <td className="mono">{job.jobType}</td>
                        <td><span className={`priority-tag priority-${job.priority}`}>{job.priority}</span></td>
                        <td className="mono">{job.queueName}</td>
                        <td><span className={`badge ${statusBadgeClass(job.status)}`}>{job.status}</span></td>
                        <td className="mono">#{job.fencingToken}</td>
                        <td className="mono">{job.attemptCount}/{job.maxAttempts}</td>
                        <td className="mono">{job.assignedWorkerId || '—'}</td>
                        <td className="mono" style={{ fontSize: '11.5px', color: '#6b7280' }}>{formatAge(job.updatedAt || job.enqueuedAt)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                {filteredJobs.length === 0 && <div className="empty-state">No jobs match the current filters.</div>}
              </div>
            </section>
          )}

          {activeView === 'workers' && (
            <section className="panel">
              <div className="panel-header">
                <div>
                  <h2>Registered Worker Fleet</h2>
                  <div className="panel-sub">Heartbeat-based liveness detection (suspect &gt; 15s, dead &amp; requeue &gt; 35s)</div>
                </div>
              </div>
              <div className="table-wrap">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>Worker ID</th>
                      <th>Endpoint</th>
                      <th>Status</th>
                      <th>Last Heartbeat</th>
                      <th>Concurrency Load</th>
                      <th>Queue Affinities</th>
                      <th>Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {activeData.workers.map((w) => {
                      const pct = w.maxConcurrency > 0 ? Math.min(100, Math.round((w.activeConcurrency / w.maxConcurrency) * 100)) : 0;
                      return (
                        <tr key={w.workerId}>
                          <td className="mono" style={{ fontWeight: 600 }}>{w.workerId}</td>
                          <td className="mono">{w.hostname}:{w.port}</td>
                          <td><span className={`badge ${statusBadgeClass(w.status)}`}>{w.status}</span></td>
                          <td className="mono">{formatAge(w.lastHeartbeatAt)}</td>
                          <td style={{ minWidth: '170px' }}>
                            <div style={{ display: 'flex', alignItems: 'center', gap: '10px' }}>
                              <div className="meter-track">
                                <div className={`meter-fill ${pct > 85 ? 'danger' : pct > 60 ? 'warn' : 'ok'}`} style={{ width: `${pct}%` }} />
                              </div>
                              <span className="mono" style={{ fontSize: '11.5px', whiteSpace: 'nowrap' }}>{w.activeConcurrency}/{w.maxConcurrency}</span>
                            </div>
                          </td>
                          <td>
                            <div style={{ display: 'flex', flexWrap: 'wrap', gap: '4px' }}>
                              {(w.queueAffinities || []).map((q) => (
                                <span key={q} className="badge badge-neutral mono">{q}</span>
                              ))}
                            </div>
                          </td>
                          <td>
                            {w.status === 'HEALTHY' || w.status === 'SUSPECT' ? (
                              <button type="button" className="btn btn-sm" onClick={() => handleDrainWorker(w.workerId)}>
                                Drain
                              </button>
                            ) : (
                              <span className="panel-sub">—</span>
                            )}
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            </section>
          )}

          {activeView === 'dlq' && (
            <section className="panel">
              <div className="panel-header">
                <div>
                  <h2>Dead-Letter Queue (DLQ)</h2>
                  <div className="panel-sub">Poison-pill and retry-exhausted jobs preserved for safe triage and one-click replay</div>
                </div>
              </div>
              <div className="table-wrap">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>Job ID</th>
                      <th>Type</th>
                      <th>Failure Class</th>
                      <th>Error Code</th>
                      <th>Attempts</th>
                      <th>Replays</th>
                      <th>Quarantined</th>
                      <th>Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {activeData.dlq.map((rec) => (
                      <tr key={rec.id}>
                        <td className="mono" style={{ fontWeight: 600 }}>{rec.jobId.slice(0, 12)}</td>
                        <td className="mono">{rec.jobType}</td>
                        <td><span className={`badge ${rec.failureClass === 'TERMINAL' ? 'badge-danger' : 'badge-warn'}`}>{rec.failureClass}</span></td>
                        <td>
                          <div className="mono" style={{ fontWeight: 600 }}>{rec.errorCode}</div>
                          <div style={{ fontSize: '11px', color: '#6b7280' }}>{rec.errorMessage}</div>
                        </td>
                        <td className="mono">{rec.totalAttempts}</td>
                        <td className="mono">{rec.replayCount}</td>
                        <td className="mono">{formatAge(rec.quarantinedAt)}</td>
                        <td>
                          <button type="button" className="btn btn-sm btn-primary" onClick={() => handleReplayDlq(rec)}>
                            {rec.replayedAt ? 'Replay Again' : 'Replay'}
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                {activeData.dlq.length === 0 && <div className="empty-state">Dead-letter queue is empty. Zero dropped jobs.</div>}
              </div>
            </section>
          )}
        </main>
      </div>

      {inspectedJobDetail && (
        <JobInspectorDrawer
          detail={inspectedJobDetail}
          statusBadgeClass={statusBadgeClass}
          onClose={() => setInspectedJobDetail(null)}
          onCancel={handleCancelJob}
        />
      )}

      {showSubmitModal && (
        <SubmitWorkflowDrawer
          onClose={() => setShowSubmitModal(false)}
          onSubmit={handleSubmitWorkflow}
        />
      )}

      {showConnectModal && (
        <ConnectApiModal
          currentUrl={apiBaseUrl}
          defaultEnvUrl={ENV_API_BASE}
          mode={mode}
          onClose={() => setShowConnectModal(false)}
          onConnect={handleConnectApi}
          onUseSandbox={handleUseSandbox}
        />
      )}

      {toast && (
        <div
          role="status"
          style={{
            position: 'fixed',
            bottom: '22px',
            right: '24px',
            background: '#111827',
            color: '#ffffff',
            padding: '10px 16px',
            borderRadius: '8px',
            fontSize: '12.5px',
            boxShadow: '0 8px 24px rgba(15,23,42,0.22)',
            zIndex: 80,
          }}
        >
          {toast}
        </div>
      )}
    </div>
  );
}
