import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
import tailwind from "@tailwindcss/vite";
import sirv from "sirv";
import { fileURLToPath } from "node:url";

// 开发和预览共用后端的独立上传目录，避免依赖旧版页面资源。
const images = fileURLToPath(
  new URL("../backend/src/main/resources/nginx-1.18.0/html/imgs", import.meta.url),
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
        manualChunks: { react: ["react", "react-dom", "react-router-dom"] },
      },
    },
  },
  server: { proxy },
  preview: { proxy },
});
