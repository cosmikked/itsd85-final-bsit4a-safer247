import { SearchBox } from "@/components/SearchBox";
import { Toggle } from "@/components/ui/toggle";
import type { FeedFilter } from "@/features/channels/feed";

const CHIPS: { value: FeedFilter; label: string }[] = [
  { value: "all", label: "All" },
  { value: "incidents", label: "Incident Reports" },
  { value: "messages", label: "Messages" },
];

interface Props {
  filter: FeedFilter;
  q: string;
  onFilter: (f: FeedFilter) => void;
  onSearch: (q: string) => void;
}

export function ChannelToolbar({ filter, q, onFilter, onSearch }: Props) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-3 border-b px-3 py-3">
      <div role="group" aria-label="Show" className="flex flex-wrap gap-1.5">
        {CHIPS.map((c) => (
          <Toggle
            key={c.value}
            variant="outline"
            size="sm"
            pressed={filter === c.value}
            onPressedChange={() => onFilter(c.value)}
            className="aria-pressed:border-primary aria-pressed:bg-primary-soft aria-pressed:text-on-primary-soft"
          >
            {c.label}
          </Toggle>
        ))}
      </div>
      <div className="w-full sm:min-w-72 sm:max-w-lg sm:flex-1">
        <SearchBox
          hideLabel
          id="channel-search"
          label="Search"
          placeholder="Search message text, report code…"
          value={q}
          onCommit={onSearch}
        />
      </div>
    </div>
  );
}
