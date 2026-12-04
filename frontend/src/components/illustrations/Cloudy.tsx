import { Cloud, Frame, Moving, type SceneProps } from "./parts";

export function Cloudy({ daylight, animated }: SceneProps) {
  const day = daylight === "day";
  const [back, front] = day ? ["#dfe5ea", "#f4f6f8"] : ["#3a4351", "#5b6575"];
  return (
    <Frame name={`CLOUDY-${daylight}`} stale={!animated}>
      {day ? <circle cx={248} cy={46} r={22} fill="#fff4cf" opacity={0.55} /> : <circle cx={248} cy={46} r={18} fill="#e7e1c9" opacity={0.35} />}
      <Moving animated={animated} motion="driftSlow">
        <Cloud x={232} y={58} s={1.2} fill={back} />
      </Moving>
      <Moving animated={animated} motion="drift" delay={-8}>
        <Cloud x={92} y={70} s={1.3} fill={front} />
      </Moving>
      <Moving animated={animated} motion="driftSlow" delay={-14}>
        <Cloud x={190} y={100} s={1} fill={front} opacity={0.95} />
      </Moving>
    </Frame>
  );
}
