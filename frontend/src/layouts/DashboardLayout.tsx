import { useState, useEffect } from "react";
import { Outlet } from "react-router-dom";

import Sidebar from "../components/Sidebar";
import Header from "../components/Header";

import "../styles/layout.css";

export default function DashboardLayout() {
  const [theme, setTheme] = useState<"light" | "dark">(
    () =>
      localStorage.getItem("omni-theme") === "dark"
        ? "dark"
        : "light"
  );

  useEffect(() => {
    document.documentElement.setAttribute(
      "data-theme",
      theme
    );

    localStorage.setItem("omni-theme", theme);
  }, [theme]);

  const toggleTheme = () => {
    setTheme((previous) =>
      previous === "light" ? "dark" : "light"
    );
  };

  return (
    <div className="dashboard-layout">
      <Sidebar />

      <div className="main-container">
        <Header
          theme={theme}
          toggleTheme={toggleTheme}
        />

        <main className="page-content">
          <Outlet />
        </main>
      </div>
    </div>
  );
}