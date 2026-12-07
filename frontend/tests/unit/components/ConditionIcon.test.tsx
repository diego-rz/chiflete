import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ConditionIcon, NoConditionIcon } from "@/components/ConditionIcon";
import { t } from "@/i18n/t";

const CONDITIONS = ["CLEAR", "PARTLY_CLOUDY", "CLOUDY", "FOG", "DRIZZLE", "RAIN", "SNOW", "THUNDERSTORM"] as const;

describe("ConditionIcon (FR-005, FR-021)", () => {
  it.each(CONDITIONS)("%s tiene icono de día y de noche distintos, con su texto alternativo", (condition) => {
    const markup: string[] = [];
    for (const daylight of ["day", "night"] as const) {
      const { unmount } = render(<ConditionIcon condition={condition} daylight={daylight} />);
      const icon = screen.getByRole("img", { name: t(`conditionIcon.${condition}.${daylight}`) });
      expect(icon.tagName.toLowerCase()).toBe("svg");
      expect(icon.getAttribute("data-variant")).toBe(`${condition}-${daylight}`);
      expect(icon.getAttribute("focusable")).toBe("false");
      markup.push(icon.innerHTML);
      unmount();
    }
    expect(markup[0]).not.toBe(markup[1]);
  });
});

/** Firma de cada elemento de dibujo de un icono: su etiqueta y sus atributos geométricos. */
function shapes(svg: Element): string[] {
  return [...svg.querySelectorAll("path, circle, line, polyline, rect, ellipse")].map((el) =>
    [el.tagName.toLowerCase(), ...["d", "cx", "cy", "r", "x1", "y1", "x2", "y2", "points"].map((a) => el.getAttribute(a) ?? "")].join("|"),
  );
}

describe("NoConditionIcon (004, FR-014)", () => {
  it("es un icono con el texto alternativo del catálogo", () => {
    render(<NoConditionIcon />);
    const icon = screen.getByRole("img", { name: t("conditionIcon.none") });
    expect(t("conditionIcon.none")).toBe("Condición no informada");
    expect(icon.tagName.toLowerCase()).toBe("svg");
    expect(icon.getAttribute("focusable")).toBe("false");
    expect(icon.getAttribute("data-variant")).toBe("none");
  });

  it("usa la misma retícula, trazo y color que los iconos de 003", () => {
    render(<NoConditionIcon className="size-6" />);
    const icon = screen.getByRole("img", { name: t("conditionIcon.none") });
    expect(icon.getAttribute("viewBox")).toBe("0 0 24 24");
    expect(icon.getAttribute("fill")).toBe("none");
    expect(icon.getAttribute("stroke")).toBe("currentColor");
    expect(icon.getAttribute("stroke-width")).toBe("1.75");
    expect(icon.getAttribute("stroke-linecap")).toBe("round");
    expect(icon.getAttribute("stroke-linejoin")).toBe("round");
    expect(icon.getAttribute("class")).toBe("size-6");
  });

  it("no reutiliza ningún trazo de sol, luna, nube ni precipitación", () => {
    const used = new Set<string>();
    for (const condition of CONDITIONS) {
      for (const daylight of ["day", "night"] as const) {
        const { container, unmount } = render(<ConditionIcon condition={condition} daylight={daylight} />);
        const svg = container.querySelector("svg");
        if (svg === null) throw new Error("sin svg");
        shapes(svg).forEach((shape) => used.add(shape));
        unmount();
      }
    }

    const { container } = render(<NoConditionIcon />);
    const svg = container.querySelector("svg");
    if (svg === null) throw new Error("sin svg");
    const own = shapes(svg);

    expect(own.length).toBeGreaterThan(0);
    for (const shape of own) expect(used.has(shape), shape).toBe(false);
  });
});
