import { NavLink } from "react-router-dom";
import { Orbit } from "lucide-react";
import {
  userNavigation,
  adminNavigation,
} from "../data/navigation";

export default function Sidebar() {
  return (
    <aside className="sidebar">
      <div className="sidebar-brand">
        <div className="brand-icon">
          <Orbit size={25} />
        </div>

        <div>
          <h2>Omni<span>AI</span></h2>
          <p>Enterprise AI Platform</p>
        </div>
      </div>

      <nav className="sidebar-navigation">
        <div className="nav-section">
          <p className="nav-heading">WORKSPACE</p>

          {userNavigation.map((item) => (
            <NavLink
              key={item.path}
              to={item.path}
              end
              className={({ isActive }) =>
                `nav-item ${isActive ? "active" : ""}`
              }
            >
              <item.icon size={18} />
              <span>{item.label}</span>
            </NavLink>
          ))}
        </div>

        <div className="nav-section">
          <p className="nav-heading">ADMINISTRATION</p>

          {adminNavigation.map((item) => (
            <NavLink
              key={item.path}
              to={item.path}
              end
              className={({ isActive }) =>
                `nav-item ${isActive ? "active" : ""}`
              }
            >
              <item.icon size={18} />
              <span>{item.label}</span>
            </NavLink>
          ))}
        </div>
      </nav>

      <div className="sidebar-footer">
        <span className="status-dot" />
        Development Environment
      </div>
    </aside>
  );
}