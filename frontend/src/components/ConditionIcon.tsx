import type { ReactNode } from "react";
import { t } from "@/i18n/t";
import type { Daylight, WeatherCondition } from "@/lib/weather-presentation";

interface Props {
  condition: WeatherCondition;
  daylight: Daylight;
  className?: string;
}

/*
 * Iconos propios (003, research R4): retícula de 24 × 24, trazo de 1,75 y extremos redondeados,
 * en `currentColor`. Las condiciones con nubes llevan un sol o una luna pequeños arriba a la
 * derecha para distinguir el día de la noche.
 */
const SUN = (
  <>
    <circle cx="12" cy="12" r="4" />
    <path d="M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4" />
  </>
);
const MOON = (
  <>
    <path d="M19.5 14.5A8 8 0 0 1 9.5 4.5a8 8 0 1 0 10 10z" />
    <path d="M17 3.5v2M16 4.5h2" />
  </>
);
const SMALL_SUN = (
  <>
    <circle cx="18" cy="6" r="2.2" />
    <path d="M18 1.6v.9M22.4 6h-.9M21.1 2.9l-.6.6M14.9 2.9l.6.6" />
  </>
);
const SMALL_MOON = <path d="M21.5 7.2A3.4 3.4 0 0 1 17 2.7a3.6 3.6 0 1 0 4.5 4.5z" />;
const CLOUD = <path d="M7 19h10a4 4 0 0 0 .4-8 5.5 5.5 0 0 0-10.6 1.4A3.3 3.3 0 0 0 7 19z" />;
const HIGH_CLOUD = <path d="M6.5 15h9.5a3.6 3.6 0 0 0 .4-7.2 5 5 0 0 0-9.6 1.3A3 3 0 0 0 6.5 15z" />;

const DRAWINGS: Record<WeatherCondition, (corner: ReactNode) => ReactNode> = {
  CLEAR: () => null,
  PARTLY_CLOUDY: (corner) => (
    <>
      {corner}
      {CLOUD}
    </>
  ),
  CLOUDY: (corner) => (
    <>
      {corner}
      <path d="M9 8.6a4.5 4.5 0 0 1 7.7 1.3" />
      {CLOUD}
    </>
  ),
  FOG: (corner) => (
    <>
      {corner}
      <path d="M3 11h12M5 15h15M3 19h13" />
    </>
  ),
  DRIZZLE: (corner) => (
    <>
      {corner}
      {HIGH_CLOUD}
      <path d="M8 18.5v.01M12 20v.01M16 18.5v.01M10 22v.01M14 22.5v.01" />
    </>
  ),
  RAIN: (corner) => (
    <>
      {corner}
      {HIGH_CLOUD}
      <path d="M8.5 17.5l-1 3M12.5 17.5l-1 3M16.5 17.5l-1 3" />
    </>
  ),
  SNOW: (corner) => (
    <>
      {corner}
      {HIGH_CLOUD}
      <path d="M8 18v3M6.7 19.5h2.6M15 18v3M13.7 19.5h2.6M11.5 20.5v2M10.5 21.5h2" />
    </>
  ),
  THUNDERSTORM: (corner) => (
    <>
      {corner}
      {HIGH_CLOUD}
      <path d="M12.5 15.5l-2.5 4h3l-2 4" />
    </>
  ),
};

/** Icono de la condición con su variante de día o de noche (FR-005); su texto sale del catálogo (FR-021). */
export function ConditionIcon({ condition, daylight, className = "" }: Props) {
  const content =
    condition === "CLEAR" ? (daylight === "day" ? SUN : MOON) : DRAWINGS[condition](daylight === "day" ? SMALL_SUN : SMALL_MOON);
  return (
    <svg
      role="img"
      aria-label={t(`conditionIcon.${condition}.${daylight}`)}
      focusable="false"
      data-variant={`${condition}-${daylight}`}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={1.75}
      strokeLinecap="round"
      strokeLinejoin="round"
      className={className}
    >
      {content}
    </svg>
  );
}

/**
 * Icono neutro para un día del pronóstico sin condición (004, FR-014): el mismo `<svg>` que
 * `ConditionIcon` (retícula de 24 × 24, trazo de 1,75, `currentColor`) con un círculo discontinuo
 * que no sugiere ningún tiempo (sin sol, luna, nube ni precipitación).
 */
export function NoConditionIcon({ className = "" }: { className?: string }) {
  return (
    <svg
      role="img"
      aria-label={t("conditionIcon.none")}
      focusable="false"
      data-variant="none"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={1.75}
      strokeLinecap="round"
      strokeLinejoin="round"
      className={className}
    >
      <circle cx="12" cy="12" r="8" strokeDasharray="2.5 3" />
    </svg>
  );
}
