// Talks to the AxleOS server. Mirrors the models in sharedLogic (api/ApiModels.kt, auth/Role.kt).
// The server enforces every permission; the checks here only decide what to show.

export type Role = 'SUPER_ADMIN' | 'BRANCH_OWNER' | 'BRANCH_MANAGER' | 'STAFF' | 'MECHANIC' | 'FRONT_DESK';

export type Permission =
  | 'BRANCH_CREATE' | 'BRANCH_READ' | 'BRANCH_UPDATE'
  | 'USER_READ' | 'USER_CREATE' | 'USER_UPDATE' | 'USER_RESET_PASSWORD'
  | 'CUSTOMER_READ' | 'CUSTOMER_CREATE' | 'VEHICLE_READ' | 'VEHICLE_CREATE';

export const ROLE_NAMES: Record<Role, string> = {
  SUPER_ADMIN: 'Super Admin',
  BRANCH_OWNER: 'Branch Owner',
  BRANCH_MANAGER: 'Branch Manager',
  STAFF: 'Staff',
  MECHANIC: 'Mechanic',
  FRONT_DESK: 'Front Desk',
};

export const ROLE_DESCRIPTIONS: Record<Role, string> = {
  SUPER_ADMIN: 'Runs AxleOS',
  BRANCH_OWNER: 'Owns the branch',
  BRANCH_MANAGER: 'Runs the branch and manages the team',
  FRONT_DESK: 'Adds customers and vehicles',
  STAFF: 'Looks up customers and vehicles',
  MECHANIC: 'Looks up customers and vehicles',
};

const ROLE_ORDER: Role[] = ['SUPER_ADMIN', 'BRANCH_OWNER', 'BRANCH_MANAGER', 'STAFF', 'MECHANIC', 'FRONT_DESK'];

/** Roles a user can give new team members (Role.manageableRoles, minus Super Admin). */
export function assignableRoles(role: Role): Role[] {
  const manageable: Record<Role, Role[]> = {
    SUPER_ADMIN: ROLE_ORDER,
    BRANCH_OWNER: ['BRANCH_MANAGER', 'STAFF', 'MECHANIC', 'FRONT_DESK'],
    BRANCH_MANAGER: ['STAFF', 'MECHANIC', 'FRONT_DESK'],
    STAFF: [],
    MECHANIC: [],
    FRONT_DESK: [],
  };
  return manageable[role].filter((r) => r !== 'SUPER_ADMIN');
}

export const roleRank = (role: Role) => ROLE_ORDER.indexOf(role);

export interface User {
  id: string;
  email: string;
  name: string;
  role: Role;
  branchIds: string[];
  active: boolean;
  permissions: Permission[];
}

export interface Branch {
  id: string;
  name: string;
  address: string;
}

export interface Customer {
  id: string;
  branchId: string;
  name: string;
  phone: string;
  email: string;
  vehicleCount: number;
  createdAt: number;
}

export interface Vehicle {
  id: string;
  branchId: string;
  customerId: string;
  customerName: string;
  customerPhone: string;
  registrationNumber: string;
  make: string;
  model: string;
  year?: number | null;
  color: string;
  createdAt: number;
}

interface TokenResponse {
  accessToken: string;
  refreshToken: string;
  expiresIn: number;
  user: User;
}

export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

/** The saved sign-in can't be renewed: show the login page. */
export class SessionExpiredError extends Error {
  constructor() {
    super('Your session ended. Sign in again.');
  }
}

const BASE = '/api';
// The refresh token survives page reloads; the 15-minute access token lives only in memory.
const REFRESH_KEY = 'axleos.refreshToken';

let accessToken: string | null = null;
let refreshInFlight: Promise<TokenResponse> | null = null;

async function send<T>(method: string, path: string, body?: unknown, token?: string | null): Promise<T> {
  let response: Response;
  try {
    response = await fetch(BASE + path, {
      method,
      headers: {
        ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new ApiError(0, "Can't reach the AxleOS server. Check that it's running.");
  }
  if (response.ok) {
    return (response.status === 204 ? undefined : await response.json()) as T;
  }
  let message = response.status === 429 ? 'Too many attempts. Wait a minute and try again.' : `Request failed (${response.status})`;
  try {
    const error = await response.json();
    if (typeof error?.message === 'string') message = error.message;
  } catch {
    // Not JSON: keep the generic message.
  }
  throw new ApiError(response.status, message);
}

function startSession(tokens: TokenResponse): TokenResponse {
  accessToken = tokens.accessToken;
  localStorage.setItem(REFRESH_KEY, tokens.refreshToken);
  return tokens;
}

function clearSession() {
  accessToken = null;
  localStorage.removeItem(REFRESH_KEY);
}

/**
 * Refresh tokens work once, so parallel requests share one refresh. If two each refreshed,
 * the server would treat the second as a stolen token and end every session.
 */
function refreshTokens(): Promise<TokenResponse> {
  if (!refreshInFlight) {
    const saved = localStorage.getItem(REFRESH_KEY);
    refreshInFlight = (async () => {
      if (!saved) throw new SessionExpiredError();
      try {
        return startSession(await send<TokenResponse>('POST', '/auth/refresh', { refreshToken: saved }));
      } catch (e) {
        if (e instanceof ApiError && e.status === 401) {
          clearSession();
          throw new SessionExpiredError();
        }
        throw e;
      }
    })().finally(() => {
      refreshInFlight = null;
    });
  }
  return refreshInFlight;
}

/** A signed-in request; renews the access token once if it has expired. */
async function authed<T>(method: string, path: string, body?: unknown): Promise<T> {
  if (accessToken) {
    try {
      return await send<T>(method, path, body, accessToken);
    } catch (e) {
      if (!(e instanceof ApiError) || e.status !== 401) throw e;
    }
  }
  const tokens = await refreshTokens();
  return send<T>(method, path, body, tokens.accessToken);
}

/** No branch means every branch the caller can see. */
const q = (branchId?: string | null) => (branchId ? `?branchId=${encodeURIComponent(branchId)}` : '');

export const api = {
  async login(email: string, password: string): Promise<User> {
    return startSession(await send<TokenResponse>('POST', '/auth/login', { email, password })).user;
  },
  async register(request: { name: string; email: string; password: string; branchName: string; branchAddress: string }): Promise<User> {
    return startSession(await send<TokenResponse>('POST', '/auth/register', request)).user;
  },
  /** Signs back in after a reload, or returns null. */
  async restore(): Promise<User | null> {
    if (!localStorage.getItem(REFRESH_KEY)) return null;
    try {
      return (await refreshTokens()).user;
    } catch (e) {
      if (e instanceof SessionExpiredError) return null;
      throw e;
    }
  },
  async logout(): Promise<void> {
    const refreshToken = localStorage.getItem(REFRESH_KEY);
    clearSession();
    if (refreshToken) await send('POST', '/auth/logout', { refreshToken }).catch(() => undefined);
  },
  branches: () => authed<Branch[]>('GET', '/branches'),
  addBranch: (request: { name: string; address: string }) => authed<Branch>('POST', '/branches', request),
  members: (branchId?: string | null) => authed<User[]>('GET', '/users' + q(branchId)),
  addMember: (request: { name: string; email: string; password: string; role: Role; branchIds: string[] }) =>
    authed<User>('POST', '/users', request),
  customers: (branchId?: string | null) => authed<Customer[]>('GET', '/customers' + q(branchId)),
  addCustomer: (request: { branchId: string; name: string; phone: string; email: string }) =>
    authed<Customer>('POST', '/customers', request),
  vehicles: (branchId?: string | null) => authed<Vehicle[]>('GET', '/vehicles' + q(branchId)),
  addVehicle: (request: { customerId: string; registrationNumber: string; make: string; model: string; year: number | null; color: string }) =>
    authed<Vehicle>('POST', '/vehicles', request),
};

export const errorMessage = (e: unknown) => (e instanceof Error ? e.message : 'Something went wrong');
