import { createRoot } from "react-dom/client";
import { App } from "./App";
import { initTheme } from "./charts/theme";
import "./styles.css";

initTheme();
createRoot(document.getElementById("root")!).render(<App />);
