import type { ReactNode } from 'react';

/** A card of the Analysis tab: a title, what it shows, optional controls and its chart. */
export function AnalysisCard({ title, subtitle, controls, children }: Readonly<{
  title: string;
  subtitle: string;
  controls?: ReactNode;
  children: ReactNode;
}>) {
  return (
    <section
      aria-label={title}
      className="flex flex-col gap-2 min-w-0 rounded-md border border-[var(--c-br2)] bg-[var(--c-bg2)] px-3.5 py-3"
    >
      <div className="flex flex-wrap items-baseline gap-2.5">
        <h2 className="m-0 text-[13px] font-semibold text-[var(--c-tx1)]">{title}</h2>
        <span className="text-[10px] text-[var(--c-tx4)]">{subtitle}</span>
        {controls && <span className="ml-auto">{controls}</span>}
      </div>
      {children}
    </section>
  );
}

/** A series in a legend or a tooltip: a short stroke of its colour (dashed for failed). */
export function SeriesKey({ color, dashed = false }: Readonly<{ color: string; dashed?: boolean }>) {
  return (
    <svg width="14" height="6" aria-hidden="true" className="shrink-0">
      <line x1="0" x2="14" y1="3" y2="3" stroke={color} strokeWidth="2" strokeDasharray={dashed ? '4 3' : undefined} />
    </svg>
  );
}

export interface LegendItem {
  label: string;
  color: string;
  dashed?: boolean;
}

/** The legend of a chart with several series. */
export function ChartLegend({ items }: Readonly<{ items: LegendItem[] }>) {
  return (
    <ul className="flex flex-wrap gap-x-3 gap-y-1 m-0 p-0 list-none text-[10px] text-[var(--c-tx3)]" aria-label="Legend">
      {items.map((item) => (
        <li key={item.label} className="flex items-center gap-1.5">
          <SeriesKey color={item.color} dashed={item.dashed} />
          {item.label}
        </li>
      ))}
    </ul>
  );
}

/** The box of a tooltip: a title, then each value (strong) with its series. */
export function TooltipBox({ title, rows }: Readonly<{
  title: string;
  rows: { label: string; value: string; color?: string; dashed?: boolean }[];
}>) {
  return (
    <div className="rounded border border-[var(--c-br1)] bg-[var(--c-bg2)] px-2.5 py-1.5 text-[10px] shadow-md" style={{ fontFamily: 'JetBrains Mono, monospace' }}>
      <div className="mb-1 text-[var(--c-tx4)]">{title}</div>
      {rows.map((row) => (
        <div key={row.label} className="flex items-center gap-1.5">
          {row.color && <SeriesKey color={row.color} dashed={row.dashed} />}
          <strong className="text-[var(--c-tx1)]">{row.value}</strong>
          <span className="text-[var(--c-tx4)]">{row.label}</span>
        </div>
      ))}
    </div>
  );
}

/** What a card shows when its kind of data is not in the messages analysed. */
export function EmptyChart({ children }: Readonly<{ children: ReactNode }>) {
  return (
    <p className="flex items-center justify-center min-h-24 rounded border border-dashed border-[var(--c-br2)] px-3 text-center text-[10px] text-[var(--c-tx4)]">
      {children}
    </p>
  );
}
