const pairs = (names: string[]) => names.flatMap((name) => [name, "T-stat"]);
const range = (n: number, name: (i: number) => string) => Array.from({ length: n }, (_, i) => name(i + 1));

/** Titles of the columns returned by the engine for each table */
export const MATRIX_TITLES: Record<string, string[]> = {
  "Main results": ["N", "Seasonal", "Log", "Mean", "P", "D", "Q", "BP", "BD", "BQ", "BIC", "SE(res)"],
  Calendar: ["Adjust", ...pairs(["Leap year", ...range(7, (i) => `TD(${i})`), "Easter"])],
  Outliers: pairs(range(10, (i) => `OUT(${i})`)),
  Arma: pairs([...range(4, (i) => `phi(${i})`), ...range(4, (i) => `th(${i})`), "bphi(1)", "bth(1)"]),
  Tests: ["Skewness", "Kurtosis", "Ljung-Box", "LB on squares", "LB on seasonals"].flatMap((name) => [name, "P-value"]),
};
