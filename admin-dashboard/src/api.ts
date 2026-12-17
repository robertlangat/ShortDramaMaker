import { initializeApp, type FirebaseApp } from "firebase/app";
import { getAuth, signInWithEmailAndPassword, signOut, type Auth } from "firebase/auth";

const API = (import.meta.env.VITE_API_BASE_URL as string | undefined) ?? "http://localhost:8000";
const fbConfig = {
  apiKey: import.meta.env.VITE_FIREBASE_API_KEY as string | undefined,
  authDomain: import.meta.env.VITE_FIREBASE_AUTH_DOMAIN as string | undefined,
  projectId: import.meta.env.VITE_FIREBASE_PROJECT_ID as string | undefined,
  appId: import.meta.env.VITE_FIREBASE_APP_ID as string | undefined,
};
export const firebaseEnabled = Boolean(fbConfig.apiKey && fbConfig.projectId);

let app: FirebaseApp | null = null;
let auth: Auth | null = null;
if (firebaseEnabled) {
  app = initializeApp(fbConfig);
  auth = getAuth(app);
}

// Dev tokens are only accepted by a backend running AUTH_MODE=dev (never in production).
// Kept in memory only, so closing the tab signs the admin out.
let devToken: string | null = null;

export async function login(email: string, password: string): Promise<void> {
  if (auth) {
    await signInWithEmailAndPassword(auth, email, password);
  } else {
    devToken = `dev:admin-${email}:${email}`;
  }
  const me = await api<{ role: string }>("/api/v1/me");
  if (me.role !== "admin") {
    await logout();
    throw new Error("This account is not an administrator.");
  }
}

export async function logout(): Promise<void> {
  devToken = null;
  if (auth) await signOut(auth);
}

async function token(): Promise<string | null> {
  if (auth?.currentUser) return auth.currentUser.getIdToken();
  return devToken;
}

export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const t = await token();
  const res = await fetch(`${API}${path}`, {
    ...init,
    headers: {
      "Content-Type": "application/json",
      ...(t ? { Authorization: `Bearer ${t}` } : {}),
      ...(init.headers ?? {}),
    },
  });
  if (!res.ok) {
    let detail = res.statusText;
    try {
      const body = await res.json();
      detail = typeof body.detail === "string" ? body.detail : JSON.stringify(body.detail);
    } catch {
      /* not json */
    }
    throw new ApiError(res.status, detail);
  }
  if (res.status === 204) return undefined as T;
  return res.json() as Promise<T>;
}

export const put = <T,>(path: string, body: unknown) =>
  api<T>(path, { method: "PUT", body: JSON.stringify(body) });
export const post = <T,>(path: string, body: unknown) =>
  api<T>(path, { method: "POST", body: JSON.stringify(body) });
export const patch = <T,>(path: string, body: unknown) =>
  api<T>(path, { method: "PATCH", body: JSON.stringify(body) });
export const del = (path: string) => api<void>(path, { method: "DELETE" });
