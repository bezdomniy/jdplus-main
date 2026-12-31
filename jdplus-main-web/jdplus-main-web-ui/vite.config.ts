import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

// The engine (jdplus.js, jdplus.js.wasm) is copied to public/engine by "mise run ui:engine"
export default defineConfig({
  base: "./",
  plugins: [react()],
  build: { target: "es2022", chunkSizeWarningLimit: 1000 },
});
