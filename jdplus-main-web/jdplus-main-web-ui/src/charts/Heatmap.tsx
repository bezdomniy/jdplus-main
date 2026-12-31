import { useEffect, useRef, useState } from "react";
import { formatNumber } from "../model";

const RAMP = ["#cce3fd", "#9dc8f7", "#6aabf1", "#338ced", "#2370cd", "#1757ac", "#0e3d7e"].map((o) => [1, 3, 5].map((i) => parseInt(o.slice(i, i + 2), 16)));

function color(t: number): number[] {
  const position = t * (RAMP.length - 1), i = Math.min(RAMP.length - 2, Math.floor(position));
  return RAMP[i].map((o, k) => o + (RAMP[i + 1][k] - o) * (position - i));
}

/** Values of a function of two parameters; the best point is marked. */
export function Heatmap({ x, y, z, xName, yName, point }: { x: number[]; y: number[]; z: (number | null)[][]; xName: string; yName: string; point: number[] }) {
  const ref = useRef<HTMLCanvasElement>(null);
  const [hover, setHover] = useState("");
  const values = z.flat().filter((o): o is number => o !== null);
  const min = Math.min(...values), max = Math.max(...values);

  useEffect(() => {
    const canvas = ref.current!;
    canvas.width = x.length;
    canvas.height = y.length;
    const context = canvas.getContext("2d")!;
    const image = context.createImageData(x.length, y.length);
    z.forEach((row, j) =>
      row.forEach((value, i) => {
        if (value === null) return;
        const [r, g, b] = color((value - min) / (max - min || 1));
        image.data.set([r, g, b, 255], ((y.length - 1 - j) * x.length + i) * 4);
      }),
    );
    context.putImageData(image, 0, 0);
  }, [x, y, z, min, max]);

  const percent = (value: number, axis: number[]) => (100 * (value - axis[0])) / (axis[axis.length - 1] - axis[0]);

  return (
    <div className="heatmap">
      <div className="legend">
        <span>{formatNumber(min, 5)}</span>
        <span className="ramp" />
        <span>{formatNumber(max, 5)}</span>
        <span>◯ estimate: {xName} = {formatNumber(point[0], 5)}, {yName} = {formatNumber(point[1], 5)}</span>
        <span className="hover-value">{hover}</span>
      </div>
      <div className="heatmap-body">
        <div className="heatmap-y"><span>{formatNumber(y[y.length - 1], 3)}</span><b>{yName}</b><span>{formatNumber(y[0], 3)}</span></div>
        <div className="heatmap-area"
          onMouseLeave={() => setHover("")}
          onMouseMove={(event) => {
            const box = event.currentTarget.getBoundingClientRect();
            const i = Math.min(x.length - 1, Math.max(0, Math.floor(((event.clientX - box.left) / box.width) * x.length)));
            const j = Math.min(y.length - 1, Math.max(0, y.length - 1 - Math.floor(((event.clientY - box.top) / box.height) * y.length)));
            setHover(`(${formatNumber(x[i], 3)}, ${formatNumber(y[j], 3)}) = ${formatNumber(z[j][i], 7)}`);
          }}>
          <canvas ref={ref} />
          <i className="heatmap-point" style={{ left: `${percent(point[0], x)}%`, bottom: `${percent(point[1], y)}%` }} />
        </div>
        <div className="heatmap-x"><span>{formatNumber(x[0], 3)}</span><b>{xName}</b><span>{formatNumber(x[x.length - 1], 3)}</span></div>
      </div>
    </div>
  );
}
