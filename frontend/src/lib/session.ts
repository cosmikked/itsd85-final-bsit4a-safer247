import type { AuthUser } from "@/types/api";

const KEY = "safer247.auth.session";

export interface Session {
  access_token: string;
  refresh_token: string;
  user: AuthUser;
}

export function loadSession(): Session | null {
  try {
    const raw = window.sessionStorage.getItem(KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<Session>;
    if (!parsed.access_token || !parsed.refresh_token || !parsed.user) return null;
    return parsed as Session;
  } catch {
    return null;
  }
}

export function saveSession(session: Session): void {
  window.sessionStorage.setItem(KEY, JSON.stringify(session));
}

export function clearSession(): void {
  window.sessionStorage.removeItem(KEY);
}
