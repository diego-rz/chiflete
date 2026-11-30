"use client";

import { t } from "@/i18n/t";
import { useGeolocationAvailable } from "@/lib/geolocation";

interface Props {
  /** Hay una detección o una identificación de ciudad en curso (FR-005). */
  busy: boolean;
  onLocate: () => void;
}

/**
 * "Usar mi ubicación" (002, FR-001). Solo se muestra si el navegador ofrece la ubicación (FR-003);
 * mientras busca queda deshabilitado, así que las pulsaciones repetidas no lanzan otra detección.
 */
export function LocateButton({ busy, onLocate }: Props) {
  const available = useGeolocationAvailable();
  if (!available) return null;
  return (
    <div className="flex flex-col gap-1">
      <button
        type="button"
        onClick={onLocate}
        disabled={busy}
        className="min-h-11 min-w-11 w-full rounded-lg border border-neutral-300 px-4 font-medium hover:bg-neutral-100 disabled:cursor-wait disabled:opacity-60 dark:border-neutral-700 dark:hover:bg-neutral-900"
      >
        {t("location.use")}
      </button>
      {busy && (
        <p role="status" className="text-sm text-neutral-600 dark:text-neutral-400">
          {t("location.locating")}
        </p>
      )}
    </div>
  );
}
