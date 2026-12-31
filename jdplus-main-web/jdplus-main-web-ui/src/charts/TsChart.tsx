import { useMemo } from "react";
import uPlot from "uplot";
import { formatNumber, periodName, type Series, timeOf } from "../model";
import { axis, Plot, type PlotOptions } from "./Plot";
import { cssVar, seriesColor } from "./theme";

interface Band {
  lower: Series;
  upper: Series;
}

const points = (series: Series): Map<number, number | null> => new Map(series.values.map((value, i) => [Math.round(timeOf(series, i) * 12), value]));

/** Interactive chart of time series: drag to zoom, double click to reset. */
export function TsChart({ series, band, levels, bars }: { series: Series[]; band?: Band; levels?: number[]; bars?: boolean }) {
  const freq = Math.max(1, ...series.map((o) => o.freq));

  const data = useMemo(() => {
    const columns = [...series, ...(band ? [band.lower, band.upper] : [])].map(points);
    const months = [...new Set(columns.flatMap((column) => [...column.keys()]))].sort((a, b) => a - b);
    return [months, ...columns.map((column) => months.map((month) => (column.has(month) ? column.get(month)! : undefined)))] as uPlot.AlignedData;
  }, [series, band]);

  const options = (): PlotOptions => ({
    scales: { x: { time: false } },
    cursor: { drag: { x: true, y: false }, points: { size: 7 } },
    series: [
      { label: "Period", value: (_, month) => (month === null ? "–" : freq === 1 ? String(Math.floor(month / 12)) : `${periodName(freq, Math.floor(((month % 12) * freq) / 12))} ${Math.floor(month / 12)}`) },
      ...series.map((o, i): uPlot.Series => ({
        label: o.name,
        stroke: seriesColor(i),
        width: 1.5,
        points: { show: o.values.length < 30 && !bars },
        value: (_, value) => formatNumber(value),
        ...(bars ? { paths: uPlot.paths.bars!({ size: [0.6, 14] }), fill: seriesColor(i), width: 0 } : {}),
      })),
      ...(band
        ? [band.lower, band.upper].map((o): uPlot.Series => ({ label: o.name, stroke: seriesColor(1), width: 1, dash: [4, 3], points: { show: false }, value: (_, value) => formatNumber(value) }))
        : []),
    ],
    axes: [
      axis({ values: (_, splits) => splits.map((month) => (month % 12 === 0 ? String(month / 12) : "")), incrs: [12, 24, 60, 120, 240, 600] }),
      axis({ size: 62, values: (_, splits) => splits.map((o) => formatNumber(o)) }),
    ],
    hooks: {
      drawClear: [(u) => shadeForecasts(u, series)],
      draw: [(u) => levels?.forEach((level) => drawLevel(u, level))],
    },
  });

  return <Plot options={options} data={data} />;
}

/** The backcasts and the forecasts are identified by a shaded area. */
function shadeForecasts(u: uPlot, series: Series[]) {
  const actual = series.filter((o) => o.beg !== undefined || o.end !== undefined);
  if (actual.length === 0) return;
  const { left, top, width, height } = u.bbox;
  const x = (o: Series, index: number) => Math.min(left + width, Math.max(left, u.valToPos(Math.round(timeOf(o, index) * 12), "x", true)));
  const start = Math.min(...actual.map((o) => x(o, o.beg ?? 0)));
  const end = Math.max(...actual.map((o) => x(o, (o.end ?? o.values.length) - 1)));
  u.ctx.save();
  u.ctx.fillStyle = cssVar("--shade");
  if (start > left) u.ctx.fillRect(left, top, start - left, height);
  if (end < left + width) u.ctx.fillRect(end, top, left + width - end, height);
  u.ctx.restore();
}

export function drawLevel(u: uPlot, level: number) {
  const { left, width, top, height } = u.bbox;
  const y = u.valToPos(level, "y", true);
  if (y < top || y > top + height) return;
  u.ctx.save();
  u.ctx.strokeStyle = cssVar("--text-secondary");
  u.ctx.setLineDash([6, 4]);
  u.ctx.lineWidth = devicePixelRatio;
  u.ctx.beginPath();
  u.ctx.moveTo(left, y);
  u.ctx.lineTo(left + width, y);
  u.ctx.stroke();
  u.ctx.restore();
}
