import "react";

// Variables CSS personalizadas en `style` (003: paleta de la escena como `--sky-from`, etc.).
declare module "react" {
  interface CSSProperties {
    [variable: `--${string}`]: string | undefined;
  }
}
