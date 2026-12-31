import { defaultSpec } from "../documents/SpecSelect";
import { call } from "../engine/engine";
import { type BatchItem, newId, type Series } from "../model";
import { type BatchEntry, type DesktopFiles, type DocumentEntry, emptyWorkspace, type IndexItem, type Source, type SpecEntry, type Workspace } from "../store";
import type { Files } from "./folder";

interface XmlNode {
  tag: string;
  attributes?: Record<string, string>;
  children?: XmlNode[];
  text?: string;
}

type ReadResult = { warnings: string[] } & (
  | { kind: "batch"; entry: { items: Omit<BatchItem, "id">[]; meta?: Record<string, string> } }
  | { kind: "spec"; entry: Pick<SpecEntry, "method" | "spec"> }
  | { kind: "document"; entry: Pick<DocumentEntry, "method" | "spec" | "series" | "meta"> }
  | { kind: "variables"; entry: Record<string, Series> }
  | { kind: "calendars"; entry: Workspace["calendars"] }
);

/** What the desktop application doesn't have: it ignores this file. */
interface WebContent {
  version: 1;
  sources: Source[];
  /** Specification of the new items, by file */
  batches: Record<string, Pick<BatchEntry, "method" | "spec" | "specName">>;
}

const CALENDARS = { family: "Utilities@Calendars", name: "Calendars", path: "Calendars/Calendars.xml" };
const WEB_CONTENT = "Web/workspace.json";

const decode = (content: Uint8Array) => new TextDecoder().decode(content);
const encode = (text: string) => new TextEncoder().encode(text) as Uint8Array<ArrayBuffer>;

function toNode(element: Element): XmlNode {
  const result: XmlNode = { tag: element.localName };
  const attributes = [...element.attributes].filter((o) => o.name !== "xmlns" && o.prefix !== "xmlns");
  if (attributes.length > 0) result.attributes = Object.fromEntries(attributes.map((o) => [o.localName, o.value]));
  if (element.childElementCount > 0) result.children = [...element.children].map(toNode);
  else result.text = element.textContent ?? "";
  return result;
}

function parseXml(content: Uint8Array): XmlNode {
  const encoding = /^<\?xml[^>]*\sencoding=["']([^"']+)["']/.exec(decode(content.subarray(0, 200)))?.[1] ?? "UTF-8";
  // the invalid characters are refused by the desktop application too
  const document = new DOMParser().parseFromString(new TextDecoder(encoding, { fatal: true }).decode(content), "text/xml");
  if (document.querySelector("parsererror")) throw new Error("the file is not a valid xml file");
  return toNode(document.documentElement);
}

/** Paths of the files that describe the content of a workspace. */
export function findIndexes(files: Files): string[] {
  return [...files.keys()].filter((path) =>
    path.toLowerCase().endsWith(".xml")
    // macOS adds hidden files to the archives
    && !path.split("/").some((o) => o === "__MACOSX" || o.startsWith("."))
    && decode(files.get(path)!.subarray(0, 1000)).includes("demetraGenericWorkspace"));
}

/** Reads a workspace of the desktop application: an xml file and the folder of same name. */
export async function readDesktopWorkspace(all: Files, index: string): Promise<{ workspace: Workspace; desktop: DesktopFiles; warnings: string[] }> {
  const parent = index.slice(0, index.lastIndexOf("/") + 1);
  const base = index.slice(parent.length, -".xml".length);
  const files: Files = new Map();
  for (const [path, content] of all) {
    if (path === index) files.set(`${base}.xml`, content);
    else if (path.startsWith(`${parent}${base}/`) && !path.split("/").at(-1)!.startsWith(".")) files.set(path.slice(parent.length), content);
  }
  const { name, items } = await call<{ name: string | null; items: IndexItem[] }>({ op: "workspace.index", file: parseXml(all.get(index)!) });
  if (files.size === 1 && items.length > 0) throw new Error(`The folder "${base}" of the workspace is missing`);

  const workspace: Workspace = { ...emptyWorkspace(), name: name || base };
  const desktop: DesktopFiles = { base, name: name ?? "", items, files, opened: {}, variables: {} };
  const warnings: string[] = [];
  const web = files.get(`${base}/${WEB_CONTENT}`);
  const { sources = [], batches = {} } = web ? (JSON.parse(decode(web)) as WebContent) : {};
  workspace.sources = sources;

  for (const item of [...items, CALENDARS]) {
    if (!item.path) {
      warnings.push(`${item.name}: this type of item (${item.family}) can't be opened here, but it will be kept in the workspace`);
      continue;
    }
    const content = files.get(`${base}/${item.path}`);
    if (!content) {
      if (item !== CALENDARS) warnings.push(`${item.name}: its file (${item.path}) is missing`);
      continue;
    }
    if (item.path in desktop.opened) continue;
    try {
      const result = await call<ReadResult>({ op: "workspace.read", family: item.family, name: item.name, file: parseXml(content) });
      const common = { id: newId(), name: item.name, file: item.path };
      let read: unknown = result.entry;
      if (result.kind === "spec") {
        workspace.specs.push({ ...result.entry, ...common });
        read = specOf(result.entry);
      } else if (result.kind === "document") {
        workspace.documents.push({ ...result.entry, ...common });
        read = documentOf(result.entry);
      } else if (result.kind === "calendars") workspace.calendars = result.entry;
      else if (result.kind === "variables") {
        workspace.variables[item.name] = result.entry;
        desktop.variables[item.name] = item.path;
        read = variablesOf(result.entry);
      } else {
        const entries = result.entry.items.map((o) => ({ ...o, id: newId() }));
        const { method, spec, specName } = batches[item.path] ?? entries[0] ?? { method: "X13", spec: defaultSpec.X13, specName: defaultSpec.X13 };
        workspace.batches.push({ ...common, method, spec, specName, items: entries, meta: result.entry.meta });
        read = batchOf(workspace.batches.at(-1)!);
      }
      desktop.opened[item.path] = hash(read);
      warnings.push(...result.warnings);
    } catch (ex) {
      warnings.push(`${item.name} can't be read, but it will be kept in the workspace: ${(ex as Error).message}`);
    }
  }
  return { workspace, desktop, warnings };
}

/** Hash of the json representation (cyrb53) */
function hash(content: unknown): number {
  const text = JSON.stringify(content);
  let a = 0xdeadbeef, b = 0x41c6ce57;
  for (let i = 0; i < text.length; i++) {
    const c = text.charCodeAt(i);
    a = Math.imul(a ^ c, 2654435761);
    b = Math.imul(b ^ c, 1597334677);
  }
  a = Math.imul(a ^ (a >>> 16), 2246822507) ^ Math.imul(b ^ (b >>> 13), 3266489909);
  b = Math.imul(b ^ (b >>> 16), 2246822507) ^ Math.imul(a ^ (a >>> 13), 3266489909);
  return 4294967296 * (2097151 & b) + (a >>> 0);
}

// Only what is written in the files, to detect the changes

const seriesOf = ({ name, freq, year, pos, values, origin }: Series) => ({ name, freq, year, pos, values, origin });

const specOf = ({ method, spec }: Pick<SpecEntry, "method" | "spec">) => ({ method, spec });

const documentOf = ({ method, spec, series, meta }: Pick<DocumentEntry, "method" | "spec" | "series" | "meta">) => ({ method, spec, series: series && seriesOf(series), meta });

const variablesOf = (variables: Record<string, Series>) => Object.fromEntries(Object.entries(variables).map(([name, series]) => [name, seriesOf(series)]));

function batchOf({ items, meta }: BatchEntry) {
  return {
    meta,
    items: items.map(({ series, name, method, spec, specName, estimation, policy, priority, meta, row }) => ({
      series: seriesOf(series), name, method, spec, specName, estimation, policy, priority: priority || undefined, meta,
      row: row?.point && { valid: row.valid, spec: row.spec, quality: row.quality, point: row.point, end: row.end },
    })),
  };
}

const toFileName = (name: string) => name.replace(/[\\/:*?"<>|\u0000-\u001f]+/g, "_").replace(/^[. ]+|[. ]+$/g, "") || "Workspace";

export const defaultBase = (workspace: Workspace, desktop?: DesktopFiles) => desktop?.base ?? toFileName(workspace.name);

/**
 * Writes the workspace in the format of the desktop application. The files of the items that have not been modified are
 * kept as they are, and so are those that can't be read here.
 *
 * @returns the files and the paths of the items by identifier (name for the variables)
 */
export async function writeDesktopWorkspace(workspace: Workspace, previous?: DesktopFiles): Promise<{ desktop: DesktopFiles; paths: Map<string, string> }> {
  const base = defaultBase(workspace, previous);
  const files: Files = new Map(previous?.files);
  const opened: DesktopFiles["opened"] = {}, variables: Record<string, string> = {}, paths = new Map<string, string>();
  const items = (previous?.items ?? []).map((o) => ({ ...o }));

  const write = async (kind: ReadResult["kind"], name: string, entry: unknown, path?: string) => {
    const original = path && previous && path in previous.opened ? files.get(`${base}/${path}`) : undefined;
    const current = hash(entry);
    const unchanged = original && previous!.opened[path!] === current;
    const { xml, family = "", repository } = unchanged ? {} : await call<{ xml?: string; family?: string; repository?: string }>({
      op: "workspace.write", kind, name, entry, file: original && parseXml(original),
    });
    let target = original && path;
    if (!target) {
      if (kind === "calendars") target = CALENDARS.path;
      else {
        const used = new Set([...files.keys(), ...items.map((o) => `${base}/${o.path}`)].map((o) => o.toLowerCase()));
        let file = toFileName(name);
        for (let i = 2; used.has(`${base}/${repository}/${file}.xml`.toLowerCase()); i++) file = `${toFileName(name)}_${i}`;
        target = `${repository}/${file}.xml`;
        items.push({ family, name, file, readOnly: false, path: target });
      }
    }
    if (xml !== undefined) files.set(`${base}/${target}`, encode(xml));
    const item = items.find((o) => o.path === target);
    if (item) item.name = name;
    opened[target] = current;
    return target;
  };

  const batches: WebContent["batches"] = {};
  for (const entry of workspace.specs) paths.set(entry.id, await write("spec", entry.name, specOf(entry), entry.file));
  for (const entry of workspace.documents) paths.set(entry.id, await write("document", entry.name, documentOf(entry), entry.file));
  for (const batch of workspace.batches) {
    const path = await write("batch", batch.name, batchOf(batch), batch.file);
    paths.set(batch.id, path);
    const { method, spec, specName } = batch, first = batch.items[0];
    if (!first || first.method !== method || JSON.stringify(first.spec) !== JSON.stringify(spec)) batches[path] = { method, spec, specName };
  }
  for (const [name, entry] of Object.entries(workspace.variables)) {
    const path = await write("variables", name, variablesOf(entry), previous?.variables[name]);
    variables[name] = path;
    paths.set(name, path);
  }
  const hadCalendars = files.has(`${base}/${CALENDARS.path}`), readCalendars = previous !== undefined && CALENDARS.path in previous.opened;
  if (Object.keys(workspace.calendars).length > 0 || readCalendars) {
    if (hadCalendars && !readCalendars) throw new Error(`The new calendars can't be saved, because ${base}/${CALENDARS.path} can't be read`);
    await write("calendars", CALENDARS.name, workspace.calendars, CALENDARS.path);
  }

  // the items deleted by the user; the other ones have not been opened
  const deleted = Object.keys(previous?.opened ?? {}).filter((o) => !(o in opened));
  deleted.forEach((path) => files.delete(`${base}/${path}`));
  const remaining = items.filter((o) => !o.path || !deleted.includes(o.path));

  const web = `${base}/${WEB_CONTENT}`;
  if (workspace.sources.length > 0 || Object.keys(batches).length > 0) {
    files.set(web, encode(JSON.stringify({ version: 1, sources: workspace.sources, batches } satisfies WebContent)));
  } else files.delete(web);

  const index = `${base}.xml`;
  // an unnamed workspace is displayed with the name of its file
  const name = previous && !previous.name && workspace.name === base ? "" : workspace.name;
  if (!previous || name !== previous.name || JSON.stringify(remaining) !== JSON.stringify(previous.items)) {
    files.set(index, encode((await call<{ xml: string }>({ op: "workspace.writeIndex", name, items: remaining })).xml));
  }
  return { desktop: { base, name, items: remaining, files, opened, variables }, paths };
}
