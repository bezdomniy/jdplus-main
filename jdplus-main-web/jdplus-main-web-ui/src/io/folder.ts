/** Direct access to the folders of the computer, only available in some browsers (Chrome, Edge...). */
type Permission = { mode: "read" | "readwrite" };

type Handle = FileSystemHandle & { requestPermission(options: Permission): Promise<PermissionState> };

export type Files = Map<string, Uint8Array<ArrayBuffer>>;

const picker = (window as { showDirectoryPicker?: (options: Permission & { id?: string }) => Promise<FileSystemDirectoryHandle> }).showDirectoryPicker;

export const foldersSupported = picker !== undefined;

/** @returns nothing if the user has cancelled the selection */
export async function pickFolder(mode: Permission["mode"]): Promise<FileSystemDirectoryHandle | undefined> {
  try {
    return await picker!.call(window, { mode, id: "workspace" });
  } catch (ex) {
    if ((ex as DOMException).name === "AbortError") return undefined;
    throw ex;
  }
}

/** The permission must be asked again after the page has been closed. */
export async function requestAccess(folder: FileSystemDirectoryHandle, mode: Permission["mode"]) {
  if ((await (folder as unknown as Handle).requestPermission({ mode })) !== "granted") throw new Error(`The access to the folder ${folder.name} has been refused`);
}

const missing = (ex: unknown) => ["NotFoundError", "TypeMismatchError"].includes((ex as DOMException).name);

async function parentOf(folder: FileSystemDirectoryHandle, path: string, create = false): Promise<[FileSystemDirectoryHandle, string]> {
  const names = path.split("/"), name = names.pop()!;
  let parent = folder;
  for (const o of names) parent = await parent.getDirectoryHandle(o, { create });
  return [parent, name];
}

export async function readFile(folder: FileSystemDirectoryHandle, path: string): Promise<Uint8Array<ArrayBuffer> | undefined> {
  try {
    const [parent, name] = await parentOf(folder, path);
    return new Uint8Array(await (await (await parent.getFileHandle(name)).getFile()).arrayBuffer());
  } catch (ex) {
    if (missing(ex)) return undefined;
    throw ex;
  }
}

/** The previous content is only replaced once the new one is complete. */
export async function writeFile(folder: FileSystemDirectoryHandle, path: string, content: Uint8Array<ArrayBuffer>) {
  const [parent, name] = await parentOf(folder, path, true);
  const stream = await (await parent.getFileHandle(name, { create: true })).createWritable();
  await stream.write(content);
  await stream.close();
}

export async function removeFile(folder: FileSystemDirectoryHandle, path: string) {
  const [parent, name] = await parentOf(folder, path);
  await parent.removeEntry(name);
}

export async function exists(folder: FileSystemDirectoryHandle, name: string): Promise<boolean> {
  for await (const [key] of entries(folder)) if (key.toLowerCase() === name.toLowerCase()) return true;
  return false;
}

const entries = (folder: FileSystemDirectoryHandle) => (folder as unknown as { entries(): AsyncIterable<[string, FileSystemDirectoryHandle | FileSystemFileHandle]> }).entries();

/** Reads the files of a folder that are accepted, by path. */
export async function readFiles(folder: FileSystemDirectoryHandle, accept: (path: string) => boolean, recursive: boolean, prefix = "", result: Files = new Map()): Promise<Files> {
  for await (const [name, handle] of entries(folder)) {
    const path = prefix + name.normalize();
    if (name.startsWith(".")) continue;
    if (handle.kind === "directory") {
      if (recursive) await readFiles(handle, accept, true, `${path}/`, result);
    } else if (accept(path)) result.set(path, new Uint8Array(await (await handle.getFile()).arrayBuffer()));
  }
  return result;
}
