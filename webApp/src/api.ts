// Talks to the AxleOS server. Mirrors the models in sharedLogic (api/ApiModels.kt, auth/Role.kt).
// The server enforces every permission; the checks here only decide what to show.

export type Role = 'SUPER_ADMIN' | 'BRANCH_OWNER' | 'BRANCH_MANAGER' | 'STAFF' | 'MECHANIC' | 'FRONT_DESK';

export type Permission =
  | 'BRANCH_CREATE' | 'BRANCH_READ' | 'BRANCH_UPDATE'
  | 'USER_READ' | 'USER_CREATE' | 'USER_UPDATE' | 'USER_RESET_PASSWORD'
  | 'CUSTOMER_READ' | 'CUSTOMER_CREATE' | 'CUSTOMER_SET_PASSWORD' | 'VEHICLE_READ' | 'VEHICLE_CREATE'
  | 'VEHICLE_UPDATE_STATUS' | 'NOTIFICATION_SEND' | 'JOB_ASSIGN' | 'JOB_WORK';

/** Where a vehicle is in its visit (sharedLogic api/VehicleStatus.kt). Each change is pushed to the customer. */
export type VehicleStatus =
  | 'CHECKED_IN' | 'INSPECTION' | 'WAITING_FOR_PARTS' | 'IN_SERVICE' | 'QUALITY_CHECK' | 'READY' | 'DELIVERED';

export const VEHICLE_STATUSES: { id: VehicleStatus; label: string; customerMessage: string }[] = [
  { id: 'CHECKED_IN', label: 'Checked in', customerMessage: 'Your vehicle has been checked in.' },
  { id: 'INSPECTION', label: 'Inspection', customerMessage: "We're inspecting your vehicle." },
  { id: 'WAITING_FOR_PARTS', label: 'Waiting for parts', customerMessage: "We're waiting for parts for your vehicle." },
  { id: 'IN_SERVICE', label: 'In service', customerMessage: 'Your vehicle is being serviced.' },
  { id: 'QUALITY_CHECK', label: 'Quality check', customerMessage: "Service is done; we're doing a final quality check." },
  { id: 'READY', label: 'Ready for pickup', customerMessage: 'Your vehicle is ready for pickup.' },
  { id: 'DELIVERED', label: 'Delivered', customerMessage: 'Your vehicle has been handed over. Thank you!' },
];

export const statusLabel = (status: VehicleStatus) => VEHICLE_STATUSES.find((s) => s.id === status)?.label ?? status;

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

/**
 * True if [actor] may reset [target]'s password; the server checks the same (AccessPolicy.canManage).
 * Nobody resets their own here: that's "change password", which needs the current one.
 */
export function canResetPassword(actor: User, target: User): boolean {
  if (target.id === actor.id || !actor.permissions.includes('USER_RESET_PASSWORD')) return false;
  if (actor.role === 'SUPER_ADMIN') return true;
  return assignableRoles(actor.role).includes(target.role) &&
    target.branchIds.length > 0 && target.branchIds.every((b) => actor.branchIds.includes(b));
}

/** A random password that's easy to read out: no 0/O, 1/l/I. */
export function generatePassword(length = 12): string {
  const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789';
  const bytes = crypto.getRandomValues(new Uint32Array(length));
  return Array.from(bytes, (n) => alphabet[n % alphabet.length]).join('');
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
  customerEmail: string;
  registrationNumber: string;
  make: string;
  model: string;
  year?: number | null;
  color: string;
  createdAt: number;
  status: VehicleStatus;
  statusNote: string;
  statusUpdatedAt: number;
}

// ---- Service jobs (sharedLogic api/Jobs.kt) ----

export type JobStage = 'ASSIGNED' | 'INTRODUCED' | 'QUOTE_SENT' | 'CHANGES_REQUESTED' | 'QUOTE_ACCEPTED' | 'COMPLETED';
export type VideoKind = 'INTRO' | 'INSPECTION' | 'FINAL';
export type QuoteStatus = 'PENDING' | 'CHANGES_REQUESTED' | 'ACCEPTED' | 'SUPERSEDED';

export const JOB_STAGE_LABELS: Record<JobStage, string> = {
  ASSIGNED: 'Mechanic assigned',
  INTRODUCED: 'Mechanic introduced',
  QUOTE_SENT: 'Quote sent',
  CHANGES_REQUESTED: 'Changes requested',
  QUOTE_ACCEPTED: 'Quote accepted',
  COMPLETED: 'Work done',
};

/** Amounts are in paise (1/100 rupee). */
export interface QuoteItem { description: string; amount: number }

export interface Quote {
  id: string;
  version: number;
  items: QuoteItem[];
  note: string;
  total: number;
  status: QuoteStatus;
  customerComment: string;
  createdAt: number;
  respondedAt?: number | null;
}

export interface JobVideo { id: string; kind: VideoKind; url: string; sizeBytes: number; createdAt: number; sent: boolean }

/** Videos vanish a week after upload — keep in step with VIDEO_RETENTION in sharedLogic api/Jobs.kt. */
export const VIDEO_RETENTION_MS = 7 * 24 * 60 * 60 * 1000;
export const isVideoExpired = (video: JobVideo, now = Date.now()) => now - video.createdAt >= VIDEO_RETENTION_MS;

export interface Job {
  id: string;
  branchId: string;
  workshopName: string;
  vehicleId: string;
  registrationNumber: string;
  vehicleName: string;
  customerName: string;
  customerPhone: string;
  mechanicId: string;
  mechanicName: string;
  stage: JobStage;
  customerLink: string;
  videos: JobVideo[];
  quotes: Quote[];
  createdAt: number;
  updatedAt: number;
}

/** What the customer sees on the link page. */
export interface CustomerJobView {
  id: string;
  vehicleId: string;
  workshopName: string;
  registrationNumber: string;
  vehicleName: string;
  mechanicName: string;
  stage: JobStage;
  videos: JobVideo[];
  quote?: Quote | null;
  /** The code goes here when the workshop has their email, e.g. "an•••@gmail.com"; else empty. */
  maskedEmail: string;
  /** Otherwise the code goes to this number by WhatsApp or SMS, e.g. "+91•••••45". */
  maskedPhone: string;
  createdAt: number;
  updatedAt: number;
}

// ---- Service appointments (sharedLogic api/Appointments.kt) ----

export type AppointmentStatus = 'REQUESTED' | 'CONFIRMED' | 'DECLINED' | 'CANCELLED';

export const APPOINTMENT_STATUS_LABELS: Record<AppointmentStatus, string> = {
  REQUESTED: 'Requested',
  CONFIRMED: 'Confirmed',
  DECLINED: 'Declined',
  CANCELLED: 'Cancelled by customer',
};

/** A customer's request for a vehicle's next service. date is "yyyy-MM-dd" and time "HH:mm", the workshop's local time. */
export interface Appointment {
  id: string;
  branchId: string;
  workshopName: string;
  vehicleId: string;
  registrationNumber: string;
  vehicleName: string;
  customerName: string;
  customerPhone: string;
  date: string;
  time: string;
  note: string;
  status: AppointmentStatus;
  staffNote: string;
  createdAt: number;
  updatedAt: number;
}

export interface MechanicOption { id: string; name: string; branchIds: string[] }

/** The server path of a video, as a URL this page can load. */
export const videoSrc = (video: JobVideo) => BASE + video.url;

/** 125050 -> "₹1,250.50" (Indian digit grouping). */
export function formatRupees(paise: number): string {
  return '₹' + (paise / 100).toLocaleString('en-IN', { minimumFractionDigits: paise % 100 === 0 ? 0 : 2, maximumFractionDigits: 2 });
}

/** How many customers an announcement went to, and how many of their phones got a push. */
export interface AnnouncementResult {
  customers: number;
  devices: number;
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
  /** Sets a new password for a team member and signs them out everywhere. */
  resetPassword: (userId: string, newPassword: string) =>
    authed<void>('POST', `/users/${encodeURIComponent(userId)}/reset-password`, { newPassword }),
  customers: (branchId?: string | null) => authed<Customer[]>('GET', '/customers' + q(branchId)),
  addCustomer: (request: { branchId: string; name: string; phone: string; email: string }) =>
    authed<Customer>('POST', '/customers', request),
  updateCustomer: (customerId: string, request: { name?: string; phone?: string; email?: string }) =>
    authed<Customer>('PATCH', `/customers/${encodeURIComponent(customerId)}`, request),
  /** Sets the password the customer signs in to the app with (by their email) and signs them out everywhere. */
  setCustomerPassword: (customerId: string, newPassword: string) =>
    authed<void>('POST', `/customers/${encodeURIComponent(customerId)}/password`, { newPassword }),
  vehicles: (branchId?: string | null) => authed<Vehicle[]>('GET', '/vehicles' + q(branchId)),
  addVehicle: (request: { customerId: string; registrationNumber: string; make: string; model: string; year: number | null; color: string }) =>
    authed<Vehicle>('POST', '/vehicles', request),
  /** Also notifies the vehicle's owner on their phone. */
  updateVehicleStatus: (vehicleId: string, status: VehicleStatus, note: string) =>
    authed<Vehicle>('PATCH', `/vehicles/${encodeURIComponent(vehicleId)}/status`, { status, note }),
  jobs: (branchId?: string | null) => authed<Job[]>('GET', '/jobs' + q(branchId)),
  mechanics: (branchId?: string | null) => authed<MechanicOption[]>('GET', '/jobs/mechanics' + q(branchId)),
  /** Puts the mechanic on the vehicle's open job (or opens one). The mechanic gets a push. */
  assignMechanic: (vehicleId: string, mechanicId: string) => authed<Job>('POST', '/jobs', { vehicleId, mechanicId }),
  /** Upcoming appointments customers booked from the app, soonest first. */
  appointments: (branchId?: string | null) => authed<Appointment[]>('GET', '/appointments' + q(branchId)),
  /** Confirms or declines a requested appointment; the customer gets a notification. */
  updateAppointment: (id: string, status: 'CONFIRMED' | 'DECLINED', note: string) =>
    authed<Appointment>('POST', `/appointments/${encodeURIComponent(id)}/status`, { status, note }),
  /** Pushes a message to every customer of one branch (or all the sender's branches when branchId is null). */
  announce: (request: { title: string; body: string; branchId: string | null }) =>
    authed<AnnouncementResult>('POST', '/notifications/announcements', request),
};

/** The customer's link page: no sign-in, the token in the link is the key. */
export const linkApi = {
  job: (token: string) => send<CustomerJobView>('GET', `/public/jobs/${encodeURIComponent(token)}`),
  /** Texts a code to the customer's number on file. */
  requestCode: (token: string) => send<void>('POST', `/public/jobs/${encodeURIComponent(token)}/request-code`),
  respond: (token: string, request: { code: string; accept: boolean; comment: string }) =>
    send<CustomerJobView>('POST', `/public/jobs/${encodeURIComponent(token)}/quote`, request),
};

export const errorMessage = (e: unknown) => (e instanceof Error ? e.message : 'Something went wrong');
