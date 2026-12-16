import { defineConfig } from "vite";

// Relative base so the build works from any GitHub Pages path or a private host.
export default defineConfig({
  base: "./",
  build: { outDir: "dist", sourcemap: false, assetsInlineLimit: 0 },
  server: { fs: { allow: [".."] } },
});
