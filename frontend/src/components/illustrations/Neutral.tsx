import { Frame } from "./parts";

/** Sin sol, luna, nubes, niebla ni precipitación: no sugiere ningún tiempo (FR-008). */
export function Neutral() {
  return (
    <Frame name="neutral" stale={false}>
      <path d="M0 136c48-10 92-12 140-6s104 4 180-8" fill="none" stroke="currentColor" strokeOpacity={0.25} strokeWidth={2} />
    </Frame>
  );
}
