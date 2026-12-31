import { useEffect, useState } from "react";
import { call } from "../engine/engine";
import type { SpecDescription } from "../model";
import { type SpecEntry, update } from "../store";
import { SpecEditor } from "./SpecEditor";

/** Specification of the workspace. */
export function SpecView({ entry }: { entry: SpecEntry }) {
  const [description, setDescription] = useState<SpecDescription>();
  const [error, setError] = useState<string>();

  const load = (changes: Record<string, unknown>) =>
    call<SpecDescription>({ op: "specification", method: entry.method, spec: entry.spec, changes }).then(
      (result) => {
        setDescription(result);
        setError(undefined);
        if (Object.keys(changes).length > 0) update(() => void (entry.spec = result.state));
      },
      (ex: Error) => setError(ex.message),
    );

  useEffect(() => void load({}), [entry]);

  return (
    <div className="column narrow">
      {error && <div className="message error" role="alert">{error}</div>}
      {description && <SpecEditor description={description} onApply={(changes) => void load(changes)} />}
    </div>
  );
}
