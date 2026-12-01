/**
 * Coût de Claude : chaque réponse de l'API Anthropic dit combien de jetons
 * elle a consommés. Le Worker les additionne par mois et par usage, avec un
 * coût estimé au tarif public du modèle qui a répondu. Rien du texte envoyé
 * ni du compte n'est gardé. Le montant exact reste celui de la console
 * Anthropic.
 */
import type Anthropic from "@anthropic-ai/sdk";
import type { Env } from "./env";

/** Usages de Claude suivis séparément. */
export type AiUse = "recommend" | "picks" | "ask";

/** Reçoit le modèle et la consommation d'une réponse. Jamais bloquant. */
export type Meter = (model: string, usage: Anthropic.Beta.Messages.BetaUsage) => Promise<void>;

interface Price {
  /** Dollars par million de jetons. */
  input: number;
  output: number;
  cacheWrite: number;
  cacheRead: number;
}

/**
 * Tarifs publics (dollars par million de jetons), relevés le 2026-12-01. Un
 * modèle absent (repli décidé par l'API) est compté au tarif du modèle choisi.
 */
const PRICES: Record<string, Price> = {
  "claude-opus-5-5": { input: 4, output: 20, cacheWrite: 5, cacheRead: 0.2 },
  "claude-opus-5": { input: 5, output: 25, cacheWrite: 6.25, cacheRead: 0.5 },
  "claude-opus-4-8": { input: 5, output: 25, cacheWrite: 6.25, cacheRead: 0.5 },
  "claude-sonnet-5-5": { input: 2, output: 10, cacheWrite: 2.5, cacheRead: 0.1 },
  "claude-fable-5-2": { input: 8, output: 40, cacheWrite: 10, cacheRead: 0.2 },
};
const DEFAULT_PRICE: Price = { input: 4, output: 20, cacheWrite: 5, cacheRead: 0.2 };

/** Mois UTC `AAAA-MM` d'un instant en secondes Unix. */
export function monthOf(seconds: number): string {
  return new Date(seconds * 1000).toISOString().slice(0, 7);
}

function count(value: number | null | undefined): number {
  return typeof value === "number" && Number.isFinite(value) && value > 0 ? Math.round(value) : 0;
}

/** Coût en millionièmes de dollar : jetons × dollars par million. */
export function costMicros(model: string, usage: Anthropic.Beta.Messages.BetaUsage): number {
  const price = PRICES[model] ?? DEFAULT_PRICE;
  return Math.round(
    count(usage.input_tokens) * price.input +
      count(usage.output_tokens) * price.output +
      count(usage.cache_creation_input_tokens) * price.cacheWrite +
      count(usage.cache_read_input_tokens) * price.cacheRead,
  );
}

/** Compteur d'un usage : ajoute chaque réponse au mois en cours. */
export function aiMeter(env: Env, kind: AiUse, now: number): Meter {
  return async (model, usage) => {
    try {
      await env.DB.prepare(
        `INSERT INTO ai_usage (month, kind, calls, input_tokens, output_tokens, cache_write_tokens, cache_read_tokens, cost_micros)
         VALUES (?1, ?2, 1, ?3, ?4, ?5, ?6, ?7)
         ON CONFLICT (month, kind) DO UPDATE SET calls = calls + 1,
           input_tokens = input_tokens + ?3, output_tokens = output_tokens + ?4,
           cache_write_tokens = cache_write_tokens + ?5, cache_read_tokens = cache_read_tokens + ?6,
           cost_micros = cost_micros + ?7`,
      )
        .bind(
          monthOf(now),
          kind,
          count(usage.input_tokens),
          count(usage.output_tokens),
          count(usage.cache_creation_input_tokens),
          count(usage.cache_read_input_tokens),
          costMicros(model, usage),
        )
        .run();
    } catch (error) {
      // Un compteur manqué ne doit jamais faire échouer l'appel à Claude.
      console.warn("ai usage not recorded", error instanceof Error ? error.name : typeof error);
    }
  };
}
