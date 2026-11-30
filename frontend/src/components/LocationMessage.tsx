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
    <p role="status" className="rounded-lg border border-neutral-200 px-4 py-3 text-sm text-neutral-700 dark:border-neutral-800 dark:text-neutral-300">
      {t(MESSAGES[kind])}
    </p>
  );
}
