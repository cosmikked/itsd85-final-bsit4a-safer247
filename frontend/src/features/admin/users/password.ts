export const PASSWORD_MIN = 8;
export const PASSWORD_MAX = 128;

/** Client-side mirror of the backend rule (8–128 characters). */
export function validatePassword(value: string): string | null {
  if (value.length < PASSWORD_MIN) return `Use at least ${PASSWORD_MIN} characters.`;
  if (value.length > PASSWORD_MAX) return `Use at most ${PASSWORD_MAX} characters.`;
  return null;
}
