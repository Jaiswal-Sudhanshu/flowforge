const BAR_SEGMENTS = [
  { key: 'SUCCEEDED', label: 'Succeeded', color: '#0d7a5f' },
  { key: 'RUNNING', label: 'Running', color: '#1d4ed8' },
  { key: 'DISPATCHED', label: 'Dispatched', color: '#60a5fa' },
  { key: 'PENDING', label: 'Pending', color: '#94a3b8' },
  { key: 'BLOCKED', label: 'Blocked', color: '#cbd5e1' },
  { key: 'RETRY_SCHEDULED', label: 'Retry Backoff', color: '#d97706' },
  { key: 'DEAD_LETTERED', label: 'Dead-Lettered', color: '#b91c1c' },
  { key: 'CANCELLED', label: 'Cancelled', color: '#64748b' },
];

export default function StatusDistributionBar({ jobCounts }) {
  const total = BAR_SEGMENTS.reduce((sum, seg) => sum + (jobCounts?.[seg.key] || 0), 0);

  if (total === 0) {
    return <div className="panel-sub">No jobs recorded yet.</div>;
  }

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}>
      <div
        style={{
          display: 'flex',
          width: '100%',
          height: '18px',
          borderRadius: '6px',
          overflow: 'hidden',
          background: '#f1f5f9',
        }}
        role="img"
        aria-label="Job status distribution"
      >
        {BAR_SEGMENTS.map((seg) => {
          const count = jobCounts?.[seg.key] || 0;
          if (count === 0) return null;
          const pct = (count / total) * 100;
          return (
            <div
              key={seg.key}
              title={`${seg.label}: ${count} (${pct.toFixed(1)}%)`}
              style={{
                width: `${pct}%`,
                background: seg.color,
                transition: 'width 240ms ease',
              }}
            />
          );
        })}
      </div>

      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fill, minmax(145px, 1fr))',
          gap: '8px 14px',
        }}
      >
        {BAR_SEGMENTS.map((seg) => {
          const count = jobCounts?.[seg.key] || 0;
          return (
            <div key={seg.key} style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', fontSize: '12px' }}>
              <span style={{ display: 'flex', alignItems: 'center', gap: '7px', color: '#4b5563' }}>
                <span style={{ width: '9px', height: '9px', borderRadius: '2px', background: seg.color, display: 'inline-block' }} />
                {seg.label}
              </span>
              <span className="mono" style={{ fontWeight: 600, color: '#111827' }}>{count}</span>
            </div>
          );
        })}
      </div>
    </div>
  );
}
