import { Cloud, Falling, Flake, Frame, type SceneProps } from "./parts";

export function Snow({ daylight, animated }: SceneProps) {
  const day = daylight === "day";
  return (
    <Frame name={`SNOW-${daylight}`} stale={!animated}>
      {!day && <circle cx={262} cy={30} r={10} fill="#e9e3cc" opacity={0.5} />}
      <Cloud x={160} y={44} s={1.4} fill={day ? "#ffffff" : "#5b6b86"} />
      <Falling animated={animated} motion="snow" xs={[110, 132, 154, 176, 198, 220]} top={82}>
        {(x, y) => <Flake x={x} y={y} color={day ? "#7f9bb5" : "#f4f8fb"} />}
      </Falling>
    </Frame>
  );
}
