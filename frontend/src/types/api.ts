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

export type IncidentStatus = "open" | "dispatched" | "resolved" | "dismissed";
export type RfGatewayStatus = "connected" | "degraded" | "offline";

export interface IncidentReport {
  id: string;
  report_code: string;
  source_message_id: string | null;
  incident_type_id: number | null;
  incident_type_name: string | null;
  incident_type_color: string | null;
  raw_incident_type_name: string | null;
  is_unlisted_type: boolean;
  responder_id: string | null;
  reporter_call_sign: string | null;
  reporter_is_registered: boolean | null;
  assigned_responder_id: string | null;
  assigned_responder_call_sign: string | null;
  created_by_user_id: string | null;
  barangay_id: number | null;
  barangay_name: string | null;
  lat: number | null;
  lng: number | null;
  location_description: string | null;
  details: string;
  status: IncidentStatus;
  source: string;
  reported_at: string;
  dispatched_at: string | null;
  resolved_at: string | null;
  dismissed_at: string | null;
  created_at: string;
  updated_at: string;
}

export interface DashboardSummary {
  total_incidents: number;
  open_incidents: number;
  dispatched_incidents: number;
  resolved_incidents: number;
  dismissed_incidents: number;
  registered_responders: number;
  unregistered_responders: number;
  active_responders: number;
  total_messages: number;
  rf_gateway_status: RfGatewayStatus;
  by_status: { status: IncidentStatus; count: number }[];
  by_type: { name: string; color_hex: string; count: number }[];
  by_barangay: { barangay_id: number | null; name: string; count: number }[];
  timeline_daily: { date: string; count: number }[];
  recent_incidents: IncidentReport[];
}

export interface IncidentType {
  id: number;
  name: string;
  description: string | null;
  color_hex: string;
  is_system: boolean;
}

export interface Barangay {
  id: number;
  name: string;
}
