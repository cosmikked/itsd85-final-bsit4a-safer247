import { IncidentForm } from "@/features/incidents/form/IncidentForm";

export default function NewIncidentPage() {
  return (
    <div className="flex flex-col gap-4">
      <h1 className="text-2xl font-bold tracking-tight">New Incident</h1>
      <p className="-mt-2 text-muted-foreground">
        Log a report received by phone, in person, or any channel other than radio.
      </p>
      <IncidentForm />
    </div>
  );
}
