import { useMemo, useState } from "react";
import { download, seriesRows, toDelimited } from "../io/exporter";
import { formatNumber, periodLabel, periodName, type Series, timeOf } from "../model";

const inForecasts = (series: Series, index: number) => (series.beg !== undefined && index < series.beg) || (series.end !== undefined && index >= series.end);

/** Values of the series: periods in rows or, for a single series, one row per year. */
export function TsGrid({ series, title = "series" }: { series: Series[]; title?: string }) {
  const [single, setSingle] = useState<number>(series.length === 1 ? 0 : -1);
  const current = single >= 0 ? series[Math.min(single, series.length - 1)] : undefined;

  return (
    <div className="grid-panel">
      <div className="toolbar small">
        <select value={single} onChange={(event) => setSingle(Number(event.target.value))} aria-label="Displayed series">
          <option value={-1}>All series</option>
          {series.map((o, i) => <option key={i} value={i}>{o.name}</option>)}
        </select>
        <button onClick={() => navigator.clipboard.writeText(toDelimited(seriesRows(series), "\t"))} title="Copy the values, to paste them in a spreadsheet">Copy</button>
        <button onClick={() => download(`${title}.csv`, toDelimited(seriesRows(series)), "text/csv")}>Export CSV</button>
      </div>
      <div className="scroll">{current ? <YearTable series={current} /> : <PeriodTable series={series} />}</div>
    </div>
  );
}

function YearTable({ series }: { series: Series }) {
  const { freq, year, pos, values } = series;
  const years = Math.ceil((pos + values.length) / freq);
  return (
    <table className="ts-grid">
      <thead><tr><th />{Array.from({ length: freq }, (_, p) => <th key={p}>{periodName(freq, p)}</th>)}</tr></thead>
      <tbody>
        {Array.from({ length: years }, (_, k) => (
          <tr key={k}>
            <th>{year + k}</th>
            {Array.from({ length: freq }, (_, p) => {
              const index = k * freq + p - pos;
              return <td key={p} className={inForecasts(series, index) ? "forecast" : undefined}>{formatNumber(values[index])}</td>;
            })}
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function PeriodTable({ series }: { series: Series[] }) {
  const { rows, columns } = useMemo(() => {
    const labels = new Map<number, string>();
    const maps = series.map((s) => new Map(s.values.map((_, i) => {
      const month = Math.round(timeOf(s, i) * 12);
      if (!labels.has(month)) labels.set(month, periodLabel(s, i));
      return [month, i];
    })));
    return { rows: [...labels].sort((a, b) => a[0] - b[0]), columns: maps };
  }, [series]);
  return (
    <table className="ts-grid">
      <thead><tr><th />{series.map((s, i) => <th key={i}>{s.name}</th>)}</tr></thead>
      <tbody>
        {rows.map(([month, label]) => (
          <tr key={month}>
            <th>{label}</th>
            {series.map((s, i) => {
              const index = columns[i].get(month);
              return <td key={i} className={index !== undefined && inForecasts(s, index) ? "forecast" : undefined}>{index === undefined ? "" : formatNumber(s.values[index])}</td>;
            })}
          </tr>
        ))}
      </tbody>
    </table>
  );
}
