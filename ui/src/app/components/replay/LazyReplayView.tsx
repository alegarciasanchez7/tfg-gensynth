import { lazy, Suspense, type ComponentProps } from 'react';
import { Skeleton } from '../ui/skeleton';

// The replay mode (feed, timeline, controls) is loaded in its own chunk the first time a
// recording opens, not at start-up
const ReplayViewChunk = lazy(() => import('./ReplayView').then((module) => ({ default: module.ReplayView })));

/** {@link ReplayView}, loaded on first use. */
export function LazyReplayView(props: Readonly<ComponentProps<typeof ReplayViewChunk>>) {
  return (
    <Suspense fallback={<Skeleton className="flex-1 m-3" aria-busy="true" aria-label="Loading replay" />}>
      <ReplayViewChunk {...props} />
    </Suspense>
  );
}
