import { Moon, Sun, User, ChevronRight } from "lucide-react";
import { useLocation } from "react-router-dom";
import {
  userNavigation,
  adminNavigation,
} from "../data/navigation";

interface HeaderProps {
  theme: "light" | "dark";
  toggleTheme: () => void;
}

export default function Header({
  theme,
  toggleTheme,
}: HeaderProps) {
  const location = useLocation();

  const navigation = [
    ...userNavigation,
    ...adminNavigation,
  ];

  const currentPage = navigation.find(
    (item) => item.path === location.pathname
  );

  const isAdmin = location.pathname.startsWith("/admin");

  return (
    <header className="header">
      <div className="header-breadcrumb">
        <span>
          {isAdmin ? "Administration" : "Workspace"}
        </span>

        <ChevronRight size={14} />

        <strong>
          {currentPage?.label ?? "Page"}
        </strong>
      </div>

      <div className="header-actions">
        <button
          className="icon-button"
          onClick={toggleTheme}
          aria-label="Toggle color theme"
          title="Toggle theme"
        >
          {theme === "light" ? (
            <Moon size={18} />
          ) : (
            <Sun size={18} />
          )}
        </button>

        <div className="user-avatar">
          <User size={18} />
        </div>
      </div>
    </header>
  );
}