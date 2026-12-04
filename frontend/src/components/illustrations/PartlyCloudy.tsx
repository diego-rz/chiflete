import { Cloud, Frame, Moon, Moving, type SceneProps, Stars, Sun } from "./parts";

export function PartlyCloudy({ daylight, animated }: SceneProps) {
  const day = daylight === "day";
  return (
    <Frame name={`PARTLY_CLOUDY-${daylight}`} stale={!animated}>
      {day ? <Sun animated={animated} /> : <Stars animated={animated} count={4} />}
      {!day && <Moon />}
      <Moving animated={animated} motion="drift">
        <Cloud x={196} y={84} s={1.1} fill={day ? "#ffffff" : "#56627a"} opacity={0.95} />
      </Moving>
      <Moving animated={animated} motion="driftSlow" delay={-6}>
        <Cloud x={70} y={50} s={0.7} fill={day ? "#f2f6fa" : "#46516a"} opacity={0.85} />
      </Moving>
    </Frame>
  );
}
