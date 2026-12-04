import { useCallback, useEffect, useMemo, useState, type ReactNode } from "react";
import { api, setSessionExpiredHandler } from "@/lib/api";
import { clearSession, loadSession, saveSession } from "@/lib/session";
import type { AuthUser, TokenResponse } from "@/types/api";
import { AuthContext, type AuthStatus } from "@/auth/context";

export function AuthProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<AuthStatus>("loading");
  const [user, setUser] = useState<AuthUser | null>(null);

  const drop = useCallback(() => {
    clearSession();
    setUser(null);
    setStatus("anon");
  }, []);

  // Restore session on page load by validating the stored token via /auth/me.
  useEffect(() => {
    setSessionExpiredHandler(drop);
    if (!loadSession()) {
      drop();
      return () => setSessionExpiredHandler(null);
    }
    api
      .get<AuthUser>("/auth/me")
      .then((me) => {
        setUser(me);
        setStatus("authed");
      })
      .catch(drop);
    return () => setSessionExpiredHandler(null);
  }, [drop]);

  const login = useCallback(async (username: string, password: string) => {
    const res = await api.post<TokenResponse>("/auth/login", { username, password });
    saveSession({
      access_token: res.access_token,
      refresh_token: res.refresh_token,
      user: res.user,
    });
    setUser(res.user);
    setStatus("authed");
  }, []);

  const value = useMemo(() => ({ status, user, login, logout: drop }), [status, user, login, drop]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
