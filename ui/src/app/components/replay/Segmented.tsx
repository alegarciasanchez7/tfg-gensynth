/** A row of buttons where one is chosen. */
export function Segmented<T extends string | number>({ label, items, value, onPick }: Readonly<{
  label: string;
  items: { value: T; text: string }[];
  value: T;
  onPick: (value: T) => void;
}>) {
  return (
    <div role="group" aria-label={label} className="inline-flex rounded border border-[var(--c-br1)] overflow-hidden">
      {items.map((item) => (
        <button
          key={item.value}
          type="button"
          aria-pressed={item.value === value}
          onClick={() => onPick(item.value)}
          className={`px-2 py-1 text-[11px] border-r last:border-r-0 border-[var(--c-br1)] transition-all ${item.value === value
            ? 'bg-cyan-500/15 text-cyan-700 dark:text-cyan-300 font-semibold'
            : 'text-[var(--c-tx3)] hover:bg-[var(--c-bg5)]'}`}
        >
          {item.text}
        </button>
      ))}
    </div>
  );
}
