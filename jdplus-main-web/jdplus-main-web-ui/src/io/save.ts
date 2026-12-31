import { type DesktopFiles, store, update, type Workspace } from "../store";
import { defaultBase, writeDesktopWorkspace } from "./desktop";
import { exists, type Files, readFile, removeFile, requestAccess, writeFile } from "./folder";
import { zip } from "./zip";

const same = (a?: Uint8Array, b?: Uint8Array) => a === b || (!!a && !!b && a.length === b.length && a.every((o, i) => o === b[i]));

const toBackup = (path: string) => path.replace(/\.[^./]*$/, ".bak");

/** The next saving is compared with these files. */
function setSaved(workspace: Workspace, desktop: DesktopFiles, paths: Map<string, string>, folder: FileSystemDirectoryHandle) {
  // another workspace may have been opened in the meantime
  if (store.workspace !== workspace) return;
  update((s) => {
    for (const entry of [...workspace.specs, ...workspace.documents, ...workspace.batches]) entry.file = paths.get(entry.id) ?? entry.file;
    s.desktop = desktop;
    s.folder = folder;
  });
}

/**
 * Writes the workspace in a folder. Only the modified files are written, after a copy of the previous ones (.bak).
 *
 * @param overwrite called with the files modified by another application since the last opening or saving
 * @returns false if the user has cancelled
 */
export async function saveToFolder(folder: FileSystemDirectoryHandle, overwrite: (files: string[]) => boolean): Promise<boolean> {
  const { workspace, desktop: previous } = store;
  const inPlace = folder === store.folder;
  await requestAccess(folder, "readwrite");
  const base = defaultBase(workspace, previous);
  if (!inPlace && ((await exists(folder, `${base}.xml`)) || (await exists(folder, base)))) {
    throw new Error(`There is already a workspace "${base}" in the folder ${folder.name}: choose another folder, or open that workspace`);
  }
  const { desktop, paths } = await writeDesktopWorkspace(workspace, previous);
  const before: Files = inPlace && previous ? previous.files : new Map();
  const changes = [...new Set([...before.keys(), ...desktop.files.keys()])].filter((path) => !same(before.get(path), desktop.files.get(path)));
  // the main file at the end: it is only valid with the other ones
  changes.sort((a, b) => Number(a === `${base}.xml`) - Number(b === `${base}.xml`));
  const current = new Map<string, Uint8Array<ArrayBuffer> | undefined>();
  for (const path of changes) current.set(path, await readFile(folder, path));
  const conflicts = changes.filter((path) => !same(current.get(path), before.get(path)) && !same(current.get(path), desktop.files.get(path)));
  if (conflicts.length > 0 && !overwrite(conflicts)) return false;

  const write = async (path: string) => {
    const content = desktop.files.get(path), old = current.get(path);
    if (same(old, content)) return;
    if (old) await writeFile(folder, toBackup(path), old);
    if (content) await writeFile(folder, path, content);
    else await removeFile(folder, path);
  };
  // the files of the deleted items are only removed once the main file doesn't refer to them any more
  for (const path of changes.filter((o) => desktop.files.has(o))) await write(path);
  for (const path of changes.filter((o) => !desktop.files.has(o))) await write(path);
  setSaved(workspace, desktop, paths, folder);
  return true;
}

export async function toZip(): Promise<{ name: string; content: Blob }> {
  const { desktop } = await writeDesktopWorkspace(store.workspace, store.desktop);
  return { name: `${desktop.base}.zip`, content: await zip(desktop.files) };
}
