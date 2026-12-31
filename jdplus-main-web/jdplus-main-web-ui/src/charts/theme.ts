/** Validated categorical palette (light and dark steps), always used in this order. */
export const SERIES_COUNT = 8;

export const cssVar = (name: string) => getComputedStyle(document.documentElement).getPropertyValue(name).trim();

export const seriesColor = (index: number) => cssVar(`--series-${(index % SERIES_COUNT) + 1}`);

export type Theme = "light" | "dark";

export const currentTheme = (): Theme => (document.documentElement.dataset.theme as Theme) ?? "light";

export function applyTheme(theme: Theme) {
  document.documentElement.dataset.theme = theme;
  localStorage.setItem("theme", theme);
  window.dispatchEvent(new Event("themechange"));
}

export function initTheme() {
  const stored = localStorage.getItem("theme") as Theme | null;
  document.documentElement.dataset.theme = stored ?? (matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light");
}
