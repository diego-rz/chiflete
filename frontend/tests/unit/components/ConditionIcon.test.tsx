import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ConditionIcon } from "@/components/ConditionIcon";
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
