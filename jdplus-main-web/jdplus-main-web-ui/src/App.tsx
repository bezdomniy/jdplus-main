import { useEffect, useRef, useState } from "react";
import { applyTheme, currentTheme } from "./charts/theme";
import { MenuBar, type MenuItem } from "./components/MenuBar";
import { Dialog } from "./components/Dialog";
import { Split } from "./components/Split";
import { Tree, type TreeNode } from "./components/Tree";
import { BatchView, NoData } from "./documents/BatchView";
import { CalendarView } from "./documents/CalendarView";
import { DocumentView } from "./documents/DocumentView";
import { SpecView } from "./documents/SpecView";
import { defaultSpec, SpecSelect } from "./documents/SpecSelect";
import { TOOLS, ToolView } from "./documents/ToolView";
import { VariablesView } from "./documents/VariablesView";
import { engineReady } from "./engine/engine";
import { findIndexes, readDesktopWorkspace } from "./io/desktop";
import { download } from "./io/exporter";
import { type Files, foldersSupported, pickFolder, readFiles } from "./io/folder";
import { importFile, sampleSource } from "./io/importer";
import { linkedFiles, refreshSeries } from "./io/links";
import { saveToFolder, toZip } from "./io/save";
import { unzip } from "./io/zip";
import { type CalendarDefinition, METHOD_LABELS, type MethodId, newId, type Series } from "./model";
import {
  closeTab, closeTabsOf, type DocumentEntry, emptyWorkspace, newBatch, newDocument, openTab, replaceWorkspace,
  restoreWorkspace, type Source, type SpecEntry, store, type Tab, uniqueName, update, updateContext, useStore,
} from "./store";

/** Series being dragged: the drag-and-drop never leaves the application */
let draggedSeries: Series[] = [];
const dragged = () => draggedSeries;

const METHODS = Object.keys(METHOD_LABELS) as MethodId[];

export function App() {
  const { workspace, tabs, active, selection, saveError, folder } = useStore();
  const [status, setStatus] = useState("Loading the engine…");
  const [task, setTask] = useState<string>();
  const [error, setError] = useState<string>();
  const [notice, setNotice] = useState<string>();
  const [choice, setChoice] = useState<{ names: string[]; onChoose: (name: string) => void }>();
  const [restored, setRestored] = useState(false);
  const dataInput = useRef<HTMLInputElement>(null);
  const workspaceInput = useRef<HTMLInputElement>(null);
  const refreshInput = useRef<HTMLInputElement>(null);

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

  /** Displays the failures. */
  const run = async (label: string, action: () => Promise<void>) => {
    setError(undefined);
    setNotice(undefined);
    setTask(`${label}…`);
    try {
      await action();
    } catch (ex) {
      setError((ex as Error).message);
    } finally {
      setTask(undefined);
    }
  };

  const canReplace = () => {
    const { sources, specs, documents, batches, calendars, variables } = store.workspace;
    const empty = [sources, specs, documents, batches, Object.keys(calendars), Object.keys(variables)].every((o) => o.length === 0);
    return empty || confirm("Close the current workspace? Save it first to keep it.");
  };

  const openDesktop = async (files: Files, read: (index: string) => Promise<{ files: Files; folder?: FileSystemDirectoryHandle }>, missing: string) => {
    const open = async (index: string) => {
      const source = await read(index);
      const { workspace, desktop, warnings } = await readDesktopWorkspace(source.files, index);
      if (!canReplace()) return;
      await replaceWorkspace(workspace, desktop, source.folder);
      if (warnings.length > 0) setError(`${workspace.name} is open, but some items need your attention:\n${warnings.join("\n")}`);
    };
    const indexes = findIndexes(files);
    if (indexes.length === 0) throw new Error(missing);
    if (indexes.length === 1) await open(indexes[0]);
    else setChoice({ names: indexes.sort(), onChoose: (index) => void run("Opening the workspace", () => open(index)) });
  };

  const openFile = (file: File) => run("Opening the workspace", async () => {
    try {
      const files = await unzip(file);
      await openDesktop(files, async () => ({ files }), "This zip file doesn't contain a workspace: it must contain its xml file and the folder of same name");
    } catch (ex) {
      throw new Error(`${file.name}: ${(ex as Error).message}`);
    }
  });

  const openFolder = () => run("Opening the workspace", async () => {
    const folder = await pickFolder("read");
    if (!folder) return;
    await openDesktop(
      await readFiles(folder, (path) => /\.xml$/i.test(path), false),
      async (index) => {
        const base = index.slice(0, -".xml".length);
        const handle = await folder.getDirectoryHandle(base).catch(() => undefined);
        const files = await readFiles(folder, (path) => path === index, false);
        return { files: handle ? await readFiles(handle, (path) => !/\.bak$/i.test(path), true, `${base}/`, files) : files, folder };
      },
      `There is no workspace in the folder ${folder.name}: select the folder that contains the xml file of the workspace`,
    );
  });

  const saveZip = () => run("Saving the workspace", async () => {
    const { name, content } = await toZip();
    download(name, content, "application/zip");
  });

  const saveWorkspace = () => (foldersSupported ? run("Saving the workspace", async () => {
    const target = store.folder ?? (await pickFolder("readwrite"));
    if (!target) return;
    const saved = await saveToFolder(target, (files) =>
      confirm(`These files have been modified by another application since the workspace has been opened here:\n\n${files.join("\n")}\n\nReplace them? Their content will be kept in files with the extension .bak`));
    if (saved) setNotice(`${store.workspace.name} is saved in the folder ${target.name}`);
  }) : saveZip());

  const refreshData = (files: File[]) => run("Reading the files", async () => {
    const sources: Source[] = [];
    for (const file of files) sources.push(await importFile(file));
    let result!: ReturnType<typeof refreshSeries>;
    await updateContext((ws) => {
      result = refreshSeries(ws, sources);
      // the new data must not be mixed with the previous ones
      ws.sources = ws.sources.map((o) => { const source = sources.find((x) => x.name === o.name); return source ? { ...source, id: o.id } : o; });
    });
    update((s) => void (s.selection = []));
    const { count, missing, otherFiles } = result;
    setNotice(`${count} series updated${count > 0 ? ": the models of the multi-processings are estimated again with “Run” or “Refresh”" : ""}`);
    const problems = [
      ...(missing.length > 0 ? ["These series have not been found in the files:", ...missing.slice(0, 10), ...(missing.length > 10 ? [`and ${missing.length - 10} others`] : [])] : []),
      ...(otherFiles.length > 0 ? [`Other files are used by the workspace: ${otherFiles.join(", ")}`] : []),
    ];
    if (problems.length > 0) setError(problems.join("\n"));
  });

  const selectDataFiles = () => {
    const files = linkedFiles(store.workspace);
    if (files.length === 0) setError("The series of this workspace are not linked with files");
    else {
      setNotice(`Select the current version of: ${files.join(", ")}`);
      refreshInput.current!.click();
    }
  };

  const openDocument = (method: MethodId) => newDocument(method, defaultSpec[method], selection[0]);
  const tool = (name: string): MenuItem => ({ label: TOOLS[name].title, action: () => openTab({ kind: "tool", title: TOOLS[name].title, ref: name }) });

  const newSpec = (method: MethodId) => {
    const entry: SpecEntry = { id: newId(), name: uniqueName("Spec-", workspace.specs.map((o) => o.name)), method, spec: defaultSpec[method] };
    update((s) => void s.workspace.specs.push(entry));
    openTab({ kind: "spec", title: entry.name, ref: entry.id });
  };

  const newCalendar = (definition: CalendarDefinition) => {
    const name = prompt("Name of the calendar", uniqueName("Calendar_", Object.keys(workspace.calendars)));
    if (!name || name in workspace.calendars) return;
    void updateContext((ws) => void (ws.calendars[name] = definition)).then(() => openTab({ kind: "calendar", title: name, ref: name }));
  };

  const newVariables = () => {
    const name = prompt("Name of the group of variables", uniqueName("Vars_", Object.keys(workspace.variables)))?.replace(/[.+\-*/\s]+/g, "_");
    if (!name || name in workspace.variables) return;
    void updateContext((ws) => void (ws.variables[name] = {})).then(() => openTab({ kind: "variables", title: name, ref: name }));
  };

  const menus: MenuItem[] = [
    { label: "File", items: [
      { label: "New workspace", action: () => canReplace() && void replaceWorkspace(emptyWorkspace()) },
      ...(foldersSupported ? [{ label: "Open workspace folder…", action: () => void openFolder() }] : []),
      { label: "Open workspace file (.zip)…", action: () => workspaceInput.current!.click() },
      { label: !foldersSupported ? "Save workspace as zip" : folder ? `Save workspace in ${folder.name}` : "Save workspace in a folder…", action: () => void saveWorkspace() },
      ...(foldersSupported ? [{ label: "Save a copy as zip", action: () => void saveZip() }] : []),
      { label: "Import data…", action: () => dataInput.current!.click() },
      { label: "Refresh data from files…", action: selectDataFiles },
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
      { label: "New calendar", items: [
        { label: "National calendar…", action: () => newCalendar({ holidays: [] }) },
        { label: "Chained calendar…", action: () => newCalendar({ chained: ["", ""], date: "2000-01-01" }) },
        { label: "Composite calendar…", action: () => newCalendar({ composite: [] }) },
      ] },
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
      <input ref={workspaceInput} type="file" hidden accept=".zip" aria-label="Open workspace" onChange={(event) => { if (event.target.files![0]) void openFile(event.target.files![0]); event.target.value = ""; }} />
      <input ref={refreshInput} type="file" hidden multiple accept=".csv,.txt,.tsv,.xlsx,.xml" aria-label="Refresh data" onChange={(event) => { void refreshData([...event.target.files!]); event.target.value = ""; }} />
      {choice && (
        <Dialog title="Select a workspace" onClose={() => setChoice(undefined)}>
          <div className="choices">{choice.names.map((name) => <button key={name} onClick={() => { setChoice(undefined); choice.onChoose(name); }}>{name.replace(/\.xml$/i, "")}</button>)}</div>
        </Dialog>
      )}
      {notice && <div className="banner notice" role="status">{notice}<button aria-label="Dismiss notice" onClick={() => setNotice(undefined)}>✕</button></div>}
      {error && <div className="banner" role="alert">{error}<button aria-label="Dismiss" onClick={() => setError(undefined)}>✕</button></div>}
      {saveError && <div className="banner" role="alert">The workspace is not saved in the browser ({saveError}): save it in a file to keep it.</div>}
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
                <p>The workspaces of the desktop application can be opened {foldersSupported && "from their folder, or "}from a zip file with their xml file and the folder of same name.</p>
                <p>The files are processed in your browser: nothing is sent to a server.</p>
              </div>
            )}
          </div>
        </Split>
      </main>
      <footer><span>{task ?? status}</span><span className="spacer" /><span>{selection.length > 0 && `${selection.length} series selected`}</span></footer>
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
      {entry.series && entry.series.values.length === 0 ? <NoData /> : entry.series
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
