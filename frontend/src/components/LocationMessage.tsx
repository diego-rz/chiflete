import { WarningIcon } from "@/components/icons";
import { t } from "@/i18n/t";

interface Props {
  kind: "denied" | "unavailable" | "noCity";
}

const MESSAGES = {
  denied: "location.denied",
  unavailable: "location.unavailable",
  noCity: "location.noCity",
} as const;

/**
 * Por qué no se pudo usar la ubicación (002). Siempre invita a buscar escribiendo, que sigue
 * funcionando (FR-011b, FR-012, FR-013).
 */
export function LocationMessage({ kind }: Props) {
  return (
    <p role="status" className="flex items-start gap-3 rounded-md border border-warning bg-surface px-4 py-3 text-sm text-ink">
      <WarningIcon className="mt-0.5 size-5 text-warning" />
      {t(MESSAGES[kind])}
    </p>
  );
}
