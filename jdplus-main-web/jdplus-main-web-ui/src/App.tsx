import { useEffect, useRef, useState } from "react";
import { applyTheme, currentTheme } from "./charts/theme";
import { MenuBar, type MenuItem } from "./components/MenuBar";
import { Split } from "./components/Split";
import { Tree, type TreeNode } from "./components/Tree";
import { BatchView } from "./documents/BatchView";
import { CalendarView } from "./documents/CalendarView";
import { DocumentView } from "./documents/DocumentView";
import { SpecView } from "./documents/SpecView";
import { defaultSpec, SpecSelect } from "./documents/SpecSelect";
import { TOOLS, ToolView } from "./documents/ToolView";
import { VariablesView } from "./documents/VariablesView";
import { engineReady } from "./engine/engine";
import { download } from "./io/exporter";
import { importFile, sampleSource } from "./io/importer";
import { METHOD_LABELS, type MethodId, newId, type Series } from "./model";
import {
  closeTab, closeTabsOf, type DocumentEntry, emptyWorkspace, newBatch, newDocument, openTab, parseWorkspace, replaceWorkspace,
  restoreWorkspace, type SpecEntry, store, type Tab, uniqueName, update, updateContext, useStore,
} from "./store";

/** Series being dragged: the drag-and-drop never leaves the application */
let draggedSeries: Series[] = [];
const dragged = () => draggedSeries;

const METHODS = Object.keys(METHOD_LABELS) as MethodId[];

export function App() {
  const { workspace, tabs, active, selection, saveError } = useStore();
  const [status, setStatus] = useState("Loading the engine…");
  const [error, setError] = useState<string>();
  const [restored, setRestored] = useState(false);
  const dataInput = useRef<HTMLInputElement>(null);
  const workspaceInput = useRef<HTMLInputElement>(null);

  useEffect(() => {
    restoreWorkspace().catch((ex: Error) => setError(`The previous workspace could not be restored: ${ex.message}`)).finally(() => setRestored(true));
    engineReady().then(() => setStatus("Engine ready"), (ex: Error) => { setStatus("Engine not available"); setError(ex.message); });
  }, []);

  const importFiles = async (files: Iterable<File>) => {
    for (const file of files) {
      try {
        const source = await importFile(file);
        update((s) => void s.workspace.sources.push(source));
      } catch (ex) {
        setError((ex as Error).message);
      }
    }
  };

  const openWorkspace = async (file: File) => {
    try {
      await replaceWorkspace(parseWorkspace(await file.text()));
    } catch (ex) {
      setError(`${file.name}: ${(ex as Error).message}`);
    }
  };

  const openDocument = (method: MethodId) => newDocument(method, defaultSpec[method], selection[0]);
  const tool = (name: string): MenuItem => ({ label: TOOLS[name].title, action: () => openTab({ kind: "tool", title: TOOLS[name].title, ref: name }) });

  const newSpec = (method: MethodId) => {
    const entry: SpecEntry = { id: newId(), name: uniqueName("Spec-", workspace.specs.map((o) => o.name)), method, spec: defaultSpec[method] };
    update((s) => void s.workspace.specs.push(entry));
    openTab({ kind: "spec", title: entry.name, ref: entry.id });
  };

  const newCalendar = () => {
    const name = prompt("Name of the calendar", uniqueName("Calendar_", Object.keys(workspace.calendars)));
    if (!name || name in workspace.calendars) return;
    void updateContext((ws) => void (ws.calendars[name] = [])).then(() => openTab({ kind: "calendar", title: name, ref: name }));
  };

  const newVariables = () => {
    const name = prompt("Name of the group of variables", uniqueName("Vars_", Object.keys(workspace.variables)))?.replace(/[.+\-*/\s]+/g, "_");
    if (!name || name in workspace.variables) return;
    void updateContext((ws) => void (ws.variables[name] = {})).then(() => openTab({ kind: "variables", title: name, ref: name }));
  };

  const menus: MenuItem[] = [
    { label: "File", items: [
      { label: "New workspace", action: () => confirm("Close the current workspace? Save it first to keep it.") && void replaceWorkspace(emptyWorkspace()) },
      { label: "Open workspace…", action: () => workspaceInput.current!.click() },
      { label: "Save workspace as file", action: () => download(`${workspace.name}.jdws.json`, JSON.stringify(workspace), "application/json") },
      { label: "Import data…", action: () => dataInput.current!.click() },
      { label: "Load sample data", action: () => update((s) => void s.workspace.sources.push(sampleSource())) },
    ] },
    { label: "Statistical methods", items: [
      { label: "Seasonal adjustment", items: [
        { label: "Single analysis: X-13", action: () => openDocument("X13") },
        { label: "Single analysis: TRAMO/SEATS", action: () => openDocument("TRAMOSEATS") },
        { label: "Multi-processing: X-13", action: () => newBatch("X13", defaultSpec.X13, selection) },
        { label: "Multi-processing: TRAMO/SEATS", action: () => newBatch("TRAMOSEATS", defaultSpec.TRAMOSEATS, selection) },
        tool("seasonality"), tool("canovahansen"),
      ] },
      { label: "Modelling", items: [
        { label: "RegARIMA", action: () => openDocument("REGARIMA") },
        { label: "TRAMO", action: () => openDocument("TRAMO") },
      ] },
      { label: "Anomaly detection", items: [tool("checklast"), tool("outliers")] },
      { label: "New specification", items: METHODS.map((method) => ({ label: METHOD_LABELS[method], action: () => newSpec(method) })) },
      { label: "New calendar…", action: newCalendar },
      { label: "New variables…", action: newVariables },
    ] },
    { label: "Tools", items: [
      tool("chart"), tool("grid"), tool("growth"), tool("aggregation"), tool("differencing"),
      { label: "Spectral analysis", items: [tool("spectrum"), tool("tukey")] },
    ] },
    { label: "View", items: [
      { label: "Light / dark theme", action: () => applyTheme(currentTheme() === "dark" ? "light" : "dark") },
      { label: "Close all documents", action: () => update((s) => { s.tabs = []; s.active = null; }) },
    ] },
  ];

  return (
    <div className="app" onDragOver={(event) => event.dataTransfer.types.includes("Files") && event.preventDefault()}
      onDrop={(event) => {
        if (event.dataTransfer.files.length === 0) return;
        event.preventDefault();
        void importFiles(event.dataTransfer.files);
      }}>
      <header><b className="brand">JDemetra+</b><MenuBar menus={menus} /></header>
      <input ref={dataInput} type="file" hidden multiple accept=".csv,.txt,.tsv,.xlsx,.xml" aria-label="Import data" onChange={(event) => { void importFiles([...event.target.files!]); event.target.value = ""; }} />
      <input ref={workspaceInput} type="file" hidden accept=".json" aria-label="Open workspace" onChange={(event) => { if (event.target.files![0]) void openWorkspace(event.target.files![0]); event.target.value = ""; }} />
      {error && <div className="banner" role="alert">{error}<button aria-label="Dismiss" onClick={() => setError(undefined)}>✕</button></div>}
      {saveError && <div className="banner" role="alert">The workspace is not saved in the browser ({saveError}): save it as a file to keep it.</div>}
      <main>
        <Split ratio={0.18}>
          <Split vertical>
            <Providers onImport={() => dataInput.current!.click()} />
            <WorkspaceTree />
          </Split>
          <div className="column">
            <div className="tab-bar documents" role="tablist">
              {tabs.map((tab) => (
                <span key={tab.id} className={tab.id === active ? "document-tab active" : "document-tab"}>
                  <button role="tab" aria-selected={tab.id === active} onClick={() => update((s) => void (s.active = tab.id))}>{tab.title}</button>
                  <button aria-label={`Close ${tab.title}`} onClick={() => closeTab(tab.id)}>✕</button>
                </span>
              ))}
            </div>
            {/* the hidden documents are kept, to preserve their state */}
            {restored && tabs.map((tab) => <div key={tab.id} className="content" hidden={tab.id !== active}><TabContent tab={tab} /></div>)}
            {tabs.length === 0 && (
              <div className="message welcome">
                <p>Import data (or load the samples from the File menu), then drag a series to a document.</p>
                <p>The files are processed in your browser: nothing is sent to a server.</p>
              </div>
            )}
          </div>
        </Split>
      </main>
      <footer><span>{status}</span><span className="spacer" /><span>{selection.length > 0 && `${selection.length} series selected`}</span></footer>
    </div>
  );
}

function TabContent({ tab }: { tab: Tab }) {
  const { workspace } = useStore();
  const [initial] = useState(() => (tab.kind === "tool" ? store.selection : []));
  switch (tab.kind) {
    case "document": {
      const entry = workspace.documents.find((o) => o.id === tab.ref);
      return entry ? <DocumentTab entry={entry} /> : null;
    }
    case "batch": {
      const batch = workspace.batches.find((o) => o.id === tab.ref);
      return batch ? <BatchView batch={batch} dragged={dragged} /> : null;
    }
    case "spec": {
      const entry = workspace.specs.find((o) => o.id === tab.ref);
      return entry ? <SpecView entry={entry} /> : null;
    }
    case "calendar":
      return <CalendarView name={tab.ref} />;
    case "variables":
      return <VariablesView group={tab.ref} dragged={dragged} />;
    case "tool":
      return <ToolView name={tab.ref} dragged={dragged} initial={initial} />;
  }
}

function DocumentTab({ entry }: { entry: DocumentEntry }) {
  const setSeries = (series?: Series) => series && update(() => void (entry.series = series));
  return (
    <div className="column" onDragOver={(event) => event.preventDefault()} onDrop={(event) => { event.preventDefault(); setSeries(dragged()[0]); }}>
      <div className="toolbar small">
        <span>{METHOD_LABELS[entry.method]}</span>
        <SpecSelect method={entry.method} value={entry.spec} onChange={(spec) => update(() => void (entry.spec = spec))} />
        <button onClick={() => update((s) => void s.workspace.specs.push({ id: newId(), name: uniqueName("Spec-", s.workspace.specs.map((o) => o.name)), method: entry.method, spec: entry.spec }))}>Save specification</button>
      </div>
      {entry.series
        ? <DocumentView method={entry.method} spec={entry.spec} series={entry.series} title={entry.name} onSpecChange={(state) => update(() => void (entry.spec = state))} />
        : <div className="message">Drop a series here</div>}
    </div>
  );
}

function Providers({ onImport }: { onImport: () => void }) {
  const { workspace, selection } = useStore();
  const [last, setLast] = useState<string>();
  const index = new Map<string, Series>();
  const nodes: TreeNode[] = workspace.sources.map((source) => ({
    id: source.id,
    label: source.name,
    draggable: () => (draggedSeries = source.collections.flatMap((o) => o.series)),
    actions: <button aria-label={`Close ${source.name}`} onClick={() => update((s) => { s.workspace.sources = s.workspace.sources.filter((o) => o !== source); s.selection = []; })}>✕</button>,
    children: source.collections.map((collection, i) => ({
      id: `${source.id}/${i}`,
      label: collection.name,
      draggable: () => (draggedSeries = collection.series),
      children: collection.series.map((series, j) => {
        const id = `${source.id}/${i}/${j}`;
        index.set(id, series);
        return {
          id,
          label: series.name,
          draggable: () => (draggedSeries = store.selection.includes(series) ? store.selection : [series]),
          onOpen: () => { update((s) => void (s.selection = [series])); openTab({ kind: "tool", title: series.name, ref: "chart" }); },
        };
      }),
    })),
  }));
  const selected = new Set([...index].filter(([, series]) => selection.includes(series)).map(([id]) => id));

  return (
    <section className="column panel">
      <h2>Providers<button onClick={onImport}>Import…</button></h2>
      <div className="scroll">
        <Tree nodes={nodes} selected={selected} onSelect={(node, event) => {
          const ids = [...index.keys()];
          let result: string[];
          if (!index.has(node.id)) result = ids.filter((id) => id.startsWith(`${node.id}/`));
          else if (event.shiftKey && last && index.has(last)) {
            const [a, b] = [ids.indexOf(last), ids.indexOf(node.id)].sort((x, y) => x - y);
            result = ids.slice(a, b + 1);
          } else if (event.metaKey || event.ctrlKey) result = selected.has(node.id) ? [...selected].filter((id) => id !== node.id) : [...selected, node.id];
          else result = [node.id];
          setLast(node.id);
          update((s) => void (s.selection = result.map((id) => index.get(id)!)));
        }} />
        {nodes.length === 0 && <p className="hint">Csv, text, Excel (.xlsx) and JDemetra+ xml files</p>}
      </div>
    </section>
  );
}

function WorkspaceTree() {
  const { workspace, active, tabs } = useStore();
  const activeTab = tabs.find((o) => o.id === active);

  const node = (kind: Tab["kind"], ref: string, name: string, remove: () => void, rename?: (name: string) => void): TreeNode => ({
    id: `${kind}/${ref}`,
    label: name,
    onOpen: () => openTab({ kind, title: name, ref }),
    actions: (
      <>
        {rename && <button aria-label={`Rename ${name}`} title="Rename" onClick={() => {
          const result = prompt("New name", name);
          if (result) update((s) => { rename(result); s.tabs = s.tabs.map((o) => (o.ref === ref ? { ...o, title: result } : o)); });
        }}>✎</button>}
        <button aria-label={`Delete ${name}`} title="Delete" onClick={() => { if (confirm(`Delete ${name}?`)) { closeTabsOf(ref); remove(); } }}>✕</button>
      </>
    ),
  });
  const without = <T,>(items: T[], item: T) => items.filter((o) => o !== item);

  const nodes: TreeNode[] = [
    { id: "documents", label: "Documents", children: workspace.documents.map((o) => node("document", o.id, o.name, () => update((s) => void (s.workspace.documents = without(s.workspace.documents, o))), (name) => void (o.name = name))) },
    { id: "batches", label: "Multi-documents", children: workspace.batches.map((o) => node("batch", o.id, o.name, () => update((s) => void (s.workspace.batches = without(s.workspace.batches, o))), (name) => void (o.name = name))) },
    { id: "specs", label: "Specifications", children: workspace.specs.map((o) => node("spec", o.id, o.name, () => update((s) => void (s.workspace.specs = without(s.workspace.specs, o))), (name) => void (o.name = name))) },
    { id: "calendars", label: "Calendars", children: Object.keys(workspace.calendars).map((name) => node("calendar", name, name, () => void updateContext((ws) => void delete ws.calendars[name]))) },
    { id: "variables", label: "Variables", children: Object.keys(workspace.variables).map((name) => node("variables", name, name, () => void updateContext((ws) => void delete ws.variables[name]))) },
  ];

  return (
    <section className="column panel">
      <h2>{workspace.name}<button onClick={() => { const name = prompt("Name of the workspace", workspace.name); if (name) update((s) => void (s.workspace.name = name)); }}>Rename</button></h2>
      <div className="scroll">
        <Tree nodes={nodes} selected={new Set(activeTab ? [`${activeTab.kind}/${activeTab.ref}`] : [])} onSelect={(o) => o.onOpen?.()} />
      </div>
    </section>
  );
}
