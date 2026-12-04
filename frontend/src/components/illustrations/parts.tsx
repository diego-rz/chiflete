import type { CSSProperties, ReactNode } from "react";

/*
 * Piezas de las ilustraciones (003, research R4 y R5). Son decorativas, con viewBox de 320 × 144,
 * y están dibujadas en reposo: el primer fotograma es el representativo (FR-013). Solo se animan
 * `transform` y `opacity`, siempre con `motion-safe:`; con `animated` en falso (datos
 * desactualizados) no llevan ninguna clase de animación.
 */

/** Clases completas para que Tailwind las detecte en el código. */
const ANIMATIONS = {
  drift: "motion-safe:animate-drift",
  driftSlow: "motion-safe:animate-drift-slow",
  fog: "motion-safe:animate-fog",
  fall: "motion-safe:animate-fall",
  fallSlow: "motion-safe:animate-fall-slow",
  snow: "motion-safe:animate-snow",
  twinkle: "motion-safe:animate-twinkle",
  spin: "motion-safe:animate-spin-slow",
  lightning: "motion-safe:animate-lightning",
} as const;

export type Motion = keyof typeof ANIMATIONS;

interface MotionProps {
  animated: boolean;
  motion: Motion;
  delay?: number;
  children: ReactNode;
  className?: string;
}

/** Grupo que se anima solo si `animated`; expone `data-animated` para las pruebas. */
export function Moving({ animated, motion, delay = 0, children, className = "" }: MotionProps) {
  const style: CSSProperties | undefined = delay === 0 ? undefined : { animationDelay: `${delay}s` };
  return (
    <g
      data-animated={motion}
      className={`[transform-box:fill-box] origin-center ${animated ? ANIMATIONS[motion] : ""} ${className}`.trim()}
      style={style}
    >
      {children}
    </g>
  );
}

export interface SceneProps {
  daylight: "day" | "night";
  animated: boolean;
}

export function Sun({ animated, x = 236, y = 60 }: { animated: boolean; x?: number; y?: number }) {
  const rays = Array.from({ length: 12 }, (_, i) => {
    const angle = (i * Math.PI) / 6;
    const [x1, y1, x2, y2] = [36, 36, 46, 46].map((r, j) => (j % 2 === 0 ? x + r * Math.cos(angle) : y + r * Math.sin(angle)));
    return <line key={i} x1={x1} y1={y1} x2={x2} y2={y2} />;
  });
  return (
    <g>
      <Moving animated={animated} motion="spin">
        <g stroke="#ffe39a" strokeWidth={3} strokeLinecap="round">
          {rays}
        </g>
      </Moving>
      <circle cx={x} cy={y} r={26} fill="#ffd56b" />
    </g>
  );
}

export function Moon({ x = 236, y = 56 }: { x?: number; y?: number }) {
  return (
    <path
      d={`M${x + 18} ${y + 14}a24 24 0 1 1-26-32 20 20 0 0 0 26 32z`}
      fill="#f3ecd2"
    />
  );
}

const STARS = [
  [40, 30, 0],
  [86, 18, 1.5],
  [132, 44, 3],
  [176, 22, 0.8],
  [292, 28, 2.2],
  [64, 70, 4],
  [196, 78, 2.8],
];

export function Stars({ animated, count = STARS.length }: { animated: boolean; count?: number }) {
  return (
    <g fill="#f4f8fb">
      {STARS.slice(0, count).map(([x, y, delay]) => (
        <Moving key={`${x}-${y}`} animated={animated} motion="twinkle" delay={-delay}>
          <circle cx={x} cy={y} r={1.6} />
        </Moving>
      ))}
    </g>
  );
}

/** Nube centrada en (`x`, `y`), con la base plana a la altura `y + 14 * s`. */
export function Cloud({ x, y, s = 1, fill, opacity = 1 }: { x: number; y: number; s?: number; fill: string; opacity?: number }) {
  return (
    <g fill={fill} opacity={opacity}>
      <circle cx={x - 22 * s} cy={y + 2 * s} r={13 * s} />
      <circle cx={x} cy={y - 8 * s} r={20 * s} />
      <circle cx={x + 22 * s} cy={y + 2 * s} r={14 * s} />
      <rect x={x - 35 * s} y={y} width={71 * s} height={15 * s} rx={7.5 * s} />
    </g>
  );
}

/** Columna de gotas, copos o puntos que cae bajo una nube, repartida en `xs`. */
export function Falling({
  animated,
  motion,
  xs,
  top,
  children,
}: {
  animated: boolean;
  motion: Motion;
  xs: number[];
  top: number;
  children: (x: number, y: number) => ReactNode;
}) {
  return (
    <g>
      {xs.map((x, i) => (
        <Moving key={x} animated={animated} motion={motion} delay={-(i * 0.37) % 1.6}>
          {children(x, top + (i % 3) * 14)}
        </Moving>
      ))}
    </g>
  );
}

export function Drop({ x, y, color, length = 12 }: { x: number; y: number; color: string; length?: number }) {
  return <line x1={x} y1={y} x2={x - 3} y2={y + length} stroke={color} strokeWidth={2.5} strokeLinecap="round" />;
}

export function Flake({ x, y, color }: { x: number; y: number; color: string }) {
  return <circle cx={x} cy={y} r={3} fill={color} />;
}

/**
 * Marco común de todas las ilustraciones. `meet` y no `slice` (desviación del plan, ver el README): con alto fijo,
 * `slice` recortaría por arriba el sol, la luna y las nubes a más de 320 px de ancho; con `meet`
 * se ve entera sobre el degradado del cielo de la escena.
 */
export function Frame({ name, stale, children }: { name: string; stale: boolean; children: ReactNode }) {
  return (
    <svg
      aria-hidden="true"
      focusable="false"
      data-illustration={name}
      viewBox="0 0 320 144"
      preserveAspectRatio="xMidYMid meet"
      className={`block h-36 w-full ${stale ? "grayscale" : ""}`.trim()}
    >
      {children}
    </svg>
  );
}
