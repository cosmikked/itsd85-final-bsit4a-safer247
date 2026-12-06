import { RefreshCw, Crosshair } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Label } from "@/components/ui/label";
import { Switch } from "@/components/ui/switch";
import { Toggle } from "@/components/ui/toggle";
import { StatusBadge } from "@/components/StatusBadge";
import {
  ALL_STATUSES,
  DATE_PRESETS,
  NONE,
  TRAIL_WINDOWS,
  UNLISTED,
  parseList,
  parseStatuses,
} from "@/features/map/filterModel";
import type { IncidentStatus, IncidentType } from "@/types/api";

export interface FilterValues {
  status: string;
  type: string;
  team: string;
  date: string;
  inc: string;
  res: string;
  inactive: string;
  trails: string;
  window: string;
}

interface Props {
  values: FilterValues;
  types: IncidentType[];
  teams: string[];
  onChange: (patch: Partial<FilterValues>) => void;
  onReset: () => void;
  onFit: () => void;
  onRefresh: () => void;
  loading: boolean;
  refreshedAt: number | null;
}

function Chip({
  pressed,
  onPressedChange,
  children,
}: {
  pressed: boolean;
  onPressedChange: (p: boolean) => void;
  children: React.ReactNode;
}) {
  return (
    <Toggle
      variant="outline"
      size="sm"
      pressed={pressed}
      onPressedChange={onPressedChange}
      className="aria-pressed:border-primary aria-pressed:bg-primary-soft aria-pressed:text-on-primary-soft"
    >
      {children}
    </Toggle>
  );
}

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <fieldset className="flex flex-col gap-2">
      <legend className="mb-1 text-[11px] font-semibold tracking-[0.3px] text-muted-foreground uppercase">{title}</legend>
      {children}
    </fieldset>
  );
}

function toggleIn(list: string[], value: string, on: boolean): string[] {
  return on ? [...new Set([...list, value])] : list.filter((v) => v !== value);
}

export function MapFilters({ values, types, teams, onChange, onReset, onFit, onRefresh, loading, refreshedAt }: Props) {
  const statuses = parseStatuses(values.status);
  const selTypes = parseList(values.type, ",");
  const selTeams = parseList(values.team, "|");

  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-wrap items-center gap-2">
        <Button size="sm" onClick={onRefresh} disabled={loading}>
          <RefreshCw className={loading ? "animate-spin" : undefined} />
          Refresh
        </Button>
        <Button size="sm" variant="outline" onClick={onFit}>
          <Crosshair />
          Fit to Markers
        </Button>
        <p className="tabular w-full text-xs text-muted-foreground" aria-live="polite">
          {refreshedAt ? `Last refreshed ${new Date(refreshedAt).toLocaleTimeString("en-GB", { timeZone: "Asia/Manila", hour12: false })}` : "Loading…"}
        </p>
      </div>

      {/* Incidents layer */}
      <div className="flex items-center justify-between gap-2">
        <Label htmlFor="layer-inc" className="text-sm font-semibold">
          Incidents
        </Label>
        <Switch id="layer-inc" checked={values.inc !== "0"} onCheckedChange={(c) => onChange({ inc: c ? "" : "0" })} />
      </div>
      {values.inc !== "0" && (
        <div className="flex flex-col gap-4 border-l-2 pl-3">
          <Section title="Status">
            <div className="flex flex-wrap gap-1.5">
              {ALL_STATUSES.map((s: IncidentStatus) => (
                <Chip
                  key={s}
                  pressed={statuses.includes(s)}
                  onPressedChange={(on) => {
                    const next = ALL_STATUSES.filter((x) => (x === s ? on : statuses.includes(x)));
                    onChange({ status: next.length ? next.join(",") : NONE });
                  }}
                >
                  <StatusBadge status={s} className="pointer-events-none border-0 bg-transparent p-0" />
                </Chip>
              ))}
            </div>
          </Section>
          <Section title="Type (legend)">
            <div className="flex flex-wrap gap-1.5">
              {types.map((t) => (
                <Chip
                  key={t.id}
                  pressed={selTypes.includes(String(t.id))}
                  onPressedChange={(on) => onChange({ type: toggleIn(selTypes, String(t.id), on).join(",") })}
                >
                  <span aria-hidden className="size-2.5 rounded-full border border-black/20" style={{ backgroundColor: t.color_hex }} />
                  {t.name}
                </Chip>
              ))}
              <Chip
                pressed={selTypes.includes(UNLISTED)}
                onPressedChange={(on) => onChange({ type: toggleIn(selTypes, UNLISTED, on).join(",") })}
              >
                <span aria-hidden className="size-2.5 rounded-full border border-black/20 bg-[#64748B]" />
                Unlisted
              </Chip>
            </div>
            <p className="text-xs text-muted-foreground">None selected shows every type.</p>
          </Section>
          <Section title="Reported">
            <div className="flex flex-wrap gap-1.5">
              {DATE_PRESETS.map((d) => (
                <Chip key={d.value} pressed={values.date === d.value} onPressedChange={() => onChange({ date: d.value })}>
                  {d.label}
                </Chip>
              ))}
            </div>
          </Section>
          <p className="text-xs text-muted-foreground">
            Fill = type. Solid outline = open. Ring = dispatched. Faded = closed. Amber dashed line = dispatch link.
          </p>
        </div>
      )}

      {/* Responders layer */}
      <div className="flex items-center justify-between gap-2">
        <Label htmlFor="layer-res" className="text-sm font-semibold">
          Responders
        </Label>
        <Switch id="layer-res" checked={values.res !== "0"} onCheckedChange={(c) => onChange({ res: c ? "" : "0" })} />
      </div>
      {values.res !== "0" && (
        <div className="flex flex-col gap-4 border-l-2 pl-3">
          <p className="text-xs text-muted-foreground">
            Dark pins are responders. Blue line = beacon trail. Hover or tap a pin for its call sign.
          </p>
          {teams.length > 0 && (
            <Section title="Team">
              <div className="flex flex-wrap gap-1.5">
                {teams.map((t) => (
                  <Chip
                    key={t}
                    pressed={selTeams.includes(t)}
                    onPressedChange={(on) => onChange({ team: toggleIn(selTeams, t, on).join("|") })}
                  >
                    {t}
                  </Chip>
                ))}
              </div>
              <p className="text-xs text-muted-foreground">None selected shows every team.</p>
            </Section>
          )}
          <div className="flex items-center justify-between gap-2">
            <Label htmlFor="show-inactive">Show inactive units</Label>
            <Switch
              id="show-inactive"
              checked={values.inactive === "1"}
              onCheckedChange={(c) => onChange({ inactive: c ? "1" : "" })}
            />
          </div>
          <div className="flex items-center justify-between gap-2">
            <Label htmlFor="show-trails">Show trails</Label>
            <Switch
              id="show-trails"
              checked={values.trails !== "0"}
              onCheckedChange={(c) => onChange({ trails: c ? "1" : "0" })}
            />
          </div>
          {values.trails !== "0" && (
            <Section title="Trail window">
              <div className="flex flex-wrap gap-1.5">
                {TRAIL_WINDOWS.map((w) => (
                  <Chip key={w.value} pressed={values.window === w.value} onPressedChange={() => onChange({ window: w.value })}>
                    {w.label}
                  </Chip>
                ))}
              </div>
            </Section>
          )}
        </div>
      )}

      <Button variant="ghost" size="sm" className="w-fit" onClick={onReset}>
        Reset Filters
      </Button>
    </div>
  );
}
