import { Search } from "lucide-react";
import { useEffect, useState } from "react";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { useDebouncedValue } from "@/hooks/use-debounced-value";

interface Props {
  id: string;
  label: string;
  placeholder?: string;
  /** Committed (URL) value. Typing is local; `onCommit` fires after a short pause. */
  value: string;
  onCommit: (v: string) => void;
  /** Visually hide the label while keeping it accessible to screen readers. */
  hideLabel?: boolean;
}

export function SearchBox({ id, label, placeholder, value, onCommit, hideLabel = false }: Props) {
  const [text, setText] = useState(value);
  const debounced = useDebouncedValue(text, 300);

  useEffect(() => {
    if (debounced !== value) onCommit(debounced);
    // eslint-disable-next-line react-hooks/exhaustive-deps -- only react to the debounced text
  }, [debounced]);
  useEffect(() => setText(value), [value]);

  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <Label htmlFor={id} className={hideLabel ? "sr-only" : undefined}>
        {label}
      </Label>
      <div className="relative">
        <Search aria-hidden className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
        <Input
          id={id}
          type="search"
          className="pl-8"
          placeholder={placeholder}
          value={text}
          onChange={(e) => setText(e.target.value)}
        />
      </div>
    </div>
  );
}
