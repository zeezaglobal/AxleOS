import { ReactNode } from 'react';
import { User } from '../api.ts';

export interface DashboardProps {
  user: User;
  onLogout: () => void;
  onSessionExpired: () => void;
}

/** A row of "+ Add ..." buttons; renders nothing if the user can't add anything. */
export function QuickActions({ children }: { children: ReactNode[] }) {
  const items = children.filter(Boolean);
  return items.length ? <div className="actions">{items}</div> : null;
}

export const firstName = (user: User) => user.name.split(' ')[0];
