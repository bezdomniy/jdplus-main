import { useEffect, useMemo, useState } from "react";
import { TsChart } from "../charts/TsChart";
import { PayloadView } from "../components/PayloadView";
import { TsGrid } from "../components/TsGrid";
import { call } from "../engine/engine";
import type { Payload, Series } from "../model";

interface Option {
  key: string;
  label: string;
  value: number | boolean | string;
  choices?: string[];
}

const LOG: Option = { key: "log", label: "Log", value: false };
const DIFF: Option = { key: "diff", label: "Differencing", value: 1 };
const LAG: Option = { key: "lag", label: "Differencing lag", value: 1 };
const YEARS: Option = { key: "lastYears", label: "Last years (0 = all)", value: 0 };
const TRAMO: Option = { key: "spec", label: "Specification", value: "TRfull", choices: ["TR0", "TR1", "TR2", "TR3", "TR4", "TR5", "TRfull"] };

/** Tools on raw series. Those with an operation are computed by the engine. */
export const TOOLS: Record<string, { title: string; op?: string; options: Option[]; multiple?: boolean }> = {
  chart: { title: "Chart", options: [], multiple: true },
  grid: { title: "Grid", options: [], multiple: true },
  growth: { title: "Growth chart", options: [{ key: "kind", label: "Growth", value: "Previous period", choices: ["Previous period", "Previous year"] }, YEARS], multiple: true },
  aggregation: { title: "Aggregation", op: "aggregation", options: [], multiple: true },
  differencing: { title: "Differencing", op: "differencing", options: [LOG, DIFF, LAG] },
  spectrum: { title: "Periodogram and auto-regressive spectrum", op: "spectrum", options: [LOG, DIFF, LAG, YEARS] },
  tukey: { title: "Tukey spectrum", op: "tukey", options: [LOG, DIFF, LAG, { ...YEARS, value: 12 }, { key: "window", label: "Window", value: "Tukey", choices: ["Square", "Welch", "Tukey", "Bartlett", "Hamming", "Parzen"] }, { key: "windowLength", label: "Window length (0 = auto)", value: 0 }, { key: "taper", label: "Taper", value: 0 }] },
  seasonality: { title: "Seasonality tests", op: "seasonality", options: [LOG, DIFF, { ...YEARS, value: 10 }] },
  canovahansen: { title: "Canova-Hansen test", op: "canovahansen", options: [LOG, { key: "trend", label: "Trend", value: false }, { key: "lag1", label: "Lag 1", value: true }, { key: "truncationLag", label: "Truncation lag", value: 36 }] },
  outliers: { title: "Outliers detection", op: "outliers", options: [TRAMO] },
  checklast: { title: "Check last observations", op: "checklast", options: [TRAMO, { key: "count", label: "Last observations", value: 1 }] },
};

type Params = Record<string, Option["value"]>;

export function ToolView({ name, dragged, initial }: { name: string; dragged: () => Series[]; initial: Series[] }) {
  const tool = TOOLS[name];
  const [series, setSeries] = useState(initial);
  const [index, setIndex] = useState(0);
  const [params, setParams] = useState<Params>(() => Object.fromEntries(tool.options.map((o) => [o.key, o.value])));
  const input = useMemo(() => (tool.multiple ? series : series.slice(index, index + 1)), [series, index, tool]);

  return (
    <div className="column" onDragOver={(event) => event.preventDefault()}
      onDrop={(event) => {
        event.preventDefault();
        const items = dragged();
        setSeries((o) => (name === "chart" || name === "grid" || name === "aggregation" ? [...o, ...items.filter((i) => !o.includes(i))] : items));
        setIndex(0);
      }}>
      <div className="toolbar">
        {!tool.multiple && series.length > 0 && (
          <select aria-label="Series" value={index} onChange={(event) => setIndex(Number(event.target.value))}>{series.map((o, i) => <option key={i} value={i}>{o.name}</option>)}</select>
        )}
        {tool.options.map(({ key, label, choices, value }) => (
          <label key={key}>
            {label}{" "}
            {choices ? <select value={params[key] as string} onChange={(event) => setParams({ ...params, [key]: event.target.value })}>{choices.map((o) => <option key={o}>{o}</option>)}</select>
              : typeof value === "boolean" ? <input type="checkbox" checked={params[key] as boolean} onChange={(event) => setParams({ ...params, [key]: event.target.checked })} />
              : <input type="number" min={0} step={key === "taper" ? 0.05 : 1} value={params[key] as number} onChange={(event) => setParams({ ...params, [key]: Number(event.target.value) })} />}
          </label>
        ))}
        <span className="spacer" />
        {tool.multiple && series.length > 0 && <button onClick={() => setSeries([])}>Clear</button>}
      </div>
      <div className="content">
        {input.length === 0 ? <div className="message">Drop series here</div>
          : tool.op ? <ToolResult op={tool.op} series={input} params={params} title={tool.title} />
          : name === "grid" ? <TsGrid series={input} title={tool.title} />
          : name === "growth" ? <GrowthChart series={input} params={params} />
          : <TsChart series={input} />}
      </div>
    </div>
  );
}

function ToolResult({ op, series, params, title }: { op: string; series: Series[]; params: Params; title: string }) {
  const [payload, setPayload] = useState<Payload>();
  useEffect(() => {
    let obsolete = false;
    // avoids a computation at each key stroke
    const timer = setTimeout(() => call<Payload>({ op: "tool", name: op, series, params }).then(
      (result) => !obsolete && setPayload(result),
      (ex: Error) => !obsolete && setPayload({ type: "message", text: ex.message }),
    ), 150);
    return () => {
      obsolete = true;
      clearTimeout(timer);
    };
  }, [op, series, params]);
  if (!payload) return <div className="message">Computing…</div>;
  return <PayloadView payload={payload} title={title} />;
}

function GrowthChart({ series, params }: { series: Series[]; params: Params }) {
  const items = useMemo(() => series.map((o): Series => {
    const lag = params.kind === "Previous year" ? o.freq : 1;
    const growth = o.values.map((value, i) => {
      const previous = o.values[i - lag];
      return value === null || previous === null || previous === undefined || previous === 0 ? null : 100 * (value / previous - 1);
    });
    const drop = Math.max(lag, Number(params.lastYears) > 0 ? growth.length - Number(params.lastYears) * o.freq : 0);
    const start = o.year * o.freq + o.pos + drop;
    return { name: `${o.name} (%)`, freq: o.freq, year: Math.floor(start / o.freq), pos: start % o.freq, values: growth.slice(drop) };
  }), [series, params]);
  return <TsChart series={items} bars={items.length === 1} levels={[0]} />;
}
