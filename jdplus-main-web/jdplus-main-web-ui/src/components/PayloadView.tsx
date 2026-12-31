import { type ReactNode, useMemo, useState } from "react";
import { Heatmap } from "../charts/Heatmap";
import { SiChart } from "../charts/SiChart";
import { TsChart } from "../charts/TsChart";
import { useSize } from "../charts/useSize";
import { XYChart } from "../charts/XYChart";
import type { Payload, Series, XY } from "../model";
import { Html } from "./Html";
import { Split } from "./Split";
import { TsGrid } from "./TsGrid";

/** Displays the content of a view, as computed by the engine. */
export function PayloadView({ payload, title }: { payload: Payload; title?: string }) {
  switch (payload.type) {
    case "message":
      return <div className="message">{payload.text}</div>;
    case "html":
      return <Html html={payload.html} />;
    case "table":
      return <SeriesView series={payload.series} title={title} mode="table" />;
    case "chart":
      return <SeriesView series={payload.series} title={title} mode="chart" />;
    case "residuals":
      return <Split vertical ratio={0.55}><TsChart series={payload.series} bars /><TsGrid series={payload.series} title={title} /></Split>;
    case "summary":
      return (
        <Split ratio={0.4}>
          <Html html={payload.html} />
          {payload.si ? <Split vertical><TsChart series={payload.series} /><SiChart {...payload.si} /></Split> : <TsChart series={payload.series} />}
        </Split>
      );
    case "si":
      return <SiChart seasonal={payload.seasonal} si={payload.si} />;
    case "estimation":
      return <EstimationView {...payload} />;
    case "distribution":
      return <DistributionView {...payload} />;
    case "spectrum":
      return <SpectrumView {...payload} />;
    case "canovaHansen":
      return <XYChart items={[payload.item]} xLabel="Period" />;
    case "slidingSpans":
      return (
        <Split vertical ratio={0.65}>
          <TsChart series={payload.series} levels={[payload.threshold]} bars />
          <Html html={`<h3>Abnormal values: ${payload.abnormal} of ${payload.count} (threshold ${payload.threshold.toPrecision(3)})</h3>${payload.html}`} />
        </Split>
      );
    case "revisions":
      return (
        <Split vertical ratio={0.6}>
          <TsChart series={[payload.last, payload.initial]} />
          <Split ratio={0.7}><TsChart series={[payload.revisions]} bars levels={[0]} /><Html html={payload.html} /></Split>
        </Split>
      );
    case "stability":
      return <StabilityView items={payload.items} />;
    case "benchmarking":
      return (
        <Split>
          <Split vertical><TsChart series={payload.series} /><TsChart series={[payload.differences]} bars /></Split>
          <Split vertical><TsGrid series={[...payload.series, payload.differences]} title={title} /><Html html={payload.html} /></Split>
        </Split>
      );
    case "surface":
      return payload.y.length > 1
        ? <Heatmap {...payload} />
        : <XYChart items={[{ name: "Objective function", x: payload.x, y: payload.z[0] }]} xLabel={payload.xName} />;
    case "functions": {
      const tabs = Object.fromEntries(payload.tabs.map((tab) => [tab.name, (
        <XYChart key={tab.name} items={tab.items} radians={tab.kind === "continuous"} kind={tab.kind === "continuous" ? "line" : "stems"} xLabel={tab.kind === "continuous" ? "Frequency" : "Lag"} maxY={tab.name === "Spectrum" ? 1 : undefined} />
      )]));
      return payload.html ? <Split vertical><Tabs tabs={tabs} /><Html html={payload.html} /></Split> : <Tabs tabs={tabs} />;
    }
  }
}

export function Tabs({ tabs, initial }: { tabs: Record<string, ReactNode>; initial?: string }) {
  const names = Object.keys(tabs);
  const [current, setCurrent] = useState(initial ?? names[0]);
  const active = names.includes(current) ? current : names[0];
  if (names.length === 1) return <>{tabs[names[0]]}</>;
  return (
    <div className="tabs">
      <div className="tab-bar" role="tablist">
        {names.map((name) => <button key={name} role="tab" aria-selected={name === active} onClick={() => setCurrent(name)}>{name}</button>)}
      </div>
      <div className="tab-content">{tabs[active]}</div>
    </div>
  );
}

function SeriesView({ series, title, mode }: { series: Series[]; title?: string; mode: "table" | "chart" }) {
  if (series.length === 0) return <div className="message">No information for this item</div>;
  return <Tabs key={mode} initial={mode === "table" ? "Table" : "Chart"} tabs={{ Chart: <TsChart series={series} />, Table: <TsGrid series={series} title={title} /> }} />;
}

function EstimationView({ series, lower, upper }: Extract<Payload, { type: "estimation" }>) {
  const band = useMemo(() => ({ lower, upper }), [lower, upper]);
  const items = useMemo(() => [{ ...series, end: series.values.length - lower.values.length }], [series, lower]);
  return <TsChart series={items} band={band} />;
}

function DistributionView({ values, acf, pacf, bound }: Extract<Payload, { type: "distribution" }>) {
  const { histogram, normal } = useMemo(() => {
    const n = values.length, mean = values.reduce((a, b) => a + b, 0) / n;
    const stdev = Math.sqrt(values.reduce((a, b) => a + (b - mean) ** 2, 0) / n);
    const z = values.map((o) => (o - mean) / stdev);
    const count = Math.max(6, Math.ceil(Math.sqrt(n))), min = Math.min(-3, ...z), max = Math.max(3, ...z), width = (max - min) / count;
    const x = Array.from({ length: count }, (_, i) => min + (i + 0.5) * width);
    const bins = new Array<number>(count).fill(0);
    z.forEach((o) => bins[Math.min(count - 1, Math.floor((o - min) / width))]++);
    return {
      histogram: [{ name: "Density of the residuals", x, y: bins.map((o) => o / n / width) }] as XY[],
      normal: { name: "N(0,1)", x, y: x.map((o) => Math.exp((-o * o) / 2) / Math.sqrt(2 * Math.PI)) } as XY,
    };
  }, [values]);
  const lags = useMemo(() => [acf, pacf].map((y, i): XY[] => [{ name: i === 0 ? "Autocorrelation" : "Partial autocorrelation", x: y.map((_, k) => k + 1), y }]), [acf, pacf]);
  const levels = [bound, 0, -bound];
  return (
    <Split vertical>
      <Split><XYChart items={histogram} kind="bars" xLabel="Standardized residual" /><XYChart items={useMemo(() => [histogram[0], normal], [histogram, normal])} kind="line" xLabel="Standardized residual" /></Split>
      <Split><XYChart items={lags[0]} kind="bars" xLabel="Lag" levels={levels} /><XYChart items={lags[1]} kind="bars" xLabel="Lag" levels={levels} /></Split>
    </Split>
  );
}

function SpectrumView({ periodogram, autoregressive, tukey, seasonal, tradingDays }: Extract<Payload, { type: "spectrum" }>) {
  const items = [periodogram, autoregressive, tukey].filter((o): o is XY => !!o);
  const markers = [{ x: seasonal, dashed: false }, { x: tradingDays, dashed: true }];
  return (
    <div className="column">
      <div className="legend">
        <span><i className="swatch line" style={{ background: "var(--marker)" }} />Seasonal frequencies</span>
        <span><i className="swatch line" style={{ background: "var(--series-2)" }} />Trading days frequencies</span>
      </div>
      <Tabs tabs={Object.fromEntries(items.map((o) => [o.name, <SpectrumChart key={o.name} item={o} markers={markers} />]))} />
    </div>
  );
}

function SpectrumChart({ item, markers }: { item: XY; markers: { x: number[]; dashed: boolean }[] }) {
  // the frequency 0 is meaningless once the mean has been removed
  const items = useMemo(() => [{ ...item, y: item.y.map((o, i) => (item.x[i] === 0 ? null : o)) }], [item]);
  return <XYChart items={items} radians markers={markers} xLabel="Frequency" />;
}

function StabilityView({ items }: { items: Extract<Payload, { type: "stability" }>["items"] }) {
  const [hover, setHover] = useState("");
  const [ref, size] = useSize<SVGSVGElement>();
  const all = items.flatMap((o) => o.values).filter((o): o is number => o !== null);
  const min = Math.min(0, ...all), max = Math.max(0, ...all), margin = (max - min) * 0.05 || 1;
  const y = (value: number) => 10 + ((max + margin - value) / (max - min + 2 * margin)) * (size.height - 40);
  const width = (size.width - 60) / items.length;
  return (
    <div className="si-chart">
      <div className="legend">
        <span><i className="swatch dot" style={{ background: "var(--series-1)" }} />Coefficient estimated on a moving window</span>
        <span><i className="swatch line" style={{ background: "var(--text-secondary)" }} />Mean</span>
        <span className="hover-value">{hover}</span>
      </div>
      <svg ref={ref} onMouseLeave={() => setHover("")}>
        {[min, 0, max].map((o, i) => <g key={i}><line x1={56} x2={size.width} y1={y(o)} y2={y(o)} stroke="var(--grid)" /><text x={50} y={y(o) + 4} textAnchor="end">{o.toPrecision(3)}</text></g>)}
        {items.map((item, i) => {
          const values = item.values.filter((o): o is number => o !== null);
          const mean = values.reduce((a, b) => a + b, 0) / values.length;
          const x = (k: number) => 60 + i * width + 6 + ((width - 12) * k) / Math.max(1, item.values.length - 1);
          return (
            <g key={item.name}>
              <line x1={x(0)} x2={x(item.values.length - 1)} y1={y(mean)} y2={y(mean)} stroke="var(--text-secondary)" />
              {item.values.map((value, k) => value !== null && <circle key={k} cx={x(k)} cy={y(value)} r={2.8} fill="var(--series-1)" stroke="transparent" strokeWidth={6} onMouseEnter={() => setHover(`${item.name}, ${item.labels[k]}: ${value.toPrecision(5)}`)} />)}
              <text x={60 + (i + 0.5) * width} y={size.height - 8} textAnchor="middle">{item.name}</text>
            </g>
          );
        })}
      </svg>
    </div>
  );
}
