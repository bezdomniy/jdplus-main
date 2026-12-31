import type { CalendarDefinition, Series } from "../model";

type Request = { op: string } & Record<string, unknown>;

interface Job {
  resolve: (value: any) => void;
  reject: (error: Error) => void;
}

let binary: Promise<string> | undefined;

/** The engine is downloaded once and shared by the workers: browsers may fail to cache simultaneous downloads of a large file. */
function engineUrl(): Promise<string> {
  const load = async (cache: RequestCache) => {
    const response = await fetch("./engine/jdplus.js.wasm", { cache });
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    return URL.createObjectURL(await response.blob());
  };
  binary ??= load("default").catch(() => load("no-store"));
  binary.catch(() => (binary = undefined));
  return binary;
}

/** An engine is single-threaded: its requests are processed one after the other. */
class EngineWorker {
  private readonly worker = new Worker("./engine-worker.js");
  private readonly jobs = new Map<number, Job>();
  private nextId = 0;
  readonly ready: Promise<void>;

  constructor() {
    this.ready = new Promise((resolve, reject) => {
      const fail = (message: string) => {
        const error = new Error(`The engine could not be loaded: ${message}`);
        reject(error);
        this.jobs.forEach((job) => job.reject(error));
        this.jobs.clear();
      };
      this.worker.onmessage = ({ data }) => {
        if (data.ready) return resolve();
        if (data.failure) return fail(data.failure);
        const job = this.jobs.get(data.id);
        this.jobs.delete(data.id);
        const response = JSON.parse(data.response);
        if (response?.error) job?.reject(new Error(response.error));
        else job?.resolve(response);
      };
      this.worker.onerror = (event) => fail(event.message);
      engineUrl().then((url) => this.worker.postMessage({ start: url }), (error: Error) => fail(error.message));
    });
    this.ready.catch(() => {
      this.worker.terminate();
      workers.splice(workers.indexOf(this), 1);
    });
  }

  get load() {
    return this.jobs.size;
  }

  call<T>(request: Request): Promise<T> {
    return new Promise<T>((resolve, reject) => {
      const id = this.nextId++;
      this.jobs.set(id, { resolve, reject });
      this.ready.catch(reject);
      this.worker.postMessage({ id, request: JSON.stringify(request) });
    });
  }
}

// Java threads are not available in the browser: the parallelism comes from several engines.
const MAX_WORKERS = Math.max(1, Math.min(4, (navigator.hardwareConcurrency || 2) - 1));
const workers: EngineWorker[] = [];
let context: Request | null = null;

function spawn(): EngineWorker {
  const worker = new EngineWorker();
  if (context) worker.call(context).catch(() => {});
  workers.push(worker);
  return worker;
}

function leastLoaded(): EngineWorker {
  const idle = workers.find((worker) => worker.load === 0);
  if (idle) return idle;
  if (workers.length < MAX_WORKERS) return spawn();
  return workers.reduce((a, b) => (b.load < a.load ? b : a));
}

export const engineReady = () => (workers[0] ?? spawn()).ready;

/** Stateless request, processed by any engine. */
export const call = <T>(request: Request): Promise<T> => leastLoaded().call<T>(request);

/** Engine to which a document is bound. */
export const acquire = (): Pick<EngineWorker, "call"> => leastLoaded();

export function setContext(calendars: Record<string, CalendarDefinition>, variables: Record<string, Record<string, Series>>) {
  context = { op: "context", calendars, variables };
  return Promise.all(workers.map((worker) => worker.call(context!)));
}

/** Processes items on all the engines; stops when `cancelled` returns true. */
export async function parallel<T>(items: T[], task: (item: T, engine: Pick<EngineWorker, "call">) => Promise<void>, cancelled: () => boolean) {
  while (workers.length < Math.min(MAX_WORKERS, items.length)) spawn();
  const queue = [...items];
  // the items of an engine that can't be loaded (not enough memory...) are processed by the others
  await Promise.any(workers.map((worker) => worker.ready));
  await Promise.all(
    workers.map(async (worker) => {
      if (!(await worker.ready.then(() => true, () => false))) return;
      for (let item = queue.shift(); item && !cancelled(); item = queue.shift()) await task(item, worker);
    }),
  );
}
