import { Cloud, Falling, Flake, Frame, type SceneProps } from "./parts";

export function Drizzle({ daylight, animated }: SceneProps) {
  const day = daylight === "day";
  return (
    <Frame name={`DRIZZLE-${daylight}`} stale={!animated}>
      {!day && <circle cx={262} cy={30} r={10} fill="#e9e3cc" opacity={0.5} />}
      <Cloud x={160} y={48} s={1.4} fill={day ? "#eef2f6" : "#4e5a6c"} />
      <Falling animated={animated} motion="fallSlow" xs={[118, 138, 158, 178, 198]} top={84}>
        {(x, y) => <Flake x={x} y={y} color={day ? "#4d6a85" : "#b9cde0"} />}
      </Falling>
    </Frame>
  );
}
