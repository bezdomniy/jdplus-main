import { useEffect, useRef, useState } from "react";
import uPlot from "uplot";
import "uplot/dist/uPlot.min.css";
import { cssVar } from "./theme";

export type PlotOptions = Omit<uPlot.Options, "width" | "height">;

/** uPlot chart that fills its container; the options are rebuilt when the data or the theme change. */
export function Plot({ options, data }: { options: () => PlotOptions; data: uPlot.AlignedData }) {
  const ref = useRef<HTMLDivElement>(null);
  const [theme, setTheme] = useState(0);

  useEffect(() => {
    const listener = () => setTheme((o) => o + 1);
    window.addEventListener("themechange", listener);
    return () => window.removeEventListener("themechange", listener);
  }, []);

  useEffect(() => {
    const container = ref.current!;
    const size = () => {
      const legend = container.querySelector<HTMLElement>(".u-legend")?.offsetHeight ?? 26;
      return { width: Math.max(80, container.clientWidth), height: Math.max(60, container.clientHeight - legend) };
    };
    const plot = new uPlot({ ...options(), ...size() }, data, container);
    const observer = new ResizeObserver(() => plot.setSize(size()));
    observer.observe(container);
    return () => {
      observer.disconnect();
      plot.destroy();
    };
    // the options are derived from the data
  }, [data, theme]);

  return <div className="plot" ref={ref} />;
}

export function axis(extra: uPlot.Axis = {}): uPlot.Axis {
  return {
    stroke: cssVar("--text-secondary"),
    font: "11px system-ui",
    grid: { stroke: cssVar("--grid"), width: 1 },
    ticks: { stroke: cssVar("--grid"), width: 1, size: 4 },
    ...extra,
  };
}

export type { uPlot };
