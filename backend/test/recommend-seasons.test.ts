import { beforeEach, describe, expect, it } from "vitest";
import { RECOMMEND_MODEL, recommendSeasons, type SeasonCandidates, type Wanted } from "../src/claude";
import { ApiError } from "../src/http";
import { deps, fetchCalls, replyToFetch } from "./fakes";

// L'API Anthropic est simulée : aucune vraie clé, aucun appel réseau.

const WANTED: Wanted = { media_type: "tv", title: "La Série", year: 2020, seasons: [1, 2] };
const SEASONS: SeasonCandidates[] = [
  { season: 1, candidates: [{ id: "s1c0", title: "La.Serie.S01.MULTi.1080p", seeders: 10 }] },
  { season: 2, candidates: [{ id: "s2c0", title: "La.Serie.S02.MULTi.1080p", seeders: 8 }] },
];

function claudeReply(text: string, status = 200): Response {
  if (status !== 200) return Response.json({ type: "error", error: { type: "authentication_error", message: "x" } }, { status });
  return Response.json({
    id: "msg_test",
    type: "message",
    role: "assistant",
    model: RECOMMEND_MODEL,
    content: [{ type: "text", text }],
    stop_reason: "end_turn",
    stop_sequence: null,
    usage: { input_tokens: 500, output_tokens: 40 },
  });
}

const ask = () => recommendSeasons("cle-de-test", "MULTi", WANTED, SEASONS, deps.fetch);

beforeEach(() => {
  fetchCalls.length = 0;
});

describe("choix saison par saison", () => {
  it("rend une release par saison trouvée, et la raison", async () => {
    replyToFetch(() =>
      claudeReply(JSON.stringify({ choices: [{ season: 1, choice: "s1c0" }, { season: 2, choice: "none" }], reason: "Saison 1 en MULTi." })),
    );
    expect(await ask()).toEqual({ picks: [{ season: 1, release_id: "s1c0" }], reason: "Saison 1 en MULTi." });
    const body = JSON.parse(fetchCalls[0]!.body) as { model: string; messages: { content: string }[] };
    expect(body.model).toBe(RECOMMEND_MODEL);
    const prompt = JSON.parse(body.messages[0]!.content) as { saisons: { saison: number; releases: { id: string; nom: string }[] }[] };
    expect(prompt.saisons.map((s) => [s.saison, s.releases.map((r) => r.id)])).toEqual([
      [1, ["s1c0"]],
      [2, ["s2c0"]],
    ]);
  });

  it("une même release peut couvrir deux saisons", async () => {
    replyToFetch(() =>
      claudeReply(JSON.stringify({ choices: [{ season: 1, choice: "s1c0" }, { season: 2, choice: "s1c0" }], reason: "Pack 1-2." })),
    );
    expect((await ask()).picks).toEqual([
      { season: 1, release_id: "s1c0" },
      { season: 2, release_id: "s1c0" },
    ]);
  });

  it("ignore une saison non demandée, un identifiant inconnu et une saison en double", async () => {
    replyToFetch(() =>
      claudeReply(
        JSON.stringify({
          choices: [
            { season: 3, choice: "s1c0" },
            { season: 1, choice: "inconnu" },
            { season: 2, choice: "s2c0" },
            { season: 2, choice: "s1c0" },
          ],
          reason: "Bien.",
        }),
      ),
    );
    expect((await ask()).picks).toEqual([{ season: 2, release_id: "s2c0" }]);
  });

  it("réponse illisible : assistant_unavailable ; clé refusée : assistant_auth_failed", async () => {
    replyToFetch(() => claudeReply("pas du JSON"));
    await expect(ask()).rejects.toMatchObject({ code: "assistant_unavailable" });
    replyToFetch(() => claudeReply("", 401));
    await expect(ask()).rejects.toBeInstanceOf(ApiError);
    await expect(ask()).rejects.toMatchObject({ code: "assistant_auth_failed" });
  });
});
