import { useEffect, useRef, useState } from "react";
import { Dialog } from "../components/Dialog";
import { Html } from "../components/Html";
import { Tabs } from "../components/PayloadView";
import { Split } from "../components/Split";
import { parallel } from "../engine/engine";
import { download, seriesRows, toDelimited } from "../io/exporter";
import { type BatchItem, type BatchRow, endOf, METHOD_LABELS, type Series, type SpecRef } from "../model";
import { type BatchEntry, newBatchItem, store, update, useStore } from "../store";
import { DocumentView } from "./DocumentView";
import { MATRIX_TITLES } from "./matrix";
import { SpecSelect } from "./SpecSelect";

const POLICIES: Record<string, string> = {
  Current: "Current adjustment (AO for the new observations)",
  Fixed: "Fixed model",
  FixedParameters: "Fixed ARIMA, estimate the regressors",
  FixedAutoRegressiveParameters: "Fixed AR parameters",
  FreeParameters: "Estimate the parameters",
  LastOutliers: "Last outliers (last year)",
  Outliers: "All outliers",
  Outliers_StochasticComponent: "Outliers and ARIMA model",
  Complete: "Concurrent (complete)",
};

const QUALITY: Record<string, { icon: string; color: string }> = {
  Good: { icon: "●", color: "var(--success)" },
  Uncertain: { icon: "◐", color: "var(--warning)" },
  Bad: { icon: "▲", color: "var(--danger)" },
  Severe: { icon: "■", color: "var(--danger)" },
  Error: { icon: "✕", color: "var(--danger)" },
  Accepted: { icon: "✓", color: "var(--success)" },
};

const OUTPUTS = ["sa", "t", "s", "i", "ycal"];

export function BatchView({ batch, dragged }: { batch: BatchEntry; dragged: () => Series[] }) {
  const { selection } = useStore();
  const [selected, setSelected] = useState<ReadonlySet<string>>(new Set());
  const [last, setLast] = useState<string>();
  const [progress, setProgress] = useState<{ done: number; total: number }>();
  const [policy, setPolicy] = useState("FreeParameters");
  const [edited, setEdited] = useState<BatchItem>();
  const [outputs, setOutputs] = useState<string[]>(["sa"]);
  const cancelled = useRef(false);
  useEffect(() => () => void (cancelled.current = true), []);

  const targets = () => (selected.size > 1 ? batch.items.filter((o) => selected.has(o.id)) : batch.items).filter(hasData);
  const current = batch.items.find((o) => o.id === last);

  const run = async (items: BatchItem[], refresh?: string) => {
    if (items.length === 0) return;
    cancelled.current = false;
    let done = 0;
    setProgress({ done, total: items.length });
    await parallel(items, async (item, engine) => {
      const { series, method, spec, estimation, row } = item;
      const point = refresh ? row?.point : undefined;
      const { estimation: refreshed, ...result } = await engine.call<BatchRow & { estimation?: SpecRef }>({ op: "batch", method, spec, estimation, series, point, policy: point ? refresh : undefined, previousEnd: row?.end })
        .catch((ex: Error) => ({ valid: false, spec: "", error: ex.message, estimation: undefined }));
      item.row = { ...result, end: endOf(series) };
      if (refreshed) Object.assign(item, { estimation: refreshed, policy: refresh });
      setProgress({ done: ++done, total: items.length });
      update(() => {});
    }, () => cancelled.current);
    setProgress(undefined);
  };

  const add = (series: Series[]) => update(() => void batch.items.push(...series.map((o) => newBatchItem(batch, o))));

  const updateData = () => {
    const available = new Map(selection.map((o) => [o.name, o]));
    let count = 0;
    update(() => batch.items.forEach((item) => {
      const series = available.get(item.series.name);
      if (series) {
        item.series = series;
        count++;
      }
    }));
    if (count === 0) alert("Select in the providers the series with the new data: they are matched by name");
  };

  const setSpec = (spec: SpecRef, specName: string) => update(() => {
    if (selected.size > 0) targetsOfSelection().forEach((item) => Object.assign(item, { spec, specName, method: batch.method, estimation: undefined, policy: undefined, row: undefined }));
    else Object.assign(batch, { spec, specName });
  });
  const targetsOfSelection = () => batch.items.filter((o) => selected.has(o.id));

  const exportSeries = async () => {
    const columns: Series[] = [];
    const items = batch.items.filter((o) => o.row?.valid);
    const results = new Map<string, Series[]>();
    setProgress({ done: 0, total: items.length });
    let done = 0;
    cancelled.current = false;
    // the series are not kept in the workspace: they are computed from the estimated models
    await parallel(items, async (item, engine) => {
      const result = await engine.call<BatchRow>({ op: "batch", method: item.method, spec: item.spec, series: item.series, point: item.row!.point, policy: "Fixed", outputs }).catch(() => undefined);
      results.set(item.id, result?.series ?? []);
      setProgress({ done: ++done, total: items.length });
    }, () => cancelled.current);
    setProgress(undefined);
    items.forEach((item) => results.get(item.id)?.forEach((o) => columns.push({ ...o, name: `${item.series.name} ${o.name}` })));
    if (columns.length > 0) download(`${batch.name}.csv`, toDelimited(seriesRows(columns)), "text/csv");
  };

  const select = (item: BatchItem, event: React.MouseEvent) => {
    setLast(item.id);
    setSelected((o) => {
      if (event.metaKey || event.ctrlKey) {
        const result = new Set(o);
        if (!result.delete(item.id)) result.add(item.id);
        return result;
      }
      if (event.shiftKey && last) {
        const [a, b] = [last, item.id].map((id) => batch.items.findIndex((i) => i.id === id)).sort((x, y) => x - y);
        return new Set(batch.items.slice(a, b + 1).map((i) => i.id));
      }
      return new Set([item.id]);
    });
  };

  const table = (
    <div className="scroll" onDragOver={(event) => event.preventDefault()} onDrop={(event) => { event.preventDefault(); add(dragged()); }}>
      <table className="list">
        <thead><tr><th>Series</th><th>Method</th><th>Specification</th><th>Status</th><th>Quality</th><th>Priority</th><th>Warnings</th><th>Comments</th></tr></thead>
        <tbody>
          {batch.items.map((item) => (
            <tr key={item.id} className={selected.has(item.id) ? "selected" : undefined} onClick={(event) => select(item, event)}>
              <td>{item.series.name}</td>
              <td>{METHOD_LABELS[item.method]}</td>
              <td>{item.specName}</td>
              <td>{!hasData(item) ? "No data" : !item.row ? "Unprocessed" : item.row.valid ? "Valid" : <span className="error" title={item.row.error}>Failed</span>}</td>
              <td>{item.row?.quality && item.row.quality !== "Undefined" && <Quality name={item.row.quality} />}</td>
              <td>{item.priority || ""}</td>
              <td>{item.row?.warnings?.join("; ")}</td>
              <td className="comment" title={item.meta?.comment}>
                <button aria-label={`Edit the comments of ${item.series.name}`} title="Edit" onClick={(event) => { event.stopPropagation(); setEdited(item); }}>✎</button>{item.meta?.comment}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      {batch.items.length === 0 && <div className="message">Drop series here, or select them in the providers and use “Add selection”</div>}
      {edited && <CommentDialog item={edited} onClose={() => setEdited(undefined)} />}
    </div>
  );

  const processing = (
    <Split vertical ratio={0.4}>
      {table}
      {current && !hasData(current) ? <NoData /> : current
        ? <DocumentView key={current.id} method={current.method} spec={current.estimation ?? current.spec} series={current.series} title={current.series.name}
            onSpecChange={(state, name) => { update(() => void Object.assign(current, { spec: state, specName: name, estimation: undefined, policy: undefined })); void run([current]); }} />
        : <div className="message">Select a series to see its results</div>}
    </Split>
  );

  return (
    <div className="column">
      <div className="toolbar">
        <button className="primary" disabled={!!progress || batch.items.length === 0} onClick={() => void run(targets())}>Run</button>
        <button disabled={!progress} onClick={() => (cancelled.current = true)}>Stop</button>
        {progress && <><progress value={progress.done} max={progress.total} /><span>{progress.done}/{progress.total}</span></>}
        <span className="separator" />
        <button disabled={selection.length === 0} onClick={() => add(selection)}>Add selection</button>
        <button disabled={selected.size === 0} onClick={() => { update(() => void (batch.items = batch.items.filter((o) => !selected.has(o.id)))); setSelected(new Set()); }}>Remove</button>
        <span className="separator" />
        <label>{selected.size > 0 ? "Set spec." : "Default spec."} <SpecSelect method={batch.method} value={batch.spec} onChange={setSpec} /></label>
        <span className="separator" />
        <button disabled={selection.length === 0} onClick={updateData} title="Replaces the data by those of the series of same name selected in the providers">Update data</button>
        <select aria-label="Refresh policy" value={policy} onChange={(event) => setPolicy(event.target.value)}>{Object.entries(POLICIES).map(([key, label]) => <option key={key} value={key}>{label}</option>)}</select>
        <button disabled={!!progress || !batch.items.some((o) => o.row?.point)} onClick={() => void run(targets().filter((o) => o.row?.point), policy)}>Refresh</button>
        <span className="spacer" />
        {OUTPUTS.map((o) => <label key={o}><input type="checkbox" checked={outputs.includes(o)} onChange={(event) => setOutputs(event.target.checked ? [...outputs, o] : outputs.filter((x) => x !== o))} />{o}</label>)}
        <button disabled={!!progress || outputs.length === 0 || !batch.items.some((o) => o.row?.valid)} onClick={() => void exportSeries()}>Export series</button>
      </div>
      <Tabs tabs={{ Processing: processing, Summary: <Summary items={batch.items} />, Matrix: <Matrix items={batch.items} name={batch.name} /> }} />
    </div>
  );
}

const hasData = (item: BatchItem) => item.series.values.length > 0;

/** The workspaces of the desktop application may only contain the links with the data. */
export function NoData() {
  return <div className="message">The workspace doesn’t contain the data of this series: use “Refresh data from files…” in the File menu</div>;
}

function CommentDialog({ item, onClose }: { item: BatchItem; onClose: () => void }) {
  const [comment, setComment] = useState(item.meta?.comment ?? "");
  const [priority, setPriority] = useState(item.priority ?? 0);
  return (
    <Dialog title={item.series.name} onClose={onClose}>
      <form onSubmit={(event) => {
        event.preventDefault();
        const { comment: _, ...others } = item.meta ?? {};
        const meta = comment ? { ...others, comment } : others;
        update(() => Object.assign(item, { priority: priority || undefined, meta: Object.keys(meta).length > 0 ? meta : undefined }));
        onClose();
      }}>
        <label>Comments<textarea autoFocus rows={6} value={comment} onChange={(event) => setComment(event.target.value)} /></label>
        <label>Priority <input type="number" min={0} max={10} step={1} value={priority} onChange={(event) => setPriority(Math.trunc(Number(event.target.value)))} /></label>
        <div className="buttons"><button className="primary">OK</button><button type="button" onClick={onClose}>Cancel</button></div>
      </form>
    </Dialog>
  );
}

function Quality({ name }: { name: string }) {
  const quality = QUALITY[name];
  return <span className="quality"><i style={{ color: quality?.color }}>{quality?.icon ?? "○"}</i>{name}</span>;
}

function Matrix({ items, name }: { items: BatchItem[]; name: string }) {
  const processed = items.filter((o) => o.row?.matrix);
  if (processed.length === 0) return <div className="message">Run the processing first</div>;
  const tables = Object.entries(MATRIX_TITLES).map(([title, columns]) => {
    const rows = processed.map((o) => o.row!.matrix![title] ?? []);
    const used = columns.map((_, i) => i).filter((i) => rows.some((row) => row[i]));
    const content = [["Series", ...used.map((i) => columns[i])], ...processed.map((o, k) => [o.series.name, ...used.map((i) => rows[k][i] ?? "")])];
    return [title, (
      <div className="column" key={title}>
        <div className="toolbar small"><button onClick={() => download(`${name} - ${title}.csv`, toDelimited(content), "text/csv")}>Export CSV</button></div>
        <div className="scroll">
          <table className="ts-grid">
            <thead><tr>{content[0].map((o, i) => <th key={i}>{o}</th>)}</tr></thead>
            <tbody>{content.slice(1).map((row, i) => <tr key={i}><th>{row[0]}</th>{row.slice(1).map((o, j) => <td key={j}>{o}</td>)}</tr>)}</tbody>
          </table>
        </div>
      </div>
    )];
  });
  return <Tabs tabs={Object.fromEntries(tables)} />;
}

const escape = (text: string) => text.replace(/[&<>"]/g, (c) => `&#${c.charCodeAt(0)};`);

function Summary({ items }: { items: BatchItem[] }) {
  const processed = items.filter((o) => o.row?.matrix);
  if (processed.length === 0) return <div className="message">Run the processing first</div>;
  const n = processed.length;
  const column = (table: string, title: string) => processed.map((o) => o.row!.matrix![table][MATRIX_TITLES[table].indexOf(title)]);
  const share = (count: number) => `${count} (${((100 * count) / n).toFixed(0)}%)`;
  const nonEmpty = (table: string, title: string) => share(column(table, title).filter((o) => o !== "" && o !== undefined).length);
  const count = (values: string[]) => [...values.reduce((map, o) => map.set(o, (map.get(o) ?? 0) + 1), new Map<string, number>())].sort((a, b) => b[1] - a[1]);
  const models = count(processed.map((o) => {
    const [p, d, q, bp, bd, bq] = o.row!.matrix!["Main results"].slice(4, 10);
    return `(${p}, ${d}, ${q})(${bp}, ${bd}, ${bq})`;
  }));
  const outliers = processed.map((o) => o.row!.matrix!.Outliers.filter((v, i) => i % 2 === 0 && v !== "").length);
  const table = (rows: (string | number)[][]) => `<table>${rows.map((row) => `<tr>${row.map((o) => `<td>${escape(String(o))}</td>`).join("")}</tr>`).join("")}</table>`;
  const html = `<h1>${n} series processed${items.length > n ? `, ${items.length - n} not processed or failed` : ""}</h1>
    <h2>Quality</h2>${table(count(processed.map((o) => o.row!.quality ?? "Undefined")).map(([name, k]) => [name, share(k)]))}
    <h2>Pre-processing</h2>${table([
      ["Log-transformed", share(column("Main results", "Log").filter((o) => o === "1").length)],
      ["Mean correction", share(column("Main results", "Mean").filter((o) => o === "1").length)],
      ["Estimated trading days effect", nonEmpty("Calendar", "TD(1)")],
      ["Estimated leap year effect", nonEmpty("Calendar", "Leap year")],
      ["Estimated Easter effect", nonEmpty("Calendar", "Easter")],
      ["Average number of estimated outliers", (outliers.reduce((a, b) => a + b, 0) / n).toFixed(2)],
    ])}
    <h2>ARIMA models</h2>${table(models.map(([name, k]) => [name, share(k)]))}`;
  return <Html html={html} />;
}

export const findBatch = (id: string) => store.workspace.batches.find((o) => o.id === id);
