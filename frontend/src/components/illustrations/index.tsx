import type { ComponentType } from "react";
import type { WeatherCondition } from "@/lib/weather-presentation";
import { Clear } from "./Clear";
import { Cloudy } from "./Cloudy";
import { Drizzle } from "./Drizzle";
import { Fog } from "./Fog";
import { PartlyCloudy } from "./PartlyCloudy";
import type { SceneProps } from "./parts";
import { Rain } from "./Rain";
import { Snow } from "./Snow";
import { Thunderstorm } from "./Thunderstorm";

export { Neutral } from "./Neutral";

/** Una ilustración por categoría (003, FR-005); `tsc` falla si falta alguna. */
export const illustrations: Record<WeatherCondition, ComponentType<SceneProps>> = {
  CLEAR: Clear,
  PARTLY_CLOUDY: PartlyCloudy,
  CLOUDY: Cloudy,
  FOG: Fog,
  DRIZZLE: Drizzle,
  RAIN: Rain,
  SNOW: Snow,
  THUNDERSTORM: Thunderstorm,
};
