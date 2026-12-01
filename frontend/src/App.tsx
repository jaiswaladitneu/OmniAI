import Playground from "./pages/user/Playground";
import Documents from "./pages/user/Documents";
import DataAnalysis from "./pages/user/DataAnalysis";
import AkkaCluster from "./pages/admin/AkkaCluster";
import Experiments from "./pages/admin/Experiments";

import {
  BrowserRouter,
  Routes,
  Route,
} from "react-router-dom";

import DashboardLayout from "./layouts/DashboardLayout";
import Overview from "./pages/user/Overview";
import Dashboard from "./pages/admin/Dashboard";

import {
  userNavigation,
  adminNavigation,
} from "./data/navigation";

// Display placeholder for modules under development
function PlaceholderPage({ title }: { title: string }) {
  return (
    <div className="page-heading">
      <h1>{title}</h1>
      <p>This module is under development.</p>
    </div>
  );
}

export default function App() {

  // Exclude pages that already have implemented routes
  const remainingPages = [
    ...userNavigation,
    ...adminNavigation,
  ].filter(
    (page) =>
      page.path !== "/" &&
      page.path !== "/admin" &&
      page.path !== "/playground" &&
      page.path !== "/documents" &&
      page.path !== "/data-analysis" &&
      page.path !== "/admin/cluster" &&
      page.path !== "/admin/experiments"
  );

  return (
    <BrowserRouter>
      <Routes>
        <Route element={<DashboardLayout />}>

          {/* User routes */}
          <Route index element={<Overview />} />

          <Route
            path="/playground"
            element={<Playground />}
          />

          <Route
            path="/documents"
            element={<Documents />}
          />

          <Route
            path="/data-analysis"
            element={<DataAnalysis />}
          />

          {/* Admin routes */}
          <Route
            path="/admin"
            element={<Dashboard />}
          />

          <Route
            path="/admin/cluster"
            element={<AkkaCluster />}
          />

          {/* New Experiments route */}
          <Route
            path="/admin/experiments"
            element={<Experiments />}
          />

          {/* Placeholder routes for remaining modules */}
          {remainingPages.map((page) => (
            <Route
              key={page.path}
              path={page.path}
              element={
                <PlaceholderPage title={page.label} />
              }
            />
          ))}

          {/* Handle unknown routes */}
          <Route
            path="*"
            element={
              <PlaceholderPage title="Page Not Found" />
            }
          />

        </Route>
      </Routes>
    </BrowserRouter>
  );
}