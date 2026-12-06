import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";

interface Props {
  id: string;
  label: string;
  /** `#RRGGBB` */
  value: string;
  onChange: (hex: string) => void;
}

/** Native colour picker with the chosen hex shown beside it. */
export function ColorField({ id, label, value, onChange }: Props) {
  return (
    <div className="flex items-center gap-3">
      <Label htmlFor={id}>{label}</Label>
      <Input
        id={id}
        type="color"
        value={value}
        onChange={(e) => onChange(e.target.value)}
        className="h-9 w-16 p-1"
      />
      <span className="tabular text-xs text-muted-foreground">{value.toUpperCase()}</span>
    </div>
  );
}
