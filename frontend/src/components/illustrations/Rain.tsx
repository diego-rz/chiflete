import { Cloud, Drop, Falling, Frame, type SceneProps } from "./parts";

export function Rain({ daylight, animated }: SceneProps) {
  const day = daylight === "day";
  return (
    <Frame name={`RAIN-${daylight}`} stale={!animated}>
      {!day && <circle cx={262} cy={30} r={10} fill="#e9e3cc" opacity={0.4} />}
      <Cloud x={120} y={44} s={1.3} fill={day ? "#dde4ea" : "#3d4a5c"} />
      <Cloud x={196} y={52} s={1.2} fill={day ? "#c9d3dc" : "#4c5a6e"} />
      <Falling animated={animated} motion="fall" xs={[96, 116, 136, 156, 176, 196, 216]} top={80}>
        {(x, y) => <Drop x={x} y={y} color={day ? "#2f5677" : "#a9c3dc"} />}
      </Falling>
    </Frame>
  );
}
