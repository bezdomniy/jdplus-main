import type { Series } from "../model";
import { newId } from "../model";
import type { Source } from "../store";
import { sheetKey, sheetOrigin, textKey, xmlKey, xmlOrigin } from "./links";
import samples from "./samples.json";

type Cell = string | number | boolean | Date | null | undefined;

export const sampleSource = (): Source => ({ id: newId(), name: "Samples", collections: [{ name: "Monthly series", series: samples as Series[] }] });

/** Reads a delimited text, Excel or JDemetra+ xml file. */
export async function importFile(file: File): Promise<Source> {
  const extension = file.name.split(".").pop()?.toLowerCase();
  const source: Source = { id: newId(), name: file.name, collections: [] };
  if (extension === "xlsx") {
    const { default: readSheets } = await import("read-excel-file/browser");
    for (const { sheet, data } of await readSheets(file)) {
      const series = parseTable(data as Cell[][]).map(({ column: _, header, ...o }): Series => ({
        ...o,
        // the desktop application also gives names to the columns without header, but not the same ones
        ...(header && { key: sheetKey(file.name, sheet, header), origin: sheetOrigin(file.name, sheet, header) }),
      }));
      if (series.length > 0) source.collections.push({ name: sheet, series });
    }
  } else if (extension === "xml") {
    source.collections = parseXml(await file.text(), file.name);
  } else {
    const series = parseTable(parseDelimited(await file.text())).map(({ column, header: _, ...o }): Series => ({ ...o, key: textKey(file.name, column) }));
    source.collections = [{ name: file.name, series }];
  }
  if (source.collections.every((o) => o.series.length === 0)) {
    throw new Error(`No time series found in ${file.name}: the first column (or row) must contain dates`);
  }
  return source;
}

/** Detects the separator, then splits the lines, with support for quoted fields. */
export function parseDelimited(text: string): string[][] {
  const lines = text.replace(/^\uFEFF/, "").split(/\r?\n/).filter((line) => line.trim() !== "");
  const count = (sep: string) => Math.min(...lines.slice(0, 20).map((line) => line.split(sep).length));
  const separator = ["\t", ";", ",", "|"].reduce((a, b) => (count(b) > count(a) ? b : a));
  const rows = lines.map((line) => splitLine(line, separator));
  // decimal commas can only be used with another separator
  return separator === "," ? rows : rows.map((row) => row.map((cell) => (/^\s*-?\d+,\d+\s*$/.test(cell) ? cell.replace(",", ".") : cell)));
}

function splitLine(line: string, separator: string): string[] {
  if (!line.includes('"')) return line.split(separator);
  const result: string[] = [];
  let current = "", quoted = false;
  for (let i = 0; i < line.length; i++) {
    const c = line[i];
    if (c === '"') {
      if (quoted && line[i + 1] === '"') current += line[i++];
      else quoted = !quoted;
    } else if (c === separator && !quoted) {
      result.push(current);
      current = "";
    } else current += c;
  }
  return [...result, current];
}

/** Month index since year 0, or null if the cell is not a date. */
export function parseDate(cell: Cell): number | null {
  if (cell instanceof Date) return cell.getUTCFullYear() * 12 + cell.getUTCMonth();
  if (typeof cell !== "string") return null;
  const text = cell.trim();
  const month = (year: string, m: number) => (m >= 1 && m <= 12 ? Number(year) * 12 + m - 1 : null);
  let match;
  if ((match = /^(\d{4})[-/.]?[QT]([1-4])$/i.exec(text))) return month(match[1], Number(match[2]) * 3 - 2);
  if ((match = /^[QT]([1-4])[-/. ](\d{4})$/i.exec(text))) return month(match[2], Number(match[1]) * 3 - 2);
  if ((match = /^(\d{4})[-/.]?M(\d{1,2})$/i.exec(text))) return month(match[1], Number(match[2]));
  if ((match = /^(\d{4})[-/.](\d{1,2})(?:[-/.]\d{1,2})?(?:[T ].*)?$/.exec(text))) return month(match[1], Number(match[2]));
  if ((match = /^(\d{1,2})[-/.](\d{1,2})[-/.](\d{4})$/.exec(text))) {
    // day first, unless it is impossible
    return Number(match[2]) > 12 ? month(match[3], Number(match[1])) : month(match[3], Number(match[2]));
  }
  if ((match = /^(\d{1,2})[-/.](\d{4})$/.exec(text))) return month(match[2], Number(match[1]));
  if ((match = /^(?:\d{1,2}[- ])?([A-Za-z]{3})[a-z]*[- ](\d{4})$/.exec(text))) {
    const index = "janfebmaraprmayjunjulaugsepoctnovdec".indexOf(match[1].toLowerCase());
    return index >= 0 && index % 3 === 0 ? month(match[2], index / 3 + 1) : null;
  }
  return null;
}

function parseNumber(cell: Cell): number | null {
  if (typeof cell === "number") return cell;
  if (typeof cell !== "string" || cell.trim() === "") return null;
  const result = Number(cell.replace(/\s/g, ""));
  return Number.isFinite(result) ? result : null;
}

/** Series with its position and its title in the table */
type Column = Series & { column: number; header: string };

/** Series in columns (dates in the first column) or in rows (dates in the first row). */
export function parseTable(rows: Cell[][]): Column[] {
  const datesInColumn = rows.filter((row) => parseDate(row[0]) !== null).length;
  const datesInRow = Math.max(0, ...rows.slice(0, 3).map((row) => row.filter((cell) => parseDate(cell) !== null).length));
  if (datesInRow > datesInColumn) {
    const width = Math.max(...rows.map((row) => row.length));
    return parseTable(Array.from({ length: width }, (_, j) => rows.map((row) => row[j])));
  }
  if (datesInColumn < 2) return [];
  const first = rows.findIndex((row) => parseDate(row[0]) !== null);
  const data = rows.slice(first).filter((row) => parseDate(row[0]) !== null);
  const width = Math.max(...data.map((row) => row.length));
  const headers = rows.slice(0, first);
  const result: Column[] = [];
  for (let j = 1; j < width; j++) {
    // the parts of a name are on several lines in the desktop application
    const header = headers.map((row) => row[j]).filter((o) => o !== null && o !== undefined && o !== "").join("\n");
    const series = toSeries(header.replaceAll("\n", " ") || `S${j}`, data.map((row) => [parseDate(row[0])!, parseNumber(row[j])]));
    if (series) result.push({ ...series, column: j - 1, header });
  }
  return result;
}

/** Guesses the frequency from the observed periods; the missing observations are null. */
export function toSeries(name: string, observations: [number, number | null][]): Series | null {
  const values = new Map(observations.filter((o): o is [number, number] => o[1] !== null));
  const months = [...values.keys()].sort((a, b) => a - b);
  if (months.length < 2) return null;
  let step = 12;
  for (let i = 1; i < months.length; i++) step = gcd(step, months[i] - months[i - 1]);
  const start = Math.floor(months[0] / step), end = Math.floor(months[months.length - 1] / step);
  const result: (number | null)[] = new Array(end - start + 1).fill(null);
  values.forEach((value, month) => (result[Math.floor(month / step) - start] = value));
  const freq = 12 / step;
  return { name, freq, year: Math.floor(start / freq), pos: start % freq, values: result };
}

const gcd = (a: number, b: number): number => (b === 0 ? a : gcd(b, a % b));

/** Xml files of JDemetra+: tsworkspace / timeseries / tscollection / data / ts / tsdata */
function parseXml(text: string, file: string): Source["collections"] {
  const doc = new DOMParser().parseFromString(text, "text/xml");
  if (doc.querySelector("parsererror")) throw new Error("Invalid xml file");
  const elements = (parent: ParentNode, name: string) => [...parent.querySelectorAll("*")].filter((o) => o.localName.toLowerCase() === name);
  const attribute = (o: Element, name: string) => [...o.attributes].find((a) => a.localName.toLowerCase() === name)?.value;
  const read = (parent: ParentNode, collection: number): Series[] => {
    const positions = new Map(elements(parent, "ts").map((o, i) => [o, i]));
    return elements(parent, "tsdata").flatMap((data) => {
      const freq = Number(attribute(data, "freq") ?? attribute(data, "frequency"));
      const year = Number(attribute(data, "ystart") ?? attribute(data, "firstyear"));
      const pos = Number(attribute(data, "pstart") ?? attribute(data, "firstperiod") ?? 1) - 1;
      const values = (elements(data, "data")[0] ?? elements(data, "values")[0])?.textContent?.trim().split(/\s+/).map((o) => (Number.isFinite(Number(o)) ? Number(o) : null));
      const position = positions.get(data.parentElement!);
      const link = position === undefined ? undefined : { key: xmlKey(file, collection, position), origin: xmlOrigin(file, collection, position) };
      return freq > 0 && year > 0 && values ? [{ name: attribute(data.parentElement!, "name") ?? "series", freq, year, pos, values, ...link }] : [];
    });
  };
  const collections = elements(doc, "tscollection").map((o, i) => ({ name: attribute(o, "name") ?? `Collection ${i + 1}`, series: read(o, i) }));
  return collections.length > 0 ? collections : [{ name: "Series", series: read(doc, 0) }];
}
