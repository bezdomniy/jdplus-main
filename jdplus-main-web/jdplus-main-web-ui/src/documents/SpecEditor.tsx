import { type ReactNode, useEffect, useState } from "react";
import type { SpecDescription, SpecItem } from "../model";
import { useStore } from "../store";

type Changes = Record<string, unknown>;

interface Parameter {
  type: string;
  value: number;
}

interface Selector {
  type: string;
  d0?: string;
  d1?: string;
  n0?: number;
  n1?: number;
}

const TITLES: Record<string, string> = {
  regarima: "RegARIMA", tramo: "TRAMO", seats: "SEATS", x11: "X-11", benchmarking: "Benchmarking", basic: "Basic", transform: "Transformation",
  automdl: "Automatic modelling", arima: "ARIMA model", outlier: "Outliers detection", regression: "Regression", tradingdays: "Trading days", td: "Trading days",
  easter: "Easter", calendar: "Calendar", estimate: "Estimation",
};

const LABELS: Record<string, string> = {
  function: "Function", adjust: "Adjust", aicdiff: "AIC difference", outliers: "Outliers correction", const: "Constant", fct: "Log/level bias", preliminarycheck: "Preliminary check",
  preprocess: "Pre-processing", span: "Series span", frequency: "Period", mauto: "Automatic", autopval1: "P-value (add)", autopval2: "P-value (remove)", option: "Type", leapyear: "Leap year",
  autoadjust: "Auto adjust", stocktd: "Stock trading days", test: "Test", testtype: "Test", holidays: "Calendar", user: "User variables", param: "Duration", duration: "Duration", type: "Type",
  tol: "Tolerance", mode: "Mode", seasonal: "Seasonal component", lsigma: "Lower sigma", usigma: "Upper sigma", trendma: "Henderson filter (0 = auto)", seasonalma: "Seasonal filters",
  fcasts: "Forecasts horizon", bcasts: "Backcasts horizon", calendarsigma: "Calendar sigma", excludeforcast: "Exclude forecasts", bias: "Bias correction", enabled: "Enabled", forecast: "Use forecasts",
  target: "Target", ao: "AO critical value", ls: "LS critical value", tc: "TC critical value", so: "SO critical value", defcv: "Critical value (0 = auto)", va: "Critical value (0 = auto)", method: "Method",
  tcrate: "TC rate", deltatc: "TC rate", maxiter: "Max. iterations", lsrun: "LS run", types: "Types", eml: "Exact ML", ubp: "Unit root limit", pftd: "P-value (F-test)", julian: "Julian Easter",
  crossvalidationselectiontable: "Cross-validation table", crossvalidationseasonalfilteroptions: "Cross-validation filters",
  epsphi: "Seasonal tolerance", rmod: "Trend boundary", smod: "Seasonal boundary", stsmod: "Seasonal boundary (unique)", xl: "MA unit root boundary", admiss: "Approximation mode", npred: "Forecasts horizon",
  nback: "Backcasts horizon", lambda: "Lambda", rho: "Rho", acceptdefault: "Accept default", fal: "Accept default", mixed: "Mixed", balanced: "Balanced", hr: "Hannan-Rissanen", ljungboxlimit: "Ljung-Box limit",
  reducecv: "Reduce CV", ub1: "Initial unit root limit", ub2: "Final unit root limit", cancel: "Cancelation limit", armalimit: "ArmaLimit (T-stat)", ubfinal: "Unit root limit", pcr: "Ljung-Box limit", pc: "Reduce CV",
  tsig: "ArmaLimit (T-stat)", compare: "Compare to default", mu: "Mean", checkmu: "Test the mean", d: "D", bd: "BD", phi: "AR (phi)", theta: "MA (theta)", bphi: "Seasonal AR (bphi)", btheta: "Seasonal MA (btheta)",
};

/** Lists of regressors: key prefix and fields of a new item */
const LISTS = [
  { prefix: "outlier", title: "Pre-specified outliers" },
  { prefix: "ramp", title: "Ramps" },
  { prefix: "intervention", title: "Intervention variables" },
  { prefix: "user", title: "User-defined variables" },
] as const;

type ListPrefix = (typeof LISTS)[number]["prefix"];

const flatten = (items: SpecItem[]): SpecItem[] => items.flatMap((item) => (item.items ? [item, ...flatten(item.items)] : [item]));

export function SpecEditor({ description, onApply, busy }: { description: SpecDescription; onApply: (changes: Changes) => void; busy?: boolean }) {
  const [changes, setChanges] = useState<Changes>({});
  useEffect(() => setChanges({}), [description]);

  const change = (path: string, value: unknown) => setChanges((o) => ({ ...o, [path]: value }));
  const count = Object.keys(changes).length;

  return (
    <div className="spec-editor">
      <div className="toolbar small">
        <b>{description.name}</b>
        <span className="spacer" />
        <button disabled={count === 0} onClick={() => setChanges({})}>Restore</button>
        <button className="primary" disabled={count === 0 || busy} onClick={() => onApply(changes)}>Apply</button>
      </div>
      <div className="scroll">
        {description.items.map((item) => <Group key={item.path} item={item} changes={changes} change={change} depth={0} />)}
      </div>
    </div>
  );
}

interface GroupProps {
  item: SpecItem;
  changes: Changes;
  change: (path: string, value: unknown) => void;
  depth: number;
}

function Group({ item, changes, change, depth }: GroupProps) {
  if (!item.items) return <Field item={item} changes={changes} change={change} />;
  const isRegression = item.name === "regression";
  const items = isRegression ? item.items.filter((o) => !o.items || !LISTS.some((list) => new RegExp(`^${list.prefix}\\d+$`).test(o.name))) : item.items;
  // the changes of the model selection are only visible once applied
  const toggled = item.name === "automdl" && `${item.path}.enabled` in changes;
  return (
    <details open={depth < 1 || item.name === "transform" || item.name === "arima"} className={`group depth-${depth}`}>
      <summary>{TITLES[item.name] ?? item.name}</summary>
      {item.name === "arima"
        ? <ArimaFields item={item} changes={changes} change={change} />
        : items.map((child) => <Group key={child.path} item={child} changes={changes} change={change} depth={depth + 1} />)}
      {isRegression && !item.items.some((o) => o.name === "mu") && (
        <Field item={{ name: "mu", path: `${item.path}.mu`, type: "Mean", value: false }} changes={changes} change={change} />
      )}
      {toggled && <p className="hint">Apply the changes to edit the {changes[`${item.path}.enabled`] ? "automatic modelling" : "orders of the ARIMA model"}.</p>}
      {isRegression && LISTS.map((list) => <Regressors key={list.prefix} regression={item} prefix={list.prefix} title={list.title} changes={changes} change={change} />)}
    </details>
  );
}

function Row({ name, changed, children, title }: { name: string; changed?: boolean; children: ReactNode; title?: string }) {
  return <label className={changed ? "field changed" : "field"} title={title ?? name}><span>{LABELS[name] ?? name}</span>{children}</label>;
}

/** Numeric input that accepts intermediate texts like "-" or "1e" */
function NumberInput({ value, integer, onChange }: { value: number; integer?: boolean; onChange: (value: number) => void }) {
  const [text, setText] = useState(String(value));
  useEffect(() => setText((o) => (Number(o) === value ? o : String(value))), [value]);
  return (
    <input type="text" inputMode="decimal" value={text}
      onChange={(event) => {
        setText(event.target.value);
        const result = Number(event.target.value);
        if (event.target.value.trim() !== "" && Number.isFinite(result) && (!integer || Number.isInteger(result))) onChange(result);
      }}
      onBlur={() => setText(String(value))} />
  );
}

function Field({ item, changes, change }: { item: SpecItem; changes: Changes; change: GroupProps["change"] }) {
  const { workspace } = useStore();
  const changed = item.path in changes;
  const value = changed ? changes[item.path] : item.value;
  const set = (o: unknown) => change(item.path, o);
  const row = (children: ReactNode) => <Row name={item.name} changed={changed} title={item.path}>{children}</Row>;

  if (item.choices && item.type === "String") {
    return row(<select value={value as string} onChange={(event) => set(event.target.value)}>{item.choices.map((o) => <option key={o}>{o}</option>)}</select>);
  }
  switch (item.type) {
    case "Boolean":
      return row(<input type="checkbox" checked={!!value} onChange={(event) => set(event.target.checked)} />);
    case "Integer":
    case "Long":
      return row(<NumberInput value={value as number} integer onChange={set} />);
    case "Double":
      return row(<NumberInput value={value as number} onChange={set} />);
    case "Mean":
      return row(<input type="checkbox" checked={!!value} onChange={(event) => set(event.target.checked ? { type: "Undefined", value: 0 } : null)} />);
    case "Parameter": {
      const parameter = value as Parameter | null;
      return row(
        <span className="inline">
          <select value={parameter?.type ?? ""} onChange={(event) => set(event.target.value === "" ? null : { type: event.target.value, value: parameter?.value ?? 0 })}>
            <option value="">None</option>{["Undefined", "Initial", "Fixed"].map((o) => <option key={o}>{o}</option>)}
          </select>
          {parameter && parameter.type !== "Undefined" && <NumberInput value={parameter.value} onChange={(o) => set({ ...parameter, value: o })} />}
        </span>,
      );
    }
    case "Calendar":
      return row(
        <select value={(value as string) ?? ""} onChange={(event) => set(event.target.value || null)}>
          <option value="">Default</option>{Object.keys(workspace.calendars).map((o) => <option key={o}>{o}</option>)}
        </select>,
      );
    case "TimeSelector":
      return row(<SelectorInput value={value as Selector} onChange={set} />);
    case "String[]":
      return row(<ListInput value={(value as string[] | null) ?? []} placeholder={item.name === "user" ? "group.variable, …" : ""} onChange={(o) => set(o.length === 0 && item.value === null ? null : o)} title={item.choices?.join(", ")} />);
    case "String":
      return row(<input type="text" value={(value as string) ?? ""} onChange={(event) => set(event.target.value)} />);
    default:
      return null;
  }
}

function ListInput({ value, onChange, placeholder, title }: { value: string[]; onChange: (value: string[]) => void; placeholder?: string; title?: string }) {
  const [text, setText] = useState(value.join(", "));
  const key = value.join(", ");
  useEffect(() => setText((o) => (split(o).join(", ") === key ? o : key)), [key]);
  return <input type="text" value={text} placeholder={placeholder} title={title} onChange={(event) => { setText(event.target.value); onChange(split(event.target.value)); }} />;
}

const split = (text: string) => text.split(",").map((o) => o.trim()).filter((o) => o !== "");

function SelectorInput({ value, onChange }: { value: Selector; onChange: (value: Selector) => void }) {
  const { type } = value;
  const date = (key: "d0" | "d1") => <input type="date" value={value[key] ?? ""} onChange={(event) => onChange({ ...value, [key]: event.target.value })} />;
  const count = (key: "n0" | "n1") => <NumberInput value={value[key] ?? 0} integer onChange={(o) => onChange({ ...value, [key]: o })} />;
  const today = "2020-01-01";
  return (
    <span className="inline">
      <select value={type} onChange={(event) => onChange({ type: event.target.value, d0: value.d0 ?? "2000-01-01", d1: value.d1 ?? today, n0: value.n0 ?? 0, n1: value.n1 ?? 0 })}>
        {["All", "From", "To", "Between", "First", "Last", "Excluding"].map((o) => <option key={o}>{o}</option>)}
      </select>
      {(type === "From" || type === "Between") && date("d0")}
      {(type === "To" || type === "Between") && date("d1")}
      {(type === "First" || type === "Excluding") && count("n0")}
      {(type === "Last" || type === "Excluding") && count("n1")}
    </span>
  );
}

/** The orders are deduced from the parameters: "?, -0.3" is an order 2 with a fixed second coefficient. */
function ArimaFields({ item, changes, change }: Omit<GroupProps, "depth">) {
  const get = (name: string) => {
    const path = `${item.path}.${name}`;
    return path in changes ? changes[path] : item.items!.find((o) => o.name === name)?.value;
  };
  const parameters = (name: string) => {
    const path = `${item.path}.${name}`;
    const value = ((get(name) as (Parameter | number | null)[] | null | undefined) ?? []).map((o) => (o === null || (typeof o === "object" && o.type === "Undefined") ? "?" : String(typeof o === "number" ? o : o.value)));
    return (
      <Row name={name} changed={path in changes} title="One item per lag: ? for a coefficient to estimate, a number for a fixed one">
        <ListInput value={value} placeholder="?, ?" onChange={(o) => change(path, o.length === 0 ? null : o.map((p) => (Number.isFinite(Number(p)) ? { type: "Fixed", value: Number(p) } : null)))} />
      </Row>
    );
  };
  const difference = (name: string) => {
    const path = `${item.path}.${name}`;
    return <Row name={name} changed={path in changes}><NumberInput integer value={(get(name) as number | undefined) ?? 0} onChange={(o) => change(path, o)} /></Row>;
  };
  return <>{parameters("phi")}{difference("d")}{parameters("theta")}{parameters("bphi")}{difference("bd")}{parameters("btheta")}</>;
}

function Regressors({ regression, prefix, title, changes, change }: { regression: SpecItem; prefix: ListPrefix; title: string; changes: Changes; change: GroupProps["change"] }) {
  const pattern = new RegExp(`^${prefix}\\d+$`);
  const paths = new Map<string, string>();
  for (const item of regression.items!) {
    if (item.items && pattern.test(item.name)) paths.set(item.path, describe(Object.fromEntries(flatten(item.items).map((o) => [o.name, o.value]))));
  }
  for (const [path, value] of Object.entries(changes)) {
    if (!path.startsWith(`${regression.path}.`) || !pattern.test(path.slice(regression.path.length + 1))) continue;
    if (value === null) paths.delete(path);
    else paths.set(path, describe(value as Changes));
  }
  const add = (value: Changes) => {
    let index = 1;
    const used = (i: number) => regression.items!.some((o) => o.name === `${prefix}${i}`) || changes[`${regression.path}.${prefix}${i}`];
    while (used(index)) index++;
    change(`${regression.path}.${prefix}${index}`, value);
  };
  return (
    <details className="group" open={paths.size > 0}>
      <summary>{title} ({paths.size})</summary>
      {[...paths].map(([path, text]) => (
        <div key={path} className={path in changes ? "field changed" : "field"}><span className="wide" title={text}>{text}</span><button title="Remove" aria-label={`Remove ${text}`} onClick={() => change(path, null)}>✕</button></div>
      ))}
      <NewRegressor prefix={prefix} onAdd={add} />
    </details>
  );
}

function describe(value: Changes): string {
  const coefficient = value.coef as Parameter | number | undefined;
  const fixed = coefficient === undefined || coefficient === null ? "" : ` = ${typeof coefficient === "number" ? coefficient : coefficient.value}`;
  return `${value.name ?? value.id}${value.id && value.id !== value.name ? ` (${value.id})` : ""}${fixed}`;
}

function NewRegressor({ prefix, onAdd }: { prefix: ListPrefix; onAdd: (value: Changes) => void }) {
  const { workspace } = useStore();
  const [type, setType] = useState("AO");
  const [start, setStart] = useState("");
  const [end, setEnd] = useState("");
  const [delta, setDelta] = useState(0);
  const [deltaS, setDeltaS] = useState(0);
  const [lag, setLag] = useState(0);
  const [coefficient, setCoefficient] = useState("");
  const variables = Object.entries(workspace.variables).flatMap(([group, items]) => Object.keys(items).map((name) => `${group}.${name}`));
  const [id, setId] = useState("");
  const variable = id || variables[0];

  const coef = coefficient.trim() !== "" && Number.isFinite(Number(coefficient)) ? { coef: Number(coefficient) } : {};
  const month = (o: string) => o.slice(0, 7);
  const ready = prefix === "user" ? !!variable : prefix === "outlier" ? start !== "" : start !== "" && end > start;

  const submit = () => {
    switch (prefix) {
      case "outlier":
        return onAdd({ type, pos: start, name: `${type} (${month(start)})`, ...(type === "TC" ? { rate: 0.7 } : {}), ...coef });
      case "ramp":
        return onAdd({ start, end, name: `rp.${month(start)}.${month(end)}`, ...coef });
      case "intervention":
        return onAdd({ name: `iv.${month(start)}.${month(end)}`, delta, deltas: deltaS, sequences: [`${start}.${end}`], ...coef });
      case "user":
        return onAdd({ id: variable, name: variable.split(".")[1], lag, ...coef });
    }
  };

  if (prefix === "user" && variables.length === 0) return <p className="hint">Add variables to the workspace to use them as regressors.</p>;
  return (
    <div className="new-regressor">
      {prefix === "outlier" && <select aria-label="Type of outlier" value={type} onChange={(event) => setType(event.target.value)}>{["AO", "LS", "TC", "SO"].map((o) => <option key={o}>{o}</option>)}</select>}
      {prefix === "user" && <select aria-label="Variable" value={variable} onChange={(event) => setId(event.target.value)}>{variables.map((o) => <option key={o}>{o}</option>)}</select>}
      {prefix !== "user" && <input aria-label="Start" type="date" value={start} onChange={(event) => setStart(event.target.value)} />}
      {(prefix === "ramp" || prefix === "intervention") && <input aria-label="End" type="date" value={end} onChange={(event) => setEnd(event.target.value)} />}
      {prefix === "intervention" && <span className="inline">δ<NumberInput value={delta} onChange={setDelta} />δs<NumberInput value={deltaS} onChange={setDeltaS} /></span>}
      {prefix === "user" && <span className="inline">lag<NumberInput integer value={lag} onChange={setLag} /></span>}
      <input type="text" value={coefficient} placeholder="Fixed coef." aria-label="Fixed coefficient (optional)" onChange={(event) => setCoefficient(event.target.value)} />
      <button disabled={!ready} onClick={submit}>Add</button>
    </div>
  );
}
