import { type ReactNode, useRef, useState } from "react";

/** Two resizable panels. */
export function Split({ vertical, ratio = 0.5, children }: { vertical?: boolean; ratio?: number; children: [ReactNode, ReactNode] }) {
  const ref = useRef<HTMLDivElement>(null);
  const [value, setValue] = useState(ratio);
  return (
    <div className={vertical ? "split vertical" : "split"} ref={ref}>
      <div style={{ flex: `${value} 1 0` }}>{children[0]}</div>
      <div className="splitter" role="separator"
        onPointerDown={(event) => event.currentTarget.setPointerCapture(event.pointerId)}
        onPointerMove={(event) => {
          if (!event.currentTarget.hasPointerCapture(event.pointerId)) return;
          const box = ref.current!.getBoundingClientRect();
          const position = vertical ? (event.clientY - box.top) / box.height : (event.clientX - box.left) / box.width;
          setValue(Math.min(0.9, Math.max(0.1, position)));
        }} />
      <div style={{ flex: `${1 - value} 1 0` }}>{children[1]}</div>
    </div>
  );
}
