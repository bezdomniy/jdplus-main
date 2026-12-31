import type { Series } from "../model";
import type { Source, Workspace } from "../store";

/**
 * Links between the series and the files that contain them. The browser can't open a file from its path: the user selects
 * the files again, and the series are found with the name of the file and their position or name.
 */

const fileName = (path: string) => path.split(/[\\/]/).at(-1)!;
/** The format of a spreadsheet may have been changed (xls, xlsx...) */
const withoutExtension = (name: string) => name.replace(/\.[^.]*$/, "");
const normalize = (text: string) => text.trim().replace(/\s+/g, " ");

const toKey = (type: string, ...parts: (string | number)[]) => JSON.stringify([type, ...parts]);
export const xmlKey = (file: string, collection: number, series: number) => toKey("xml", fileName(file).toLowerCase(), collection, series);
export const textKey = (file: string, series: number) => toKey("txt", fileName(file).toLowerCase(), series);
export const sheetKey = (file: string, sheet: string, series: string) =>
  toKey("sheet", withoutExtension(fileName(file)).toLowerCase(), normalize(sheet.replace(/^'(.*)'$/, "$1").replace(/\$$/, "")), normalize(series));

// the desktop application writes the spaces as "+"
const encode = (value: string | number) => encodeURIComponent(value).replaceAll("%20", "+");
const decode = (text: string) => decodeURIComponent(text.replaceAll("+", " "));

function toId(file: string, series: Record<string, string | number>) {
  const params = Object.entries(series).map(([key, value]) => `${key}=${encode(value)}`).join("&");
  return `SERIES?file=${encode(file)}#${params}`;
}

/** Links that the desktop application can follow, if the folder of the file is known there. */
export const xmlOrigin = (file: string, collection: number, series: number): Series["origin"] =>
  ({ source: "Xml", id: `demetra://tsprovider/Xml/20111201/${toId(file, { collectionIndex: collection, seriesIndex: series })}` });
export const sheetOrigin = (file: string, sheet: string, series: string): Series["origin"] =>
  ({ source: "XCLPRVDR", id: `demetra://tsprovider/XCLPRVDR/20111201/${toId(file, { seriesName: series, sheetName: sheet })}` });

interface Link {
  key?: string;
  file: string;
}

const parameters = (text = "") =>
  Object.fromEntries(text.split("&").map((o) => [o.slice(0, o.indexOf("=")), decode(o.slice(o.indexOf("=") + 1))]));

/** @returns nothing if the series doesn't come from a file */
export function linkOf({ key, origin }: Series): Link | undefined {
  if (key) return { key, file: JSON.parse(key)[1] };
  const meta = origin?.meta;
  const provider = origin?.source ?? meta?.["@source"] ?? meta?.["tsmoniker.source"];
  const id = (origin?.source ? origin.id : undefined) ?? meta?.["@id"] ?? meta?.["tsmoniker.id"];
  if (!provider || !id) return undefined;
  try {
    const match = /^demetra:\/\/tsprovider\/[^?]*\?([^#]*)#(.*)$/.exec(id);
    const params = match && { ...parameters(match[1]), ...parameters(match[2]) };
    if (provider === "Xml") {
      const [file, collection, series] = params ? [params.file, params.collectionIndex, params.seriesIndex] : id.split("@");
      return { file: fileName(file), key: xmlKey(file, Number(collection), Number(series)) };
    }
    if (provider === "Txt") {
      const [file, series] = params ? [params.file, params.seriesIndex] : id.split("@");
      return { file: fileName(file), key: textKey(file, Number(series)) };
    }
    if (provider === "XCLPRVDR") {
      const legacy = /^<<(.*?)>><<(.*?)>><<(.*)>>$/s.exec(id);
      const [file, sheet, series] = params ? [params.file, params.sheetName, params.seriesName] : legacy!.slice(1);
      // in the old versions, a series could be identified by its position
      return { file: fileName(file), key: !params && /^\d+$/.test(series) ? undefined : sheetKey(file, sheet, series) };
    }
  } catch {
    // invalid identifier
  }
  return undefined;
}

/** Places of the workspace where a series is used. */
function* uses(workspace: Workspace): Generator<{ series: Series; label: string; set: (series: Series) => void }> {
  for (const batch of workspace.batches) for (const item of batch.items) yield { series: item.series, label: `${batch.name}: ${item.series.name}`, set: (o) => void (item.series = o) };
  for (const document of workspace.documents) if (document.series) yield { series: document.series, label: document.name, set: (o) => void (document.series = o) };
  for (const [group, variables] of Object.entries(workspace.variables)) {
    for (const [name, series] of Object.entries(variables)) {
      yield { series, label: `${group}.${name}`, set: (o) => void (workspace.variables[group] = { ...workspace.variables[group], [name]: o }) };
    }
  }
}

/** Names of the files used by the workspace. */
export const linkedFiles = (workspace: Workspace): string[] => {
  const files = new Map<string, string>();
  for (const { series } of uses(workspace)) {
    const file = linkOf(series)?.file;
    if (file) files.set(file.toLowerCase(), file);
  }
  return [...files.values()].sort();
};

const today = () => new Date(Date.now() - new Date().getTimezoneOffset() * 60_000).toISOString().slice(0, 10);

/**
 * Replaces the data of the workspace by those of the same series in the sources.
 *
 * @returns the number of series found, the series that are missing in these files, and the files that have not been given
 */
export function refreshSeries(workspace: Workspace, sources: Source[]) {
  const available = new Map<string, Series | null>();
  const files = new Set<string>();
  for (const source of sources) {
    for (const series of source.collections.flatMap((o) => o.series)) {
      // an ambiguous name can't be used
      if (series.key) available.set(series.key, available.has(series.key) ? null : series);
    }
    files.add(source.name.toLowerCase()).add(withoutExtension(source.name.toLowerCase()));
  }
  let count = 0;
  const missing: string[] = [], otherFiles = new Set<string>();
  for (const { series, label, set } of uses(workspace)) {
    const link = linkOf(series);
    if (!link) continue;
    const found = link.key ? available.get(link.key) : undefined;
    if (found && (series.values.length === 0 || found.freq === series.freq)) {
      const { freq, year, pos, values } = found;
      const origin = series.origin?.meta?.["@timestamp"] ? { ...series.origin, meta: { ...series.origin.meta, "@timestamp": today() } } : series.origin;
      set({ ...series, freq, year, pos, values, origin });
      count++;
    } else if (files.has(link.file.toLowerCase()) || (link.key?.startsWith('["sheet"') && files.has(withoutExtension(link.file.toLowerCase())))) missing.push(label);
    else otherFiles.add(link.file);
  }
  return { count, missing, otherFiles: [...otherFiles] };
}
