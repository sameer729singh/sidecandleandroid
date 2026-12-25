// Supabase Edge Function entrypoint (Deno runtime)
// Wraps the zero-dependency Web-Standard ESM handler tested via `node --test`.
import { createHandler } from "./handler.mjs";

const handle = createHandler({
  getEnv: (key: string) => Deno.env.get(key) ?? "",
});

Deno.serve(handle);
