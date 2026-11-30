import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { refresh } from "../scripts/refresh-token";
import { resetTokenForTest, tdxGet, type Env } from "../src/tdx";

const env = { TDX_CLIENT_ID: "tdx-id", TDX_CLIENT_SECRET: "tdx-secret", CF_API_TOKEN: "cf-secret", CF_ACCOUNT_ID: "acc", KV_NAMESPACE_ID: "ns" };
const TOKEN = "SECRET_TOKEN";
const isTdx = (url: string) => url.startsWith("https://tdx.transportdata.tw/");
const sleep = vi.fn(async () => undefined);

let fetchMock: ReturnType<typeof vi.fn>;
let logs: string[];

beforeEach(() => {
  sleep.mockClear();
  fetchMock = vi.fn();
  vi.stubGlobal("fetch", fetchMock);
  logs = [];
  for (const m of ["log", "error", "warn", "info"] as const) vi.spyOn(console, m).mockImplementation((...a) => void logs.push(a.join(" ")));
});
afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

const tokenRes = (body: unknown = { access_token: TOKEN, expires_in: 86_400 }) => Response.json(body);
const kvCalls = () => fetchMock.mock.calls.filter(([u]) => !isTdx(u as string));
const reply = (tdx: () => Response, kv: () => Response = () => new Response("{}")) =>
  fetchMock.mockImplementation(async (u: string) => (isTdx(u) ? tdx() : kv()));
const errorOf = (p: Promise<unknown>) => p.then(() => "NO_ERROR", (e: Error) => `${e.message} ${String(e.cause ?? "")}`);

describe("refresh-token", () => {
  it("把 Token 寫進 KV，內容 Worker 可直接使用", async () => {
    reply(tokenRes);
    expect(await refresh(env, sleep)).toBe(86_100);
    const [url, init] = kvCalls()[0] as [string, RequestInit];
    expect(url).toBe("https://api.cloudflare.com/client/v4/accounts/acc/storage/kv/namespaces/ns/values/token?expiration_ttl=86100");
    expect(init.method).toBe("PUT");
    expect(new Headers(init.headers).get("Authorization")).toBe("Bearer cf-secret");
    expect(new Headers(init.headers).get("Content-Type")).toBe("application/octet-stream"); // Cloudflare KV 文件的原始 body 寫法
    const tdx = fetchMock.mock.calls.find(([u]) => isTdx(u as string))!;
    expect(String((tdx[1] as RequestInit).body)).toBe("grant_type=client_credentials&client_id=tdx-id&client_secret=tdx-secret");

    // 同一份內容交給 Worker：不必自己換 Token
    resetTokenForTest();
    await (await caches.open("tdx")).put("https://hometide-api.internal/tdx-token", new Response("cleared"));
    fetchMock.mockReset();
    fetchMock.mockImplementation(async () => Response.json({}));
    const worker = { TDX_CLIENT_ID: "i", TDX_CLIENT_SECRET: "s", TDX_TOKEN: { get: async (k: string) => (k === "token" ? JSON.parse(init.body as string) : null) } } as unknown as Env;
    await tdxGet(worker, "/a");
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(new Headers((fetchMock.mock.calls[0][1] as RequestInit).headers).get("Authorization")).toBe(`Bearer ${TOKEN}`);
  });

  it("被限流時等一分鐘以上再試，成功就寫入", async () => {
    let n = 0;
    reply(() => (++n < 3 ? new Response("", { status: 429 }) : tokenRes()));
    await refresh(env, sleep);
    expect(sleep.mock.calls).toEqual([[65_000], [65_000]]);
    expect(kvCalls()).toHaveLength(1);
  });

  it("一直被限流：試 5 次後失敗，不寫 KV", async () => {
    reply(() => new Response("", { status: 429 }));
    expect(await errorOf(refresh(env, sleep))).toContain("(429)");
    expect(fetchMock).toHaveBeenCalledTimes(5);
    expect(kvCalls()).toHaveLength(0);
  });

  it("金鑰被拒絕時不重試", async () => {
    reply(() => new Response("", { status: 401 }));
    expect(await errorOf(refresh(env, sleep))).toContain("(401)");
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it.each([
    ["沒有 access_token", { expires_in: 86_400 }],
    ["空的 access_token", { access_token: "", expires_in: 86_400 }],
    ["沒有 expires_in", { access_token: TOKEN }],
    ["有效期太短", { access_token: TOKEN, expires_in: 800 }],
  ])("%s時不覆寫 KV", async (_n, body) => {
    reply(() => tokenRes(body));
    expect(await errorOf(refresh(env, sleep))).toContain("Invalid TDX token response");
    expect(kvCalls()).toHaveLength(0);
  });

  it("KV 寫入失敗時回報失敗", async () => {
    reply(tokenRes, () => new Response("", { status: 403 }));
    expect(await errorOf(refresh(env, sleep))).toContain("KV write failed (403)");
  });

  it.each(Object.keys(env))("缺 %s 時不發出任何請求", async (k) => {
    expect(await errorOf(refresh({ ...env, [k]: "" }, sleep))).toContain(k);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("任何結果都不輸出金鑰或 Token，也不放進網址", async () => {
    const secrets = [TOKEN, env.TDX_CLIENT_SECRET, env.CF_API_TOKEN];
    const errors: string[] = [];
    reply(tokenRes);
    await refresh(env, sleep);
    for (const kv of [() => new Response(TOKEN, { status: 500 })]) {
      reply(tokenRes, kv);
      errors.push(await errorOf(refresh(env, sleep)));
    }
    fetchMock.mockImplementation(async (u: string, init: RequestInit) => {
      if (isTdx(u)) return tokenRes();
      throw new Error(`leak ${JSON.stringify(init.headers)} ${init.body as string}`);
    });
    errors.push(await errorOf(refresh(env, sleep)));
    const seen = [...logs, ...errors, ...fetchMock.mock.calls.map(([u]) => u as string)].join("\n");
    for (const s of secrets) expect(seen).not.toContain(s);
  });
});
