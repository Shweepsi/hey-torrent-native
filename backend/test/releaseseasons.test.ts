import { describe, expect, it } from "vitest";
import { releaseSeasons } from "../src/releaseseasons";

describe("saisons d'une release", () => {
  it.each<[string, number[] | null]>([
    ["La.Serie.S01.MULTI.VFF.2160p.WEBRip.x265-Equipe", [1]],
    ["La.Serie.S1.1080p", [1]],
    ["La.Serie.S01-S03.MULTi", [1, 2, 3]],
    ["La.Serie.S01-03.MULTi", [1, 2, 3]],
    ["La.Serie.S01S02.MULTi", [1, 2]],
    ["La.Serie.S01S02S03.MULTi", [1, 2, 3]],
    ["La.Serie.S01.S03.MULTi", [1, 3]],
    ["La Série Saison 2 MULTi", [2]],
    ["La Série (Saisons 1 à 3) VF", [1, 2, 3]],
    ["La Série Saisons 1 et 2 VF", [1, 2]],
    ["The Show Season 4 Complete", [4]],
    ["La.Serie.S02E01-E10.MULTi", [2]],
    ["La.Serie.S02E01E02.MULTi", [2]],
    ["La.Serie.S02E05.MULTi", []],
    ["La.Serie.S01.MULTi + La.Serie.S02.MULTi", [1, 2]],
    ["La.Serie.S01.1080p.WEB.H264", [1]],
    ["La.Serie.S01.2160p", [1]],
    ["La.Serie.S01 - 2160p", [1]],
    ["La.Serie.INTEGRALE.MULTi", null],
    ["La.Serie.S01.MULTi + La.Serie.INTEGRALE", null],
    ["Les100.1080p", null],
  ])("%s", (title, seasons) => {
    expect(releaseSeasons(title)).toEqual(seasons);
  });
});
