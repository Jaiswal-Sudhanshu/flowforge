import { useState } from 'react';
import { WORKFLOW_PRESETS } from '../data/sandbox.js';

export default function SubmitWorkflowDrawer({ onClose, onSubmit }) {
  const [selectedPreset, setSelectedPreset] = useState(WORKFLOW_PRESETS[0].id);
  const [jsonText, setJsonText] = useState(() => JSON.stringify(WORKFLOW_PRESETS[0].payload, null, 2));
  const [idempotencyKey, setIdempotencyKey] = useState('');
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const applyPreset = (preset) => {
    setSelectedPreset(preset.id);
    setJsonText(JSON.stringify(preset.payload, null, 2));
    setError('');
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');
    let parsed;
    try {
      parsed = JSON.parse(jsonText);
    } catch (err) {
      setError(`Invalid JSON: ${err.message}`);
      return;
    }
    if (!parsed.tenantId || !parsed.name || !Array.isArray(parsed.jobs) || parsed.jobs.length === 0) {
      setError('Workflow requires tenantId, name, and at least one job.');
      return;
    }
    setSubmitting(true);
    try {
      await onSubmit(parsed, idempotencyKey.trim() || undefined);
      onClose();
    } catch (err) {
      setError(err.message || 'Submission failed');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="backdrop" onClick={onClose}>
      <form className="drawer" onClick={(e) => e.stopPropagation()} onSubmit={handleSubmit}>
        <div className="drawer-header">
          <div>
            <h2 style={{ margin: 0, fontSize: '16px', fontWeight: 600 }}>Submit Workflow DAG</h2>
            <div className="panel-sub" style={{ marginTop: '3px' }}>
              Validated with Kahn’s topological cycle check before atomic outbox persistence.
            </div>
          </div>
          <button type="button" className="btn btn-sm" onClick={onClose}>Close</button>
        </div>

        <div className="drawer-body">
          <div>
            <div className="kv-label" style={{ marginBottom: '8px' }}>Templates</div>
            <div className="toolbar">
              {WORKFLOW_PRESETS.map((preset) => (
                <button
                  key={preset.id}
                  type="button"
                  className={`filter-pill ${selectedPreset === preset.id ? 'active' : ''}`}
                  onClick={() => applyPreset(preset)}
                >
                  {preset.label}
                </button>
              ))}
            </div>
          </div>

          <div>
            <label className="kv-label" htmlFor="idempotency-key-input" style={{ display: 'block', marginBottom: '6px' }}>
              Idempotency-Key (optional)
            </label>
            <input
              id="idempotency-key-input"
              className="input mono"
              style={{ width: '100%' }}
              placeholder="e.g. req-2026-12-23-0042"
              value={idempotencyKey}
              onChange={(e) => setIdempotencyKey(e.target.value)}
            />
          </div>

          <div>
            <label className="kv-label" htmlFor="workflow-json-input" style={{ display: 'block', marginBottom: '6px' }}>
              DAG Definition (JSON)
            </label>
            <textarea
              id="workflow-json-input"
              className="textarea"
              rows={18}
              value={jsonText}
              onChange={(e) => setJsonText(e.target.value)}
            />
          </div>

          {error && (
            <div style={{ padding: '10px 12px', background: '#fef2f2', border: '1px solid #fecaca', borderRadius: '8px', color: '#7f1d1d', fontSize: '12px' }}>
              {error}
            </div>
          )}
        </div>

        <div className="drawer-footer">
          <button type="button" className="btn" onClick={onClose}>Cancel</button>
          <button type="submit" className="btn btn-primary" disabled={submitting}>
            {submitting ? 'Submitting…' : 'Submit Workflow'}
          </button>
        </div>
      </form>
    </div>
  );
}
