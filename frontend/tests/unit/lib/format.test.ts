import { afterEach, describe, expect, it } from "vitest";
import { t } from "@/i18n/t";
import { forecastDayLabel, formatDistance, formatNumber, formatObservedAt, toCardinal } from "@/lib/format";

describe("toCardinal", () => {
  it("usa 8 puntos con sectores de 45° centrados", () => {
    expect(toCardinal(0)).toBe("cardinal.N");
    expect(toCardinal(22)).toBe("cardinal.N");
    expect(toCardinal(23)).toBe("cardinal.NE");
    expect(toCardinal(90)).toBe("cardinal.E");
    expect(toCardinal(135)).toBe("cardinal.SE");
    expect(toCardinal(198)).toBe("cardinal.S");
    expect(toCardinal(225)).toBe("cardinal.SO");
    expect(toCardinal(270)).toBe("cardinal.O");
    expect(toCardinal(315)).toBe("cardinal.NO");
    expect(toCardinal(337)).toBe("cardinal.NO");
    expect(toCardinal(338)).toBe("cardinal.N");
    expect(toCardinal(360)).toBe("cardinal.N");
  });
});

describe("formatObservedAt", () => {
  const originalTz = process.env.TZ;

  afterEach(() => {
    process.env.TZ = originalTz;
  });

  const observedAt = "2026-11-01T02:00:00Z";

  it("usa la zona horaria del dispositivo", () => {
    const sameDayInMadrid = new Date("2026-11-01T10:00:00Z");

    process.env.TZ = "Europe/Madrid";
    expect(formatObservedAt(observedAt, { now: sameDayInMadrid, locale: "es" })).toBe("3:00");

    process.env.TZ = "America/Argentina/Cordoba";
    const sameDayInCordoba = new Date("2026-11-01T01:00:00Z");
    expect(formatObservedAt(observedAt, { now: sameDayInCordoba, locale: "es" })).toBe("23:00");
  });

  it("incluye la fecha cuando el día no es el de hoy en el dispositivo", () => {
    process.env.TZ = "America/Argentina/Cordoba";
    const nextDay = new Date("2026-11-01T12:00:00Z");

    const text = formatObservedAt(observedAt, { now: nextDay, locale: "es" });

    expect(text).toContain("23:00");
    expect(text).toContain("31");
  });
});

describe("formatNumber", () => {
  it("usa el formato numérico en español con un decimal como máximo", () => {
    expect(formatNumber(20.84)).toBe("20,8");
    expect(formatNumber(0)).toBe("0");
    expect(formatNumber(1010.9)).toBe("1010,9");
  });
});

describe("formatDistance", () => {
  it("redondea a km enteros con el texto del catálogo (FR-011a)", () => {
    expect(formatDistance(1.7)).toBe("A 2 km de tu ubicación");
    expect(formatDistance(120.3)).toBe("A 120 km de tu ubicación");
    expect(formatDistance(1)).toBe("A 1 km de tu ubicación");
  });

  it("por debajo de 1 km indica menos de 1 km", () => {
    expect(formatDistance(0.4)).toBe(t("location.distanceUnderOne"));
    expect(formatDistance(0)).toBe("A menos de 1 km de tu ubicación");
  });
});

describe("forecastDayLabel (004, research R8)", () => {
  const originalTz = process.env.TZ;

  afterEach(() => {
    process.env.TZ = originalTz;
  });

  it("el primer día es Hoy", () => {
    expect(forecastDayLabel("2026-12-04", 0)).toEqual({ short: "Hoy", long: "Hoy" });
    // "Hoy" es siempre el primer día devuelto, sea cual sea su fecha (FR-006).
    expect(forecastDayLabel("2026-12-05", 0)).toEqual({ short: "Hoy", long: "Hoy" });
  });

  it("los demás días llevan el día de la semana del catálogo y el número de día", () => {
    expect(forecastDayLabel("2026-12-09", 5)).toEqual({ short: "Mié 9", long: "Miércoles 9" });
    expect(forecastDayLabel("2026-12-06", 2)).toEqual({ short: "Dom 6", long: "Domingo 6" });
    expect(forecastDayLabel("2026-12-05", 1)).toEqual({ short: "Sáb 5", long: "Sábado 5" });
    expect(forecastDayLabel("2026-12-10", 6)).toEqual({ short: "Jue 10", long: "Jueves 10" });
  });

  it("la zona horaria del dispositivo no desplaza el día", () => {
    for (const tz of ["Pacific/Kiritimati", "Pacific/Pago_Pago", "UTC", "America/Argentina/Cordoba"]) {
      process.env.TZ = tz;
      expect(forecastDayLabel("2026-12-09", 5)).toEqual({ short: "Mié 9", long: "Miércoles 9" });
      expect(forecastDayLabel("2026-12-06", 2)).toEqual({ short: "Dom 6", long: "Domingo 6" });
    }
  });
});
