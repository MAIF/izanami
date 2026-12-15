import React from "react";
import ReactDOM from "react-dom/client";
import { App } from "./App";
import "@maif/react-forms/lib/index.css";
import "./styles/main.css";

ReactDOM.createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>,
);
