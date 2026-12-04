import { Frame, Moving, type SceneProps } from "./parts";

const BANDS = [
  [20, 54, 180],
  [110, 76, 190],
  [-10, 98, 220],
  [150, 120, 170],
];

export function Fog({ daylight, animated }: SceneProps) {
  const day = daylight === "day";
  return (
    <Frame name={`FOG-${daylight}`} stale={!animated}>
      <circle cx={232} cy={44} r={20} fill={day ? "#fff1c4" : "#e9e3cc"} opacity={day ? 0.6 : 0.3} />
      {BANDS.map(([x, y, w], i) => (
        <Moving key={y} animated={animated} motion="fog" delay={-i * 5} className={i % 2 === 0 ? "" : "[animation-direction:reverse]"}>
          <rect x={x} y={y} width={w} height={10} rx={5} fill={day ? "#ffffff" : "#8a93a0"} opacity={0.7} />
        </Moving>
      ))}
    </Frame>
  );
}
