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
    switchMap((query) => {
      const loading: SearchState<Q, R> = { query, loading: true };
      return merge(
        of(false),
        refresh.pipe(map(() => true)),
        interval(30_000).pipe(
          filter(visible),
          map(() => false),
        ),
      ).pipe(
        switchMap((asked) => {
          const answer = load(query).pipe(
            map((data): SearchState<Q, R> => ({ query, loading: false, result: { query, data } })),
            catchError((error: unknown) => of<SearchState<Q, R>>({ query, loading: false, error })),
          );
          // A refresh someone asked for shows as loading; the timed one stays quiet.
          return asked ? answer.pipe(startWith(loading)) : answer;
        }),
        startWith(loading),
      );
    }),
    scan((shown, next) => ({ ...next, result: next.result ?? shown.result })),
  );
}
