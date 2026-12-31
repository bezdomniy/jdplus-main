import { useEffect, useState } from "react";
import { call } from "../engine/engine";
import type { MethodId, MethodInfo, SpecRef } from "../model";
import { useStore } from "../store";

let cache: Promise<MethodInfo[]> | undefined;
export const loadMethods = () => (cache ??= call<MethodInfo[]>({ op: "methods" }));

export const defaultSpec: Record<MethodId, string> = { X13: "RSA4", TRAMOSEATS: "RSAfull", TRAMO: "TRfull", REGARIMA: "RG4" };

/** Default specifications of a method and specifications of the workspace. */
export function SpecSelect({ method, value, onChange }: { method: MethodId; value: SpecRef; onChange: (spec: SpecRef, name: string) => void }) {
  const { workspace } = useStore();
  const [names, setNames] = useState<string[]>([]);
  useEffect(() => void loadMethods().then((o) => setNames(o.find((m) => m.id === method)!.specifications)), [method]);
  const custom = workspace.specs.filter((o) => o.method === method);
  const current = typeof value === "string" ? value : (custom.find((o) => o.spec === value)?.id ?? "");
  return (
    <select value={current} aria-label="Specification" onChange={(event) => {
      const entry = custom.find((o) => o.id === event.target.value);
      onChange(entry ? entry.spec : event.target.value, entry ? entry.name : event.target.value);
    }}>
      {current === "" && <option value="">(custom)</option>}
      {names.map((o) => <option key={o}>{o}</option>)}
      {custom.length > 0 && <optgroup label="Workspace">{custom.map((o) => <option key={o.id} value={o.id}>{o.name}</option>)}</optgroup>}
    </select>
  );
}
