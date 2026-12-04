import type { ReactNode } from "react";

/**
 * Base de los iconos de interfaz (003, research R4): el mismo trazo que `ConditionIcon`. Son
 * decorativos porque siempre van junto a un texto que dice lo mismo (FR-021).
 */
export function Icon({ children, className = "size-5" }: { children: ReactNode; className?: string }) {
  return (
    <svg
      aria-hidden="true"
      focusable="false"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={1.75}
      strokeLinecap="round"
      strokeLinejoin="round"
      className={`shrink-0 ${className}`}
    >
      {children}
    </svg>
  );
}
