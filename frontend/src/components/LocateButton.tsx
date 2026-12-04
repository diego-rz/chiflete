"use client";

import { LoadingIcon, LocationIcon } from "@/components/icons";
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
        className="inline-flex min-h-11 min-w-11 w-full items-center justify-center gap-2 rounded-md border border-border bg-surface px-4 font-semibold text-ink hover:border-accent disabled:cursor-wait disabled:opacity-70"
      >
        <LocationIcon className="size-5 text-accent" />
        {t("location.use")}
      </button>
      {busy && (
        <p role="status" className="flex items-center gap-2 text-sm text-muted">
          <LoadingIcon className="size-4" />
          {t("location.locating")}
        </p>
      )}
    </div>
  );
}
