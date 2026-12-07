import { t } from "@/i18n/t";
import { uvBadgeColors, uvLevelOf } from "@/lib/weather-presentation";

interface Props {
  /** Entero ≥ 0 ya redondeado por el backend (research R4); ausente si el proveedor no lo informa. */
  uvIndex: number | undefined;
}

/**
 * Índice UV con su nivel de la OMS (004, FR-012, FR-012b): número y nivel en texto sobre el color
 * del nivel, con borde `--ink` para separarlo de la superficie (research R5). El color nunca es la
 * única señal: el nivel siempre va escrito. Sin índice muestra "-" sin etiqueta ni color.
 */
export function UvBadge({ uvIndex }: Props) {
  if (uvIndex === undefined) {
    return (
      <span>
        <span className="sr-only">{t("forecast.uv")} </span>
        {t("weather.missing")}
      </span>
    );
  }
  const level = uvLevelOf(uvIndex);
  const { fill, text } = uvBadgeColors[level];
  return (
    <span
      data-testid="uv-badge"
      data-level={level}
      style={{ backgroundColor: fill, color: text, borderColor: "var(--ink)" }}
      className="inline-flex items-center gap-1 rounded-md border-[1.5px] border-solid px-2 py-0.5 text-sm font-semibold tabular-nums"
    >
      <span className="sr-only">{t("forecast.uv")} </span>
      <span>{uvIndex}</span> <span>{t(`uvLevel.${level}`)}</span>
    </span>
  );
}
