export type ConsentRequest = {
  clientName: string;
  lifetimeOptions: number[];
  defaultLifetime: number;
  csrfToken: string;
};

export type ConsentDecision =
  { decision: 'deny' } | { decision: 'approve'; lifetime_minutes: number };

export type ConsentResult<T> =
  { ok: true; value: T } | { ok: false; status: number };
