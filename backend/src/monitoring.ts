/**
 * Surveillance des services, vue par la tâche horaire du Worker : Plex, les
 * sources de la recherche automatique, Claude, et la tâche elle-même.
 * qBittorrent, joint par le Worker seulement pour l'envoi automatique (un
 * échec y laisse la demande « à traiter »), est testé par l'app à
 * l'ouverture de l'écran Statistiques.
 *
 * Une panne de plus de 2 h (tout de suite pour une clé Claude refusée)
 * prévient l'administrateur une seule fois ; l'alerte repart à la panne
 * suivante, une fois le service revenu.
 */
import { adminIds } from "./accounts";
import { automationEnabled, type WorkerSettings } from "./adminsettings";
import { devicesOfUsers, pushTo } from "./availability";
import type { Env } from "./env";
import type { PushSender } from "./push";

/** Délai avant l'alerte d'une panne. */
export const ALERT_AFTER = 2 * 3600;
/** Sans passage de la tâche horaire depuis ce délai, elle est en panne. */
export const TASKS_LATE_AFTER = 2 * 3600;

export type ServiceName = "plex" | "sources" | "assistant" | "tasks";
/** `off` : pas réglé ; `unknown` : pas encore vu. */
export type ServiceState = "ok" | "warning" | "down" | "unknown" | "off";

export interface ServiceHealth {
  service: ServiceName;
  state: ServiceState;
  /** Début de la panne en cours, en secondes Unix. */
  since: number | null;
  /** Dernière vérification. */
  checked_at: number | null;
}

interface AutomationRow {
  searched_at: number | null;
  source_reports: string | null;
  assistant_status: string | null;
  plex_synced_at: number | null;
  plex_status: string | null;
  ran_at: number | null;
}

/** Sources vues au dernier passage : combien ont répondu, combien ont échoué. */
function sourcesOf(raw: string | null): { total: number; failed: number } {
  try {
    const parsed: unknown = raw ? JSON.parse(raw) : [];
    if (!Array.isArray(parsed)) return { total: 0, failed: 0 };
    const reports = parsed.filter((r): r is { failure?: unknown } => typeof r === "object" && r !== null);
    return { total: reports.length, failed: reports.filter((r) => r.failure != null).length };
  } catch {
    return { total: 0, failed: 0 };
  }
}

const ASSISTANT_STATES: Record<string, ServiceState> = { ok: "ok", auth_failed: "down", unavailable: "warning" };

/** États des services, tels que la tâche horaire les a vus. */
export async function serviceStates(env: Env, settings: WorkerSettings | null, now: number): Promise<ServiceHealth[]> {
  const [row, alerts] = await Promise.all([
    env.DB.prepare(
      "SELECT searched_at, source_reports, assistant_status, plex_synced_at, plex_status, ran_at FROM automation WHERE id = 1",
    ).first<AutomationRow>(),
    env.DB.prepare("SELECT service, failing_since FROM service_alerts").all<{ service: string; failing_since: number }>(),
  ]);
  const since = (service: ServiceName) => alerts.results.find((a) => a.service === service)?.failing_since ?? null;

  const plex: ServiceHealth = { service: "plex", state: "off", since: null, checked_at: row?.plex_synced_at ?? null };
  if (settings?.plex) {
    plex.state = !row?.plex_status ? "unknown" : row.plex_status === "ok" ? "ok" : "down";
  }

  const sources: ServiceHealth = { service: "sources", state: "off", since: null, checked_at: row?.searched_at ?? null };
  if (automationEnabled(settings)) {
    const seen = sourcesOf(row?.source_reports ?? null);
    sources.state = seen.total === 0 ? "unknown" : seen.failed === 0 ? "ok" : seen.failed < seen.total ? "warning" : "down";
  }

  const assistant: ServiceHealth = { service: "assistant", state: "off", since: null, checked_at: row?.searched_at ?? null };
  if (settings?.anthropicKey) {
    assistant.state = ASSISTANT_STATES[row?.assistant_status ?? ""] ?? "unknown";
  }

  const ranAt = row?.ran_at ?? null;
  const tasks: ServiceHealth = {
    service: "tasks",
    state: ranAt === null ? "unknown" : now - ranAt > TASKS_LATE_AFTER ? "down" : "ok",
    since: ranAt !== null && now - ranAt > TASKS_LATE_AFTER ? ranAt : null,
    checked_at: ranAt,
  };

  for (const health of [plex, sources, assistant]) {
    if (health.state === "down" || health.state === "warning") health.since = since(health.service);
  }
  return [plex, sources, assistant, tasks];
}

const PUSH_KEYS: Partial<Record<ServiceName, string>> = {
  plex: "push_service_plex_down",
  sources: "push_service_sources_down",
  assistant: "push_service_assistant_down",
};

/**
 * Passage horaire : note le début de chaque panne, prévient l'administrateur
 * d'une panne qui dure, oublie les pannes finies.
 */
export async function watchServices(env: Env, sender: PushSender, settings: WorkerSettings, now: number): Promise<void> {
  const states = await serviceStates(env, settings, now);
  const toAlert: ServiceName[] = [];
  for (const health of states) {
    const bodyKey = PUSH_KEYS[health.service];
    if (!bodyKey) continue;
    // Un avertissement (une source sur deux, Claude indisponible une fois) se suit sans alerte.
    const failing = health.state === "down" || health.state === "warning";
    if (!failing) {
      await env.DB.prepare("DELETE FROM service_alerts WHERE service = ?").bind(health.service).run();
      continue;
    }
    await env.DB.prepare("INSERT INTO service_alerts (service, failing_since) VALUES (?, ?) ON CONFLICT (service) DO NOTHING")
      .bind(health.service, now)
      .run();
    const row = await env.DB.prepare("SELECT failing_since, alerted_at FROM service_alerts WHERE service = ?")
      .bind(health.service)
      .first<{ failing_since: number; alerted_at: number | null }>();
    if (!row || row.alerted_at !== null || health.state !== "down") continue;
    const keyRefused = health.service === "assistant";
    if (keyRefused || now - row.failing_since >= ALERT_AFTER) toAlert.push(health.service);
  }
  if (toAlert.length === 0) return;
  const devices = await devicesOfUsers(env, await adminIds(env), now);
  for (const service of toAlert) {
    await env.DB.prepare("UPDATE service_alerts SET alerted_at = ? WHERE service = ?").bind(now, service).run();
    await pushTo(env, sender, devices, {
      title: "HeyWatchlist",
      bodyKey: PUSH_KEYS[service] ?? "",
      bodyArgs: [],
      collapseKey: `service-${service}`,
      mediaType: "movie",
      tmdbId: 0,
    });
  }
}
