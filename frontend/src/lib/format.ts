import { type MessageKey, t } from "@/i18n/t";

const CARDINAL_POINTS = [
  "cardinal.N",
  "cardinal.NE",
  "cardinal.E",
  "cardinal.SE",
  "cardinal.S",
  "cardinal.SO",
  "cardinal.O",
  "cardinal.NO",
] as const satisfies readonly MessageKey[];

/** Grados (de dónde viene el viento) → clave del catálogo de uno de los 8 puntos (FR-013). */
export function toCardinal(degrees: number): (typeof CARDINAL_POINTS)[number] {
  const sector = Math.round((((degrees % 360) + 360) % 360) / 45) % CARDINAL_POINTS.length;
  return CARDINAL_POINTS[sector] ?? "cardinal.N";
}

interface FormatOptions {
  /** Instante de referencia para decidir si es "hoy". */
  now?: Date;
  /** Idioma del formato; por defecto, el del dispositivo. */
  locale?: string;
}

/**
 * Hora de la observación en la zona horaria y el formato del dispositivo, no en los de la ciudad
 * (FR-017). Incluye la fecha si no es el día de hoy en el dispositivo (Edge Cases).
 */
export function formatObservedAt(iso: string, { now = new Date(), locale }: FormatOptions = {}): string {
  const observed = new Date(iso);
  const sameDay =
    observed.getFullYear() === now.getFullYear() &&
    observed.getMonth() === now.getMonth() &&
    observed.getDate() === now.getDate();
  const format = new Intl.DateTimeFormat(
    locale,
    sameDay ? { hour: "numeric", minute: "2-digit" } : { dateStyle: "medium", timeStyle: "short" },
  );
  return format.format(observed);
}

const numberFormat = new Intl.NumberFormat("es", { maximumFractionDigits: 1, useGrouping: false });

/** Número en formato español con un decimal como máximo. */
export function formatNumber(value: number): string {
  return numberFormat.format(value);
}

/**
 * Distancia a la ciudad identificada por ubicación (002, FR-011a): km enteros, o "menos de 1 km".
 * La ubicación tiene ~1 km de precisión, por eso no se muestran decimales.
 */
export function formatDistance(distance: number): string {
  if (distance < 1) return t("location.distanceUnderOne");
  return `${t("location.distancePrefix")} ${formatNumber(Math.round(distance))} ${t("unit.kilometers")} ${t("location.distanceSuffix")}`;
}

const WEEKDAYS = [0, 1, 2, 3, 4, 5, 6] as const;
type Weekday = (typeof WEEKDAYS)[number];

const SHORT_WEEKDAYS = WEEKDAYS.map((day) => `weekday.short.${day}` as const) satisfies readonly MessageKey[];
const LONG_WEEKDAYS = WEEKDAYS.map((day) => `weekday.long.${day}` as const) satisfies readonly MessageKey[];

/**
 * Nombre de un día del pronóstico (004, FR-013, research R8): "Hoy" para el primero y, para los
 * demás, el día de la semana del catálogo con el número de día ("Mié 9" visible y "Miércoles 9"
 * para tecnologías de asistencia). La fecha `YYYY-MM-DD` es del calendario de la ciudad y se
 * interpreta como fecha de calendario en UTC: la zona del dispositivo nunca la desplaza (FR-006a).
 */
export function forecastDayLabel(date: string, index: number): { short: string; long: string } {
  if (index === 0) return { short: t("forecast.today"), long: t("forecast.today") };
  const [year, month, day] = date.split("-").map(Number);
  const calendarDate = new Date(Date.UTC(year, month - 1, day));
  const weekday = calendarDate.getUTCDay() as Weekday;
  const dayOfMonth = calendarDate.getUTCDate();
  return {
    short: `${t(SHORT_WEEKDAYS[weekday])} ${dayOfMonth}`,
    long: `${t(LONG_WEEKDAYS[weekday])} ${dayOfMonth}`,
  };
}
