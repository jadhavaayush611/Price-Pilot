export const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export const parseValidUuids = (raw: string | null | undefined): string[] => {
  if (!raw) return [];
  const tokens = raw.split(',').map((s) => s.trim()).filter(Boolean);
  const valid = tokens.filter((token) => UUID_REGEX.test(token));
  return Array.from(new Set(valid)).slice(0, 5);
};
