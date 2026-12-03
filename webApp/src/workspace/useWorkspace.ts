import { useCallback, useEffect, useMemo, useState } from 'react';
import { api, Branch, Customer, errorMessage, Job, MechanicOption, Permission, roleRank, SessionExpiredError, User, Vehicle } from '../api.ts';

/**
 * Everything a dashboard shows: the user's branches, and the team, customers and vehicles of the
 * branch in view ("scope"). Super admins and owners can view all their branches at once
 * (scope = null); everyone else always sees their own branch.
 */
export interface Workspace {
  user: User;
  can: (p: Permission) => boolean;
  branches: Branch[];
  branchName: (id: string) => string;
  /** The branch in view, or null for all of the user's branches. */
  scope: string | null;
  setScope: (branchId: string | null) => void;
  /** True if this user can switch between "all branches" and one branch. */
  multiBranch: boolean;
  members: User[];
  customers: Customer[];
  vehicles: Vehicle[];
  /** Service jobs, most recently changed first. */
  jobs: Job[];
  /** The vehicle's current job (open, or the last one). */
  jobFor: (vehicleId: string) => Job | undefined;
  /** Mechanics this user can assign (only loaded with JOB_ASSIGN). */
  mechanics: MechanicOption[];
  ready: boolean;
  loading: boolean;
  error: string | null;
  reload: () => Promise<void>;
  notice: string | null;
  notify: (message: string) => void;
  /** Turns an error into a message, signing out first if the session ended. */
  handle: (e: unknown) => string;
}

export function useWorkspace(user: User, onSessionExpired: () => void, options: { allBranches: boolean }): Workspace {
  const can = useCallback((p: Permission) => user.permissions.includes(p), [user]);
  const [branches, setBranches] = useState<Branch[]>([]);
  const [scope, setScope] = useState<string | null>(null);
  const [ready, setReady] = useState(false);
  const [members, setMembers] = useState<User[]>([]);
  const [customers, setCustomers] = useState<Customer[]>([]);
  const [vehicles, setVehicles] = useState<Vehicle[]>([]);
  const [jobs, setJobs] = useState<Job[]>([]);
  const [mechanics, setMechanics] = useState<MechanicOption[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const handle = useCallback((e: unknown) => {
    if (e instanceof SessionExpiredError) onSessionExpired();
    return errorMessage(e);
  }, [onSessionExpired]);

  useEffect(() => {
    api.branches()
      .then((list) => {
        setBranches(list);
        setScope(options.allBranches ? null : (list[0]?.id ?? null));
        setReady(true);
      })
      .catch((e) => setError(handle(e)));
  }, [handle, options.allBranches]);

  const reload = useCallback(async () => {
    if (!ready || branches.length === 0) return;
    setLoading(true);
    setError(null);
    try {
      const [m, c, v, j, mech] = await Promise.all([
        can('USER_READ') ? api.members(scope) : Promise.resolve([] as User[]),
        can('CUSTOMER_READ') ? api.customers(scope) : Promise.resolve([] as Customer[]),
        can('VEHICLE_READ') ? api.vehicles(scope) : Promise.resolve([] as Vehicle[]),
        can('VEHICLE_READ') ? api.jobs(scope) : Promise.resolve([] as Job[]),
        can('JOB_ASSIGN') ? api.mechanics(scope) : Promise.resolve([] as MechanicOption[]),
      ]);
      m.sort((a, b) => roleRank(a.role) - roleRank(b.role) || a.name.localeCompare(b.name));
      setMembers(m);
      setCustomers(c);
      setVehicles(v);
      setJobs(j);
      setMechanics(mech);
    } catch (e) {
      setError(handle(e));
    } finally {
      setLoading(false);
    }
  }, [ready, branches.length, scope, can, handle]);

  useEffect(() => {
    void reload();
  }, [reload]);

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(() => setNotice(null), 4000);
    return () => clearTimeout(timer);
  }, [notice]);

  const names = useMemo(() => new Map(branches.map((b) => [b.id, b.name])), [branches]);
  // Jobs come newest-changed first; an open job wins over finished ones.
  const jobsByVehicle = useMemo(() => {
    const map = new Map<string, Job>();
    for (const job of jobs) {
      const current = map.get(job.vehicleId);
      if (!current || (current.stage === 'COMPLETED' && job.stage !== 'COMPLETED')) map.set(job.vehicleId, job);
    }
    return map;
  }, [jobs]);

  return {
    user,
    can,
    branches,
    branchName: (id) => names.get(id) ?? '—',
    scope,
    setScope,
    multiBranch: options.allBranches && branches.length > 1,
    members,
    customers,
    vehicles,
    jobs,
    jobFor: (vehicleId) => jobsByVehicle.get(vehicleId),
    mechanics,
    ready,
    loading,
    error,
    reload,
    notice,
    notify: setNotice,
    handle,
  };
}

// ---- Time helpers for "today" and "this week" figures ----

const DAY = 24 * 60 * 60 * 1000;

export function startOfToday(): number {
  const now = new Date();
  return new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
}

/** The last 7 days, including today. */
export const startOfWeek = () => startOfToday() - 6 * DAY;

export const since = <T extends { createdAt: number }>(items: T[], from: number) => items.filter((i) => i.createdAt >= from);
