import { useSyncExternalStore } from "react";
import { setContext } from "./engine/engine";
import type { BatchItem, CalendarDefinition, Holiday, MethodId, Series, SpecRef } from "./model";
import { newId } from "./model";
import type { Files } from "./io/folder";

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
  /** Path in the folder of the desktop workspace, if it has been read or saved there */
  file?: string;
}

export interface DocumentEntry {
  id: string;
  name: string;
  method: MethodId;
  spec: SpecRef;
  series?: Series;
  meta?: Record<string, string>;
  file?: string;
}

export interface BatchEntry {
  id: string;
  name: string;
  method: MethodId;
  spec: SpecRef;
  specName: string;
  items: BatchItem[];
  meta?: Record<string, string>;
  file?: string;
}

export interface Workspace {
  version: 1;
  name: string;
  sources: Source[];
  specs: SpecEntry[];
  documents: DocumentEntry[];
  batches: BatchEntry[];
  calendars: Record<string, CalendarDefinition>;
  variables: Record<string, Record<string, Series>>;
}

export interface IndexItem {
  family: string;
  name: string;
  file: string;
  readOnly?: boolean;
  comments?: string | null;
  /** Missing if this type of item is not supported */
  path?: string;
}

/** Files of the desktop application at the time of the last opening or saving: what is not modified is kept. */
export interface DesktopFiles {
  /** Name of the main file (without extension) and of the folder */
  base: string;
  name: string;
  items: IndexItem[];
  files: Files;
  /** Items that have been read: hash of the content by path in the folder */
  opened: Record<string, number>;
  /** Paths of the groups of variables */
  variables: Record<string, string>;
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
  desktop: undefined as DesktopFiles | undefined,
  /** Folder that contains the files of the workspace */
  folder: undefined as FileSystemDirectoryHandle | undefined,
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

const DB = "jdemetra", STORE = "workspaces", KEY = "current", DESKTOP_KEY = "desktop", FOLDER_KEY = "folder";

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

function read<T>(db: IDBDatabase, key: string): Promise<T | undefined> {
  return new Promise((resolve, reject) => {
    const request = db.transaction(STORE).objectStore(STORE).get(key);
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
}

/** The files are large: they are only written after an opening or a saving */
let savedDesktop: DesktopFiles | undefined;

function write(db: IDBDatabase) {
  const transaction = db.transaction(STORE, "readwrite");
  const { desktop, folder } = store;
  transaction.oncomplete = () => {
    savedDesktop = desktop;
    setSaveError(undefined);
  };
  if (desktop !== savedDesktop) {
    transaction.objectStore(STORE).put(desktop, DESKTOP_KEY);
    transaction.objectStore(STORE).put(folder, FOLDER_KEY);
  }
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

function parseWorkspace(text: string): Workspace {
  const result = JSON.parse(text);
  // the calendars were lists of holidays in the first version
  const calendars = Object.fromEntries(Object.entries<CalendarDefinition | Holiday[]>(result.calendars ?? {}).map(([name, o]) => [name, Array.isArray(o) ? { holidays: o } : o]));
  return { ...emptyWorkspace(), ...result, calendars };
}

export async function replaceWorkspace(workspace: Workspace, desktop?: DesktopFiles, folder?: FileSystemDirectoryHandle) {
  update((s) => {
    s.workspace = workspace;
    s.desktop = desktop;
    s.folder = folder;
    s.tabs = [];
    s.active = null;
    s.selection = [];
  });
  await updateContext(() => {});
}

export async function restoreWorkspace() {
  const db = await openDb();
  const text = await read<string>(db, KEY);
  if (!text) return;
  savedDesktop = await read<DesktopFiles>(db, DESKTOP_KEY);
  await replaceWorkspace(parseWorkspace(text), savedDesktop, await read<FileSystemDirectoryHandle>(db, FOLDER_KEY));
}
