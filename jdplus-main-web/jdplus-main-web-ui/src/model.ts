/** Monthly, quarterly... series; `pos` is the 0-based position of the first period in its year. */
export interface Series {
  name: string;
  freq: number;
  year: number;
  pos: number;
  values: (number | null)[];
  /** Range of the actual data, when the series contains backcasts or forecasts. */
  beg?: number;
  end?: number;
  /** What the desktop application needs to find the series again, or what it has saved with it */
  origin?: { name?: string; source?: string; id?: string; meta?: Record<string, string> };
  /** Position of the series in an imported file */
  key?: string;
}

export interface XY {
  name: string;
  x: number[];
  y: (number | null)[];
}

export interface FunctionTab {
  name: string;
  kind: "continuous" | "discrete";
  items: XY[];
}

export interface SiData {
  seasonal: Series;
  si?: Series;
}

export type Payload =
  | { type: "message"; text: string }
  | { type: "html"; html: string }
  | { type: "table" | "chart" | "residuals"; series: Series[] }
  | { type: "summary"; html: string; series: Series[]; si?: SiData }
  | ({ type: "si" } & SiData)
  | { type: "distribution"; values: number[]; acf: number[]; pacf: number[]; bound: number }
  | { type: "estimation"; series: Series; lower: Series; upper: Series }
  | { type: "spectrum"; freq: number; periodogram?: XY; autoregressive?: XY; tukey?: XY; seasonal: number[]; tradingDays: number[] }
  | { type: "canovaHansen"; item: XY }
  | { type: "slidingSpans"; series: Series[]; threshold: number; abnormal: number; count: number; html: string }
  | { type: "revisions"; last: Series; initial: Series; revisions: Series; html: string }
  | { type: "stability"; items: { name: string; labels: string[]; values: (number | null)[] }[] }
  | { type: "benchmarking"; series: Series[]; differences: Series; html: string }
  | { type: "surface"; x: number[]; y: number[]; z: (number | null)[][]; xName: string; yName: string; point: number[] }
  | { type: "functions"; tabs: FunctionTab[]; html?: string };

export type MethodId = "X13" | "TRAMOSEATS" | "TRAMO" | "REGARIMA";

export interface MethodInfo {
  id: MethodId;
  label: string;
  specifications: string[];
}

export const METHOD_LABELS: Record<MethodId, string> = {
  X13: "X-13",
  TRAMOSEATS: "TRAMO/SEATS",
  TRAMO: "TRAMO",
  REGARIMA: "RegARIMA",
};

export const isSaMethod = (method: MethodId) => method === "X13" || method === "TRAMOSEATS";

/** Name of a default specification or saved state of a customized one. */
export type SpecRef = string | { [key: string]: unknown };

export interface SpecItem {
  name: string;
  path: string;
  type?: string;
  value?: unknown;
  choices?: string[];
  items?: SpecItem[];
}

export interface SpecDescription {
  name: string;
  state: SpecRef;
  items: SpecItem[];
}

export interface DocumentInfo {
  doc: string;
  method: MethodId;
  spec: string;
  valid: boolean;
  views: { path: string[]; async: boolean }[];
}

export interface Holiday {
  type: "fixed" | "easter" | "weekday" | "single" | "event";
  month?: number;
  day?: number;
  offset?: number;
  julian?: boolean;
  place?: number;
  weekday?: number;
  date?: string;
  event?: string;
  weight?: number;
  start?: string;
  end?: string;
}

export interface NationalCalendar {
  holidays: Holiday[];
  /** false: the regression variables are not corrected for their long term mean */
  mean?: boolean;
}

/** The first calendar is used until the date, then the second one. */
export interface ChainedCalendar {
  chained: [string, string];
  date: string;
}

export interface CompositeCalendar {
  composite: { calendar: string; weight: number }[];
}

export type CalendarDefinition = NationalCalendar | ChainedCalendar | CompositeCalendar;

export interface BatchRow {
  valid: boolean;
  spec: string;
  quality?: string;
  warnings?: string[];
  diagnostics?: { category: string; name: string; value: number | null; quality: string }[];
  matrix?: Record<string, string[]>;
  point?: SpecRef;
  /** End of the processed data (excluded), in number of periods since year 0 */
  end?: number;
  series?: Series[];
  error?: string;
}

export interface BatchItem {
  id: string;
  series: Series;
  method: MethodId;
  spec: SpecRef;
  specName: string;
  /** Specification used instead of `spec`, for the refreshed items */
  estimation?: SpecRef;
  /** Refresh policy that has produced `estimation` */
  policy?: string;
  /** Name in the desktop application, if it is not the name of the series */
  name?: string;
  priority?: number;
  /** Other properties, including "comment" */
  meta?: Record<string, string>;
  row?: BatchRow;
}

export const PERIOD_NAMES: Record<number, string[]> = {
  12: ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"],
  4: ["Q1", "Q2", "Q3", "Q4"],
  2: ["H1", "H2"],
};

export function periodName(freq: number, pos: number): string {
  return PERIOD_NAMES[freq]?.[pos] ?? String(pos + 1);
}

export function periodLabel(series: Series, index: number): string {
  const id = series.year * series.freq + series.pos + index;
  const year = Math.floor(id / series.freq);
  return series.freq === 1 ? String(year) : `${periodName(series.freq, id - year * series.freq)} ${year}`;
}

/** End of the series (excluded), in number of periods since year 0. */
export const endOf = (series: Series) => series.year * series.freq + series.pos + series.values.length;

/** Decimal year of the start of a period. */
export const timeOf = (series: Series, index: number) => (series.year * series.freq + series.pos + index) / series.freq;

export function formatNumber(value: number | null | undefined, digits = 6): string {
  if (value === null || value === undefined || Number.isNaN(value)) return "";
  return Number(value.toPrecision(digits)).toLocaleString("en-US", { maximumFractionDigits: 8, useGrouping: false });
}

let counter = 0;
export const newId = () => `${Date.now().toString(36)}${(counter++).toString(36)}`;
