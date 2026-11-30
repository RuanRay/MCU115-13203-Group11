import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError, resetTokenForTest, tdxGet, type Env } from "../src/tdx";

const env: Env = { TDX_CLIENT_ID: "test-id", TDX_CLIENT_SECRET: "test-secret" };

const tokenRes = (token: string) => Response.json({ access_token: token, expires_in: 86_400 });
const isToken = (url: string) => url.includes("/openid-connect/token");

let fetchMock: ReturnType<typeof vi.fn>;

beforeEach(() => {
  resetTokenForTest();
  fetchMock = vi.fn();
  vi.stubGlobal("fetch", fetchMock);
});
afterEach(() => vi.unstubAllGlobals());

const apiCalls = () => fetchMock.mock.calls.filter(([url]) => !isToken(url as string));
const tokenCalls = () => fetchMock.mock.calls.filter(([url]) => isToken(url as string));
const authOf = (call: unknown[]) => new Headers((call[1] as RequestInit).headers).get("Authorization");

async function codeOf(p: Promise<unknown>) {
  try {
    await p;
  } catch (e) {
    return e instanceof ApiError ? e.code : "NOT_API_ERROR";
  }
  return "NO_ERROR";
}

describe("tdxGet", () => {
  it("401 時更新 Token 並重送一次", async () => {
    const tokens = ["T1", "T2"];
    fetchMock.mockImplementation(async (url: string, init: RequestInit) => {
      if (isToken(url)) return tokenRes(tokens.shift()!);
      const auth = new Headers(init.headers).get("Authorization");
      return auth === "Bearer T1" ? new Response("", { status: 401 }) : Response.json([{ ok: 1 }]);
    });

    await expect(tdxGet(env, "/v3/Rail/TRA/Station")).resolves.toEqual([{ ok: 1 }]);
    expect(tokenCalls()).toHaveLength(2);
    expect(apiCalls().map(authOf)).toEqual(["Bearer T1", "Bearer T2"]);
  });

  it("重送後仍 401 回 AUTH，不再重試", async () => {
    fetchMock.mockImplementation(async (url: string) => (isToken(url) ? tokenRes("T") : new Response("", { status: 401 })));
    expect(await codeOf(tdxGet(env, "/x"))).toBe("AUTH");
    expect(apiCalls()).toHaveLength(2);
  });

  it("Token 有效期內重複使用", async () => {
    fetchMock.mockImplementation(async (url: string) => (isToken(url) ? tokenRes("T") : Response.json({})));
    await tdxGet(env, "/a");
    await tdxGet(env, "/b");
    expect(tokenCalls()).toHaveLength(1);
  });

  it("記憶體清空時從 Cache API 取回 Token", async () => {
    fetchMock.mockImplementation(async (url: string) => (isToken(url) ? tokenRes("T") : Response.json({})));
    await tdxGet(env, "/a");
    resetTokenForTest();
    await tdxGet(env, "/b");
    expect(tokenCalls()).toHaveLength(1);
  });

  it("Cache API 的 Token 損壞時重新換取", async () => {
    const cache = await caches.open("tdx");
    await cache.put("https://hometide-api.internal/tdx-token", new Response("{not json"));
    fetchMock.mockImplementation(async (url: string) => (isToken(url) ? tokenRes("T") : Response.json({})));
    await expect(tdxGet(env, "/a")).resolves.toEqual({});
    expect(tokenCalls()).toHaveLength(1);
  });

  it("加上 $format=JSON 與查詢參數", async () => {
    fetchMock.mockImplementation(async (url: string) => (isToken(url) ? tokenRes("T") : Response.json({})));
    await tdxGet(env, "/v2/Rail/THSR/Station", { $select: "StationID" });
    const url = new URL(apiCalls()[0][0] as string);
    expect(url.pathname).toBe("/api/basic/v2/Rail/THSR/Station");
    expect(url.searchParams.get("$format")).toBe("JSON");
    expect(url.searchParams.get("$select")).toBe("StationID");
  });

  it.each([
    [429, "QUOTA"],
    [404, "NOT_FOUND"],
    [500, "NETWORK"],
    [400, "UNKNOWN"],
  ])("TDX 回 %i 時為 %s", async (status, code) => {
    fetchMock.mockImplementation(async (url: string) => (isToken(url) ? tokenRes("T") : new Response("", { status })));
    expect(await codeOf(tdxGet(env, "/x"))).toBe(code);
  });

  it("逾時或連線失敗回 NETWORK", async () => {
    fetchMock.mockRejectedValue(new DOMException("timed out", "TimeoutError"));
    expect(await codeOf(tdxGet(env, "/x"))).toBe("NETWORK");
  });

  it("回應不是 JSON 時回 PARSE", async () => {
    fetchMock.mockImplementation(async (url: string) => (isToken(url) ? tokenRes("T") : new Response("<html>")));
    expect(await codeOf(tdxGet(env, "/x"))).toBe("PARSE");
  });

  it("Token 端點拒絕時回 AUTH，429 時回 QUOTA", async () => {
    fetchMock.mockResolvedValueOnce(new Response("", { status: 401 }));
    expect(await codeOf(tdxGet(env, "/x"))).toBe("AUTH");
    fetchMock.mockResolvedValueOnce(new Response("", { status: 429 }));
    expect(await codeOf(tdxGet(env, "/x"))).toBe("QUOTA");
  });

  it("沒有設定金鑰時回 AUTH，不呼叫 TDX", async () => {
    expect(await codeOf(tdxGet({ TDX_CLIENT_ID: "", TDX_CLIENT_SECRET: "" }, "/x"))).toBe("AUTH");
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("錯誤訊息不含金鑰或 Token", async () => {
    fetchMock.mockImplementation(async (url: string) => (isToken(url) ? tokenRes("SECRET_TOKEN") : new Response("", { status: 401 })));
    const e = await tdxGet(env, "/x").catch((err: unknown) => err);
    expect(e).toBeInstanceOf(ApiError);
    for (const s of ["SECRET_TOKEN", env.TDX_CLIENT_ID, env.TDX_CLIENT_SECRET]) expect((e as Error).message).not.toContain(s);
  });

  it("Token 到期前 5 分鐘內重新換取（8.4）", async () => {
    vi.useFakeTimers();
    try {
      // expires_in 3600 → 有效 3300 秒
      fetchMock.mockImplementation(async (url: string) =>
        isToken(url) ? Response.json({ access_token: "T", expires_in: 3600 }) : Response.json({}),
      );
      await tdxGet(env, "/a");
      vi.advanceTimersByTime(3_299_000);
      await tdxGet(env, "/b");
      expect(tokenCalls()).toHaveLength(1);
      vi.advanceTimersByTime(2_000); // 距到期剩不到 5 分鐘
      await tdxGet(env, "/c");
      expect(tokenCalls()).toHaveLength(2);
    } finally {
      vi.useRealTimers();
    }
  });

  it("TDX 回 403 時為 AUTH", async () => {
    fetchMock.mockImplementation(async (url: string) => (isToken(url) ? tokenRes("T") : new Response("", { status: 403 })));
    expect(await codeOf(tdxGet(env, "/x"))).toBe("AUTH");
  });

  it("Token 端點 5xx 時為 NETWORK", async () => {
    fetchMock.mockResolvedValueOnce(new Response("", { status: 503 }));
    expect(await codeOf(tdxGet(env, "/x"))).toBe("NETWORK");
  });
});

describe("Token 共用（KV）與冷卻", () => {
  const clearCache = async () => (await caches.open("tdx")).put("https://hometide-api.internal/tdx-token", new Response("cleared"));
  /** 模擬另一個資料中心：記憶體與 Cache API 都是空的 */
  const otherDataCenter = async () => {
    resetTokenForTest();
    await clearCache();
  };
  beforeEach(clearCache);

  function kv(initial: unknown = null) {
    const store = { value: initial === null ? null : JSON.stringify(initial), ttl: 0 };
    const get = vi.fn(async (_key: string, _type: string) => (store.value === null ? null : JSON.parse(store.value)));
    const put = vi.fn(async (_k: string, v: string, o: { expirationTtl: number }) => {
      store.value = v;
      store.ttl = o.expirationTtl;
    });
    return { store, get, put, env: { ...env, TDX_TOKEN: { get, put } } as unknown as Env };
  }
  const ok = () => fetchMock.mockImplementation(async (url: string) => (isToken(url) ? tokenRes("T") : Response.json({})));

  it("換到的 Token 寫進 KV，另一個資料中心直接沿用", async () => {
    const k = kv();
    ok();
    await tdxGet(k.env, "/a");
    expect(k.store.ttl).toBe(86_400 - 300);
    await otherDataCenter();
    await tdxGet(k.env, "/b");
    expect(tokenCalls()).toHaveLength(1);
    expect(authOf(apiCalls()[1])).toBe("Bearer T");
  });

  it("從 KV 取回後寫進本地快取，之後不再讀 KV", async () => {
    const k = kv({ value: "K", expiresAt: Date.now() + 3_600_000 });
    ok();
    await tdxGet(k.env, "/a");
    resetTokenForTest(); // 只清記憶體
    await tdxGet(k.env, "/b");
    expect(k.get).toHaveBeenCalledTimes(1);
    expect(tokenCalls()).toHaveLength(0);
  });

  it.each([
    ["過期", { value: "K", expiresAt: 1 }],
    ["格式不對", { foo: 1 }],
    ["空字串", { value: "", expiresAt: 9e15 }],
    ["不是物件", "x"],
  ])("KV 內容%s時重新換取", async (_n, v) => {
    const k = kv(v);
    ok();
    await tdxGet(k.env, "/a");
    expect(tokenCalls()).toHaveLength(1);
    expect(authOf(apiCalls()[0])).toBe("Bearer T");
  });

  it("KV 讀寫失敗不影響查詢", async () => {
    const k = kv();
    k.get.mockRejectedValue(new Error("kv down"));
    k.put.mockRejectedValue(new Error("kv down"));
    ok();
    await expect(tdxGet(k.env, "/a")).resolves.toEqual({});
  });

  it("KV 的 Token 被 TDX 拒絕（401）時換新並覆寫 KV", async () => {
    const k = kv({ value: "OLD", expiresAt: Date.now() + 3_600_000 });
    fetchMock.mockImplementation(async (url: string, init: RequestInit) =>
      isToken(url) ? tokenRes("NEW") : authOf([url, init]) === "Bearer OLD" ? new Response("", { status: 401 }) : Response.json({}),
    );
    await expect(tdxGet(k.env, "/a")).resolves.toEqual({});
    expect(JSON.parse(k.store.value!).value).toBe("NEW");
  });

  it("換 Token 被限流後 30 秒內不再重打，之後恢復", async () => {
    vi.useFakeTimers();
    try {
      fetchMock.mockImplementation(async () => new Response("", { status: 429 }));
      expect(await codeOf(tdxGet(env, "/a"))).toBe("QUOTA");
      vi.advanceTimersByTime(29_000);
      expect(await codeOf(tdxGet(env, "/b"))).toBe("QUOTA");
      expect(tokenCalls()).toHaveLength(1);
      vi.advanceTimersByTime(2_000);
      ok();
      await expect(tdxGet(env, "/c")).resolves.toEqual({});
    } finally {
      vi.useRealTimers();
    }
  });

  it("冷卻中仍可使用 KV 裡別人換到的 Token", async () => {
    const k = kv();
    fetchMock.mockImplementation(async () => new Response("", { status: 429 }));
    expect(await codeOf(tdxGet(k.env, "/a"))).toBe("QUOTA");
    k.store.value = JSON.stringify({ value: "K", expiresAt: Date.now() + 3_600_000 });
    ok();
    await expect(tdxGet(k.env, "/b")).resolves.toEqual({});
    expect(tokenCalls()).toHaveLength(1);
  });

  it("401 後先用 KV 裡別處換好的 Token，不再自己換", async () => {
    const k = kv({ value: "OLD", expiresAt: Date.now() + 3_600_000 });
    fetchMock.mockImplementation(async (url: string, init: RequestInit) => {
      if (isToken(url)) return tokenRes("MINE");
      if (authOf([url, init]) !== "Bearer OLD") return Response.json({});
      k.store.value = JSON.stringify({ value: "OTHER", expiresAt: Date.now() + 3_600_000 });
      return new Response("", { status: 401 });
    });
    await tdxGet(k.env, "/a");
    expect(tokenCalls()).toHaveLength(0);
    expect(authOf(apiCalls()[1])).toBe("Bearer OTHER");
  });

  it("401 後換不到新的：之後的請求不再拿被拒絕的 Token 去打 TDX", async () => {
    const k = kv({ value: "OLD", expiresAt: Date.now() + 3_600_000 });
    fetchMock.mockImplementation(async (url: string) => new Response("", { status: isToken(url) ? 429 : 401 }));
    expect(await codeOf(tdxGet(k.env, "/a"))).toBe("QUOTA");
    expect(await codeOf(tdxGet(k.env, "/b"))).toBe("QUOTA");
    expect(apiCalls()).toHaveLength(1);
    expect(tokenCalls()).toHaveLength(1);
  });

  it("有效期太短時 KV 仍符合 60 秒下限", async () => {
    const k = kv();
    fetchMock.mockImplementation(async (url: string) => (isToken(url) ? Response.json({ access_token: "T", expires_in: 100 }) : Response.json({})));
    await tdxGet(k.env, "/a");
    expect(k.store.ttl).toBe(60);
    expect(k.put.mock.calls[0][0]).toBe("token");
    expect(k.get.mock.calls[0]).toEqual(["token", "json"]);
  });
});
