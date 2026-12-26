import { useEffect, useMemo, useRef, useState } from 'react';
import {
  Connection, ConnectionType, CopilotAnswer, Env, OverviewStat, QueryResult, Resource,
  TYPE_META, demoConnections, demoQueryResult, demoStats, initialQuery, suggestedPrompts,
} from './demo';
import {
  AiConfig, AiProvider, NewConnectionInput, askCopilot, createConnection, defaultAiConfig,
  getAiConfig, getOverview, listConnections, runQuery, saveAiConfig, testConnection,
} from './api';

const PROVIDER_LABELS: Record<AiProvider, string> = {
  ollama: 'Ollama (local)',
  openai: 'OpenAI',
  'openai-compatible': 'OpenAI-compatible',
  anthropic: 'Anthropic',
  'rule-based': 'Rule-based (no LLM)',
};

const PROVIDER_PRESETS: Record<AiProvider, { model: string; baseUrl: string; baseHint: string }> = {
  ollama: { model: 'llama3.1', baseUrl: 'http://localhost:11434', baseHint: 'Local Ollama server. Nothing leaves this machine.' },
  openai: { model: 'gpt-4o-mini', baseUrl: 'https://api.openai.com/v1', baseHint: 'OpenAI API endpoint.' },
  'openai-compatible': { model: '', baseUrl: '', baseHint: 'Any OpenAI-compatible endpoint, e.g. vLLM, LM Studio, Azure OpenAI, Groq.' },
  anthropic: { model: 'claude-3-5-sonnet-latest', baseUrl: 'https://api.anthropic.com', baseHint: 'Anthropic API endpoint.' },
  'rule-based': { model: 'rules-v1', baseUrl: '', baseHint: 'Deterministic rules only — no LLM calls, no API key needed.' },
};

const WRITE_RE = /\b(insert|update|delete|drop|alter|truncate|create|grant|revoke|merge|replace|copy|vacuum|reindex)\b/i;
const TYPE_ORDER: ConnectionType[] = ['postgres', 'rabbitmq', 'jenkins', 'aws', 'mongodb'];
const ENVS: Env[] = ['DEV', 'STAGING', 'PROD'];

interface ChatMessage {
  role: 'user' | 'assistant';
  text?: string;
  answer?: CopilotAnswer;
}

const emptyForm = (type: ConnectionType = 'postgres'): NewConnectionInput => ({
  name: '', type, environment: 'DEV', host: '', port: TYPE_META[type].defaultPort,
  database: '', username: '', password: '', region: 'ap-south-1',
  endpointUrl: '', project: '', readOnly: true,
});

function EnvBadge({ env }: { env: Env }) {
  return <span className={`badge env-${env.toLowerCase()}`}>{env}</span>;
}

function HealthDot({ health }: { health: Connection['health'] }) {
  return <span className={`dot dot-${health}`} title={health} aria-label={health} />;
}

export default function App() {
  const [connections, setConnections] = useState<Connection[]>(demoConnections);
  const [stats, setStats] = useState<OverviewStat[]>(demoStats);
  const [selectedId, setSelectedId] = useState(demoConnections[0].id);
  const [expanded, setExpanded] = useState<string[]>([demoConnections[0].id, 'rabbit-prod', 'aws-prod']);
  const [activeResource, setActiveResource] = useState<string>('public.orders');
  const [query, setQuery] = useState(initialQuery);
  const [result, setResult] = useState<QueryResult | null>(() => demoQueryResult(initialQuery));
  const [running, setRunning] = useState(false);
  const [demoMode, setDemoMode] = useState(true);
  const [wizardOpen, setWizardOpen] = useState(false);
  const [aiConfig, setAiConfig] = useState<AiConfig>(defaultAiConfig);
  const [aiSettingsOpen, setAiSettingsOpen] = useState(false);
  const [writeKeyword, setWriteKeyword] = useState<string | null>(null);
  const [prodConfirmText, setProdConfirmText] = useState('');
  const [messages, setMessages] = useState<ChatMessage[]>([
    { role: 'assistant', text: 'I can inspect your databases, queues, builds and pods (read-only) and explain what is wrong. Ask me something, or pick a suggestion below.' },
  ]);
  const [chatInput, setChatInput] = useState('');
  const [asking, setAsking] = useState(false);
  const gutterRef = useRef<HTMLDivElement>(null);
  const chatEndRef = useRef<HTMLDivElement>(null);

  const selected = connections.find((c) => c.id === selectedId) ?? connections[0];

  useEffect(() => {
    let cancelled = false;
    Promise.all([listConnections(), getOverview(), getAiConfig()]).then(([conns, overview, ai]) => {
      if (cancelled) return;
      setConnections(conns.data);
      setStats(overview.data);
      setAiConfig(ai.data);
      setDemoMode(conns.demo || overview.demo || ai.demo);
      setSelectedId((prev) => (conns.data.some((c) => c.id === prev) ? prev : conns.data[0]?.id ?? prev));
    });
    return () => { cancelled = true; };
  }, []);

  useEffect(() => { chatEndRef.current?.scrollIntoView({ behavior: 'smooth' }); }, [messages, asking]);

  // Explorer grouping: project first, then connection type within the project.
  const grouped = useMemo(() => {
    const byProject = new Map<string, Map<ConnectionType, Connection[]>>();
    for (const conn of connections) {
      const project = conn.project?.trim() || 'Ungrouped';
      if (!byProject.has(project)) byProject.set(project, new Map());
      const byType = byProject.get(project)!;
      if (!byType.has(conn.type)) byType.set(conn.type, []);
      byType.get(conn.type)!.push(conn);
    }
    return [...byProject.entries()].map(([project, byType]) => ({
      project,
      groups: TYPE_ORDER.filter((t) => byType.has(t)).map((t) => ({ type: t, items: byType.get(t)! })),
    }));
  }, [connections]);

  const toggleExpanded = (id: string) =>
    setExpanded((prev) => (prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id]));

  const selectConnection = (conn: Connection) => {
    setSelectedId(conn.id);
    setExpanded((prev) => (prev.includes(conn.id) ? prev : [...prev, conn.id]));
  };

  const selectResource = (conn: Connection, resource: Resource) => {
    selectConnection(conn);
    setActiveResource(resource.name);
    if (resource.query) setQuery(resource.query);
  };

  const executeQuery = async () => {
    setRunning(true);
    try {
      const res = await runQuery(selected.id, query);
      setResult(res.data);
      if (res.demo) setDemoMode(true);
    } finally {
      setRunning(false);
    }
  };

  const handleRun = () => {
    const match = query.match(WRITE_RE);
    if (match) {
      setProdConfirmText('');
      setWriteKeyword(match[1].toUpperCase());
      return;
    }
    void executeQuery();
  };

  const confirmWrite = () => {
    setWriteKeyword(null);
    void executeQuery();
  };

  const ask = async (raw?: string) => {
    const question = (raw ?? chatInput).trim();
    if (!question || asking) return;
    setChatInput('');
    setMessages((m) => [...m, { role: 'user', text: question }]);
    setAsking(true);
    try {
      const res = await askCopilot(question, selected.id);
      if (res.demo) setDemoMode(true);
      setMessages((m) => [...m, { role: 'assistant', answer: res.data }]);
    } finally {
      setAsking(false);
    }
  };

  const onConnectionSaved = (conn: Connection, demo: boolean) => {
    setConnections((prev) => [...prev, conn]);
    selectConnection(conn);
    setWizardOpen(false);
    if (demo) setDemoMode(true);
  };

  const lineCount = query.split('\n').length;
  const writeBlocked = !!selected?.readOnly;
  const prodWriteNeedsText = selected?.environment === 'PROD' && !writeBlocked;

  return (
    <div className="app">
      {/* ---------- Top bar ---------- */}
      <header className="topbar">
        <div className="brand">
          <span className="logo" aria-hidden="true">◎</span>
          <span className="brand-name">DoctorOps</span>
          <span className="brand-tag">ops workbench</span>
          <span className="badge badge-version">v0.1</span>
        </div>
        <div className="topbar-actions">
          {selected && (
            <span className="topbar-context">
              <span className="muted">{selected.name}</span>
              <EnvBadge env={selected.environment} />
            </span>
          )}
          {demoMode && <span className="badge badge-demo" title="Backend unreachable — showing seeded demo data">DEMO DATA</span>}
          <button className="btn" onClick={() => setAiSettingsOpen(true)} title="AI provider, model and guardrails">⚙ AI Settings</button>
          <button className="btn btn-primary" onClick={() => setWizardOpen(true)}>+ Add Connection</button>
        </div>
      </header>

      <div className="workbench">
        {/* ---------- Left: explorer ---------- */}
        <aside className="sidebar" aria-label="Connection explorer">
          <div className="panel-title">Explorer</div>
          <div className="explorer">
            {grouped.map(({ project, groups }) => (
              <section key={project} className="project-group">
                <div className="project-name" title={project}>{project}</div>
                {groups.map(({ type, items }) => (
                  <div key={type} className="type-group">
                    <div className="type-name">{TYPE_META[type].group}</div>
                    {items.map((conn) => (
                      <div key={conn.id} className="conn">
                        <button
                          className={`conn-row ${conn.id === selected?.id ? 'active' : ''}`}
                          onClick={() => { selectConnection(conn); toggleExpanded(conn.id); }}
                        >
                          <span className="chevron">{expanded.includes(conn.id) ? '▾' : '▸'}</span>
                          <span className="conn-icon" aria-hidden="true">{TYPE_META[conn.type].icon}</span>
                          <span className="conn-main">
                            <span className="conn-label">{conn.name}</span>
                            <span className="conn-host">{conn.host}</span>
                          </span>
                          <HealthDot health={conn.health} />
                          <EnvBadge env={conn.environment} />
                        </button>
                        {expanded.includes(conn.id) && (
                          <div className="resources">
                            {conn.resources.length === 0 && <div className="resource-empty">No resources discovered yet</div>}
                            {conn.resources.map((r) => (
                              <button
                                key={r.id}
                                className={`resource-row ${activeResource === r.name && conn.id === selected?.id ? 'active' : ''}`}
                                onClick={() => selectResource(conn, r)}
                                title={r.detail}
                              >
                                <HealthDot health={r.health} />
                                <span className="resource-main">
                                  <span className="resource-name">{r.name}</span>
                                  <span className="resource-detail">{r.kind} · {r.detail}</span>
                                </span>
                              </button>
                            ))}
                          </div>
                        )}
                      </div>
                    ))}
                  </div>
                ))}
              </section>
            ))}
          </div>
          <div className="sidebar-foot">Read-only by default. Writes always ask first.</div>
        </aside>

        {/* ---------- Center: overview + editor + results ---------- */}
        <main className="center">
          <section className="stats" aria-label="Overview">
            {stats.map((s) => (
              <article key={s.id} className={`stat-card tone-${s.tone}`}>
                <div className="stat-label">{s.label}</div>
                <div className="stat-value">{s.value}</div>
                <div className="stat-delta">{s.delta}</div>
                <div className="stat-hint">{s.hint}</div>
              </article>
            ))}
          </section>

          <section className="editor-card">
            <div className="editor-toolbar">
              <div className="editor-context">
                <span className="editor-title">Query</span>
                <span className="muted">{selected?.name} · {activeResource}</span>
                {selected && <EnvBadge env={selected.environment} />}
                {selected?.readOnly
                  ? <span className="badge badge-readonly">READ-ONLY</span>
                  : <span className="badge badge-write">WRITES ENABLED</span>}
              </div>
              <div className="editor-actions">
                <span className="kbd-hint">Ctrl+Enter to run</span>
                <button className="btn btn-ghost" onClick={() => setQuery('')}>Clear</button>
                <button className="btn btn-run" onClick={handleRun} disabled={running || !query.trim()}>
                  {running ? 'Running…' : '▶ Run'}
                </button>
              </div>
            </div>
            <div className="editor-wrap">
              <div className="gutter" ref={gutterRef} aria-hidden="true">
                {Array.from({ length: lineCount }, (_, i) => <div key={i}>{i + 1}</div>)}
              </div>
              <textarea
                className="editor"
                value={query}
                spellCheck={false}
                aria-label="SQL / query editor"
                placeholder="-- Write a read-only query…"
                onChange={(e) => setQuery(e.target.value)}
                onScroll={(e) => { if (gutterRef.current) gutterRef.current.scrollTop = e.currentTarget.scrollTop; }}
                onKeyDown={(e) => {
                  if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') { e.preventDefault(); handleRun(); }
                  if (e.key === 'Tab') {
                    e.preventDefault();
                    const el = e.currentTarget;
                    const { selectionStart: s, selectionEnd: end } = el;
                    setQuery(query.slice(0, s) + '  ' + query.slice(end));
                    requestAnimationFrame(() => { el.selectionStart = el.selectionEnd = s + 2; });
                  }
                }}
              />
            </div>
          </section>

          <section className="results-card" aria-label="Query results">
            <div className="results-toolbar">
              <span className="editor-title">Results</span>
              {result && (
                <span className="muted">
                  {result.rowCount} row{result.rowCount === 1 ? '' : 's'} · {result.durationMs} ms
                  {result.message ? ` · ${result.message}` : ''}
                </span>
              )}
            </div>
            {result ? (
              <div className="table-wrap">
                <table className="grid">
                  <thead>
                    <tr>{result.columns.map((c) => <th key={c}>{c}</th>)}</tr>
                  </thead>
                  <tbody>
                    {result.rows.map((row, i) => (
                      <tr key={i}>
                        {row.map((cell, j) => (
                          <td key={j} className={typeof cell === 'number' ? 'num' : ''}>
                            {cell === null ? <span className="null">NULL</span> : String(cell)}
                          </td>
                        ))}
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : (
              <div className="empty">Run a query to see results here.</div>
            )}
          </section>
        </main>

        {/* ---------- Right: AI copilot ---------- */}
        <aside className="copilot" aria-label="AI copilot">
          <div className="copilot-head">
            <div>
              <div className="copilot-title">✦ AI Copilot</div>
              <div className="muted small">Root-cause analysis across your stack</div>
              <button
                className="chip chip-ai" onClick={() => setAiSettingsOpen(true)}
                title="Current AI provider / model — click to change"
              >
                {PROVIDER_LABELS[aiConfig.provider]}{aiConfig.model ? ` · ${aiConfig.model}` : ''}
              </button>
            </div>
            <span className={`badge ${demoMode ? 'badge-demo' : 'badge-live'}`}>{demoMode ? 'DEMO' : 'LIVE'}</span>
          </div>

          <div className="chat">
            {messages.map((m, i) => (
              <div key={i} className={`msg msg-${m.role}`}>
                {m.text && <p>{m.text}</p>}
                {m.answer && <AnswerView answer={m.answer} />}
              </div>
            ))}
            {asking && <div className="msg msg-assistant thinking">Inspecting your stack…</div>}
            <div ref={chatEndRef} />
          </div>

          <div className="suggestions">
            {suggestedPrompts.map((p) => (
              <button key={p} className="chip chip-prompt" onClick={() => void ask(p)} disabled={asking}>{p}</button>
            ))}
          </div>

          <div className="chat-input-row">
            <input
              className="chat-input"
              value={chatInput}
              placeholder="Ask about prod… e.g. why is the queue backing up?"
              aria-label="Ask the copilot"
              onChange={(e) => setChatInput(e.target.value)}
              onKeyDown={(e) => { if (e.key === 'Enter') void ask(); }}
            />
            <button className="btn btn-primary" onClick={() => void ask()} disabled={asking || !chatInput.trim()}>Ask</button>
          </div>
        </aside>
      </div>

      {wizardOpen && (
        <ConnectionWizard onClose={() => setWizardOpen(false)} onSaved={onConnectionSaved} />
      )}

      {aiSettingsOpen && (
        <AiSettingsModal
          initial={aiConfig}
          onClose={() => setAiSettingsOpen(false)}
          onSaved={(config, demo) => { setAiConfig(config); if (demo) setDemoMode(true); }}
        />
      )}

      {writeKeyword && selected && (
        <div className="overlay" role="dialog" aria-modal="true" aria-label="Confirm write query">
          <div className="modal modal-small">
            <h2>⚠ Write query detected</h2>
            <p>
              This query contains <code>{writeKeyword}</code> and targets{' '}
              <strong>{selected.name}</strong> <EnvBadge env={selected.environment} />.
            </p>
            {writeBlocked ? (
              <p className="warn-box">
                This connection is <strong>read-only</strong>, so the query will not run.
                Edit the connection and turn off read-only if you really need writes.
              </p>
            ) : selected.environment === 'PROD' ? (
              <>
                <p className="warn-box">You are about to write to <strong>production</strong>. Type <code>PROD</code> to confirm.</p>
                <input
                  className="input" value={prodConfirmText} placeholder="PROD" aria-label="Type PROD to confirm"
                  onChange={(e) => setProdConfirmText(e.target.value)}
                />
              </>
            ) : (
              <p className="warn-box">Writes are enabled on this connection. Make sure this is intentional.</p>
            )}
            <div className="modal-actions">
              <button className="btn btn-ghost" onClick={() => setWriteKeyword(null)}>Cancel</button>
              <button
                className="btn btn-danger"
                disabled={writeBlocked || (prodWriteNeedsText && prodConfirmText !== 'PROD')}
                onClick={confirmWrite}
              >
                {writeBlocked ? 'Blocked — read-only' : 'Run write query'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

function AnswerView({ answer }: { answer: CopilotAnswer }) {
  return (
    <div className="answer">
      {answer.summary && <p className="answer-summary">{answer.summary}</p>}
      {answer.rootCause && (
        <div className="answer-section">
          <h4>Root cause</h4>
          <p>{answer.rootCause}</p>
        </div>
      )}
      {answer.evidence.length > 0 && (
        <div className="answer-section">
          <h4>Evidence</h4>
          <ul>{answer.evidence.map((e) => <li key={e}>{e}</li>)}</ul>
        </div>
      )}
      {answer.nextSteps.length > 0 && (
        <div className="answer-section">
          <h4>Next steps</h4>
          <ol>{answer.nextSteps.map((s) => <li key={s}>{s}</li>)}</ol>
        </div>
      )}
      {answer.toolsUsed.length > 0 && (
        <div className="tools-row" aria-label="Tools used">
          <span className="muted small">Tools used:</span>
          {answer.toolsUsed.map((t) => <span key={t} className="chip chip-tool">{t}</span>)}
        </div>
      )}
    </div>
  );
}

function ConnectionWizard({ onClose, onSaved }: {
  onClose: () => void;
  onSaved: (conn: Connection, demo: boolean) => void;
}) {
  const [step, setStep] = useState<1 | 2>(1);
  const [form, setForm] = useState<NewConnectionInput>(() => emptyForm());
  const [testing, setTesting] = useState(false);
  const [saving, setSaving] = useState(false);
  const [testResult, setTestResult] = useState<{ ok: boolean; message: string } | null>(null);
  const [error, setError] = useState('');

  const set = <K extends keyof NewConnectionInput>(key: K, value: NewConnectionInput[K]) => {
    setForm((f) => ({ ...f, [key]: value }));
    setTestResult(null);
  };

  const chooseType = (type: ConnectionType) => {
    setForm((f) => ({ ...emptyForm(type), name: f.name, project: f.project, environment: f.environment }));
    setStep(2);
  };

  const validate = (): string => {
    if (!form.name.trim()) return 'Give the connection a name.';
    if (form.type === 'aws') {
      if (!form.region.trim()) return 'AWS region is required.';
    } else if (!form.host.trim()) {
      return 'Host is required.';
    }
    return '';
  };

  const handleTest = async () => {
    const v = validate();
    if (v) { setError(v); return; }
    setError('');
    setTesting(true);
    try {
      const res = await testConnection(form);
      setTestResult(res.data);
    } finally {
      setTesting(false);
    }
  };

  const handleSave = async () => {
    const v = validate();
    if (v) { setError(v); return; }
    setError('');
    setSaving(true);
    try {
      const res = await createConnection(form);
      onSaved(res.data, res.demo);
    } finally {
      setSaving(false);
    }
  };

  const isAws = form.type === 'aws';

  return (
    <div className="overlay" role="dialog" aria-modal="true" aria-label="Add connection">
      <div className="modal">
        <div className="modal-head">
          <div>
            <h2>Add Connection</h2>
            <div className="muted small">Step {step} of 2 — {step === 1 ? 'choose a type' : `configure ${TYPE_META[form.type].label}`}</div>
          </div>
          <button className="btn btn-ghost" onClick={onClose} aria-label="Close">✕</button>
        </div>

        <div className="steps" aria-hidden="true">
          <span className={`step-dot ${step >= 1 ? 'on' : ''}`} />
          <span className={`step-dot ${step >= 2 ? 'on' : ''}`} />
        </div>

        {step === 1 ? (
          <div className="type-cards">
            {TYPE_ORDER.map((type) => (
              <button key={type} className="type-card" onClick={() => chooseType(type)}>
                <span className="type-card-icon" aria-hidden="true">{TYPE_META[type].icon}</span>
                <span className="type-card-label">{TYPE_META[type].label}</span>
                <span className="type-card-hint">
                  {type === 'postgres' && 'Tables, sessions, slow queries'}
                  {type === 'rabbitmq' && 'Queues, consumers, DLQs'}
                  {type === 'jenkins' && 'Jobs, builds, test reports'}
                  {type === 'aws' && 'EKS pods, RDS instances, metrics'}
                  {type === 'mongodb' && 'Collections, aggregations'}
                </span>
              </button>
            ))}
          </div>
        ) : (
          <div className="form">
            <div className="form-grid">
              <label className="field field-wide">
                <span>Name</span>
                <input className="input" value={form.name} placeholder="e.g. orders-db (RDS)"
                  onChange={(e) => set('name', e.target.value)} />
              </label>

              <label className="field">
                <span>Project (optional)</span>
                <input className="input" value={form.project} placeholder="e.g. Doctor Desk Prod"
                  onChange={(e) => set('project', e.target.value)} />
                <span className="field-hint">Groups connections in the explorer.</span>
              </label>

              <label className="field">
                <span>Environment</span>
                <select className="input" value={form.environment} onChange={(e) => set('environment', e.target.value as Env)}>
                  {ENVS.map((env) => <option key={env} value={env}>{env}</option>)}
                </select>
              </label>

              {isAws ? (
                <>
                  <label className="field">
                    <span>AWS region</span>
                    <input className="input" value={form.region} placeholder="ap-south-1"
                      onChange={(e) => set('region', e.target.value)} />
                  </label>
                  <label className="field">
                    <span>Access key ID (optional)</span>
                    <input className="input" value={form.username} placeholder="Uses instance role if blank"
                      onChange={(e) => set('username', e.target.value)} />
                  </label>
                  <label className="field field-wide">
                    <span>Endpoint URL (optional)</span>
                    <input className="input" value={form.endpointUrl} placeholder="http://localhost:4566"
                      onChange={(e) => set('endpointUrl', e.target.value)} />
                    <span className="field-hint">Leave blank for real AWS. For Floci/LocalStack local emulator use http://localhost:4566</span>
                  </label>
                  <label className="field field-wide">
                    <span>Secret access key (optional)</span>
                    <input className="input" type="password" value={form.password} autoComplete="new-password"
                      onChange={(e) => set('password', e.target.value)} />
                  </label>
                </>
              ) : (
                <>
                  <label className="field">
                    <span>Host</span>
                    <input className="input" value={form.host}
                      placeholder={form.type === 'jenkins' ? 'jenkins.internal' : 'db.internal'}
                      onChange={(e) => set('host', e.target.value)} />
                  </label>
                  <label className="field">
                    <span>Port</span>
                    <input className="input" value={form.port} inputMode="numeric"
                      onChange={(e) => set('port', e.target.value)} />
                  </label>
                  {(form.type === 'postgres' || form.type === 'mongodb') && (
                    <label className="field">
                      <span>Database</span>
                      <input className="input" value={form.database} placeholder="orders"
                        onChange={(e) => set('database', e.target.value)} />
                    </label>
                  )}
                  <label className="field">
                    <span>Username</span>
                    <input className="input" value={form.username} placeholder="doctorops_ro" autoComplete="username"
                      onChange={(e) => set('username', e.target.value)} />
                  </label>
                  <label className="field">
                    <span>Password</span>
                    <input className="input" type="password" value={form.password} autoComplete="new-password"
                      onChange={(e) => set('password', e.target.value)} />
                  </label>
                </>
              )}
            </div>

            <label className="toggle-row">
              <input type="checkbox" checked={form.readOnly} onChange={(e) => set('readOnly', e.target.checked)} />
              <span className="toggle" aria-hidden="true" />
              <span>
                <strong>Read-only</strong>
                <span className="muted small block">Recommended. Blocks writes and destructive commands from DoctorOps.</span>
              </span>
            </label>

            {form.environment === 'PROD' && (
              <div className="warn-box">
                ⚠ This is a <strong>PRODUCTION</strong> connection.
                {form.readOnly
                  ? ' Read-only is on — good. Queries still run against live data, so keep them cheap.'
                  : ' Read-only is OFF: writes from DoctorOps will hit production. Turn read-only on unless you are certain.'}
              </div>
            )}

            {error && <div className="error-box">{error}</div>}
            {testResult && (
              <div className={testResult.ok ? 'success-box' : 'error-box'}>
                {testResult.ok ? '✓ ' : '✕ '}{testResult.message}
              </div>
            )}

            <div className="modal-actions">
              <button className="btn btn-ghost" onClick={() => setStep(1)}>← Back</button>
              <span className="spacer" />
              <button className="btn" onClick={() => void handleTest()} disabled={testing}>
                {testing ? 'Testing…' : 'Test Connection'}
              </button>
              <button className="btn btn-primary" onClick={() => void handleSave()} disabled={saving}>
                {saving ? 'Saving…' : 'Save Connection'}
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}

function AiSettingsModal({ initial, onClose, onSaved }: {
  initial: AiConfig;
  onClose: () => void;
  onSaved: (config: AiConfig, demo: boolean) => void;
}) {
  const [form, setForm] = useState<AiConfig>(() => ({ ...initial, apiKey: '', guardrails: { ...initial.guardrails } }));
  const [showKey, setShowKey] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [savedMsg, setSavedMsg] = useState('');

  const preset = PROVIDER_PRESETS[form.provider];
  const isRuleBased = form.provider === 'rule-based';
  const needsKey = form.provider === 'openai' || form.provider === 'anthropic' || form.provider === 'openai-compatible';

  const chooseProvider = (provider: AiProvider) => {
    setSavedMsg('');
    setForm((f) => ({
      ...f,
      provider,
      // Apply the provider's preset, but keep values the user already typed for this provider.
      model: provider === initial.provider ? initial.model : PROVIDER_PRESETS[provider].model,
      baseUrl: provider === initial.provider ? initial.baseUrl : PROVIDER_PRESETS[provider].baseUrl,
    }));
  };

  const setGuardrail = (key: 'piiRedaction' | 'prodWriteConfirmation', value: boolean) => {
    setSavedMsg('');
    setForm((f) => ({ ...f, guardrails: { ...f.guardrails, [key]: value } }));
  };

  const handleSave = async () => {
    if (!isRuleBased && !form.model.trim()) { setError('Model is required for this provider.'); return; }
    if ((form.provider === 'ollama' || form.provider === 'openai-compatible') && !form.baseUrl.trim()) {
      setError('Base URL is required for this provider.'); return;
    }
    if (form.baseUrl.trim() && !/^https?:\/\//i.test(form.baseUrl.trim())) {
      setError('Base URL must start with http:// or https://'); return;
    }
    setError('');
    setSaving(true);
    try {
      const res = await saveAiConfig(form);
      onSaved(res.data, res.demo);
      setForm((f) => ({ ...res.data, guardrails: { ...res.data.guardrails }, apiKey: '' }));
      setSavedMsg(res.demo
        ? 'Saved for this browser (demo mode — copilot service unreachable, so nothing was sent). API key is not stored in the browser.'
        : 'Saved to the copilot service (POST /copilot/v1/config).');
    } finally {
      setSaving(false);
    }
  };

  const guardrailRow = (
    label: string, description: string, checked: boolean,
    onChange?: (v: boolean) => void, lockedNote?: string,
  ) => (
    <label className={`toggle-row ${lockedNote ? 'locked' : ''}`}>
      <input
        type="checkbox" checked={checked} disabled={!!lockedNote}
        onChange={(e) => onChange?.(e.target.checked)}
      />
      <span className="toggle" aria-hidden="true" />
      <span>
        <strong>{label}</strong>
        {lockedNote && <span className="badge badge-readonly guardrail-lock">LOCKED ON</span>}
        <span className="muted small block">{description}</span>
        {lockedNote && <span className="field-hint block">{lockedNote}</span>}
      </span>
    </label>
  );

  return (
    <div className="overlay" role="dialog" aria-modal="true" aria-label="AI settings">
      <div className="modal">
        <div className="modal-head">
          <div>
            <h2>AI Settings</h2>
            <div className="muted small">Provider, model and safety guardrails for the copilot</div>
          </div>
          <button className="btn btn-ghost" onClick={onClose} aria-label="Close">✕</button>
        </div>

        <div className="form" style={{ marginTop: 16 }}>
          <div className="form-grid">
            <label className="field">
              <span>Provider</span>
              <select className="input" value={form.provider} onChange={(e) => chooseProvider(e.target.value as AiProvider)}>
                {(Object.keys(PROVIDER_LABELS) as AiProvider[]).map((p) => (
                  <option key={p} value={p}>{PROVIDER_LABELS[p]}</option>
                ))}
              </select>
              <span className="field-hint">
                {form.provider === 'ollama' && 'Default. Runs locally — metadata never leaves your network.'}
                {form.provider === 'rule-based' && 'No LLM at all: deterministic checks and templates.'}
                {needsKey && 'Metadata is sent to this provider — guardrails below still apply.'}
              </span>
            </label>

            <label className="field">
              <span>Model</span>
              <input
                className="input" value={form.model} disabled={isRuleBased}
                placeholder={preset.model || 'e.g. llama3.1'}
                onChange={(e) => { setSavedMsg(''); setForm((f) => ({ ...f, model: e.target.value })); }}
              />
            </label>

            <label className="field field-wide">
              <span>Base URL</span>
              <input
                className="input" value={form.baseUrl} disabled={isRuleBased}
                placeholder={preset.baseUrl || 'https://…'}
                onChange={(e) => { setSavedMsg(''); setForm((f) => ({ ...f, baseUrl: e.target.value })); }}
              />
              <span className="field-hint">{preset.baseHint}</span>
            </label>

            <label className="field field-wide">
              <span>API key{needsKey ? '' : ' (not needed for this provider)'}</span>
              <span className="key-row">
                <input
                  className="input" type={showKey ? 'text' : 'password'} value={form.apiKey}
                  disabled={isRuleBased || form.provider === 'ollama'}
                  autoComplete="new-password"
                  placeholder={form.hasApiKey ? '••••••••••••  (saved — leave blank to keep)' : 'sk-…'}
                  onChange={(e) => { setSavedMsg(''); setForm((f) => ({ ...f, apiKey: e.target.value })); }}
                />
                <button type="button" className="btn" onClick={() => setShowKey((v) => !v)} disabled={!form.apiKey}>
                  {showKey ? 'Hide' : 'Show'}
                </button>
              </span>
              <span className="field-hint">Sent only to the copilot service on Save; never stored in the browser.</span>
            </label>
          </div>

          <h3 className="settings-heading">Guardrails</h3>
          {guardrailRow(
            'Metadata-only',
            'The copilot sees schemas, counts, queue depths and statuses — never row data.',
            true, undefined,
            'Locked on: DoctorOps is designed so raw data never reaches an LLM.',
          )}
          {guardrailRow(
            'PII redaction',
            'Emails, phone numbers, tokens and similar patterns are redacted before any prompt is built.',
            form.guardrails.piiRedaction,
            (v) => setGuardrail('piiRedaction', v),
          )}
          {guardrailRow(
            'Read-only tools',
            'Copilot tools can inspect (SELECT, queue stats, pod status) but cannot mutate anything.',
            true, undefined,
            'Locked on: the copilot has no write tools, by design.',
          )}
          {guardrailRow(
            'Prod write confirmation',
            'Any write query against a PROD connection requires explicit typed confirmation.',
            form.guardrails.prodWriteConfirmation,
            (v) => setGuardrail('prodWriteConfirmation', v),
          )}

          {error && <div className="error-box">{error}</div>}
          {savedMsg && <div className="success-box">✓ {savedMsg}</div>}

          <div className="modal-actions">
            <span className="muted small">Loads from / saves to <code>/copilot/v1/config</code></span>
            <span className="spacer" />
            <button className="btn btn-ghost" onClick={onClose}>{savedMsg ? 'Done' : 'Cancel'}</button>
            <button className="btn btn-primary" onClick={() => void handleSave()} disabled={saving}>
              {saving ? 'Saving…' : 'Save AI Settings'}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
