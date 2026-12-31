import type { Series } from "../model";
import { timeOf } from "../model";

export function download(name: string, content: BlobPart, type = "text/plain") {
  const url = URL.createObjectURL(new Blob([content], { type }));
  const link = document.createElement("a");
  link.href = url;
  link.download = name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

const quote = (text: string, separator: string) => (text.includes(separator) || /["\n]/.test(text) ? `"${text.replaceAll('"', '""')}"` : text);

export const toDelimited = (rows: (string | number | null)[][], separator = ",") =>
  rows.map((row) => row.map((cell) => quote(cell === null ? "" : String(cell), separator)).join(separator)).join("\n");

/** One column per series, first date of the periods in the first column. */
export function seriesRows(series: Series[]): (string | number | null)[][] {
  const times = new Map<number, string>();
  const columns = series.map((s) => {
    const column = new Map<number, number | null>();
    s.values.forEach((value, i) => {
      const month = Math.round(timeOf(s, i) * 12);
      times.set(month, `${Math.floor(month / 12)}-${String((month % 12) + 1).padStart(2, "0")}-01`);
      column.set(month, value);
    });
    return column;
  });
  const sorted = [...times.keys()].sort((a, b) => a - b);
  return [["Date", ...series.map((s) => s.name)], ...sorted.map((month) => [times.get(month)!, ...columns.map((column) => column.get(month) ?? null)])];
}
