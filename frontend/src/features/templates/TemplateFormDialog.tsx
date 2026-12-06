import { useEffect, useState, type FormEvent } from "react";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { api, ApiClientError } from "@/lib/api";
import type { AdvisoryTemplate } from "@/types/api";

const MAX_BODY = 175; // [QM] body budget
const DEFAULT_CATEGORIES = ["Evacuation", "Medical", "Weather", "Status", "General"];

type Errors = Partial<Record<"title" | "category" | "body" | "form", string>>;

interface Props {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  /** Omit to create; pass one to edit. */
  template?: AdvisoryTemplate;
  /** Categories already in use, offered as suggestions. */
  categories: string[];
  onSaved: (saved: AdvisoryTemplate, created: boolean) => void;
}

function validateBody(raw: string): string | null {
  const v = raw.trim();
  if (!v) return "Write the message to broadcast.";
  if (v.length > MAX_BODY) return `The message is at most ${MAX_BODY} characters.`;
  if (/[^\x20-\x7E]/.test(v)) return "Use plain letters, numbers and punctuation only (no emoji or accented characters).";
  return null;
}

/** Copy field-level messages from a backend 422 (`details: [{ field, message }]`) onto the form. */
function fieldErrors(err: ApiClientError): Errors {
  const out: Errors = {};
  if (Array.isArray(err.details)) {
    for (const d of err.details as { field?: string; message?: string }[]) {
      if (d.field === "title" || d.field === "category" || d.field === "body") out[d.field] = d.message;
    }
  }
  return Object.keys(out).length ? out : { form: err.message };
}

export function TemplateFormDialog({ open, onOpenChange, template, categories, onSaved }: Props) {
  const editing = template !== undefined;
  const [title, setTitle] = useState("");
  const [category, setCategory] = useState("");
  const [body, setBody] = useState("");
  const [errors, setErrors] = useState<Errors>({});
  const [pending, setPending] = useState(false);

  // Reset the fields each time the dialog opens.
  useEffect(() => {
    if (!open) return;
    setTitle(template?.title ?? "");
    setCategory(template?.category ?? "");
    setBody(template?.body ?? "");
    setErrors({});
  }, [open, template]);

  const suggestions = [...new Set([...categories, ...DEFAULT_CATEGORIES])];
  const left = MAX_BODY - body.length;

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    const errs: Errors = {};
    if (!title.trim()) errs.title = "Enter a title.";
    if (!category.trim()) errs.category = "Enter a category.";
    const bodyErr = validateBody(body);
    if (bodyErr) errs.body = bodyErr;
    setErrors(errs);
    if (Object.keys(errs).length) return;

    setPending(true);
    try {
      const payload = { title: title.trim(), category: category.trim(), body: body.trim() };
      const saved = editing
        ? await api.patch<AdvisoryTemplate>(`/advisory-templates/${template.id}`, payload)
        : await api.post<AdvisoryTemplate>("/advisory-templates", payload);
      onSaved(saved, !editing);
      onOpenChange(false);
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 409) setErrors({ title: err.message });
      else if (err instanceof ApiClientError) setErrors(fieldErrors(err));
      else setErrors({ form: "Could not save. Try again." });
    } finally {
      setPending(false);
    }
  }

  return (
    <Dialog open={open} onOpenChange={(o) => !pending && onOpenChange(o)}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{editing ? "Edit Template" : "New Template"}</DialogTitle>
          <DialogDescription>
            A reusable broadcast. It appears as a quick reply in Channels and fills the message box when picked.
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="t-title">Title *</Label>
            <Input
              id="t-title"
              value={title}
              maxLength={120}
              onChange={(e) => setTitle(e.target.value)}
              aria-invalid={errors.title ? true : undefined}
              aria-describedby={errors.title ? "t-title-err" : undefined}
            />
            {errors.title && (
              <p id="t-title-err" className="text-xs text-destructive">
                {errors.title}
              </p>
            )}
          </div>

          <div className="flex flex-col gap-1.5">
            <Label htmlFor="t-category">Category *</Label>
            <Input
              id="t-category"
              list="template-categories"
              value={category}
              maxLength={60}
              onChange={(e) => setCategory(e.target.value)}
              aria-invalid={errors.category ? true : undefined}
              aria-describedby={errors.category ? "t-category-err" : undefined}
            />
            <datalist id="template-categories">
              {suggestions.map((c) => (
                <option key={c} value={c} />
              ))}
            </datalist>
            {errors.category && (
              <p id="t-category-err" className="text-xs text-destructive">
                {errors.category}
              </p>
            )}
          </div>

          <div className="flex flex-col gap-1.5">
            <Label htmlFor="t-body">Message *</Label>
            <Textarea
              id="t-body"
              rows={4}
              maxLength={MAX_BODY}
              value={body}
              // The radio frame is one line, so line breaks become spaces.
              onChange={(e) => setBody(e.target.value.replace(/[\r\n]+/g, " "))}
              aria-invalid={errors.body ? true : undefined}
              aria-describedby="t-body-help"
            />
            <div id="t-body-help" className="flex justify-between gap-2 text-xs">
              <p className="text-destructive" aria-live="polite">
                {errors.body}
              </p>
              <span className={`tabular shrink-0 ${left <= 10 ? "text-destructive" : "text-muted-foreground"}`}>
                {body.length}/{MAX_BODY}
              </span>
            </div>
          </div>

          <div aria-live="polite">{errors.form && <p className="text-xs text-destructive">{errors.form}</p>}</div>
          <DialogFooter>
            <Button type="button" variant="ghost" disabled={pending} onClick={() => onOpenChange(false)}>
              Cancel
            </Button>
            <Button type="submit" disabled={pending}>
              {pending ? "Saving…" : editing ? "Save Changes" : "Create Template"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
