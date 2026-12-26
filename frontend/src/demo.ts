// Shared types + seeded demo data.
// The UI renders from this data whenever the backend / copilot is unreachable,
// so DoctorOps works standalone (e.g. `npm run dev` with no services up).

export type Env = 'DEV' | 'STAGING' | 'PROD';
export type ConnectionType = 'postgres' | 'rabbitmq' | 'jenkins' | 'aws' | 'mongodb';
export type Health = 'healthy' | 'degraded' | 'down' | 'unknown';

export interface Resource {
  id: string;
  name: string;
  kind: 'table' | 'queue' | 'build' | 'pod' | 'instance' | 'collection' | 'exchange';
  detail: string;
  health: Health;
  /** Query/command loaded into the editor when the resource is clicked. */
  query?: string;
}

export interface Connection {
  id: string;
  name: string;
  type: ConnectionType;
  environment: Env;
  host: string;
  /** Optional project grouping in the explorer, e.g. "Doctor Desk Prod". */
  project?: string;
  readOnly: boolean;
  health: Health;
  resources: Resource[];
}

export interface OverviewStat {
  id: string;
  label: string;
  value: string;
  delta: string;
  tone: 'ok' | 'warn' | 'bad' | 'neutral';
  hint: string;
}

export interface QueryResult {
  columns: string[];
  rows: (string | number | null)[][];
  rowCount: number;
  durationMs: number;
  message?: string;
}

export interface CopilotAnswer {
  summary: string;
  rootCause: string;
  evidence: string[];
  nextSteps: string[];
  toolsUsed: string[];
}

export const TYPE_META: Record<ConnectionType, { label: string; group: string; icon: string; defaultPort: string }> = {
  postgres: { label: 'PostgreSQL / AWS RDS', group: 'PostgreSQL / RDS', icon: '▦', defaultPort: '5432' },
  rabbitmq: { label: 'RabbitMQ', group: 'RabbitMQ', icon: '⇄', defaultPort: '5672' },
  jenkins: { label: 'Jenkins', group: 'Jenkins', icon: '⚙', defaultPort: '8080' },
  aws: { label: 'AWS (EKS / RDS)', group: 'AWS EKS / RDS', icon: '☁', defaultPort: '' },
  mongodb: { label: 'MongoDB', group: 'MongoDB', icon: '◆', defaultPort: '27017' },
};

export const demoConnections: Connection[] = [
  {
    id: 'pg-prod-orders', name: 'orders-db (RDS)', project: 'Doctor Desk (demo)', type: 'postgres', environment: 'PROD',
    host: 'orders-db.c9ak2.ap-south-1.rds.amazonaws.com', readOnly: true, health: 'degraded',
    resources: [
      { id: 't-orders', name: 'public.orders', kind: 'table', detail: '4.2M rows · 1.8 GB', health: 'degraded', query: 'SELECT status, count(*) AS orders, round(avg(total_amount), 2) AS avg_value\nFROM public.orders\nWHERE created_at > now() - interval \'24 hours\'\nGROUP BY status\nORDER BY orders DESC;' },
      { id: 't-payments', name: 'public.payments', kind: 'table', detail: '3.9M rows · 1.4 GB', health: 'healthy', query: 'SELECT provider, status, count(*) AS n\nFROM public.payments\nWHERE created_at > now() - interval \'1 hour\'\nGROUP BY provider, status\nORDER BY n DESC;' },
      { id: 't-users', name: 'public.users', kind: 'table', detail: '812k rows · 420 MB', health: 'healthy', query: 'SELECT count(*) AS users, count(*) FILTER (WHERE last_login_at > now() - interval \'7 days\') AS active_7d\nFROM public.users;' },
      { id: 't-activity', name: 'pg_stat_activity', kind: 'table', detail: '37 sessions · 3 waiting', health: 'degraded', query: 'SELECT pid, state, wait_event_type, wait_event, now() - query_start AS running_for, left(query, 90) AS query\nFROM pg_stat_activity\nWHERE state <> \'idle\'\nORDER BY query_start;' },
    ],
  },
  {
    id: 'pg-staging', name: 'staging-db', project: 'Doctor Desk (demo)', type: 'postgres', environment: 'STAGING',
    host: 'staging-db.internal', readOnly: true, health: 'healthy',
    resources: [
      { id: 't-s-orders', name: 'public.orders', kind: 'table', detail: '96k rows · 58 MB', health: 'healthy', query: 'SELECT * FROM public.orders ORDER BY created_at DESC LIMIT 20;' },
      { id: 't-s-migrations', name: 'public.flyway_schema_history', kind: 'table', detail: 'V42 · success', health: 'healthy', query: 'SELECT installed_rank, version, description, success, installed_on\nFROM public.flyway_schema_history\nORDER BY installed_rank DESC LIMIT 10;' },
    ],
  },
  {
    id: 'rabbit-prod', name: 'events-broker', project: 'Doctor Desk (demo)', type: 'rabbitmq', environment: 'PROD',
    host: 'mq-prod.internal:15672', readOnly: true, health: 'degraded',
    resources: [
      { id: 'q-order-created', name: 'order.created', kind: 'queue', detail: '12,408 ready · 0 consumers', health: 'down', query: '-- RabbitMQ queue inspection (read-only)\nGET /api/queues/%2F/order.created' },
      { id: 'q-payment', name: 'payment.settled', kind: 'queue', detail: '214 ready · 6 consumers', health: 'healthy', query: '-- RabbitMQ queue inspection (read-only)\nGET /api/queues/%2F/payment.settled' },
      { id: 'q-dlq', name: 'order.created.dlq', kind: 'queue', detail: '1,932 ready · no TTL', health: 'degraded', query: '-- RabbitMQ queue inspection (read-only)\nGET /api/queues/%2F/order.created.dlq' },
      { id: 'x-events', name: 'events.topic', kind: 'exchange', detail: 'topic · 14 bindings', health: 'healthy', query: '-- RabbitMQ exchange inspection (read-only)\nGET /api/exchanges/%2F/events.topic/bindings/source' },
    ],
  },
  {
    id: 'jenkins-main', name: 'jenkins-main', project: 'Doctor Desk (demo)', type: 'jenkins', environment: 'PROD',
    host: 'jenkins.internal', readOnly: true, health: 'healthy',
    resources: [
      { id: 'b-api', name: 'orders-api / main', kind: 'build', detail: '#482 · SUCCESS · 6m 12s', health: 'healthy', query: '-- Jenkins last build (read-only)\nGET /job/orders-api/job/main/lastBuild/api/json' },
      { id: 'b-web', name: 'storefront-web / main', kind: 'build', detail: '#219 · FAILURE · tests', health: 'down', query: '-- Jenkins last build (read-only)\nGET /job/storefront-web/job/main/lastBuild/api/json' },
      { id: 'b-nightly', name: 'nightly-regression', kind: 'build', detail: '#97 · UNSTABLE · 41m', health: 'degraded', query: '-- Jenkins last build (read-only)\nGET /job/nightly-regression/lastBuild/api/json' },
    ],
  },
  {
    id: 'aws-prod', name: 'aws-prod (ap-south-1)', project: 'Doctor Desk (demo)', type: 'aws', environment: 'PROD',
    host: 'ap-south-1', readOnly: true, health: 'healthy',
    resources: [
      { id: 'p-api', name: 'orders-api-7d9f…-x2k4p', kind: 'pod', detail: 'EKS prod · Running · 0 restarts', health: 'healthy', query: '-- EKS pod inspection (read-only)\nkubectl -n prod get pod orders-api-7d9f-x2k4p -o wide' },
      { id: 'p-worker', name: 'event-worker-5c8b…-m9q1z', kind: 'pod', detail: 'EKS prod · CrashLoopBackOff · 14 restarts', health: 'down', query: '-- EKS pod inspection (read-only)\nkubectl -n prod describe pod event-worker-5c8b-m9q1z' },
      { id: 'i-rds', name: 'orders-db (RDS instance)', kind: 'instance', detail: 'db.r6g.xlarge · CPU 71%', health: 'degraded', query: '-- RDS instance metrics (read-only)\naws rds describe-db-instances --db-instance-identifier orders-db' },
    ],
  },
  {
    id: 'mongo-analytics', name: 'analytics-mongo', project: 'Doctor Desk (demo)', type: 'mongodb', environment: 'STAGING',
    host: 'mongo-staging.internal:27017', readOnly: true, health: 'healthy',
    resources: [
      { id: 'c-events', name: 'analytics.events', kind: 'collection', detail: '28M docs · 9.6 GB', health: 'healthy', query: 'db.events.aggregate([\n  { $match: { ts: { $gt: new Date(Date.now() - 3600e3) } } },\n  { $group: { _id: "$type", n: { $sum: 1 } } },\n  { $sort: { n: -1 } }\n])' },
      { id: 'c-sessions', name: 'analytics.sessions', kind: 'collection', detail: '1.1M docs · TTL index', health: 'healthy', query: 'db.sessions.countDocuments({ active: true })' },
    ],
  },
];

export const demoStats: OverviewStat[] = [
  { id: 'tps', label: 'DB throughput', value: '1,284 TPS', delta: '▲ 18% vs 1h ago', tone: 'warn', hint: 'orders-db (RDS) · p95 212 ms' },
  { id: 'queue', label: 'Queue depth', value: '14,554 msgs', delta: '▲ order.created has 0 consumers', tone: 'bad', hint: 'events-broker · DLQ 1,932' },
  { id: 'builds', label: 'Builds (24h)', value: '46 · 3 failed', delta: 'storefront-web #219 failing', tone: 'warn', hint: 'jenkins-main · avg 7m 04s' },
  { id: 'pods', label: 'Pod health', value: '58 / 60 ready', delta: 'event-worker CrashLoopBackOff', tone: 'bad', hint: 'EKS prod · ap-south-1' },
];

export const suggestedPrompts = [
  'Why is the order.created queue backing up?',
  'What is making orders-db slow right now?',
  'Why did storefront-web build #219 fail?',
  'Why is event-worker crash-looping?',
  'Give me a 5-line health summary of prod',
];

export const initialQuery = demoConnections[0].resources[0].query ?? 'SELECT 1;';

export function demoQueryResult(sql: string): QueryResult {
  const q = sql.toLowerCase();
  if (q.includes('pg_stat_activity')) {
    return {
      columns: ['pid', 'state', 'wait_event_type', 'wait_event', 'running_for', 'query'],
      rows: [
        [18231, 'active', 'Lock', 'transactionid', '00:04:12', 'UPDATE public.orders SET status = $1 WHERE id = $2'],
        [18244, 'active', null, null, '00:00:48', 'SELECT * FROM public.orders WHERE customer_id = $1 ORDER BY created_at DESC'],
        [18302, 'active', 'IO', 'DataFileRead', '00:00:03', 'SELECT count(*) FROM public.payments WHERE created_at > $1'],
      ],
      rowCount: 3, durationMs: 41, message: 'Demo result — backend unreachable, showing seeded data.',
    };
  }
  if (q.includes('payments')) {
    return {
      columns: ['provider', 'status', 'n'],
      rows: [['razorpay', 'captured', 1842], ['razorpay', 'failed', 37], ['stripe', 'captured', 612], ['stripe', 'refunded', 9]],
      rowCount: 4, durationMs: 96, message: 'Demo result — backend unreachable, showing seeded data.',
    };
  }
  if (q.includes('/api/queues') || q.includes('order.created')) {
    return {
      columns: ['queue', 'ready', 'unacked', 'consumers', 'publish_rate/s', 'deliver_rate/s'],
      rows: [['order.created', 12408, 0, 0, 142, 0], ['order.created.dlq', 1932, 0, 0, 3, 0]],
      rowCount: 2, durationMs: 28, message: 'Demo result — backend unreachable, showing seeded data.',
    };
  }
  if (q.includes('kubectl') || q.includes('pod')) {
    return {
      columns: ['pod', 'phase', 'restarts', 'last_exit', 'reason'],
      rows: [['event-worker-5c8b-m9q1z', 'Running', 14, 'exit 1', 'AMQP connection refused: mq-prod.internal:5672']],
      rowCount: 1, durationMs: 63, message: 'Demo result — backend unreachable, showing seeded data.',
    };
  }
  if (q.includes('jenkins') || q.includes('/job/')) {
    return {
      columns: ['job', 'build', 'result', 'duration', 'failed_stage'],
      rows: [['storefront-web / main', 219, 'FAILURE', '4m 31s', 'Unit tests — 3 failures in checkout.spec.ts']],
      rowCount: 1, durationMs: 52, message: 'Demo result — backend unreachable, showing seeded data.',
    };
  }
  // Default: orders-by-status shape (also covers the seeded opening query).
  return {
    columns: ['status', 'orders', 'avg_value'],
    rows: [['DELIVERED', 18204, 1249.5], ['SHIPPED', 6311, 1318.2], ['CONFIRMED', 4207, 1102.75], ['PENDING_PAYMENT', 918, 987.4], ['CANCELLED', 366, 1044.1]],
    rowCount: 5, durationMs: 128, message: 'Demo result — backend unreachable, showing seeded data.',
  };
}

export function demoCopilotAnswer(question: string): CopilotAnswer {
  const q = question.toLowerCase();
  if (q.includes('queue') || q.includes('rabbit') || q.includes('backing up') || q.includes('consumer')) {
    return {
      summary: 'order.created is backing up because its only consumer, event-worker, is crash-looping — messages are being published at ~142/s and delivered at 0/s.',
      rootCause: 'event-worker pods fail to open an AMQP connection to mq-prod.internal:5672 (connection refused) after the broker TLS certificate rotation, so they exit and restart with backoff. With 0 consumers, the queue grows unbounded and poison messages are piling into order.created.dlq (1,932).',
      evidence: [
        'order.created: 12,408 ready, 0 unacked, 0 consumers, publish 142/s, deliver 0/s',
        'event-worker-5c8b-m9q1z: CrashLoopBackOff, 14 restarts, last exit 1',
        'Pod log tail: "AMQP connection refused: mq-prod.internal:5672"',
      ],
      nextSteps: [
        'Check the broker listener/TLS config after the cert rotation (rabbitmq-diagnostics listeners).',
        'Verify the event-worker secret still points at the current CA bundle, then restart the deployment.',
        'Watch deliver_rate recover, then replay the DLQ in small batches — do not purge it.',
      ],
      toolsUsed: ['rabbitmq.queue_stats', 'k8s.pod_status', 'k8s.pod_logs'],
    };
  }
  if (q.includes('slow') || q.includes('database') || q.includes('orders-db') || q.includes('tps') || q.includes('lock')) {
    return {
      summary: 'orders-db is lock-bound, not CPU-bound: one long UPDATE on public.orders has been holding a row lock for ~4 minutes and sessions are queueing behind it.',
      rootCause: 'PID 18231 is running an UPDATE on public.orders inside an open transaction (wait_event = transactionid for waiters). Throughput is up 18% and p95 latency is 212 ms, but the wait chain — not raw load — is what users feel.',
      evidence: [
        'pg_stat_activity: 37 sessions, 3 waiting on Lock/transactionid',
        'Oldest active query: UPDATE public.orders … running 00:04:12',
        'RDS CPU 71%, TPS 1,284 (▲18% vs 1h ago), p95 212 ms',
      ],
      nextSteps: [
        'Identify the owning service for PID 18231 (application_name) and check for an uncommitted transaction.',
        'If it is safe, terminate that backend (pg_terminate_backend) — needs a human, this connection is read-only.',
        'Add a lock_timeout + statement_timeout to the writer service so this cannot recur silently.',
      ],
      toolsUsed: ['postgres.pg_stat_activity', 'aws.rds_metrics'],
    };
  }
  if (q.includes('build') || q.includes('jenkins') || q.includes('fail')) {
    return {
      summary: 'storefront-web #219 failed in the Unit tests stage: 3 failures in checkout.spec.ts, all around the new payment-status mapping.',
      rootCause: 'The tests expect status "PAID" but the API now returns "CAPTURED" after the payments refactor merged this morning. The build itself compiled and packaged fine — this is a contract drift between frontend fixtures and the backend enum, not an infra failure.',
      evidence: [
        'jenkins-main: storefront-web #219 FAILURE in 4m 31s, failed stage = Unit tests',
        '3 failures, all in checkout.spec.ts',
        'orders-api #482 (same window) is SUCCESS, so agents/executors are healthy',
      ],
      nextSteps: [
        'Update checkout.spec.ts fixtures from PAID → CAPTURED (or map in the API client).',
        'Re-run #219; no executor or credential changes needed.',
        'Consider a contract test so enum renames break in the API repo first.',
      ],
      toolsUsed: ['jenkins.last_build', 'jenkins.test_report'],
    };
  }
  if (q.includes('pod') || q.includes('crash') || q.includes('eks') || q.includes('worker')) {
    return {
      summary: 'event-worker is in CrashLoopBackOff (14 restarts) because it cannot connect to RabbitMQ — which is also why order.created has no consumers.',
      rootCause: 'On startup the worker opens an AMQP connection to mq-prod.internal:5672 and gets connection refused, exits with code 1, and Kubernetes restarts it with exponential backoff. The timing lines up with the broker TLS certificate rotation.',
      evidence: [
        'event-worker-5c8b-m9q1z: CrashLoopBackOff, 14 restarts, last exit 1',
        'Log tail: "AMQP connection refused: mq-prod.internal:5672"',
        '58/60 pods ready in EKS prod — the blast radius is this one deployment',
      ],
      nextSteps: [
        'Confirm the broker AMQP/TLS listener is up and reachable from the prod namespace.',
        'Refresh the worker CA/secret if the cert chain changed, then rollout-restart event-worker.',
        'Once consumers return, monitor order.created depth draining before replaying the DLQ.',
      ],
      toolsUsed: ['k8s.pod_status', 'k8s.pod_logs', 'rabbitmq.queue_stats'],
    };
  }
  return {
    summary: 'Prod is degraded but serving: the database is lock-bound, one queue has no consumers, one build is red, and one deployment is crash-looping — and the last three are the same incident.',
    rootCause: 'The event-worker → RabbitMQ connection failure (after the broker TLS rotation) explains the queue backlog, DLQ growth and pod restarts. Separately, a long-running UPDATE is holding locks on public.orders. The Jenkins failure is unrelated test/contract drift.',
    evidence: [
      'DB: 1,284 TPS, p95 212 ms, 3 sessions waiting on locks',
      'Queue: order.created 12,408 ready, 0 consumers; DLQ 1,932',
      'Pods: 58/60 ready; event-worker CrashLoopBackOff (14 restarts)',
      'Builds: 46 in 24h, 3 failed (storefront-web #219)',
    ],
    nextSteps: [
      'Fix event-worker ↔ RabbitMQ connectivity first — it unblocks the queue and DLQ.',
      'Clear the blocking transaction on orders-db with the owning team.',
      'Fix the checkout.spec.ts status fixtures to green the pipeline.',
    ],
    toolsUsed: ['postgres.pg_stat_activity', 'rabbitmq.queue_stats', 'jenkins.last_build', 'k8s.pod_status'],
  };
}
