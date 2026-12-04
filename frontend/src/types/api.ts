/** Hand-written types mirroring the FastAPI contract (PRD §7). */

export type Role = "admin" | "dispatcher";

export interface AuthUser {
  id: string;
  username: string;
  full_name: string;
  role: Role;
  is_active: boolean;
  created_at: string;
}

export interface TokenResponse {
  access_token: string;
  refresh_token: string;
  token_type: string;
  expires_in: number;
  user: AuthUser;
}

export interface ApiErrorBody {
  error: {
    code: string;
    message: string;
    details?: unknown;
  };
}

export interface ListMeta {
  page: number;
  limit: number;
  total: number;
  total_pages: number;
}

export interface ListEnvelope<T> {
  data: T[];
  meta: ListMeta;
}
