const NODE_COLORS = {
  SUCCEEDED: { fill: '#ecfdf5', stroke: '#0d7a5f', text: '#065f46' },
  RUNNING: { fill: '#eff6ff', stroke: '#1d4ed8', text: '#1e3a8a' },
  DISPATCHED: { fill: '#eff6ff', stroke: '#3b82f6', text: '#1e40af' },
  RETRY_SCHEDULED: { fill: '#fffbeb', stroke: '#b45309', text: '#78350f' },
  DEAD_LETTERED: { fill: '#fef2f2', stroke: '#b91c1c', text: '#7f1d1d' },
  CANCELLED: { fill: '#f1f5f9', stroke: '#64748b', text: '#334155' },
  PENDING: { fill: '#f8fafc', stroke: '#94a3b8', text: '#334155' },
  BLOCKED: { fill: '#f8fafc', stroke: '#cbd5e1', text: '#64748b' },
};

function computeLayers(jobs, edges) {
  const byId = new Map(jobs.map((j) => [j.id, j]));
  const depsMap = new Map(jobs.map((j) => [j.id, []]));
  for (const edge of edges || []) {
    if (byId.has(edge.jobId) && byId.has(edge.dependsOnJobId)) {
      depsMap.get(edge.jobId).push(edge.dependsOnJobId);
    }
  }

  const depthCache = new Map();
  const visiting = new Set();
  function depthOf(id) {
    if (depthCache.has(id)) return depthCache.get(id);
    if (visiting.has(id)) return 0;
    visiting.add(id);
    const deps = depsMap.get(id) || [];
    const d = deps.length === 0 ? 0 : Math.max(...deps.map(depthOf)) + 1;
    visiting.delete(id);
    depthCache.set(id, d);
    return d;
  }

  const layers = [];
  for (const job of jobs) {
    const d = depthOf(job.id);
    if (!layers[d]) layers[d] = [];
    layers[d].push(job);
  }
  return layers.filter(Boolean);
}

export default function DagViewer({ jobs, edges, onSelectJob }) {
  if (!jobs || jobs.length === 0) {
    return <div className="empty-state">No jobs in this workflow.</div>;
  }

  const layers = computeLayers(jobs, edges);
  const nodeW = 196;
  const nodeH = 74;
  const gapX = 76;
  const gapY = 26;
  const padX = 28;
  const padY = 24;

  const maxRows = Math.max(...layers.map((l) => l.length));
  const svgW = Math.max(620, padX * 2 + layers.length * nodeW + Math.max(0, layers.length - 1) * gapX);
  const svgH = Math.max(150, padY * 2 + maxRows * nodeH + Math.max(0, maxRows - 1) * gapY);

  const positions = new Map();
  layers.forEach((layer, col) => {
    const totalColH = layer.length * nodeH + (layer.length - 1) * gapY;
    const startY = (svgH - totalColH) / 2;
    layer.forEach((job, row) => {
      positions.set(job.id, {
        x: padX + col * (nodeW + gapX),
        y: startY + row * (nodeH + gapY),
      });
    });
  });

  return (
    <div className="dag-canvas">
      <svg width={svgW} height={svgH} viewBox={`0 0 ${svgW} ${svgH}`} role="img" aria-label="Workflow DAG topology">
        <defs>
          <marker id="dag-arrow" markerWidth="8" markerHeight="8" refX="7" refY="4" orient="auto">
            <path d="M0,1 L7,4 L0,7 Z" fill="#94a3b8" />
          </marker>
        </defs>

        {(edges || []).map((edge, idx) => {
          const from = positions.get(edge.dependsOnJobId);
          const to = positions.get(edge.jobId);
          if (!from || !to) return null;
          const x1 = from.x + nodeW;
          const y1 = from.y + nodeH / 2;
          const x2 = to.x;
          const y2 = to.y + nodeH / 2;
          const cx = (x1 + x2) / 2;
          return (
            <path
              key={`${edge.dependsOnJobId}-${edge.jobId}-${idx}`}
              d={`M ${x1} ${y1} C ${cx} ${y1}, ${cx} ${y2}, ${x2 - 2} ${y2}`}
              fill="none"
              stroke="#94a3b8"
              strokeWidth="1.6"
              markerEnd="url(#dag-arrow)"
            />
          );
        })}

        {jobs.map((job) => {
          const pos = positions.get(job.id);
          if (!pos) return null;
          const palette = NODE_COLORS[job.status] || NODE_COLORS.PENDING;
          return (
            <g
              key={job.id}
              transform={`translate(${pos.x}, ${pos.y})`}
              onClick={() => onSelectJob?.(job)}
              style={{ cursor: 'pointer' }}
            >
              <rect
                width={nodeW}
                height={nodeH}
                rx="8"
                fill={palette.fill}
                stroke={palette.stroke}
                strokeWidth="1.4"
              />
              <text x="12" y="23" fontSize="12.5" fontWeight="600" fill="#111827" fontFamily="Inter, sans-serif">
                {job.jobKey.length > 21 ? `${job.jobKey.slice(0, 20)}…` : job.jobKey}
              </text>
              <text x="12" y="41" fontSize="10.5" fill="#4b5563" fontFamily="JetBrains Mono, monospace">
                {job.jobType}
              </text>
              <text x="12" y="60" fontSize="10" fontWeight="600" fill={palette.text} fontFamily="JetBrains Mono, monospace">
                {job.status}
              </text>
              <text x={nodeW - 12} y="60" fontSize="10" fill="#6b7280" textAnchor="end" fontFamily="JetBrains Mono, monospace">
                #{job.fencingToken} · {job.attemptCount}/{job.maxAttempts}
              </text>
            </g>
          );
        })}
      </svg>
    </div>
  );
}
