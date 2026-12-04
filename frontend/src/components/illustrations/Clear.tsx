import { Frame, Moon, type SceneProps, Stars, Sun } from "./parts";

export function Clear({ daylight, animated }: SceneProps) {
  return (
    <Frame name={`CLEAR-${daylight}`} stale={!animated}>
      {daylight === "day" ? (
        <Sun animated={animated} />
      ) : (
        <>
          <Stars animated={animated} />
          <Moon />
        </>
      )}
    </Frame>
  );
}
