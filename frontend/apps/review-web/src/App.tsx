import { QueryClientProvider } from "@tanstack/react-query";
import { RouterProvider } from "react-router-dom";
import { client } from "./api";
import { router } from "./router";
import "@fontsource-variable/inter/index.css";
import "@life/shared-theme";
import "./styles/main.css";

export default function App() {
  return (
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  );
}
