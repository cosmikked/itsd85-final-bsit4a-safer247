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

/** A web account as returned by the admin `/users` endpoints. */
export interface UserAccount extends AuthUser {
  updated_at: string;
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
  /** Incident reports using this type; a custom type can only be deleted at 0. */
  incident_count: number;
}

export interface Barangay {
  id: number;
  name: string;
}

export interface IncidentNote {
  id: string;
  incident_report_id: string;
  user_id: string | null;
  author_username: string | null;
  author_full_name: string | null;
  note: string;
  created_at: string;
}

export interface IncidentDetail extends IncidentReport {
  notes: IncidentNote[];
}

export interface NearestResponder {
  responder_id: string;
  call_sign: string;
  display_name: string | null;
  team_type: string;
  is_registered: boolean;
  /** Another unresolved incident this unit is already dispatched to. */
  busy_report_code: string | null;
  distance_meters: number;
  distance_km: number;
  lat: number;
  lng: number;
  barangay_name: string | null;
  recorded_at: string;
}

export interface NearestRespondersResponse {
  data: NearestResponder[];
  incident_has_location: boolean;
}

export interface DispatchResponse {
  incident: IncidentDetail;
  dispatch_message: {
    id: string;
    body: string;
    raw_tnc2: string | null;
    transmission_status: string;
    sent_at: string | null;
  } | null;
  audio_wav_base64: string | null;
  rf_gateway_offline: boolean;
}

export interface Responder {
  id: string;
  call_sign: string;
  display_name: string | null;
  team_type: string;
  is_registered: boolean;
  is_active: boolean;
  last_seen_at: string | null;
}

export type Geometry =
  | { type: "Polygon"; coordinates: number[][][] }
  | { type: "MultiPolygon"; coordinates: number[][][][] };

export interface BarangayGeo extends Barangay {
  centroid_lat: number;
  centroid_lng: number;
  geometry: Geometry | null;
}

export interface AppSettings {
  hq_latitude: number;
  hq_longitude: number;
  tx_delay_ms: number;
  rf_network_source: string;
}

export interface LocationSnapshot {
  lat: number;
  lng: number;
  barangay_id: number | null;
  barangay_name: string | null;
  recorded_at: string;
}

export interface ResponderFull extends Responder {
  assigned_barangay_id: number | null;
  assigned_barangay_name: string | null;
  onboarded_by_user_id: string | null;
  latest_location: LocationSnapshot | null;
  created_at: string;
  updated_at: string;
}

export interface ResponderLocationItem {
  id: number;
  responder_id: string;
  lat: number;
  lng: number;
  barangay_id: number | null;
  barangay_name: string | null;
  recorded_at: string;
  received_at: string;
}

export interface QrPayload {
  qr_text: string;
  data: { t: string; r: { cs: string; dn: string | null; tm: string } };
}

export interface TrailPoint {
  lat: number;
  lng: number;
  barangay_name: string | null;
  recorded_at: string;
}

/** `GET /responders/tracking` item. */
export interface TrackedResponder {
  id: string;
  call_sign: string;
  display_name: string | null;
  team_type: string;
  is_registered: boolean;
  is_active: boolean;
  last_seen_at: string | null;
  latest_location: LocationSnapshot | null;
  trail: TrailPoint[];
}

export type TransmissionStatus =
  | "received"
  | "queued"
  | "preparing"
  | "sending"
  | "audio_complete"
  | "failed"
  | "canceled";

export interface Message {
  id: string;
  direction: "incoming" | "outgoing";
  sender_responder_id: string | null;
  sender_call_sign: string | null;
  sender_is_registered: boolean | null;
  sender_is_active: boolean | null;
  sender_user_id: string | null;
  sender_username: string | null;
  body: string;
  raw_tnc2: string | null;
  decoded_payload: Record<string, unknown> | null;
  lat: number | null;
  lng: number | null;
  transmission_status: TransmissionStatus;
  attempt_count: number;
  sent_at: string | null;
  received_at: string | null;
  created_at: string;
  attempts: MessageAttempt[];
}

export interface MessageAttempt {
  id: number;
  message_id: string;
  attempt_number: number;
  status: string;
  result_details: string | null;
  attempted_at: string;
}

/** `GET /messages/{id}` returns the same shape as a list row. */
export type MessageDetail = Message;

export interface MessageTxResponse {
  message: MessageDetail;
  audio_wav_base64: string | null;
  rf_gateway_offline: boolean;
}

export interface AdvisoryTemplate {
  id: string;
  title: string;
  category: string;
  body: string;
  created_by_user_id: string | null;
  created_at: string;
  updated_at: string;
}

/** `GET /rf/status`: live health of the internal rf-gateway container. */
export interface RfStatus {
  status: string;
  direwolf_running: boolean;
  kiss_status: string;
  rf_gateway_url: string;
}

/** One packet the backend decoded and saved during an `/rf/audio-ingest` call. */
export interface RfIngestEvent {
  kind: "beacon" | "quick_message" | "incident_report";
  message_id: string;
  responder_id: string;
  call_sign: string;
  is_unregistered: boolean;
  lat: number | null;
  lng: number | null;
  barangay_name: string | null;
  body?: string;
  report_code?: string;
  incident_id?: string;
  incident_type_name?: string;
  is_unlisted_type?: boolean;
  ack_incident_id?: string | null;
}

/** `POST /rf/audio-ingest`: what the backend did with the audio. */
export interface RfAudioIngestResult {
  mode: string;
  decoded_frames: number;
  ignored_non_s247: number;
  deduped_echoes: number;
  created_messages: number;
  created_beacons: number;
  created_incidents: number;
  deduped_incidents: number;
  auto_notes: number;
  events: RfIngestEvent[];
}
