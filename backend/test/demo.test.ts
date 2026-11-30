import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { NOW, call, setNow, type SessionBody } from "./fakes";

async function error(response: Response): Promise<string> {
  return ((await response.json()) as { error: string }).error;
}

const CODE = env.DEMO_CODE ?? "";

beforeEach(async () => {
  setNow(NOW);
  await env.DB.prepare("DELETE FROM users WHERE id = 'demo'").run();
});

describe("code de démonstration", () => {
  it("ouvre le compte de démonstration, accepté d'emblée", async () => {
    // Saisi en minuscules avec des espaces : la forme canonique est comparée.
    const response = await call("POST", "/v1/auth/demo", { code: ` ${CODE.toLowerCase().replaceAll("-", " ")} ` });
    expect(response.status).toBe(200);
    const body = (await response.json()) as SessionBody;
    expect(body.user).toMatchObject({ id: "demo", role: "member", status: "active", providers: [] });
    expect(body.access_token).toBeTruthy();

    // La session sert comme une autre, et la seconde connexion retrouve le même compte.
    expect((await call("GET", "/v1/me", undefined, body.access_token)).status).toBe(200);
    const again = (await (await call("POST", "/v1/auth/demo", { code: CODE })).json()) as SessionBody;
    expect(again.user.id).toBe("demo");
    const count = await env.DB.prepare("SELECT COUNT(*) AS n FROM users WHERE id = 'demo'").first<{ n: number }>();
    expect(count?.n).toBe(1);
  });

  it("refuse un mauvais code sans rien créer", async () => {
    expect(await error(await call("POST", "/v1/auth/demo", { code: "DEMO-TEST-CODE-2346" }))).toBe("forbidden");
    expect(await error(await call("POST", "/v1/auth/demo", {}))).toBe("invalid_request");
    expect(await env.DB.prepare("SELECT 1 FROM users WHERE id = 'demo'").first()).toBeNull();
  });

  it("est fermé sans secret ou avec un secret trop court", async () => {
    for (const DEMO_CODE of [undefined, "", "COURT-1234"]) {
      const workerEnv = { ...env, DEMO_CODE } as Cloudflare.Env;
      expect(await error(await call("POST", "/v1/auth/demo", { code: DEMO_CODE || "X" }, undefined, workerEnv))).toBe(
        "forbidden",
      );
    }
  });

  it("respecte le refus de l'administrateur, même pour une session ouverte", async () => {
    const body = (await (await call("POST", "/v1/auth/demo", { code: CODE })).json()) as SessionBody;
    await env.DB.prepare("UPDATE users SET status = 'refused' WHERE id = 'demo'").run();
    expect(await error(await call("POST", "/v1/auth/demo", { code: CODE }))).toBe("forbidden");
    expect(await error(await call("GET", "/v1/watchlist", undefined, body.access_token))).toBe("access_refused");
  });
});
