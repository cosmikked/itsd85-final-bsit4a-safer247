import { Link, useParams } from "react-router-dom";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { useApi } from "@/hooks/use-api";
import { IncidentForm } from "@/features/incidents/form/IncidentForm";
import type { IncidentDetail } from "@/types/api";

export default function EditIncidentPage() {
  const { id = "" } = useParams();
  const { data, error, loading, reload } = useApi<IncidentDetail>(`/incident-reports/${id}`);

  if (loading && !data) return <Skeleton className="h-96" aria-busy="true" />;
  if (error || !data) {
    return (
      <Card role="alert">
        <CardHeader>
          <CardTitle>{error?.status === 404 ? "Incident Not Found" : "Could Not Load Incident"}</CardTitle>
          <CardDescription>{error?.message}</CardDescription>
        </CardHeader>
        <CardContent className="flex gap-2">
          {error?.status !== 404 && <Button onClick={reload}>Retry</Button>}
          <Button variant="outline" render={<Link to="/incidents" />}>
            Back to Incidents
          </Button>
        </CardContent>
      </Card>
    );
  }

  return (
    <div className="flex flex-col gap-4">
      <h1 className="text-2xl font-bold tracking-tight">
        Edit <span className="tabular">{data.report_code}</span>
      </h1>
      <IncidentForm initial={data} />
    </div>
  );
}
