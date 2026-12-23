function formatTime(iso) {
  if (!iso) return '—';
  return new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit' });
}

export default function JobInspectorDrawer({ detail, statusBadgeClass, onClose, onCancel }) {
  if (!detail?.job) return null;
  const { job, attempts = [], transitions = [] } = detail;
  const canCancel = !['SUCCEEDED', 'CANCELLED', 'DEAD_LETTERED'].includes(job.status);

  return (
    <div className="backdrop" onClick={onClose}>
      <aside className="drawer" onClick={(e) => e.stopPropagation()} aria-label="Job Inspector">
        <div className="drawer-header">
          <div>
            <div style={{ display: 'flex', alignItems: 'center', gap: '8px', marginBottom: '4px' }}>
              <span className={`badge ${statusBadgeClass(job.status)}`}>{job.status}</span>
              <span className={`priority-tag priority-${job.priority}`}>{job.priority}</span>
            </div>
            <h2 style={{ margin: 0, fontSize: '16px', fontWeight: 600 }}>{job.jobKey}</h2>
            <div className="mono" style={{ fontSize: '11.5px', color: '#6b7280', marginTop: '2px' }}>{job.id}</div>
          </div>
          <button type="button" className="btn btn-sm" onClick={onClose}>Close</button>
        </div>

        <div className="drawer-body">
          <div className="kv-grid">
            <div>
              <div className="kv-label">Job Type</div>
              <div className="kv-value mono">{job.jobType}</div>
            </div>
            <div>
              <div className="kv-label">Queue</div>
              <div className="kv-value mono">{job.queueName}</div>
            </div>
            <div>
              <div className="kv-label">Fencing Token</div>
              <div className="kv-value mono">#{job.fencingToken}</div>
            </div>
            <div>
              <div className="kv-label">Attempts</div>
              <div className="kv-value mono">{job.attemptCount} / {job.maxAttempts}</div>
            </div>
            <div>
              <div className="kv-label">Assigned Worker</div>
              <div className="kv-value mono">{job.assignedWorkerId || 'unassigned'}</div>
            </div>
            <div>
              <div className="kv-label">Tenant</div>
              <div className="kv-value">{job.tenantId}</div>
            </div>
          </div>

          {job.lastErrorMessage && (
            <div style={{ padding: '10px 12px', background: '#fef2f2', border: '1px solid #fecaca', borderRadius: '8px', fontSize: '12px', color: '#7f1d1d' }}>
              <div className="mono" style={{ fontWeight: 600 }}>{job.lastErrorCode || 'ERROR'}</div>
              <div style={{ marginTop: '2px' }}>{job.lastErrorMessage}</div>
            </div>
          )}

          <div>
            <div className="kv-label" style={{ marginBottom: '6px' }}>Payload JSON</div>
            <pre className="code-block">{job.payloadJson || '{}'}</pre>
          </div>

          {job.resultJson && (
            <div>
              <div className="kv-label" style={{ marginBottom: '6px' }}>Result JSON</div>
              <pre className="code-block">{job.resultJson}</pre>
            </div>
          )}

          <div>
            <div className="kv-label" style={{ marginBottom: '8px' }}>Execution Attempts ({attempts.length})</div>
            {attempts.length === 0 ? (
              <div className="panel-sub">No worker execution attempts recorded yet.</div>
            ) : (
              <div className="table-wrap" style={{ border: '1px solid var(--border-hairline)', borderRadius: '8px' }}>
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>#</th>
                      <th>Worker</th>
                      <th>Token</th>
                      <th>Outcome</th>
                      <th>Duration</th>
                    </tr>
                  </thead>
                  <tbody>
                    {attempts.map((att) => (
                      <tr key={att.id}>
                        <td className="mono">{att.attemptNumber}</td>
                        <td className="mono">{att.workerId}</td>
                        <td className="mono">#{att.fencingToken}</td>
                        <td>
                          <span className={`badge ${statusBadgeClass(att.outcome)}`}>{att.outcome}</span>
                        </td>
                        <td className="mono">{att.durationMs != null ? `${att.durationMs}ms` : '—'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>

          <div>
            <div className="kv-label" style={{ marginBottom: '10px' }}>State Transition Audit Log ({transitions.length})</div>
            {transitions.length === 0 ? (
              <div className="panel-sub">No transition records loaded.</div>
            ) : (
              <div className="timeline">
                {transitions.map((t) => (
                  <div key={t.id} className="timeline-item">
                    <div style={{ display: 'flex', justifyContent: 'space-between', gap: '8px' }}>
                      <strong className="mono" style={{ fontSize: '11.5px' }}>
                        {t.fromState ? `${t.fromState} → ${t.toState}` : `INIT → ${t.toState}`}
                      </strong>
                      <span className="event-time">{formatTime(t.occurredAt)}</span>
                    </div>
                    <div style={{ color: '#4b5563', marginTop: '2px' }}>{t.reason}</div>
                    <div className="mono" style={{ fontSize: '10.5px', color: '#6b7280' }}>actor: {t.actor}</div>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>

        <div className="drawer-footer">
          {canCancel && (
            <button type="button" className="btn btn-danger" onClick={() => onCancel(job.id)}>
              Cancel Job
            </button>
          )}
          <button type="button" className="btn" onClick={onClose}>Done</button>
        </div>
      </aside>
    </div>
  );
}
