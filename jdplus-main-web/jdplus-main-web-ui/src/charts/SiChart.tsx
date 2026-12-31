import { useState } from "react";
import { useSize } from "./useSize";
import { formatNumber, periodLabel, periodName, type SiData } from "../model";

const TOP = 12, BOTTOM = 24, LEFT = 56;

/** S-I ratio: one panel per period of the year, with the seasonal component, its mean and the S-I values. */
export function SiChart({ seasonal, si }: SiData) {
  const [hover, setHover] = useState<string | null>(null);
  const [ref, { width, height }] = useSize<SVGSVGElement>();
  const { freq, pos } = seasonal;
  const all = [...seasonal.values, ...(si?.values ?? [])].filter((o): o is number => o !== null);
  const min = Math.min(...all, Infinity), max = Math.max(...all, -Infinity), margin = (max - min) * 0.04 || 1;
  const y = (value: number) => TOP + ((max + margin - value) / (max - min + 2 * margin)) * (height - TOP - BOTTOM);
  const panel = (width - LEFT) / freq;
  const ticks = Array.from({ length: 5 }, (_, i) => min + ((max - min) * i) / 4);

  return (
    <div className="si-chart">
      <div className="legend">
        <span><i className="swatch line" style={{ background: "var(--series-1)" }} />Seasonal</span>
        <span><i className="swatch line" style={{ background: "var(--text-secondary)" }} />Mean</span>
        {si && <span><i className="swatch dot" style={{ background: "var(--series-2)" }} />S-I ratio</span>}
        <span className="hover-value">{hover}</span>
      </div>
      <svg ref={ref} onMouseLeave={() => setHover(null)}>
        {ticks.map((o) => (
          <g key={o}>
            <line x1={LEFT} x2={width} y1={y(o)} y2={y(o)} stroke="var(--grid)" />
            <text x={LEFT - 6} y={y(o) + 4} textAnchor="end">{formatNumber(o, 4)}</text>
          </g>
        ))}
        {Array.from({ length: freq }, (_, p) => {
          const first = (p - pos + freq) % freq;
          const indexes = seasonal.values.map((_, i) => i).filter((i) => i >= first && (i - first) % freq === 0);
          const x = (k: number) => LEFT + p * panel + 5 + (k * (panel - 10)) / Math.max(1, indexes.length - 1);
          const values = indexes.map((i) => seasonal.values[i]).filter((o): o is number => o !== null);
          const mean = values.reduce((a, b) => a + b, 0) / values.length;
          return (
            <g key={p}>
              {si && indexes.map((i, k) => si.values[i] !== null && si.values[i] !== undefined && (
                <circle key={i} cx={x(k)} cy={y(si.values[i]!)} r={2.2} fill="var(--series-2)" stroke="transparent" strokeWidth={6}
                  onMouseEnter={() => setHover(`${periodLabel(seasonal, i)}: seasonal ${formatNumber(seasonal.values[i], 5)}, S-I ${formatNumber(si.values[i], 5)}`)} />
              ))}
              <line x1={x(0)} x2={x(indexes.length - 1)} y1={y(mean)} y2={y(mean)} stroke="var(--text-secondary)" />
              <polyline points={indexes.map((i, k) => `${x(k)},${y(seasonal.values[i] ?? mean)}`).join(" ")} fill="none" stroke="var(--series-1)" strokeWidth={2} pointerEvents="none" />
              <text x={LEFT + (p + 0.5) * panel} y={height - 7} textAnchor="middle">{periodName(freq, p)}</text>
            </g>
          );
        })}
      </svg>
    </div>
  );
}
