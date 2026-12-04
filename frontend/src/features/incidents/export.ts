import { api } from "@/lib/api";
import { formatDateTime } from "@/lib/format";
import { buildQuery, type QueryValue } from "@/lib/query";
import type { IncidentReport, ListEnvelope } from "@/types/api";

export const EXPORT_MAX_ROWS = 1000;
const PAGE = 100; // backend maximum per page

const HEADERS = [
  "Report Code",
  "Type",
  "Barangay",
  "Reporter",
  "Status",
  "Assigned",
  "Reported (Manila)",
  "Location",
  "Details",
] as const;

export function incidentTypeLabel(i: IncidentReport): string {
  return i.incident_type_name ?? `Unlisted: ${i.raw_incident_type_name ?? "Unknown"}`;
}

function toRow(i: IncidentReport): string[] {
  return [
    i.report_code,
    incidentTypeLabel(i),
    i.barangay_name ?? "",
    i.reporter_call_sign ?? "HQ (manual)",
    i.status,
    i.assigned_responder_call_sign ?? "",
    formatDateTime(i.reported_at),
    i.location_description ?? "",
    i.details,
  ];
}

/** Fetch every incident matching the filters (page by page, capped at EXPORT_MAX_ROWS). */
export async function fetchAllIncidents(
  apiParams: Record<string, QueryValue>,
): Promise<{ rows: IncidentReport[]; total: number }> {
  const rows: IncidentReport[] = [];
  let total = 0;
  for (let page = 1; rows.length < EXPORT_MAX_ROWS; page++) {
    const res = await api.get<ListEnvelope<IncidentReport>>(
      `/incident-reports${buildQuery({ ...apiParams, page, limit: PAGE })}`,
    );
    total = res.meta.total;
    rows.push(...res.data);
    if (page >= res.meta.total_pages) break;
  }
  return { rows: rows.slice(0, EXPORT_MAX_ROWS), total };
}

/** Neutralise spreadsheet formula injection (cells starting with = + - @) and quote per RFC 4180. */
function csvCell(value: string): string {
  const safe = /^[=+\-@\t\r]/.test(value) ? `'${value}` : value;
  return `"${safe.replace(/"/g, '""')}"`;
}

function download(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  document.body.append(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

function stamp(): string {
  return new Date().toISOString().slice(0, 16).replace(/[-:T]/g, "");
}

export function exportCsv(rows: IncidentReport[]): void {
  const lines = [HEADERS.map(csvCell).join(","), ...rows.map((r) => toRow(r).map(csvCell).join(","))];
  // BOM so Excel opens UTF-8 correctly.
  download(new Blob(["﻿" + lines.join("\r\n")], { type: "text/csv;charset=utf-8" }), `incidents-${stamp()}.csv`);
}

export async function exportPdf(rows: IncidentReport[]): Promise<void> {
  // Loaded on demand so the PDF libraries stay out of the main bundle.
  const [{ jsPDF }, { default: autoTable }] = await Promise.all([import("jspdf"), import("jspdf-autotable")]);
  const doc = new jsPDF({ orientation: "landscape", unit: "pt", format: "a4" });
  doc.setFontSize(14);
  doc.text("SAFER 247 — Incident Reports", 40, 36);
  doc.setFontSize(9);
  doc.text(`Generated ${formatDateTime(new Date().toISOString())} (Asia/Manila) · ${rows.length} rows`, 40, 52);
  autoTable(doc, {
    startY: 64,
    head: [[...HEADERS]],
    body: rows.map(toRow),
    styles: { fontSize: 7, cellPadding: 3 },
    headStyles: { fillColor: [204, 36, 68] },
    columnStyles: { 8: { cellWidth: 200 } },
  });
  doc.save(`incidents-${stamp()}.pdf`);
}
