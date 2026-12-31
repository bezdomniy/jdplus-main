import { type ReactNode, useEffect, useRef } from "react";

export function Dialog({ title, children, onClose }: { title: string; children: ReactNode; onClose: () => void }) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => ref.current!.showModal(), []);
  return <dialog ref={ref} aria-label={title} onClose={onClose}><h2>{title}<button aria-label="Close" onClick={onClose}>✕</button></h2>{children}</dialog>;
}
