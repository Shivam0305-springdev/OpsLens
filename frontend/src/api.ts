// API client for the DoctorOps backend (/api/*) and AI copilot (/copilot/v1/ask).
// Every call falls back to seeded demo data (src/demo.ts) when the service is
// unreachable, so the workbench UI is fully usable standalone. `demo: true`
// in the result tells the UI to show the DEMO badge.

import {
  Connection, ConnectionType, CopilotAnswer, Env, OverviewStat, QueryResult,
  demoConnections, demoCopilotAnswer, demoQueryResult, demoStats,
} from './demo';

export interface ApiResult<T> {
  data: T;
  demo: boolean;
}

export interface NewConnectionInput {
  name: string;
  type: ConnectionType;
  environment: Env;
  host: string;
  port: string;
  database: string;
  username: string;
  password: string;
  region: string;
  /** AWS only: blank for real AWS; Floci/LocalStack emulator e.g. http://localhost:4566 */
  endpointUrl: string;
  /** Optional project grouping, e.g. "Doctor Desk Prod". */
  project: string;
  readOnly: boolean;
}

async function fetchJson<T>(url: string, init: RequestInit | undefined, timeoutMs: number): Promise<T> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const res = await fetch(url, {
      ...init,
      signal: controller.signal,
      headers: { 'Content-Type': 'application/json', ...(init?.headers ?? {}) },
    });
    if (!res.ok) throw new Error(`${url} -> HTTP ${res.status}`);
    return (await res.json()) as T;
  } finally {
    clearTimeout(timer);
  }
}

const post = (body: unknown): RequestInit => ({ method: 'POST', body: JSON.stringify(body) });

function normalizeConnection(raw: Partial<Connection>, fallback: Connection): Connection {
  return {
    ...fallback,
    ...raw,
    resources: Array.isArray(raw.resources) ? raw.resources : fallback.resources,
  };
}

export async function listConnections(): Promise<ApiResult<Connection[]>> {
  try {
    const raw = await fetchJson<unknown>('/api/connections', undefined, 2500);
    const list = (Array.isArray(raw) ? raw : (raw as { connections?: unknown[] })?.connections) as Partial<Connection>[] | undefined;
    if (!list?.length) throw new Error('empty connection list');
    return { data: list.map((c, i) => normalizeConnection(c, demoConnections[i % demoConnections.length])), demo: false };
  } catch {
    return { data: demoConnections, demo: true };
  }
}

export async function getOverview(): Promise<ApiResult<OverviewStat[]>> {
  try {
    const raw = await fetchJson<unknown>('/api/overview', undefined, 2500);
    const list = (Array.isArray(raw) ? raw : (raw as { stats?: unknown[] })?.stats) as OverviewStat[] | undefined;
    if (!list?.length) throw new Error('empty overview');
    return { data: list, demo: false };
  } catch {
    return { data: demoStats, demo: true };
  }
}

export async function runQuery(connectionId: string, sql: string): Promise<ApiResult<QueryResult>> {
  try {
    const raw = await fetchJson<Partial<QueryResult>>('/api/query', post({ connectionId, sql }), 15000);
    if (!Array.isArray(raw.columns) || !Array.isArray(raw.rows)) throw new Error('bad query response');
    return {
      data: {
        columns: raw.columns,
        rows: raw.rows,
        rowCount: raw.rowCount ?? raw.rows.length,
        durationMs: raw.durationMs ?? 0,
        message: raw.message,
      },
      demo: false,
    };
  } catch {
    // Small delay so the Run spinner / state transitions feel real in demo mode.
    await new Promise((r) => setTimeout(r, 350));
    return { data: demoQueryResult(sql), demo: true };
  }
}

export async function testConnection(input: NewConnectionInput): Promise<ApiResult<{ ok: boolean; message: string }>> {
  try {
    const raw = await fetchJson<{ ok?: boolean; message?: string }>('/api/connections/test', post(input), 8000);
    return { data: { ok: raw.ok !== false, message: raw.message ?? 'Connection successful.' }, demo: false };
  } catch {
    await new Promise((r) => setTimeout(r, 600));
    if (!input.host && input.type !== 'aws') {
      return { data: { ok: false, message: 'Host is required.' }, demo: true };
    }
    return {
      data: { ok: true, message: `Demo mode: configuration looks valid for ${input.name || 'this connection'} (backend unreachable, no live test performed).` },
      demo: true,
    };
  }
}

export async function createConnection(input: NewConnectionInput): Promise<ApiResult<Connection>> {
  const local: Connection = {
    id: `conn-${Date.now().toString(36)}`,
    name: input.name || 'Untitled connection',
    type: input.type,
    environment: input.environment,
    host: input.type === 'aws' ? (input.endpointUrl || input.region) : `${input.host}${input.port ? `:${input.port}` : ''}`,
    project: input.project.trim() || undefined,
    readOnly: input.readOnly,
    health: 'unknown',
    resources: [],
  };
  try {
    const raw = await fetchJson<Partial<Connection>>('/api/connections', post(input), 8000);
    return { data: normalizeConnection(raw, local), demo: false };
  } catch {
    return { data: local, demo: true };
  }
}

export async function askCopilot(question: string, connectionId: string): Promise<ApiResult<CopilotAnswer>> {
  try {
    const raw = await fetchJson<Partial<CopilotAnswer>>(
      '/copilot/v1/ask',
      post({ question, connectionId, context: { source: 'doctorops-workbench', version: '0.1' } }),
      30000,
    );
    if (!raw.summary && !raw.rootCause) throw new Error('bad copilot response');
    return {
      data: {
        summary: raw.summary ?? '',
        rootCause: raw.rootCause ?? '',
        evidence: raw.evidence ?? [],
        nextSteps: raw.nextSteps ?? [],
        toolsUsed: raw.toolsUsed ?? [],
      },
      demo: false,
    };
  } catch {
    await new Promise((r) => setTimeout(r, 700));
    return { data: demoCopilotAnswer(question), demo: true };
  }
}

// ---------- AI copilot configuration (/copilot/v1/config) ----------

export type AiProvider = 'ollama' | 'openai' | 'openai-compatible' | 'anthropic' | 'rule-based';

export interface AiGuardrails {
  metadataOnly: boolean;
  piiRedaction: boolean;
  readOnlyTools: boolean;
  prodWriteConfirmation: boolean;
}

export interface AiConfig {
  provider: AiProvider;
  model: string;
  baseUrl: string;
  /** Write-only from the UI's perspective; the server should return it masked or not at all. */
  apiKey: string;
  hasApiKey?: boolean;
  guardrails: AiGuardrails;
}

export const defaultAiConfig: AiConfig = {
  provider: 'ollama',
  model: 'llama3.1',
  baseUrl: 'http://localhost:11434',
  apiKey: '',
  guardrails: {
    metadataOnly: true,
    piiRedaction: true,
    readOnlyTools: true,
    prodWriteConfirmation: true,
  },
};

const AI_CONFIG_STORAGE_KEY = 'doctorops.aiConfig';

function normalizeAiConfig(raw: Partial<AiConfig> & Record<string, unknown>): AiConfig {
  const g = (raw.guardrails ?? {}) as Partial<AiGuardrails>;
  const flat = raw as Record<string, unknown>;
  const pick = (nested: boolean | undefined, key: string): boolean =>
    nested ?? (typeof flat[key] === 'boolean' ? (flat[key] as boolean) : true);
  const returnedKey = typeof raw.apiKey === 'string' ? raw.apiKey : '';
  const masked = returnedKey.includes('•') || returnedKey.includes('*');
  return {
    provider: (raw.provider as AiProvider) || defaultAiConfig.provider,
    model: raw.model || defaultAiConfig.model,
    baseUrl: raw.baseUrl ?? defaultAiConfig.baseUrl,
    apiKey: masked ? '' : returnedKey,
    hasApiKey: raw.hasApiKey ?? (returnedKey.length > 0),
    guardrails: {
      // metadata-only and read-only tools are locked on by design.
      metadataOnly: true,
      piiRedaction: pick(g.piiRedaction, 'piiRedaction'),
      readOnlyTools: true,
      prodWriteConfirmation: pick(g.prodWriteConfirmation, 'prodWriteConfirmation'),
    },
  };
}

export async function getAiConfig(): Promise<ApiResult<AiConfig>> {
  try {
    const raw = await fetchJson<Partial<AiConfig> & Record<string, unknown>>('/copilot/v1/config', undefined, 2500);
    if (!raw || typeof raw !== 'object') throw new Error('bad config response');
    return { data: normalizeAiConfig(raw), demo: false };
  } catch {
    // Demo fallback: last locally-saved config (API key is never persisted in the browser).
    try {
      const saved = localStorage.getItem(AI_CONFIG_STORAGE_KEY);
      if (saved) return { data: normalizeAiConfig(JSON.parse(saved)), demo: true };
    } catch { /* storage unavailable — use defaults */ }
    return { data: defaultAiConfig, demo: true };
  }
}

export async function saveAiConfig(config: AiConfig): Promise<ApiResult<AiConfig>> {
  const payload: Record<string, unknown> = {
    provider: config.provider,
    model: config.model,
    baseUrl: config.baseUrl,
    guardrails: { ...config.guardrails, metadataOnly: true, readOnlyTools: true },
  };
  // Blank key = keep the one already stored server-side; never overwrite with empty.
  if (config.apiKey.trim()) payload.apiKey = config.apiKey.trim();
  try {
    const raw = await fetchJson<Partial<AiConfig> & Record<string, unknown>>('/copilot/v1/config', post(payload), 8000);
    const saved = raw && typeof raw === 'object' && (raw.provider || raw.model)
      ? normalizeAiConfig(raw)
      : { ...config, apiKey: '', hasApiKey: config.hasApiKey || !!config.apiKey.trim() };
    return { data: saved, demo: false };
  } catch {
    try {
      const { apiKey: _omit, ...persisted } = { ...config, hasApiKey: config.hasApiKey || !!config.apiKey.trim() };
      localStorage.setItem(AI_CONFIG_STORAGE_KEY, JSON.stringify(persisted));
    } catch { /* storage unavailable — config still applies for this session */ }
    return { data: { ...config, apiKey: '', hasApiKey: config.hasApiKey || !!config.apiKey.trim() }, demo: true };
  }
}
