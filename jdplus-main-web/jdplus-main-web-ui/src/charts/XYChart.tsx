import { useMemo } from "react";
import uPlot from "uplot";
import { formatNumber, type XY } from "../model";
import { axis, Plot, type PlotOptions } from "./Plot";
import { drawLevel } from "./TsChart";
import { cssVar, seriesColor } from "./theme";

interface Props {
  items: XY[];
  /** Abscissae in radians */
  radians?: boolean;
  kind?: "line" | "bars" | "stems";
  xLabel?: string;
  /** Vertical markers */
  markers?: { x: number[]; dashed: boolean }[];
  levels?: number[];
  /** Upper limit of the ordinates, for functions with infinite peaks */
  maxY?: number;
}

const PI_LABELS: Record<number, string> = { 0: "0", 3: "π/4", 6: "π/2", 9: "3π/4", 12: "π" };

export function XYChart({ items, radians, kind = "line", xLabel = "x", markers, levels, maxY }: Props) {
  const data = useMemo(() => {
    const xs = [...new Set(items.flatMap((o) => o.x))].sort((a, b) => a - b);
    return [
      xs,
      ...items.map((o) => {
        const values = new Map(o.x.map((x, i) => [x, o.y[i]]));
        return xs.map((x) => (values.has(x) ? values.get(x)! : undefined));
      }),
    ] as uPlot.AlignedData;
  }, [items]);

  const options = (): PlotOptions => ({
    scales: { x: { time: false, ...(radians ? { range: (_, min, max) => (min <= 0.05 && max >= 3.05 ? [0, Math.PI] : [min, max]) } : {}) }, ...(maxY !== undefined ? { y: { range: (_: uPlot, __: number, max: number): [number, number] => [0, Math.min(max * 1.05, maxY)] } } : {}) },
    cursor: { drag: { x: true, y: false } },
    series: [
      { label: xLabel, value: (_, x) => (x === null ? "–" : radians ? `${formatNumber(x / Math.PI, 3)}π${x > 0 ? ` (period ${formatNumber((2 * Math.PI) / x, 4)})` : ""}` : formatNumber(x, 5)) },
      ...items.map((o, i): uPlot.Series => ({
        label: o.name,
        stroke: seriesColor(i),
        width: kind === "bars" ? 0 : 1.5,
        points: { show: kind === "stems", size: 5, fill: seriesColor(i) },
        value: (_, value) => formatNumber(value),
        ...(kind === "bars" ? { fill: seriesColor(i), paths: uPlot.paths.bars!({ size: [0.8, 40] }) } : {}),
      })),
    ],
    axes: [
      axis(radians ? { splits: () => [0, 3, 6, 9, 12].map((o) => (o * Math.PI) / 12), values: (_, splits) => splits.map((x) => PI_LABELS[Math.round((x * 12) / Math.PI)] ?? "") } : {}),
      axis({ size: 62, values: (_, splits) => splits.map((o) => formatNumber(o)) }),
    ],
    hooks: {
      drawClear: [(u) => markers?.forEach((o) => drawMarkers(u, o.x, o.dashed))],
      draw: [(u) => levels?.forEach((level) => drawLevel(u, level))],
    },
  });

  return <Plot options={options} data={data} />;
}

function drawMarkers(u: uPlot, xs: number[], dashed: boolean) {
  const { left, top, width, height } = u.bbox;
  u.ctx.save();
  u.ctx.strokeStyle = cssVar(dashed ? "--series-2" : "--marker");
  u.ctx.lineWidth = devicePixelRatio;
  if (dashed) u.ctx.setLineDash([4, 4]);
  for (const x of xs) {
    const pos = u.valToPos(x, "x", true);
    if (pos < left || pos > left + width + 1) continue;
    u.ctx.beginPath();
    u.ctx.moveTo(pos, top);
    u.ctx.lineTo(pos, top + height);
    u.ctx.stroke();
  }
  u.ctx.restore();
}
