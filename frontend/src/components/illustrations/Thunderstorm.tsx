import { Cloud, Drop, Falling, Frame, Moving, type SceneProps } from "./parts";

export function Thunderstorm({ daylight, animated }: SceneProps) {
  const day = daylight === "day";
  return (
    <Frame name={`THUNDERSTORM-${daylight}`} stale={!animated}>
      <Moving animated={animated} motion="lightning">
        <path d="M168 64l-16 30h14l-10 30 26-38h-14l10-22z" fill={day ? "#ffe07a" : "#fff0a8"} />
      </Moving>
      <Cloud x={130} y={42} s={1.3} fill={day ? "#525d74" : "#2b2840"} />
      <Cloud x={200} y={50} s={1.2} fill={day ? "#626d84" : "#38345a"} />
      <Falling animated={animated} motion="fall" xs={[100, 122, 214, 236]} top={78}>
        {(x, y) => <Drop x={x} y={y} color={day ? "#c4d0e0" : "#8f9bc4"} />}
      </Falling>
    </Frame>
  );
}
