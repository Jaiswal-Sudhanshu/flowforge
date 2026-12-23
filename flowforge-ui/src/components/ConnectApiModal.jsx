import { useState } from 'react';

export default function ConnectApiModal({
  currentUrl,
  defaultEnvUrl,
  mode,
  onClose,
  onConnect,
  onUseSandbox,
}) {
  const [url, setUrl] = useState(currentUrl || defaultEnvUrl || '');
  const [error, setError] = useState('');
  const [testing, setTesting] = useState(false);

  const handleConnect = async (e) => {
    e.preventDefault();
    setError('');
    const normalized = url.trim().replace(/\/+$/, '');
    if (!normalized) {
      setError('Enter your Control Plane base URL (for example https://api.example.com).');
      return;
    }
    try {
      const parsed = new URL(normalized);
      if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
        throw new Error('URL must start with http:// or https://');
      }
    } catch (err) {
      setError(err.message || 'Invalid URL');
      return;
    }

    setTesting(true);
    try {
      const ok = await onConnect(normalized);
      if (!ok) {
        setError(`Could not reach ${normalized}/api/v1/cluster/overview. Check CORS and server health.`);
        return;
      }
      onClose();
    } finally {
      setTesting(false);
    }
  };

  return (
    <div className="backdrop" onClick={onClose}>
      <form className="drawer" style={{ width: 'min(460px, 100vw)' }} onClick={(e) => e.stopPropagation()} onSubmit={handleConnect}>
        <div className="drawer-header">
          <div>
            <h2 style={{ margin: 0, fontSize: '16px', fontWeight: 600 }}>Control Plane Connection</h2>
            <div className="panel-sub" style={{ marginTop: '3px' }}>
              Connect to a running FlowForge Control Plane or continue in the interactive sandbox.
            </div>
          </div>
          <button type="button" className="btn btn-sm" onClick={onClose}>Close</button>
        </div>

        <div className="drawer-body">
          <div style={{ display: 'flex', alignItems: 'center', gap: '8px', padding: '10px 12px', borderRadius: '8px', background: '#f8fafc', border: '1px solid var(--border-hairline)', fontSize: '12.5px' }}>
            <span className={`conn-dot ${mode === 'live' ? 'live' : 'sandbox'}`} />
            <span>
              Currently using <strong>{mode === 'live' ? 'Live Control Plane' : 'Interactive Sandbox'}</strong>
            </span>
          </div>

          <div>
            <label className="kv-label" htmlFor="api-base-url-input" style={{ display: 'block', marginBottom: '6px' }}>
              Control Plane URL
            </label>
            <input
              id="api-base-url-input"
              className="input mono"
              style={{ width: '100%' }}
              placeholder="https://flowforge-api.yourdomain.com"
              value={url}
              onChange={(e) => setUrl(e.target.value)}
            />
            <div className="panel-sub" style={{ marginTop: '6px' }}>
              Saved locally in your browser. Ensure your backend allows CORS from <code className="mono">{window.location.origin}</code>.
            </div>
          </div>

          {error && (
            <div style={{ padding: '10px 12px', background: '#fef2f2', border: '1px solid #fecaca', borderRadius: '8px', color: '#7f1d1d', fontSize: '12px' }}>
              {error}
            </div>
          )}
        </div>

        <div className="drawer-footer" style={{ justifyContent: 'space-between' }}>
          <button
            type="button"
            className="btn"
            onClick={() => {
              onUseSandbox();
              onClose();
            }}
          >
            Use Sandbox
          </button>
          <div style={{ display: 'flex', gap: '8px' }}>
            <button type="button" className="btn" onClick={onClose}>Cancel</button>
            <button type="submit" className="btn btn-primary" disabled={testing}>
              {testing ? 'Connecting…' : 'Connect'}
            </button>
          </div>
        </div>
      </form>
    </div>
  );
}
