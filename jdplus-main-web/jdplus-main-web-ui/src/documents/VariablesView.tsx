import { useMemo, useState } from "react";
import { TsChart } from "../charts/TsChart";
import { Split } from "../components/Split";
import { type Series, periodLabel } from "../model";
import { updateContext, useStore } from "../store";
import { NoData } from "./BatchView";

/** Names are used in the references "group.name" of the specifications. */
const toName = (name: string, used: string[]) => {
  const base = name.trim().replace(/[.+\-*/\s,]+/g, "_") || "x";
  let result = base;
  for (let i = 2; used.includes(result); i++) result = `${base}_${i}`;
  return result;
};

export function VariablesView({ group, dragged }: { group: string; dragged: () => Series[] }) {
  const { workspace, selection } = useStore();
  const variables = workspace.variables[group] ?? {};
  const [current, setCurrent] = useState<string>();
  const add = (series: Series[]) => void updateContext((ws) => series.forEach((o) => {
    const name = toName(o.name, Object.keys(ws.variables[group]));
    ws.variables[group] = { ...ws.variables[group], [name]: { ...o, name } };
  }));
  const selected = current ? variables[current] : undefined;
  const chart = useMemo(() => (selected && selected.values.length > 0 ? [selected] : []), [selected]);

  return (
    <div className="column" onDragOver={(event) => event.preventDefault()} onDrop={(event) => { event.preventDefault(); add(dragged()); }}>
      <div className="toolbar"><button disabled={selection.length === 0} onClick={() => add(selection)}>Add selection</button></div>
      <Split vertical>
        <div className="scroll">
          <table className="list">
            <thead><tr><th>Name</th><th>Reference</th><th>Start</th><th>End</th><th /></tr></thead>
            <tbody>
              {Object.entries(variables).map(([name, o]) => (
                <tr key={name} className={name === current ? "selected" : undefined} onClick={() => setCurrent(name)}>
                  <td>{name}</td><td>{group}.{name}</td>{o.values.length > 0 ? <><td>{periodLabel(o, 0)}</td><td>{periodLabel(o, o.values.length - 1)}</td></> : <td colSpan={2}>No data</td>}
                  <td><button aria-label={`Remove ${name}`} onClick={(event) => {
                    event.stopPropagation();
                    void updateContext((ws) => { const { [name]: _, ...others } = ws.variables[group]; ws.variables[group] = others; });
                  }}>✕</button></td>
                </tr>
              ))}
            </tbody>
          </table>
          {Object.keys(variables).length === 0 && <div className="message">Drop series here. They must cover the forecasts horizon to be used as regressors.</div>}
        </div>
        {chart.length > 0 ? <TsChart series={chart} /> : selected ? <NoData /> : <div className="message">Select a variable</div>}
      </Split>
    </div>
  );
}
