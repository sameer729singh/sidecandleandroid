-- Side Candle Supabase PostgreSQL schema (with strict Row Level Security)
-- Apply via `supabase db push` or paste into the Supabase Dashboard SQL Editor.
-- IMPORTANT: Never store EXNESS_API_KEY or EXNESS_SECRET_HEX in database tables;
-- keep them strictly in Supabase Edge Function Secrets.

create table if not exists public.sidecandle_users (
  id text primary key,
  email text not null unique,
  full_name text not null default '',
  provider text not null default 'firebase_google',
  is_active boolean not null default true,
  last_login_at timestamptz not null default now(),
  created_at timestamptz not null default now()
);

create table if not exists public.sidecandle_audit_logs (
  id bigint generated always as identity primary key,
  user_id text not null references public.sidecandle_users(id) on delete cascade,
  action text not null,
  instrument text,
  operation_id text,
  status text not null default 'ok',
  created_at timestamptz not null default now()
);

create index if not exists idx_sidecandle_audit_logs_user_created
  on public.sidecandle_audit_logs (user_id, created_at desc);

-- Enforce zero-trust RLS: direct anon/public access is completely denied.
-- Only the Edge Function using SUPABASE_SERVICE_ROLE_KEY (server-side) writes/reads.
alter table public.sidecandle_users enable row level security;
alter table public.sidecandle_audit_logs enable row level security;

revoke all on table public.sidecandle_users from anon, authenticated;
revoke all on table public.sidecandle_audit_logs from anon, authenticated;
