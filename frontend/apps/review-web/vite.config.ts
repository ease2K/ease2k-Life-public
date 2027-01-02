import { readFileSync } from "node:fs";
import { parseChangelog } from "./changelog";
import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
import tailwind from "@tailwindcss/vite";
import sirv from "sirv";
import { fileURLToPath } from "node:url";

// 开发和预览共用后端的独立上传目录，避免依赖旧版页面资源。
const images = fileURLToPath(
  new URL("../../../backend/life-review/src/main/resources/nginx-1.18.0/html/imgs", import.meta.url),
);
const proxy = {
  "/api/": {
    target: "http://127.0.0.1:8081",
    rewrite: (path: string) => path.slice(4),
  },
};
export default defineConfig({
  plugins: [
    react(),
    tailwind(),
    {
      // 只把根目录日志编译进更新页，无需扩大开发服务器的文件访问范围。
      name: "life-changelog",
      resolveId(id) {
        if (id === "virtual:life-changelog") return "\0" + id;
      },
      load(id) {
        if (id !== "\0virtual:life-changelog") return;
        const file = fileURLToPath(
          new URL("../../../CHANGELOG.zh-CN.md", import.meta.url),
        );
        this.addWatchFile(file);
        return (
          "export default " +
          JSON.stringify(parseChangelog(readFileSync(file, "utf8")))
        );
      },
    },
    {
      name: "review-images",
      configureServer({ middlewares }) {
        middlewares.use("/imgs", sirv(images, { dev: true }));
      },
      configurePreviewServer({ middlewares }) {
        middlewares.use("/imgs", sirv(images, { dev: true }));
      },
    },
  ],
  // 将相对稳定的 React 运行时独立缓存，页面更新时复用。
  build: {
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (id.includes("/node_modules/react/") || id.includes("/node_modules/react-dom/") || id.includes("/node_modules/react-router")) {
            return "react";
          }
        },
      },
    },
  },
  server: { proxy },
  preview: { proxy },
});
