import { useEffect, useMemo, useRef, useState } from "react";
import { PayloadView } from "../components/PayloadView";
import { Split } from "../components/Split";
import { Tree, type TreeNode } from "../components/Tree";
import { acquire } from "../engine/engine";
import { type DocumentInfo, isSaMethod, type MethodId, type Payload, type Series, type SpecDescription, type SpecRef } from "../model";
import { useStore } from "../store";
import { SpecEditor } from "./SpecEditor";

interface Props {
  method: MethodId;
  spec: SpecRef;
  series: Series;
  title: string;
  /** Called with the new state when the specification has been modified */
  onSpecChange: (state: SpecRef, name: string) => void;
}

const SEPARATOR = "\u0000";

/** Results of a statistical method on one series: tree of the views, selected view and specification. */
export function DocumentView({ method, spec, series, title, onSpecChange }: Props) {
  const { contextVersion } = useStore();
  const [engine] = useState(acquire);
  const [info, setInfo] = useState<DocumentInfo>();
  const [description, setDescription] = useState<SpecDescription>();
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(true);
  const [path, setPath] = useState<string>(isSaMethod(method) ? "Main results" : "Input" + SEPARATOR + "Series");
  const [payload, setPayload] = useState<{ path: string; content: Payload }>();
  const [showSpec, setShowSpec] = useState(true);
  const doc = useRef<string>(undefined);
  /** State produced by this view, that must not be processed again */
  const own = useRef<SpecRef>(undefined);
  /** The requests are chained: a document is opened only once */
  const queue = useRef<Promise<void>>(Promise.resolve());

  const process = (request: Record<string, unknown>) => {
    setBusy(true);
    queue.current = queue.current.then(async () => {
      try {
        const result: DocumentInfo = await engine.call(doc.current ? { op: "process", doc: doc.current, ...request } : { op: "open", method, series, spec, ...request });
        doc.current = result.doc;
        const next: SpecDescription = await engine.call({ op: "spec", doc: result.doc });
        if ("changes" in request) {
          own.current = next.state;
          onSpecChange(next.state, next.name);
        }
        setDescription(next);
        setInfo(result);
        setError(undefined);
      } catch (ex) {
        setError((ex as Error).message);
      } finally {
        setBusy(false);
      }
    });
  };

  useEffect(() => {
    if (own.current !== undefined && own.current === spec) return;
    process({ spec, series });
  }, [spec, series, contextVersion]);

  useEffect(() => () => void queue.current.then(() => doc.current && engine.call({ op: "close", doc: doc.current })), []);

  useEffect(() => {
    if (!info?.valid) return;
    let obsolete = false;
    engine.call<Payload>({ op: "view", doc: info.doc, path: path.split(SEPARATOR) }).then(
      (content) => !obsolete && setPayload({ path, content }),
      (ex: Error) => !obsolete && setPayload({ path, content: { type: "message", text: ex.message } }),
    );
    return () => void (obsolete = true);
  }, [info, path]);

  const nodes = useMemo(() => toTree(info?.views.map((o) => o.path) ?? []), [info]);
  const available = info?.views.some((o) => o.path.join(SEPARATOR) === path);

  const content = !info && error ? <div className="message error">{error}</div>
    : !info ? <div className="message">Processing…</div>
    : !info.valid ? <div className="message error">The series could not be processed with this specification</div>
    : !available ? <div className="message">Select an item</div>
    : payload?.path !== path ? <div className="message">Computing…</div>
    : <PayloadView key={path} payload={payload.content} title={`${title} - ${path.split(SEPARATOR).join(" - ")}`} />;

  const main = (
    <Split key="main" ratio={0.2}>
      <div className="scroll panel"><Tree nodes={nodes} selected={new Set([path])} onSelect={(node) => setPath(node.id)} /></div>
      <div className="content">{content}</div>
    </Split>
  );

  return (
    <div className="column">
      <div className="toolbar">
        <b title={series.name}>{series.name}</b>
        <span className="tag">{description?.name}</span>
        {busy && <span className="busy">Processing…</span>}
        {info && error && <span className="error" role="alert">{error}</span>}
        <span className="spacer" />
        <button aria-pressed={showSpec} onClick={() => setShowSpec(!showSpec)}>Specification</button>
      </div>
      {showSpec && description
        ? <Split key="specification" ratio={0.76}>{main}<SpecEditor description={description} busy={busy} onApply={(changes) => process({ changes })} /></Split>
        : main}
    </div>
  );
}

function toTree(paths: string[][]): TreeNode[] {
  const roots: TreeNode[] = [];
  for (const path of paths) {
    let level = roots;
    path.forEach((label, i) => {
      const id = path.slice(0, i + 1).join(SEPARATOR);
      let node = level.find((o) => o.id === id);
      if (!node) level.push((node = { id, label }));
      if (i < path.length - 1) level = node.children ??= [];
    });
  }
  return roots;
}
