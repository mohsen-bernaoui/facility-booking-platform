import {
  catchError,
  debounceTime,
  distinctUntilChanged,
  filter,
  interval,
  map,
  merge,
  Observable,
  of,
  scan,
  startWith,
  switchMap,
} from 'rxjs';

export interface SearchState<Q, R> {
  query: Q;
  loading: boolean;
  /** The last successful answer and the query it answered. Kept through reloads and failures. */
  result?: { query: Q; data: R };
  error?: unknown;
}

/**
 * Searches as the user types and keeps the answer fresh. A newer query cancels the older request,
 * and a failed request never ends the stream.
 */
export function liveSearch<Q, R>(
  typed: Observable<Q>,
  initial: Q,
  load: (query: Q) => Observable<R>,
  refresh: Observable<unknown>,
  visible: () => boolean = () => !document.hidden,
): Observable<SearchState<Q, R>> {
  return typed.pipe(
    debounceTime(300),
    startWith(initial),
    distinctUntilChanged((a, b) => JSON.stringify(a) === JSON.stringify(b)),
    switchMap((query) =>
      merge(of(null), refresh, interval(30_000).pipe(filter(visible))).pipe(
        switchMap(() =>
          load(query).pipe(
            map((data): SearchState<Q, R> => ({ query, loading: false, result: { query, data } })),
            catchError((error: unknown) => of({ query, loading: false, error })),
          ),
        ),
        startWith<SearchState<Q, R>>({ query, loading: true }),
      ),
    ),
    scan((shown, next) => ({ ...next, result: next.result ?? shown.result })),
  );
}
