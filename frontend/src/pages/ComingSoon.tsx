import { useLocation } from "react-router-dom";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";

/** Placeholder for screens built in later Phase 4 increments. */
export default function ComingSoon() {
  const { pathname } = useLocation();
  return (
    <Card>
      <CardHeader>
        <CardTitle>Not Built Yet</CardTitle>
      </CardHeader>
      <CardContent className="text-muted-foreground">
        <span className="tabular">{pathname}</span> arrives in a later Phase 4 increment.
      </CardContent>
    </Card>
  );
}
