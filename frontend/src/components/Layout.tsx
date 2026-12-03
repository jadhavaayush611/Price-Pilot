import React, { useState } from 'react';
import { Link, NavLink } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';
import { 
  Menu, 
  X, 
  Search, 
  Layers, 
  Sparkles, 
  TrendingUp, 
  Activity, 
  Bot, 
  LayoutDashboard, 
  Bookmark, 
  Bell, 
  Sliders, 
  Shield,
  ClipboardList
} from 'lucide-react';
import { NotificationCenter } from './notifications/NotificationCenter';
import { ThemeToggle } from './ThemeToggle';

interface LayoutProps {
  children: React.ReactNode;
}

export const Layout: React.FC<LayoutProps> = ({ children }) => {
  const { user, isAuthenticated, logout, isAdmin } = useAuth();
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);

  const navLinkClass = ({ isActive }: { isActive: boolean }) =>
    `transition-colors text-xs font-medium ${
      isActive
        ? 'text-[var(--color-foreground)] font-semibold'
        : 'text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)]'
    }`;

  const mobileNavLinkClass = ({ isActive }: { isActive: boolean }) =>
    `flex items-center gap-2.5 px-3 py-2 rounded-xl text-sm font-medium transition-colors ${
      isActive
        ? 'bg-[var(--color-surface)] text-[var(--color-foreground)] font-semibold shadow-xs'
        : 'text-[var(--color-muted-foreground)] hover:text-[var(--color-foreground)] hover:bg-[var(--color-surface)]/60'
    }`;

  return (
    <div className="min-h-screen bg-transparent text-[var(--color-foreground)] flex flex-col antialiased relative z-10">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-[100] focus:px-4 focus:py-2 focus:rounded-xl focus:bg-[var(--color-primary)] focus:text-[var(--color-primary-foreground)] focus:text-xs focus:font-semibold focus:shadow-lg"
      >
        Skip to main content
      </a>
      {/* Header */}
      <header className="sticky top-0 z-50 backdrop-blur-md bg-[var(--header-bg)] border-b border-[var(--header-border)]">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 h-16 flex items-center justify-between gap-4">
          <div className="flex items-center gap-8">
            <Link to="/" className="flex items-center gap-2 group shrink-0">
              <span className="font-extrabold text-xl tracking-tight text-[var(--color-foreground)] group-hover:opacity-90 transition-all">
                PricePilot
              </span>
            </Link>

            {/* Desktop Navigation */}
            <nav aria-label="Main navigation" className="hidden lg:flex items-center gap-6">
              {/* Primary Shopping */}
              <div className="flex items-center gap-4">
                <NavLink to="/" className={navLinkClass}>Discover</NavLink>
                <NavLink to="/compare" className={navLinkClass}>Compare</NavLink>
                <NavLink to="/recommendations" className={navLinkClass}>Recommendations</NavLink>
                <NavLink to="/trending" className={navLinkClass}>Trending</NavLink>
              </div>

              {/* Tools & Personal Navigation */}
              {isAuthenticated ? (
                <>
                  <div className="h-3.5 w-px bg-[var(--color-border)]" />
                  <div className="flex items-center gap-4">
                    <NavLink to="/assistant" className={navLinkClass}>AI Assistant</NavLink>
                    <NavLink to="/plans" className={navLinkClass}>Plans</NavLink>
                    <NavLink to="/analytics" className={navLinkClass}>Analytics</NavLink>
                    <NavLink to="/watchlist" className={navLinkClass}>Watchlist</NavLink>
                    <NavLink to="/saved-products" className={navLinkClass}>Saved</NavLink>
                  </div>
                </>
              ) : (
                <>
                  <div className="h-3.5 w-px bg-[var(--color-border)]" />
                  <div className="flex items-center gap-4">
                    <NavLink to="/analytics" className={navLinkClass}>Analytics</NavLink>
                  </div>
                </>
              )}

              {/* Admin Section */}
              {isAuthenticated && isAdmin() && (
                <>
                  <div className="h-3.5 w-px bg-[var(--color-border)]" />
                  <div className="flex items-center gap-3">
                    <NavLink to="/admin/products" className={({ isActive }) => `text-[11px] font-mono px-2 py-0.5 rounded border ${isActive ? 'bg-amber-950/60 border-amber-700 text-amber-300 font-bold' : 'border-[var(--color-border)] text-[var(--color-muted-foreground)] hover:text-amber-300'}`}>Admin</NavLink>
                  </div>
                </>
              )}
            </nav>
          </div>

          <div className="flex items-center gap-2.5 sm:gap-3.5">
            {/* Global Theme Toggle (accessible on desktop and mobile) */}
            <ThemeToggle />

            {isAuthenticated && user ? (
              <div className="flex items-center gap-2.5 sm:gap-3">
                <NotificationCenter />
                <NavLink to="/dashboard/v2" className={navLinkClass} title="Shopping Dashboard">
                  Dashboard
                </NavLink>
                <NavLink to="/settings/preferences" className={navLinkClass} title="Shopping Preferences">
                  Preferences
                </NavLink>
                <button
                  onClick={logout}
                  className="px-3 py-1.5 text-xs font-semibold text-[var(--color-foreground)] hover:bg-[var(--color-surface-accent)] bg-[var(--color-surface)] border border-[var(--color-border)] rounded-xl hover:border-[var(--color-primary)] active:scale-[0.98] transition-all cursor-pointer"
                >
                  Logout
                </button>
              </div>
            ) : (
              <div className="flex items-center gap-2">
                <Link
                  to="/login"
                  className="px-3 py-1.5 text-xs font-semibold text-[var(--color-foreground)] hover:bg-[var(--color-surface-accent)] bg-[var(--color-surface)] border border-[var(--color-border)] rounded-xl hover:border-[var(--color-primary)] active:scale-[0.98] transition-all"
                >
                  Login
                </Link>
                <Link
                  to="/register"
                  className="px-3.5 py-1.5 text-xs font-semibold text-[var(--color-primary-foreground)] bg-[var(--color-primary)] rounded-xl hover:opacity-90 active:scale-[0.98] transition-all shadow-xs"
                >
                  Register
                </Link>
              </div>
            )}

            {/* Mobile Navigation Toggle */}
            <button
              type="button"
              onClick={() => setMobileMenuOpen(!mobileMenuOpen)}
              className="lg:hidden p-2 rounded-xl bg-[var(--color-surface)] border border-[var(--color-border)] text-[var(--color-foreground)] hover:border-[var(--color-primary)] transition-colors"
              aria-label="Toggle Navigation Menu"
              aria-expanded={mobileMenuOpen}
              aria-controls="mobile-navigation-drawer"
            >
              {mobileMenuOpen ? <X size={18} /> : <Menu size={18} />}
            </button>
          </div>
        </div>

        {/* Mobile Navigation Drawer */}
        {mobileMenuOpen && (
          <nav
            id="mobile-navigation-drawer"
            aria-label="Mobile navigation"
            className="lg:hidden border-t border-[var(--color-border)] bg-[var(--header-bg)] backdrop-blur-xl px-4 py-4 space-y-4"
          >
            {/* Mobile Theme Row */}
            <div className="flex items-center justify-between px-3 py-2 rounded-xl bg-[var(--color-surface)] border border-[var(--color-border)]">
              <span className="text-xs font-medium text-[var(--color-foreground)]">Theme</span>
              <ThemeToggle />
            </div>

            <div className="space-y-1">
              <span className="text-[10px] font-bold uppercase tracking-wider text-[var(--color-muted-foreground)] px-3 block">Shopping</span>
              <NavLink to="/" onClick={() => setMobileMenuOpen(false)} className={mobileNavLinkClass}>
                <Search size={16} /> Discover
              </NavLink>
              <NavLink to="/compare" onClick={() => setMobileMenuOpen(false)} className={mobileNavLinkClass}>
                <Layers size={16} /> Compare
              </NavLink>
              <NavLink to="/recommendations" onClick={() => setMobileMenuOpen(false)} className={mobileNavLinkClass}>
                <Sparkles size={16} /> Recommendations
              </NavLink>
              <NavLink to="/trending" onClick={() => setMobileMenuOpen(false)} className={mobileNavLinkClass}>
                <TrendingUp size={16} /> Trending
              </NavLink>
            </div>

            <div className="space-y-1 pt-2 border-t border-[var(--color-border)]">
              <span className="text-[10px] font-bold uppercase tracking-wider text-[var(--color-muted-foreground)] px-3 block">Tools & Intelligence</span>
              <NavLink to="/analytics" onClick={() => setMobileMenuOpen(false)} className={mobileNavLinkClass}>
                <Activity size={16} /> Analytics
              </NavLink>
              {isAuthenticated && (
                <>
                  <NavLink to="/assistant" onClick={() => setMobileMenuOpen(false)} className={mobileNavLinkClass}>
                    <Bot size={16} /> AI Assistant
                  </NavLink>
                  <NavLink to="/plans" onClick={() => setMobileMenuOpen(false)} className={mobileNavLinkClass}>
                    <ClipboardList size={16} /> Shopping Plans
                  </NavLink>
                </>
              )}
            </div>

            {isAuthenticated && (
              <div className="space-y-1 pt-2 border-t border-[var(--color-border)]">
                <span className="text-[10px] font-bold uppercase tracking-wider text-[var(--color-muted-foreground)] px-3 block">Personal</span>
                <NavLink to="/watchlist" onClick={() => setMobileMenuOpen(false)} className={mobileNavLinkClass}>
                  <Bell size={16} /> Watchlist
                </NavLink>
                <NavLink to="/saved-products" onClick={() => setMobileMenuOpen(false)} className={mobileNavLinkClass}>
                  <Bookmark size={16} /> Saved Products
                </NavLink>
                <NavLink to="/dashboard/v2" onClick={() => setMobileMenuOpen(false)} className={mobileNavLinkClass}>
                  <LayoutDashboard size={16} /> Dashboard
                </NavLink>
                <NavLink to="/settings/preferences" onClick={() => setMobileMenuOpen(false)} className={mobileNavLinkClass}>
                  <Sliders size={16} /> Preferences
                </NavLink>
              </div>
            )}

            {isAuthenticated && isAdmin() && (
              <div className="space-y-1 pt-2 border-t border-[var(--color-border)]">
                <span className="text-[10px] font-bold uppercase tracking-wider text-amber-500 px-3 block">Admin</span>
                <NavLink to="/admin/products" onClick={() => setMobileMenuOpen(false)} className={mobileNavLinkClass}>
                  <Shield size={16} /> Manage Products
                </NavLink>
                <NavLink to="/admin/sellers" onClick={() => setMobileMenuOpen(false)} className={mobileNavLinkClass}>
                  <Shield size={16} /> Manage Sellers
                </NavLink>
                <NavLink to="/admin/prices" onClick={() => setMobileMenuOpen(false)} className={mobileNavLinkClass}>
                  <Shield size={16} /> Manage Prices
                </NavLink>
              </div>
            )}

            {/* Mobile Auth Actions */}
            <div className="pt-3 border-t border-[var(--color-border)] flex flex-col gap-2">
              {isAuthenticated ? (
                <button
                  onClick={() => {
                    setMobileMenuOpen(false);
                    logout();
                  }}
                  className="w-full flex items-center justify-center gap-2 px-4 py-2.5 text-xs font-semibold text-[var(--color-foreground)] hover:bg-[var(--color-surface-accent)] bg-[var(--color-surface)] border border-[var(--color-border)] rounded-xl transition-colors cursor-pointer"
                >
                  Logout
                </button>
              ) : (
                <div className="grid grid-cols-2 gap-2">
                  <Link
                    to="/login"
                    onClick={() => setMobileMenuOpen(false)}
                    className="flex items-center justify-center px-4 py-2.5 text-xs font-semibold text-[var(--color-foreground)] hover:bg-[var(--color-surface-accent)] bg-[var(--color-surface)] border border-[var(--color-border)] rounded-xl transition-colors text-center"
                  >
                    Login
                  </Link>
                  <Link
                    to="/register"
                    onClick={() => setMobileMenuOpen(false)}
                    className="flex items-center justify-center px-4 py-2.5 text-xs font-semibold text-[var(--color-primary-foreground)] bg-[var(--color-primary)] rounded-xl hover:opacity-90 transition-colors text-center shadow-xs"
                  >
                    Register
                  </Link>
                </div>
              )}
            </div>
          </nav>
        )}
      </header>

      {/* Main Content */}
      <main id="main-content" className="flex-grow max-w-7xl w-full mx-auto px-4 sm:px-6 lg:px-8 py-8">
        {children}
      </main>

      {/* Footer */}
      <footer className="border-t border-[var(--footer-border)] bg-[var(--footer-bg)] py-8 text-[var(--color-muted-foreground)]">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 flex flex-col md:flex-row items-center justify-between gap-4">
          <div className="flex flex-col sm:flex-row items-center gap-2 text-center sm:text-left">
            <span className="text-[var(--color-foreground)] font-semibold tracking-tight">PricePilot</span>
            <span className="hidden sm:inline text-xs text-[var(--color-border)]">|</span>
            <p className="text-xs text-[var(--color-muted-foreground)]">Shopping intelligence and price comparison engine.</p>
          </div>
          <div className="flex items-center gap-4 text-xs text-[var(--color-muted-foreground)]">
            <Link to="/" className="hover:text-[var(--color-foreground)] transition-colors">Discover</Link>
            <Link to="/compare" className="hover:text-[var(--color-foreground)] transition-colors">Compare</Link>
            <Link to="/recommendations" className="hover:text-[var(--color-foreground)] transition-colors">Recommendations</Link>
            <Link to="/trending" className="hover:text-[var(--color-foreground)] transition-colors">Trending</Link>
            <Link to="/analytics" className="hover:text-[var(--color-foreground)] transition-colors">Analytics</Link>
          </div>
          <p className="text-xs text-[var(--color-muted-foreground)]">
            &copy; {new Date().getFullYear()} PricePilot. Built for smart shoppers.
          </p>
        </div>
      </footer>
    </div>
  );
};
