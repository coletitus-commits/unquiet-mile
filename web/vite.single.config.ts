// Builds the sandbox as one self-contained HTML file (JS, CSS and images inlined) for offline sharing.
import { defineConfig } from "vite";
import { viteSingleFile } from "vite-plugin-singlefile";

export default defineConfig({
  base: "./",
  plugins: [viteSingleFile()],
  build: { outDir: "dist-single", assetsInlineLimit: 100_000_000, cssCodeSplit: false },
  server: { fs: { allow: [".."] } },
});
