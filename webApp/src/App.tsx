import { ComponentType, useCallback, useEffect, useState } from 'react';
import { api, errorMessage, Role, User } from './api.ts';
import { DashboardProps } from './dashboards/common.tsx';
import { FrontDeskDashboard } from './dashboards/FrontDeskDashboard.tsx';
import { MechanicDashboard, StaffDashboard } from './dashboards/LookupDashboards.tsx';
import { ManagerDashboard } from './dashboards/ManagerDashboard.tsx';
import { OwnerDashboard } from './dashboards/OwnerDashboard.tsx';
import { SuperAdminDashboard } from './dashboards/SuperAdminDashboard.tsx';
import { LoginPage, RegisterPage } from './pages/AuthPages.tsx';

/** Each role gets its own dashboard. The server still checks every action. */
const DASHBOARDS: Record<Role, ComponentType<DashboardProps>> = {
  SUPER_ADMIN: SuperAdminDashboard,
  BRANCH_OWNER: OwnerDashboard,
  BRANCH_MANAGER: ManagerDashboard,
  FRONT_DESK: FrontDeskDashboard,
  MECHANIC: MechanicDashboard,
  STAFF: StaffDashboard,
};

type Screen =
  | { kind: 'starting' }
  | { kind: 'login'; notice: string | null }
  | { kind: 'register' }
  | { kind: 'home'; user: User };

/** The staff portal: owners, managers, front desk, mechanics and staff. Customers use the mobile app. */
export function App() {
  const [screen, setScreen] = useState<Screen>({ kind: 'starting' });

  useEffect(() => {
    api.restore()
      .then((user) => setScreen(user ? { kind: 'home', user } : { kind: 'login', notice: null }))
      .catch((e) => setScreen({ kind: 'login', notice: errorMessage(e) }));
  }, []);

  const signedIn = useCallback((user: User) => setScreen({ kind: 'home', user }), []);
  const logout = useCallback(() => {
    void api.logout();
    setScreen({ kind: 'login', notice: null });
  }, []);
  const expired = useCallback(() => setScreen({ kind: 'login', notice: 'Your session ended. Sign in again.' }), []);

  switch (screen.kind) {
    case 'starting':
      return <div className="center muted">Loading…</div>;
    case 'login':
      return <LoginPage notice={screen.notice} onSignedIn={signedIn} onRegister={() => setScreen({ kind: 'register' })} />;
    case 'register':
      return <RegisterPage onSignedIn={signedIn} onLogin={() => setScreen({ kind: 'login', notice: null })} />;
    case 'home': {
      const Dashboard = DASHBOARDS[screen.user.role];
      // Keyed by user, so signing in as someone else starts from a clean dashboard.
      return <Dashboard key={screen.user.id} user={screen.user} onLogout={logout} onSessionExpired={expired} />;
    }
  }
}
