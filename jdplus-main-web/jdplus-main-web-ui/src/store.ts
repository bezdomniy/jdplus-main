import { useSyncExternalStore } from "react";
import { setContext } from "./engine/engine";
import type { BatchItem, Holiday, MethodId, Series, SpecRef } from "./model";
import { newId } from "./model";

export interface Source {
  id: string;
  name: string;
  collections: { name: string; series: Series[] }[];
}

export interface SpecEntry {
  id: string;
  name: string;
  method: MethodId;
  spec: SpecRef;
}

export interface DocumentEntry {
  id: string;
  name: string;
  method: MethodId;
  spec: SpecRef;
  series?: Series;
}

export interface BatchEntry {
  id: string;
  name: string;
  method: MethodId;
  spec: SpecRef;
  specName: string;
  items: BatchItem[];
}

export interface Workspace {
  version: 1;
  name: string;
  sources: Source[];
  specs: SpecEntry[];
  documents: DocumentEntry[];
  batches: BatchEntry[];
  calendars: Record<string, Holiday[]>;
  variables: Record<string, Record<string, Series>>;
}

/** Tab of the main area. */
export interface Tab {
  id: string;
  kind: "document" | "batch" | "calendar" | "variables" | "spec" | "tool";
  title: string;
  /** Identifier of the workspace item or name of the tool */
  ref: string;
}

export const emptyWorkspace = (): Workspace => ({
  version: 1,
  name: "Workspace_1",
  sources: [],
  specs: [],
  documents: [],
  batches: [],
  calendars: {},
  variables: {},
});

export const store = {
  workspace: emptyWorkspace(),
  /** Last failure of the automatic save, if any */
  saveError: undefined as string | undefined,
  tabs: [] as Tab[],
  active: null as string | null,
  /** Series selected in the providers, used as default input */
  selection: [] as Series[],
  /** Increased when calendars or variables change: the documents have to be processed again */
  contextVersion: 0,
};

let version = 0;
const listeners = new Set<() => void>();

export function useStore() {
  useSyncExternalStore(
    (listener) => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    () => version,
  );
  return store;
}

/** Applies a change to the store, refreshes the user interface and saves the workspace. */
export function update(change: (s: typeof store) => void) {
  change(store);
  refresh();
  scheduleSave();
}

function refresh() {
  version++;
  listeners.forEach((listener) => listener());
}

function setSaveError(message?: string) {
  if (store.saveError === message) return;
  store.saveError = message;
  refresh();
}

export async function updateContext(change: (ws: Workspace) => void) {
  change(store.workspace);
  await setContext(store.workspace.calendars, store.workspace.variables);
  update((s) => void s.contextVersion++);
}

export function openTab(tab: Omit<Tab, "id">) {
  update((s) => {
    const existing = tab.kind === "tool" ? undefined : s.tabs.find((o) => o.kind === tab.kind && o.ref === tab.ref);
    const target = existing ?? { ...tab, id: newId() };
    if (!existing) s.tabs = [...s.tabs, target];
    s.active = target.id;
  });
}

export function closeTab(id: string) {
  update((s) => {
    const index = s.tabs.findIndex((tab) => tab.id === id);
    s.tabs = s.tabs.filter((tab) => tab.id !== id);
    if (s.active === id) s.active = (s.tabs[index] ?? s.tabs[index - 1])?.id ?? null;
  });
}

export function closeTabsOf(ref: string) {
  store.tabs.filter((tab) => tab.ref === ref).forEach((tab) => closeTab(tab.id));
}

export function uniqueName(prefix: string, names: string[]) {
  for (let i = 1; ; i++) if (!names.includes(`${prefix}${i}`)) return `${prefix}${i}`;
}

export function newDocument(method: MethodId, spec: SpecRef, series?: Series) {
  const entry: DocumentEntry = { id: newId(), name: uniqueName(`${method}-`, store.workspace.documents.map((o) => o.name)), method, spec, series };
  update((s) => void s.workspace.documents.push(entry));
  openTab({ kind: "document", title: entry.name, ref: entry.id });
}

export function newBatch(method: MethodId, spec: string, series: Series[] = []) {
  const entry: BatchEntry = { id: newId(), name: uniqueName("SAProcessing-", store.workspace.batches.map((o) => o.name)), method, spec, specName: spec, items: [] };
  entry.items = series.map((o) => newBatchItem(entry, o));
  update((s) => void s.workspace.batches.push(entry));
  openTab({ kind: "batch", title: entry.name, ref: entry.id });
}

export const newBatchItem = (batch: BatchEntry, series: Series): BatchItem => ({ id: newId(), series, method: batch.method, spec: batch.spec, specName: batch.specName });

// ---- persistence: the current workspace is kept in the browser

const DB = "jdemetra", STORE = "workspaces", KEY = "current";

// kept open: there is no time to open it when the page is closing
let database: IDBDatabase | undefined;

function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(DB, 1);
    request.onupgradeneeded = () => request.result.createObjectStore(STORE);
    request.onsuccess = () => {
      database = request.result;
      database.onclose = () => (database = undefined);
      resolve(database);
    };
    request.onerror = () => reject(request.error);
  });
}

function read(db: IDBDatabase): Promise<string | undefined> {
  return new Promise((resolve, reject) => {
    const request = db.transaction(STORE).objectStore(STORE).get(KEY);
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
}

function write(db: IDBDatabase) {
  const transaction = db.transaction(STORE, "readwrite");
  transaction.oncomplete = () => setSaveError(undefined);
  transaction.onabort = () => setSaveError(transaction.error?.message ?? "transaction aborted");
  transaction.objectStore(STORE).put(JSON.stringify(store.workspace), KEY);
  transaction.commit();
}

let timer: ReturnType<typeof setTimeout> | undefined;

function scheduleSave() {
  clearTimeout(timer);
  timer = setTimeout(save, 400);
}

function save() {
  clearTimeout(timer);
  timer = undefined;
  if (database) write(database);
  else openDb().then(write).catch((ex: Error) => setSaveError(ex.message));
}

// The page may be closed before the end of the delay. The database can't be written any more in the later events (pagehide...).
window.addEventListener("beforeunload", () => {
  if (timer !== undefined) save();
});

// on mobile devices, the page may be stopped without other event
document.addEventListener("visibilitychange", () => {
  if (document.visibilityState === "hidden" && timer !== undefined) save();
});

export function parseWorkspace(text: string): Workspace {
  const result = JSON.parse(text);
  if (result?.version !== 1 || !Array.isArray(result.documents)) throw new Error("This file is not a JDemetra+ web workspace");
  return { ...emptyWorkspace(), ...result };
}

export async function replaceWorkspace(workspace: Workspace) {
  update((s) => {
    s.workspace = workspace;
    s.tabs = [];
    s.active = null;
    s.selection = [];
  });
  await updateContext(() => {});
}

export async function restoreWorkspace() {
  const text = await read(await openDb());
  if (text) await replaceWorkspace(parseWorkspace(text));
}
