import { useState, type FormEvent } from "react";
import { Link } from "react-router-dom";
import { Upload } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { DecodedEvents } from "@/features/rfgateway/DecodedEvents";
import { explainError, explainIngest, type Explanation, type Tone } from "@/features/rfgateway/explain";
import { api } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { RfAudioIngestResult } from "@/types/api";

const TONE: Record<Tone, string> = {
  success: "border-transparent bg-success-soft text-on-success-soft",
  warning: "border-transparent bg-warning-soft text-on-warning-soft",
  error: "border-transparent bg-danger-soft text-on-danger-soft",
  info: "bg-muted text-foreground",
};

function Count({ label, value }: { label: string; value: number }) {
  return (
    <div className="flex flex-col rounded-md border p-2">
      <span className="tabular text-lg font-semibold">{value}</span>
      <span className="text-xs text-muted-foreground">{label}</span>
    </div>
  );
}

interface Outcome {
  explanation: Explanation;
  result: RfAudioIngestResult | null;
}

/** Upload a recorded WAV and see exactly what the backend decoded and saved (no microphone needed). */
export function WavTester() {
  const [file, setFile] = useState<File | null>(null);
  const [busy, setBusy] = useState(false);
  const [outcome, setOutcome] = useState<Outcome | null>(null);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!file) return;
    setBusy(true);
    setOutcome(null);
    try {
      const result = await api.upload<RfAudioIngestResult>("/rf/audio-ingest", file);
      setOutcome({ explanation: explainIngest(result), result });
    } catch (err) {
      setOutcome({ explanation: explainError(err), result: null });
    } finally {
      setBusy(false);
    }
  }

  const { explanation, result } = outcome ?? {};

  return (
    <Card>
      <CardHeader>
        <CardTitle>Test With A Recording</CardTitle>
        <CardDescription>
          Upload a WAV file to check the decode path without a microphone. The packets are saved for real, so they show up
          in Channels and on the Map.
        </CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-4">
        <form onSubmit={submit} className="flex flex-col gap-3">
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="wav-file">WAV file (48 kHz, mono)</Label>
            <Input
              id="wav-file"
              type="file"
              accept=".wav,audio/wav,audio/x-wav"
              aria-describedby="wav-help"
              onChange={(e) => {
                setFile(e.target.files?.[0] ?? null);
                setOutcome(null);
              }}
            />
            <p id="wav-help" className="text-xs text-muted-foreground">
              Sample files are in <code>rf-gateway/tests/fixtures/wavs/</code>: <code>qm_gps</code>, <code>qm_nogps</code>,{" "}
              <code>ir_gps</code> and <code>bcn_gps</code>. Uploading the same file twice adds nothing the second time,
              because repeats are ignored.
            </p>
          </div>
          <Button type="submit" className="w-fit" disabled={!file || busy}>
            <Upload />
            {busy ? "Decoding…" : "Decode Test Audio"}
          </Button>
        </form>

        {explanation && (
          <section
            aria-label="Decode result"
            role={explanation.tone === "error" ? "alert" : "status"}
            className={cn("flex flex-col gap-2 rounded-lg border p-4", TONE[explanation.tone])}
          >
            <h3 className="font-semibold">{explanation.headline}</h3>
            {explanation.lines.map((line) => (
              <p key={line} className="text-sm">
                {line}
              </p>
            ))}
            {explanation.links.length > 0 && (
              <div className="flex flex-wrap gap-x-4 gap-y-1 pt-1">
                {explanation.links.map((l) => (
                  <Link key={l.to} to={l.to} className="text-sm font-medium underline">
                    {l.label}
                  </Link>
                ))}
              </div>
            )}
          </section>
        )}

        {result && (
          <>
            <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
              <Count label="Packets heard" value={result.decoded_frames} />
              <Count label="Saved" value={result.events.length} />
              <Count label="Dropped (not S247)" value={result.ignored_non_s247} />
              <Count label="Repeats ignored" value={result.deduped_echoes + result.deduped_incidents} />
            </div>
            <DecodedEvents events={result.events} />
          </>
        )}
      </CardContent>
    </Card>
  );
}
