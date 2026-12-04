import { useState, type FormEvent } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { api, ApiClientError } from "@/lib/api";
import { formatDateTime } from "@/lib/format";
import type { IncidentNote } from "@/types/api";

interface Props {
  incidentId: string;
  notes: IncidentNote[];
  onAdded: () => void;
}

export function NotesTimeline({ incidentId, notes, onAdded }: Props) {
  const [text, setText] = useState("");
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!text.trim()) return;
    setPending(true);
    setError(null);
    try {
      await api.post(`/incident-reports/${incidentId}/notes`, { note: text.trim() });
      setText("");
      onAdded();
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : "Could not add the note.");
    } finally {
      setPending(false);
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Operational Notes</CardTitle>
      </CardHeader>
      <CardContent className="flex flex-col gap-4">
        {notes.length === 0 ? (
          <p className="text-muted-foreground">No notes yet.</p>
        ) : (
          <ol className="flex flex-col gap-3 border-l pl-4">
            {notes.map((n) => (
              <li key={n.id} className="relative">
                <span aria-hidden className="absolute top-1.5 -left-[21px] size-2 rounded-full bg-primary" />
                <p className="whitespace-pre-wrap">{n.note}</p>
                <p className="tabular text-xs text-muted-foreground">
                  {n.author_full_name ?? "System (RF)"} · {formatDateTime(n.created_at)}
                </p>
              </li>
            ))}
          </ol>
        )}
        <form onSubmit={submit} className="flex flex-col gap-2">
          <Label htmlFor="note-text">Add a note</Label>
          <Textarea
            id="note-text"
            value={text}
            maxLength={2000}
            rows={2}
            onChange={(e) => setText(e.target.value)}
            placeholder="Radio confirmation, access issues, status updates…"
          />
          <div aria-live="polite">{error && <p className="text-xs text-destructive">{error}</p>}</div>
          <div>
            <Button type="submit" size="sm" disabled={pending || !text.trim()}>
              {pending ? "Adding…" : "Add Note"}
            </Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
