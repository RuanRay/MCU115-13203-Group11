// TDX Token 定時更新（規格 8.4）：GitHub Actions 換 Token 後寫入 Worker KV（TDX_TOKEN），Worker 直接沿用。
// Worker 自己換 Token 時，對外 IP 常被 TDX token 端點限流，所以改由這裡換（實作者同意）。
// 執行：node scripts/refresh-token.ts（Node 24 直接執行 TS）
// repo 為公開，Actions 的 log 任何人都看得到：Token 只留在記憶體，不輸出、不寫檔、不放進網址（GUIDE 3.4-7）。

declare const process: { env: Record<string, string | undefined>; argv: string[]; exitCode?: number };

const TOKEN_URL = "https://tdx.transportdata.tw/auth/realms/TDXConnect/protocol/openid-connect/token";
const KV_KEY = "token"; // 與 src/tdx.ts 的 TOKEN_KV_KEY 相同
const MARGIN_S = 300; // 到期前 5 分鐘視為過期（與 src/tdx.ts 相同）
const MIN_TTL_S = 600;
const MAX_TRIES = 5;
const RETRY_MS = 65_000; // token 端點依 IP 每分鐘計次
const TIMEOUT_MS = 15_000;

const REQUIRED = ["TDX_CLIENT_ID", "TDX_CLIENT_SECRET", "CF_API_TOKEN", "CF_ACCOUNT_ID", "KV_NAMESPACE_ID"] as const;

type Sleep = (ms: number) => Promise<unknown>;

async function request(label: string, url: string, init: RequestInit): Promise<Response> {
  try {
    return await fetch(url, { ...init, signal: AbortSignal.timeout(TIMEOUT_MS) });
  } catch {
    throw new Error(`${label} unreachable or timed out`); // 不帶原始例外，避免把請求內容帶進 log
  }
}

async function fetchToken(id: string, secret: string, sleep: Sleep): Promise<{ value: string; ttl: number }> {
  for (let i = 1; ; i++) {
    const res = await request("TDX token endpoint", TOKEN_URL, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({ grant_type: "client_credentials", client_id: id, client_secret: secret }),
    });
    if (res.status === 429 && i < MAX_TRIES) {
      await sleep(RETRY_MS);
      continue;
    }
    if (!res.ok) throw new Error(`TDX token request failed (${res.status})`);
    const body = (await res.json().catch(() => null)) as { access_token?: unknown; expires_in?: unknown } | null;
    const value = body?.access_token;
    const ttl = Number(body?.expires_in) - MARGIN_S;
    // 內容不合理時不覆寫 KV 裡還能用的 Token
    if (typeof value !== "string" || value === "" || !(ttl >= MIN_TTL_S)) throw new Error("Invalid TDX token response");
    return { value, ttl: Math.floor(ttl) };
  }
}

/** 回傳寫入 KV 的有效秒數 */
export async function refresh(env: Record<string, string | undefined>, sleep: Sleep = (ms) => new Promise((r) => setTimeout(r, ms))): Promise<number> {
  const missing = REQUIRED.filter((k) => !env[k]);
  if (missing.length) throw new Error(`Missing env: ${missing.join(", ")}`);

  const { value, ttl } = await fetchToken(env.TDX_CLIENT_ID!, env.TDX_CLIENT_SECRET!, sleep);
  const res = await request(
    "Cloudflare KV",
    `https://api.cloudflare.com/client/v4/accounts/${env.CF_ACCOUNT_ID}/storage/kv/namespaces/${env.KV_NAMESPACE_ID}/values/${KV_KEY}?expiration_ttl=${ttl}`,
    {
      method: "PUT",
      headers: { Authorization: `Bearer ${env.CF_API_TOKEN}`, "Content-Type": "application/octet-stream" },
      body: JSON.stringify({ value, expiresAt: Date.now() + ttl * 1000 }),
    },
  );
  if (!res.ok) throw new Error(`KV write failed (${res.status})`);
  return ttl;
}

// 被測試 import 時不執行
if (process.argv[1]?.replaceAll("\\", "/").endsWith("scripts/refresh-token.ts")) {
  refresh(process.env)
    .then((ttl) => console.log(`TDX token refreshed, valid for ${ttl}s`))
    .catch((e: unknown) => {
      console.error(e instanceof Error ? e.message : "refresh-token failed");
      process.exitCode = 1;
    });
}
