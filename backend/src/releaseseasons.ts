/**
 * Saisons contenues dans une release, d'après son nom. Sert à savoir ce qui
 * est parti quand l'envoi vient du téléphone, qui ne donne que le nom.
 */

/** Nom en minuscules, sans accent ni ponctuation ; `S01S02` devient `s01 s02`. */
const words = (title: string) =>
  title
    .normalize("NFD")
    .replace(/\p{M}/gu, "")
    .toLowerCase()
    .replace(/[^a-z0-9+&-]+/g, " ")
    .replace(/(?<![a-z])(s[0-9]{1,2})(?=s[0-9])/g, "$1 ");

const MAX_SEASON = 99;

function range(from: number, to: number): number[] {
  if (to < from || to > MAX_SEASON) return [from];
  return Array.from({ length: to - from + 1 }, (_, index) => from + index);
}

/**
 * Saisons d'un nom : `S01`, `S01-S03`, `S01S02`, `Saison 2`, `Saisons 1 à 3`,
 * `S02E01-E10` (suite d'épisodes : la saison). Un épisode seul ne compte pour
 * aucune saison (liste vide). `null` : le nom ne dit rien (intégrale, nom
 * libre), la release vaut pour toute la demande.
 */
function seasonsInName(name: string): number[] | null {
  const text = words(name);
  const found = new Set<number>();
  let episodeOnly = false;
  // Chaque marqueur, avec la suite qui en fait une plage de saisons ou d'épisodes.
  for (const match of text.matchAll(/(?<![a-z0-9])s([0-9]{1,2})(?:( ?- ?s?)([0-9]{1,2})(?![0-9a-z])|(e[0-9]{1,4}(?:(?: ?- ?e?|e)[0-9]{1,4})*))?(?=[^0-9]|$)/g)) {
    const season = Number(match[1]);
    if (match[4] !== undefined) {
      if (/^e[0-9]+$/.test(match[4])) episodeOnly = true;
      else found.add(season);
    } else if (match[3] !== undefined) {
      for (const number of range(season, Number(match[3]))) found.add(number);
    } else {
      found.add(season);
    }
  }
  for (const match of text.matchAll(/(?<![a-z])(?:saisons?|seasons?) ?([0-9]{1,2})(?![0-9])(?:( ?(?:-|a|to) ?)([0-9]{1,2})(?![0-9])|((?: ?(?:et|and|&|\+) ?[0-9]{1,2}(?![0-9]))+))?/g)) {
    const season = Number(match[1]);
    for (const number of match[3] === undefined ? [season] : range(season, Number(match[3]))) found.add(number);
    for (const extra of (match[4] ?? "").matchAll(/[0-9]+/g)) found.add(Number(extra[0]));
  }
  if (found.size > 0) return [...found].sort((a, b) => a - b);
  return episodeOnly ? [] : null;
}

/** Séparateur des noms envoyés pour une même demande (`release_title`). */
export const TITLE_SEPARATOR = " + ";

/** Saisons de toutes les releases envoyées (`release_title`) ; `null` : toute la demande. */
export function releaseSeasons(releaseTitle: string): number[] | null {
  const union = new Set<number>();
  for (const name of releaseTitle.split(TITLE_SEPARATOR)) {
    const seasons = seasonsInName(name);
    if (seasons === null) return null;
    for (const season of seasons) union.add(season);
  }
  return [...union].sort((a, b) => a - b);
}
